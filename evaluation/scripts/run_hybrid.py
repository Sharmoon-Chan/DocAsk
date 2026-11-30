"""Single-pass four-way v2 evaluation. Python 3.7/stdlib; no retries or tuning.

Scores are confined to split candidate archives. --analyze-only is offline and
uses the frozen 09 threshold once; it never constructs a client or queries SQL.
"""
import argparse
import copy
import csv
import json
import math
import os
from pathlib import Path
import sys
import time
import uuid

from exo_common import (EvalError, append_jsonl, canonical_json, latency_stats, load_json,
                        load_jsonl, relpath, round_floats, sha256_file, sha256_text,
                        sql_literal, utc_now_iso, vector_literal, write_json, write_jsonl)
from exo_corpus import CorpusSnapshot, section_table
from exo_criteria import BodyWindowCriteria
from exo_dataset import dataset_stats, load_questions, test_split_fingerprint
from exo_hybrid import rrf_fuse
from exo_rerank import (KEY_ENV, MODEL, RerankClient, RerankFailure, embedding_text,
                        heading_path, rank_candidates, validate_results)
from exo_runtime import BodyV1Strategy, PsqlBridge, ServiceUnavailable, document_keys_by_name, hit_from_row
from run import build_embedder, build_summary, environment_info, git_info, load_config
from validate import validate_with_categories


ROOT = Path(__file__).resolve().parents[2]
VARIANTS = ('v2-vector', 'v2-vector-rerank', 'v2-hybrid', 'v2-hybrid-rerank')
EXTRA_CATEGORIES = ('identifier', 'cross-chunk', 'near-topic')


class CapturedEmbedder(object):
    """Keep exactly the query vector BodyV1Strategy used, without a second call."""
    def __init__(self, client):
        self.client = client
        self.last_vector = None

    def embed(self, question):
        self.last_vector = None
        try:
            result = self.client.embed(question)
            vector = result['vectors'][0]
            if len(vector) != 1024 or any(not math.isfinite(value) for value in vector):
                raise ValueError('Invalid embedding')
            self.last_vector = list(vector)
            return result
        except Exception:
            raise ServiceUnavailable('Embedding request failed') from None


def readonly(sql):
    # Backslashes stay literal, including when a question contains SQL-looking text.
    return 'BEGIN READ ONLY; SET LOCAL standard_conforming_strings=on;\n' + sql + ';\nCOMMIT;'


def term_count_sql(question):
    return readonly('SELECT cardinality(docask_search_terms(%s))' % sql_literal(question))


def keyword_sql(kb, revision, question, vector):
    kb, revision = str(uuid.UUID(kb)), str(uuid.UUID(revision))
    return readonly("""SELECT c.id,c.doc_id,to_json(c.content)::text,to_json(c.metadata)::text,
       (c.embedding <-> %s::vector)::text,
       ts_rank(c.search_tsv,q.query)::double precision::text
FROM chunk_bge_m3 c
CROSS JOIN (SELECT docask_search_query(%s) AS query) q
WHERE c.kb_id=%s::uuid AND c.revision_id=%s::uuid AND c.search_tsv @@ q.query
ORDER BY ts_rank(c.search_tsv,q.query) DESC,c.id ASC
LIMIT 20""" % (sql_literal(vector_literal(vector)), sql_literal(question), sql_literal(kb), sql_literal(revision)))


def normalize_hits(hits, revision):
    result = copy.deepcopy(hits)
    for rank, hit in enumerate(result, 1):
        distance = hit.get('distance')
        if type(distance) not in (int, float) or not math.isfinite(distance) or distance < 0:
            raise ValueError('Invalid candidate distance')
        hit['rank'] = rank
        hit['indexRevision'] = revision
        hit['headingPath'] = heading_path(hit.get('headingPath'))
    return result


class FourWayAdapter(object):
    def __init__(self, strategy, embedder, bridge, reranker, kb, revision, document_names):
        self.strategy, self.embedder, self.bridge, self.reranker = strategy, embedder, bridge, reranker
        self.kb, self.revision, self.document_names = kb, revision, document_names

    def keyword_search(self, question):
        count, term_ms, elapsed = None, 0.0, 0.0
        started = time.perf_counter()
        try:
            count = int(self.bridge.scalar(term_count_sql(question)))
            term_ms = (time.perf_counter() - started) * 1000.0
            if count == 0:
                return [], 'NO_TERMS', count, term_ms, 0.0
            started = time.perf_counter()
            rows = self.bridge.query(keyword_sql(self.kb, self.revision, question, self.embedder.last_vector))
            elapsed = (time.perf_counter() - started) * 1000.0
            hits = []
            for rank, row in enumerate(rows, 1):
                hit = hit_from_row(row, rank, 'body-v1', self.revision)
                if not hit.get('docKey'):
                    hit['docKey'] = self.document_names.get(hit.get('documentName'))
                hit['keywordScore'] = float(row[5])
                if not math.isfinite(hit['keywordScore']):
                    raise ValueError('Invalid keyword score')
                hits.append(hit)
            return normalize_hits(hits, self.revision), 'APPLIED', count, term_ms, elapsed
        except Exception:
            if term_ms == 0:
                term_ms = (time.perf_counter() - started) * 1000.0
            elif elapsed == 0:
                elapsed = (time.perf_counter() - started) * 1000.0
            return [], 'FALLBACK', count, term_ms, elapsed

    def rerank(self, question, candidates):
        if not candidates:
            return [], {}, {'status': 'OFF', 'reason': None, 'latencyMs': None}
        try:
            response = self.reranker.rerank(question, [embedding_text(hit['headingPath'], hit.get('payload', '')) for hit in candidates])
            scores = validate_results({'results': response.get('scores') if isinstance(response, dict) else None}, len(candidates))
            ordered = rank_candidates(candidates, scores, top_k=3)
            return ordered, dict((row['index'], row['relevance_score']) for row in scores), {
                'status': 'APPLIED', 'reason': None, 'latencyMs': response['latencyMs']}
        except RerankFailure as failure:
            return copy.deepcopy(candidates[:3]), {}, {
                'status': 'FALLBACK', 'reason': failure.reason, 'latencyMs': failure.latency_ms}

    def search_four(self, question):
        started = time.perf_counter()
        try:
            source = self.strategy.search(question, top_k=20)
            if source.get('status') == 'UNAVAILABLE':
                raise ServiceUnavailable('Vector query failed')
            vector = normalize_hits(source.get('hits') or [], self.revision)
            if not vector or self.embedder.last_vector is None:
                raise ServiceUnavailable('No vector candidates')
        except Exception:
            failed = {'status': 'UNAVAILABLE', 'errorCode': 'VECTOR_QUERY_FAILED', 'hits': [],
                      'retrievalLatencyMs': (time.perf_counter() - started) * 1000.0}
            return [copy.deepcopy(failed) for _ in VARIANTS], {
                'vectorCandidates': [], 'keywordCandidates': [], 'fusionCandidates': [],
                'keywordStatus': 'OFF', 'termCount': None, 'termLatencyMs': None, 'keywordLatencyMs': None,
                'vectorRerank': {'status': 'UNAVAILABLE', 'reason': 'VECTOR_QUERY_FAILED', 'latencyMs': None},
                'hybridRerank': {'status': 'UNAVAILABLE', 'reason': 'VECTOR_QUERY_FAILED', 'latencyMs': None}}
        keyword, state, term_count, term_ms, keyword_ms = self.keyword_search(question)
        fusion = rrf_fuse(vector, keyword, 60) if state == 'APPLIED' else copy.deepcopy(vector)
        fusion = normalize_hits(fusion, self.revision)
        fusion_pool = fusion[:20]
        b_hits, b_scores, b_state = self.rerank(question, vector)
        d_hits, d_scores, d_state = self.rerank(question, fusion_pool)
        outcomes = []
        for index, hits in enumerate((vector[:3], b_hits, fusion[:3], d_hits)):
            clean = copy.deepcopy(hits)
            for rank, hit in enumerate(clean, 1):
                hit['rank'] = rank
                hit.pop('rerankScore', None)
                hit.pop('keywordScore', None)
            elapsed = source.get('retrievalLatencyMs', 0)
            if index in (2, 3):
                elapsed += term_ms + keyword_ms
            rerank_state = b_state if index == 1 else d_state if index == 3 else None
            if rerank_state:
                elapsed += rerank_state['latencyMs'] or 0
            outcome = {'status': 'OK' if clean else 'NO_MATCH', 'errorCode': None, 'hits': clean,
                       'embeddingLatencyMs': source.get('embeddingLatencyMs', 0), 'retrievalLatencyMs': elapsed}
            if index:
                ranking = {'pipeline': 'hybrid' if index in (2, 3) and state == 'APPLIED' else 'vector',
                           'reranker': rerank_state['status'] if rerank_state else 'OFF',
                           'candidates': len(vector) if index == 1 else len(fusion_pool) if index == 3 else len(fusion)}
                if rerank_state:
                    ranking.update(latencyMs=rerank_state['latencyMs'], reason=rerank_state['reason'])
                if index in (2, 3):
                    ranking['keywordStatus'] = state
                    if state == 'APPLIED':
                        ranking['keywordCandidates'] = len(keyword)
                outcome['ranking'] = ranking
            outcomes.append(outcome)
        archive = {
            'keywordStatus': state, 'termCount': term_count, 'termLatencyMs': term_ms, 'keywordLatencyMs': keyword_ms,
            'vectorRerank': b_state, 'hybridRerank': d_state,
            'vectorCandidates': [{'chunkId': hit['chunkId'], 'vectorRank': i + 1, 'distance': hit['distance'],
                                  'rerankScore': b_scores.get(i)} for i, hit in enumerate(vector)],
            'keywordCandidates': [{'chunkId': hit['chunkId'], 'keywordRank': i + 1, 'keywordScore': hit['keywordScore'],
                                   'distance': hit['distance']} for i, hit in enumerate(keyword)],
            'fusionCandidates': [{'chunkId': hit['chunkId'], 'fusionRank': i + 1,
                                  'rerankScore': d_scores.get(i)} for i, hit in enumerate(fusion_pool)]}
        return outcomes, archive


def parse_args(argv):
    parser = argparse.ArgumentParser(description='Single-pass four-way hybrid evaluation')
    parser.add_argument('--config')
    parser.add_argument('--dataset', default='evaluation/datasets/questions-v2.jsonl')
    parser.add_argument('--corpus-manifest', default='evaluation/corpus/v2-2026-11-30/manifest.json')
    parser.add_argument('--freeze', default='evaluation/datasets/freeze-v2.json')
    parser.add_argument('--out-root', default='evaluation/runs')
    parser.add_argument('--analyze-only', action='store_true')
    return parser.parse_args(argv)


def frozen_inputs(args):
    snapshot = CorpusSnapshot(args.corpus_manifest)
    questions = load_questions(args.dataset)
    freeze = load_json(args.freeze)
    problems = validate_with_categories(questions, snapshot, dataset_path=os.path.abspath(args.dataset),
                                       freeze=freeze, additional_categories=EXTRA_CATEGORIES)
    if problems or len(questions) != 60:
        raise EvalError('Frozen v2 inputs are invalid')
    return snapshot, questions


def checked_config(path):
    config = load_config(path)
    for key in ('embedding', 'rerank'):
        block = config.get(key) or {}
        if (block.get('baseUrl') != 'https://api.siliconflow.cn/v1'
                or any(field in block for field in ('apiKey', 'api_key', 'key', 'token', 'proxy', 'proxies'))):
            raise EvalError('Only registered endpoints and credential environment names are allowed')
    embedding, rerank = config['embedding'], config['rerank']
    if (embedding.get('model') != 'BAAI/bge-m3' or embedding.get('expectedDimension') != 1024
            or embedding.get('maxRetries') != 0 or embedding.get('apiKeyEnv') != 'EXOBRAIN_EVAL_EMBEDDING_API_KEY'
            or rerank.get('model') != MODEL or rerank.get('timeoutMs') != 3000 or rerank.get('apiKeyEnv') != KEY_ENV
            or config.get('run') != {'candidateK': 20, 'keywordK': 20, 'rrfK': 60, 'topK': 3}
            or config['pgvector'].get('database') != 'exobrain_eval10'
            or config['pgvector'].get('container') != 'exobrain-dev-pg'):
        raise EvalError('Parameters must match the fixed eval10 protocol')
    return config


def candidate_fingerprint(archives):
    return sha256_text(canonical_json(sorted(archives, key=lambda row: row['id'])))


def run_four(config, args):
    snapshot, questions = frozen_inputs(args)
    directories = [Path(args.out_root) / variant for variant in VARIANTS]
    for directory in directories:
        if directory.exists() and any(path.name not in ('index-snapshot.json', 'chunks.csv') for path in directory.iterdir()):
            raise EvalError('Run evidence already exists; question queries must not be repeated')
    pg = config['pgvector']
    bridge = PsqlBridge(container=pg['container'], database=pg['database'], user=os.environ[pg['userEnv']])
    kb, revision = (str(uuid.UUID(config['index'][key])) for key in ('kbId', 'revision'))
    scope_sql = 'SELECT active_revision_id::text FROM exobrain_kb_index_state WHERE kb_id=%s::uuid' % sql_literal(kb)
    if bridge.scalar(scope_sql) != revision:
        raise EvalError('Captured revision is no longer active')
    client, key_env = build_embedder(config)
    embedder = CapturedEmbedder(client)
    names = document_keys_by_name(snapshot)
    strategy = BodyV1Strategy(snapshot, bridge, embedder, top_k=3, kb_id=kb, use_active_revision=True, doc_key_by_name=names)
    row_count = strategy.index_row_count()
    if row_count != config['index']['rowCount'] or row_count < 20:
        raise EvalError('Captured index row count differs')
    reranker = RerankClient(config['rerank']['baseUrl'], model=MODEL, timeout_ms=3000, api_key_env=KEY_ENV)
    adapter = FourWayAdapter(strategy, embedder, bridge, reranker, kb, revision, names)
    started, timestamp = time.time(), utc_now_iso()
    marker = {'startedAt': timestamp, 'code': git_info(), 'indexRevision': revision,
              'note': 'One pass only; never overwrite/re-query real questions.'}
    for directory in directories:
        directory.mkdir(parents=True, exist_ok=True)
        with (directory / 'run-started.json').open('x', encoding='utf-8') as handle:
            json.dump(marker, handle, ensure_ascii=False, indent=2)
            handle.write('\n')
    results, archives, issues, logs = [[], [], [], []], [], [], []
    for number, question in enumerate(questions, 1):
        outcomes, archive = adapter.search_four(question['question'])
        archive.update(id=question['id'], split=question['split'])
        archives.append(archive)
        append_jsonl(str(directories[3] / ('candidates-%s.jsonl' % question['split'])), archive)
        for index, outcome in enumerate(outcomes):
            row = dict(outcome, schemaVersion=1, id=question['id'], split=question['split'],
                       groupId=question['groupId'], category=question['category'], answerable=question['answerable'],
                       question=question['question'], variant=VARIANTS[index], message=None, hitCount=len(outcome['hits']))
            results[index].append(row)
            append_jsonl(str(directories[index] / 'results.jsonl'), row)
        if outcomes[0]['status'] == 'UNAVAILABLE':
            issues.append({'id': question['id'], 'stage': 'VECTOR', 'reason': 'VECTOR_QUERY_FAILED'})
        if archive['keywordStatus'] == 'FALLBACK':
            issues.append({'id': question['id'], 'stage': 'KEYWORD', 'reason': 'KEYWORD_QUERY_FAILED'})
        for lane in ('vectorRerank', 'hybridRerank'):
            if archive[lane]['status'] == 'FALLBACK':
                issues.append({'id': question['id'], 'stage': lane, 'reason': archive[lane]['reason']})
        line = '%02d/60 %s vector=%s keyword=%s B=%s D=%s' % (number, question['id'], outcomes[0]['status'],
                    archive['keywordStatus'], archive['vectorRerank']['status'], archive['hybridRerank']['status'])
        print(line, flush=True)
        logs.append(line)
    if bridge.scalar(scope_sql) != revision:
        issues.append({'id': None, 'stage': 'INDEX', 'reason': 'REVISION_CHANGED'})
    fingerprint = candidate_fingerprint(archives)
    latency = {lane: latency_stats([row[lane]['latencyMs'] for row in archives if row[lane]['status'] == 'APPLIED'])
               for lane in ('vectorRerank', 'hybridRerank')}
    latency['keyword'] = latency_stats([row['keywordLatencyMs'] for row in archives if row['keywordStatus'] == 'APPLIED'])
    sources = {name: sha256_file(str(Path(__file__).parent / name)) for name in ('run_hybrid.py', 'exo_hybrid.py', 'exo_rerank.py', 'exo_runtime.py')}
    for index, directory in enumerate(directories):
        summary = build_summary(questions, results[index], [1, 3])
        summary.update(counts=dataset_stats(questions), variant=VARIANTS[index],
                       index={'rowCount': row_count, 'candidatePoolSha256': fingerprint})
        write_json(str(directory / 'summary.json'), round_floats(summary, 6))
        write_jsonl(str(directory / 'failures.jsonl'), [dict(row, type=kind) for kind in
                    ('serviceFailures', 'answerableMisses', 'unanswerableWithHits') for row in summary['failures'][kind]])
        safe_requests = [{key: value for key, value in record.items() if key in
                         ('type', 'model', 'inputCount', 'attempts', 'latencyMs', 'promptTokens', 'totalTokens', 'status')}
                         for record in client.records]
        if index in (1, 3):
            safe_requests += [dict(record, lane='B' if index == 1 else 'D')
                              for record in reranker.records[index // 2::2]]
        write_jsonl(str(directory / 'requests.jsonl'), safe_requests)
        write_json(str(directory / 'sections.json'), section_table(snapshot))
        manifest = dict(marker, schemaVersion=1, runId=VARIANTS[index] + '-' + timestamp.replace(':', '').replace('-', ''),
                        finishedAt=utc_now_iso(), wallClockSeconds=time.time() - started, sourceSha256=sources,
                        corpusVersion=snapshot.version, corpusManifestPath=relpath(args.corpus_manifest),
                        corpusManifestSha256=snapshot.manifest_sha256, corpusDocumentSha256=snapshot.document_sha256(),
                        sectionCount=snapshot.section_count(), datasetPath=relpath(args.dataset),
                        datasetSha256=sha256_file(args.dataset), datasetTestSplitSha256=test_split_fingerprint(questions),
                        questionCount=len(questions), variant=VARIANTS[index], embedding=client.describe(), embeddingApiKeyEnv=key_env,
                        rerank={'baseUrl': config['rerank']['baseUrl'], 'model': MODEL, 'apiKeyEnv': KEY_ENV,
                                'timeoutMs': 3000, 'maxRetries': 0}, strategy=dict(strategy.describe(), variant=VARIANTS[index]),
                        index={'kbId': kb, 'indexRevision': revision, 'indexVersion': 'body-v1', 'rowCount': row_count,
                               'candidatePoolSha256': fingerprint},
                        database={'database': pg['database'], 'container': pg['container'],
                                  'postgresVersion': bridge.scalar('SELECT version()'),
                                  'pgvectorVersion': bridge.scalar("SELECT extversion FROM pg_extension WHERE extname='vector'")},
                        execution={'concurrency': 1, 'topK': 3, 'candidateK': 20, 'keywordK': 20, 'rrfK': 60, 'kValues': [1, 3],
                                   'vectorQueries': len(questions), 'embeddingCalls': client.call_count,
                                   'rerankCalls': len(reranker.records), 'cache': 'none', 'warmup': None,
                                   'note': 'Shared one-vector/one-embedding candidates per question; distinct B/D rerank calls; no refusal.'},
                        environment=environment_info(), latency=latency, issues=issues)
        write_json(str(directory / 'manifest.json'), round_floats(manifest, 6))
        (directory / 'run.log').write_text('\n'.join(logs) + '\n', encoding='utf-8')
    write_json(str(directories[3] / 'issues.json'), issues)
    print('Completed one pass: questions=60, issues=%d; no refusal computed' % len(issues))
    for issue in issues:
        print('Issue %s %s %s' % (issue['id'], issue['stage'], issue['reason']))
    return 4 if issues else 0


def metric_triple(questions, results, covers):
    summary = build_summary(questions, results, [1, 3], covers=covers)
    return {'n': summary['answerableQuestions'], 'Hit@1': summary['metricsAll']['k=1']['hitAt'],
            'Hit@3': summary['metricsAll']['k=3']['hitAt'], 'MRR@3': summary['metricsAll']['k=3']['mrrAt']}


def first_gold_rank(question, hits, covers):
    ranks = [hit['rank'] for hit in hits for unit in question['relevantEvidence']
             if unit.get('role', 'required') == 'required' and covers(hit, unit)]
    return min(ranks) if ranks else None


def reconstruct_chunks(path, snapshot):
    names = document_keys_by_name(snapshot)
    result = {}
    with Path(path).open(encoding='utf-8', newline='') as handle:
        for row in csv.DictReader(handle):
            metadata = json.loads(row['metadata'])
            result[row['chunk_id']] = {
                'chunkId': row['chunk_id'], 'docKey': names[row['document_name']],
                'sourceHash': row['source_hash'], 'startLine': int(row['start_line']),
                'endLine': int(row['end_line']), 'headingPath': heading_path(metadata.get('headingPath')),
                'payload': row['payload']}
    return result


def audit_archive(archive, outcomes):
    vector = [dict(row, rank=row['vectorRank']) for row in archive['vectorCandidates']]
    keyword = [dict(row, rank=row['keywordRank']) for row in archive['keywordCandidates']]
    fused = rrf_fuse(vector, keyword, 60) if archive['keywordStatus'] == 'APPLIED' else vector
    fused = fused[:20]
    assert [row['chunkId'] for row in fused] == [row['chunkId'] for row in archive['fusionCandidates']]
    expected = [[row['chunkId'] for row in vector[:3]],
                [row['chunkId'] for row in sorted(vector, key=lambda row: (-row['rerankScore'], row['vectorRank']))[:3]],
                [row['chunkId'] for row in fused[:3]],
                [row['chunkId'] for row in sorted(archive['fusionCandidates'], key=lambda row: (-row['rerankScore'], row['fusionRank']))[:3]]]
    assert expected == [[row['chunkId'] for row in outcome['hits']] for outcome in outcomes]


def analyze(args):
    """Offline, score-free reports; frozen threshold test is exclusive, never tuned."""
    snapshot, questions = frozen_inputs(args)
    dirs = [Path(args.out_root) / variant for variant in VARIANTS]
    report_path, refusal_path = dirs[3] / 'evaluation-report.json', dirs[3] / 'refusal-test-v2.json'
    if report_path.exists() or refusal_path.exists():
        raise EvalError('Offline analysis evidence already exists; do not evaluate refusal again')
    manifests = [load_json(str(directory / 'manifest.json')) for directory in dirs]
    if any(manifest['issues'] for manifest in manifests):
        raise EvalError('Failures or fallbacks require owner review before analysis')
    archives = []
    for split in ('dev', 'test'):
        rows = load_jsonl(str(dirs[3] / ('candidates-%s.jsonl' % split)))
        expected = {row['id'] for row in questions if row['split'] == split}
        if len(rows) != len(expected) or {row['id'] for row in rows} != expected or any(row['split'] != split for row in rows):
            raise EvalError('Candidate splits differ from the frozen set')
        archives += rows
    for manifest in manifests:
        if manifest['index']['candidatePoolSha256'] != candidate_fingerprint(archives):
            raise EvalError('Candidate fingerprint differs from the archived pool')
    archived = {row['id']: row for row in archives}
    results = [load_jsonl(str(directory / 'results.jsonl')) for directory in dirs]
    by_id = [dict((row['id'], row) for row in rows) for rows in results]
    for question in questions:
        archive = archived[question['id']]
        if (archive['keywordStatus'] not in ('APPLIED', 'NO_TERMS')
                or any(archive[lane]['status'] != 'APPLIED' for lane in ('vectorRerank', 'hybridRerank'))
                or len(archive['vectorCandidates']) != 20 or len(archive['fusionCandidates']) != 20):
            raise EvalError('Incomplete archived candidate batch')
        audit_archive(archive, [rows[question['id']] for rows in by_id])
    from exo_scoring import hit_covers_unit
    criteria = {'frozen-v1': hit_covers_unit, 'body-window-v2': BodyWindowCriteria(snapshot)}
    scopes = {'all': questions, 'dev': [row for row in questions if row['split'] == 'dev'],
              'test': [row for row in questions if row['split'] == 'test']}
    categories = sorted({row['category'] for row in questions if row['answerable']})
    metrics, cross, changes, pool = {}, {}, {}, {}
    chunks = reconstruct_chunks(dirs[0] / 'chunks.csv', snapshot)
    for criterion, covers in criteria.items():
        metrics[criterion] = {}
        for scope, subset in scopes.items():
            metrics[criterion][scope] = {'overall': {variant: metric_triple(subset, rows, covers) for variant, rows in zip(VARIANTS, results)},
                'byCategory': {category: {variant: metric_triple([q for q in subset if q['category'] == category], rows, covers)
                                         for variant, rows in zip(VARIANTS, results)} for category in categories}}
        cross_questions = [row for row in questions if row['category'] == 'cross-chunk']
        cross[criterion] = {variant: {'covered': sum(all(any(covers(hit, unit) for hit in rows[q['id']]['hits'])
                for unit in q['relevantEvidence'] if unit['role'] == 'required') for q in cross_questions), 'total': len(cross_questions)}
                for variant, rows in zip(VARIANTS, by_id)}
        changes[criterion] = {'improved': [], 'regressed': []}
        pool_rows = []
        for question in questions:
            if not question['answerable']:
                continue
            before = first_gold_rank(question, by_id[1][question['id']]['hits'], covers)
            after = first_gold_rank(question, by_id[3][question['id']]['hits'], covers)
            if before != after:
                changes[criterion]['improved' if (after or 99) < (before or 99) else 'regressed'].append(
                    {'id': question['id'], 'beforeRank': before, 'afterRank': after})
            archive = archived[question['id']]
            vector_pool = [chunks[row['chunkId']] for row in archive['vectorCandidates']]
            fusion_pool = [chunks[row['chunkId']] for row in archive['fusionCandidates']]
            gold = [unit for unit in question['relevantEvidence'] if unit['role'] == 'required']
            flags = [{'docKey': unit['docKey'], 'startLine': unit['startLine'], 'endLine': unit['endLine'],
                      'vector': any(covers(hit, unit) for hit in vector_pool),
                      'fusion': any(covers(hit, unit) for hit in fusion_pool)} for unit in gold]
            pool_rows.append({'id': question['id'], 'split': question['split'], 'category': question['category'],
                              'goldUnits': flags, 'keywordOnlyEntry': any(row['fusion'] and not row['vector'] for row in flags)})
        aggregate = {}
        for category in categories + ['all']:
            group = [row for row in pool_rows if category == 'all' or row['category'] == category]
            units = [unit for row in group for unit in row['goldUnits']]
            aggregate[category] = {'questions': len(group), 'goldUnits': len(units),
                                   'vectorUnits': sum(row['vector'] for row in units), 'fusionUnits': sum(row['fusion'] for row in units),
                                   'vectorAllUnitsQuestions': sum(all(unit['vector'] for unit in row['goldUnits']) for row in group),
                                   'fusionAllUnitsQuestions': sum(all(unit['fusion'] for unit in row['goldUnits']) for row in group)}
        pool[criterion] = {'byCategory': aggregate, 'questions': pool_rows,
                           'keywordOnlyQuestions': [row['id'] for row in pool_rows if row['keywordOnlyEntry']]}
    calibration_path = ROOT / 'evaluation/runs/body-v1-rerank/refusal-calibration.json'
    calibration = load_json(str(calibration_path))
    # Independent fixed constant registered before v2 test, checked against the 09 record.
    if calibration.get('score', {}).get('tStar') != 0.341 or not calibration.get('score', {}).get('enabled'):
        raise EvalError('The registered 09 threshold is unavailable')
    threshold = 0.341
    refusal = {'schemaVersion': 1, 'threshold': threshold, 'rule': 'max(candidate rerank scores) < 0.341; equality accepts',
               'calibrationSha256': sha256_file(str(calibration_path)), 'datasetSha256': sha256_file(args.dataset),
               'candidatePoolSha256': candidate_fingerprint(archives), 'variants': {}}
    for variant, lane, candidates in ((VARIANTS[1], 'vectorRerank', 'vectorCandidates'), (VARIANTS[3], 'hybridRerank', 'fusionCandidates')):
        refused = [q for q in scopes['test'] if max(row['rerankScore'] for row in archived[q['id']][candidates]) < threshold]
        refusal['variants'][variant] = {'unanswerableRejected': sum(not q['answerable'] for q in refused),
                                        'unanswerableTotal': 4, 'answerableFalseRejected': sum(q['answerable'] for q in refused),
                                        'answerableTotal': 20,
                                        'falseRejectedByCategory': {category: {'rejected': sum(q['answerable'] and q['category'] == category for q in refused),
                                                'total': sum(q['answerable'] and q['category'] == category for q in scopes['test'])} for category in categories}}
    counts = [len(row['keywordCandidates']) for row in archives]
    term_counts = [row['termCount'] for row in archives]
    keyword_status = {state: sum(row['keywordStatus'] == state for row in archives) for state in ('APPLIED', 'NO_TERMS', 'FALLBACK')}
    criterion_metrics = metrics['body-window-v2']['all']
    gate = {'hit3Pass': criterion_metrics['overall'][VARIANTS[3]]['Hit@3'] >= criterion_metrics['overall'][VARIANTS[1]]['Hit@3'],
            'identifierHit1Pass': criterion_metrics['byCategory']['identifier'][VARIANTS[3]]['Hit@1'] >= criterion_metrics['byCategory']['identifier'][VARIANTS[1]]['Hit@1']}
    gate['enableProductionHybrid'] = all(gate.values())
    report = {'schemaVersion': 1, 'metrics': metrics, 'crossChunk': cross, 'candidateRecall': pool,
              'changesDvsB': changes, 'refusal': refusal, 'keyword': {'statusCounts': keyword_status,
                    'returnedCounts': latency_stats(counts), 'cappedAt20': sum(count == 20 for count in counts),
                    'terms': latency_stats(term_counts), 'meanTerms': sum(term_counts) / float(len(term_counts))},
              'latency': {lane: latency_stats([row[lane]['latencyMs'] for row in archives]) for lane in ('vectorRerank', 'hybridRerank')},
              'gate': gate, 'audit': {'questionsReconstructed': 60, 'candidateFingerprint': candidate_fingerprint(archives)},
              'notes': ['All latencies measured by the local Python client, including Docker/psql transport.',
                        'No refusal was applied to the ranking runs. Threshold reuse is offline only and does not change task 09.',
                        'Generated rescore.py report contains a historical fixed 40-answerable/7-distractor note; this v2 set is 50 answerable, 5 near-topic.']}
    report['latency']['keyword'] = latency_stats([row['keywordLatencyMs'] for row in archives if row['keywordStatus'] == 'APPLIED'])
    report['latency']['termCheck'] = latency_stats([row['termLatencyMs'] for row in archives])
    with refusal_path.open('x', encoding='utf-8') as handle:
        json.dump(refusal, handle, ensure_ascii=False, indent=2)
        handle.write('\n')
    write_json(str(report_path), round_floats(report, 6))
    (dirs[3] / 'evaluation-report.md').write_text(render_report(report), encoding='utf-8')
    print('Offline audit: 60/60 four-way outputs reconstructed; refusal evaluated once from candidate archives')
    print('Production hybrid gate: ' + ('PASS' if gate['enableProductionHybrid'] else 'FAIL'))
    return 0


def render_report(report):
    lines = ['# v2 four-way evaluation', '', 'A=v2-vector; B=v2-vector-rerank; C=v2-hybrid; D=v2-hybrid-rerank.', '']
    for criterion, scopes in report['metrics'].items():
        lines += ['## ' + criterion, '', '| scope/category (answerable n) | A Hit1/Hit3/MRR3 | B Hit1/Hit3/MRR3 | C Hit1/Hit3/MRR3 | D Hit1/Hit3/MRR3 |',
                  '| --- | --- | --- | --- | --- |']
        for scope, breakdown in scopes.items():
            for category, variants in [('all categories', breakdown['overall'])] + list(breakdown['byCategory'].items()):
                values = []
                for variant in VARIANTS:
                    row = variants[variant]
                    values.append('/'.join('%.6f' % row[key] if row[key] is not None else 'n/a' for key in ('Hit@1', 'Hit@3', 'MRR@3')))
                lines.append('| %s/%s (%d) | %s |' % (scope, category, variants[VARIANTS[0]]['n'], ' | '.join(values)))
        lines += ['', 'Candidate pool recall (gold units covered / gold units):', '', '| category | vector20 | fusion20 |', '| --- | --- | --- |']
        for category, row in report['candidateRecall'][criterion]['byCategory'].items():
            lines.append('| %s | %d/%d | %d/%d |' % (category, row['vectorUnits'], row['goldUnits'], row['fusionUnits'], row['goldUnits']))
        lines += ['', 'Keyword-only pool entry: ' + (', '.join(report['candidateRecall'][criterion]['keywordOnlyQuestions']) or 'none'), '',
                  'Cross-chunk both units in top3: ' + '; '.join('%s=%d/%d' % (variant, row['covered'], row['total']) for variant, row in report['crossChunk'][criterion].items()), '']
        for direction in ('improved', 'regressed'):
            lines.append('D vs B %s: %s' % (direction, '; '.join('%s %s->%s' % (row['id'], row['beforeRank'] or '>3', row['afterRank'] or '>3')
                         for row in report['changesDvsB'][criterion][direction]) or 'none'))
        lines.append('')
    lines += ['## Frozen 09 threshold reuse (test, offline)', '']
    for variant, row in report['refusal']['variants'].items():
        lines.append('%s: rejected %d/4 unanswerable; falsely rejected %d/20 answerable. Category false rejections: %s.' % (
            variant, row['unanswerableRejected'], row['answerableFalseRejected'], '; '.join('%s %d/%d' % (key, value['rejected'], value['total']) for key, value in row['falseRejectedByCategory'].items())))
    lines += ['', '## Keyword and latency', '', json.dumps(report['keyword'], ensure_ascii=False), '',
              '| local Python client ms | n | p50 | p95 | max |', '| --- | --- | --- | --- | --- |']
    for lane, row in report['latency'].items():
        lines.append('| %s | %d | %.3f | %.3f | %.3f |' % (lane, row['n'], row['p50'], row['p95'], row['max']))
    lines += ['', 'Production hybrid gate: ' + json.dumps(report['gate']), '', '\n'.join(report['notes']), '']
    return '\n'.join(lines)


def main(argv=None):
    args = parse_args(argv)
    try:
        if args.analyze_only:
            return analyze(args)
        return run_four(checked_config(args.config), args)
    except Exception as failure:
        print('Hybrid evaluation stopped safely: ' + type(failure).__name__, file=sys.stderr)
        return 3


if __name__ == '__main__':
    sys.exit(main())
