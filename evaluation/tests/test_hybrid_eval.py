"""Offline eval adapter checks: no provider, no subprocess, no database."""
import copy
import json
from pathlib import Path

import pytest

from exo_common import sql_literal
from exo_hybrid import rrf_fuse
from exo_rerank import RerankFailure
from run_hybrid import (CapturedEmbedder, FourWayAdapter, audit_archive, keyword_sql,
                        normalize_hits, term_count_sql)


KB = '11111111-1111-4111-8111-111111111111'
REV = '22222222-2222-4222-8222-222222222222'


def hit(chunk_id, rank, distance):
    return {'chunkId': chunk_id, 'rank': rank, 'distance': distance, 'payload': 'body-' + chunk_id,
            'headingPath': ['Heading'], 'docId': 'doc', 'docKey': 'fixture', 'documentName': 'fixture.md'}


class Embedder(object):
    def __init__(self):
        self.calls = []

    def embed(self, question):
        self.calls.append(question)
        return {'vectors': [[0.1] + [0.0] * 1023], 'latencyMs': 1}


class Strategy(object):
    def __init__(self, embedder, hits):
        self.embedder, self.hits, self.calls = embedder, hits, []

    def search(self, question, top_k):
        self.calls.append((question, top_k))
        self.embedder.embed(question)
        return {'status': 'OK', 'hits': copy.deepcopy(self.hits[:top_k]), 'embeddingLatencyMs': 1, 'retrievalLatencyMs': 2}


class Bridge(object):
    def __init__(self, hits, term_count=5):
        self.hits, self.term_count, self.scalar_calls, self.query_calls = hits, term_count, [], []

    def scalar(self, sql):
        self.scalar_calls.append(sql)
        return str(self.term_count)

    def query(self, sql):
        self.query_calls.append(sql)
        return [[row['chunkId'], 'doc', json.dumps(row['payload']),
                 json.dumps({'documentName': 'fixture.md', 'headingPath': ['Heading']}),
                 str(row['distance']), '0.05'] for row in self.hits]


class Reranker(object):
    def __init__(self):
        self.calls = []

    def rerank(self, question, documents):
        self.calls.append((question, list(documents)))
        return {'scores': [{'index': i, 'relevance_score': float(i)} for i in range(len(documents))], 'latencyMs': 7}


def adapter(vector=None, keyword=None, term_count=5, reranker=None):
    vector = vector if vector is not None else [hit('a', 1, 0.1), hit('b', 2, 0.2), hit('c', 3, 0.3), hit('d', 4, 0.4)]
    keyword = keyword if keyword is not None else [hit('d', 1, 0.4), hit('b', 2, 0.2), hit('e', 3, 0.7)]
    client = Embedder()
    embedder = CapturedEmbedder(client)
    strategy, bridge, reranker = Strategy(embedder, vector), Bridge(keyword, term_count), reranker or Reranker()
    return FourWayAdapter(strategy, embedder, bridge, reranker, KB, REV, {'fixture.md': 'fixture'}), client


def sql_literals(sql):
    """Read standard-conforming SQL strings and count outside semicolons."""
    literals, semicolons, i = [], 0, 0
    while i < len(sql):
        if sql[i] != "'":
            semicolons += sql[i] == ';'
            i += 1
            continue
        value = ''
        i += 1
        while i < len(sql):
            if sql[i] == "'":
                if i + 1 < len(sql) and sql[i + 1] == "'":
                    value += "'"
                    i += 2
                    continue
                i += 1
                break
            value += sql[i]
            i += 1
        else:
            raise AssertionError('Unterminated SQL literal')
        literals.append(value)
    return literals, semicolons


@pytest.mark.parametrize('question', ["what's locked", r"C:\path\' ; DROP TABLE x; --", 'a;b; SELECT 1', "'\\'; COMMIT; --"])
def test_keyword_sql_treats_quotes_backslashes_and_semicolons_as_text(question):
    for sql in (keyword_sql(KB, REV, question, [0.1, 0.2]), term_count_sql(question)):
        literals, semicolons = sql_literals(sql)
        assert question in literals
        assert semicolons == 4  # BEGIN, SET LOCAL, one SELECT, COMMIT
        assert 'SET LOCAL standard_conforming_strings=on' in sql
        assert 'BEGIN READ ONLY' in sql
        assert sql_literal(question) in sql
    sql = keyword_sql(KB, REV, question, [0.1])
    assert 'c.kb_id=' in sql and 'c.revision_id=' in sql and 'IS NULL' not in sql
    assert 'LIMIT 20' in sql and 'DESC,c.id ASC' in sql


def test_no_terms_skips_keyword_query():
    runner, client = adapter(term_count=0)
    outcomes, archive = runner.search_four('question')
    assert archive['keywordStatus'] == 'NO_TERMS'
    assert runner.bridge.query_calls == []
    assert len(runner.bridge.scalar_calls) == 1
    assert len(client.calls) == 1
    assert [row['chunkId'] for row in outcomes[0]['hits']] == [row['chunkId'] for row in outcomes[2]['hits']]


def test_four_groups_share_vector_and_keyword_candidates_with_two_distinct_reranks():
    runner, client = adapter()
    outcomes, archive = runner.search_four('question')
    assert runner.strategy.calls == [('question', 20)] and client.calls == ['question']
    assert len(runner.bridge.query_calls) == len(runner.bridge.scalar_calls) == 1
    assert len(runner.reranker.calls) == 2
    assert runner.reranker.calls[0][1] == ['Heading\nbody-' + key for key in ('a', 'b', 'c', 'd')]
    assert runner.reranker.calls[1][1] == ['Heading\nbody-' + key for key in ('b', 'd', 'a', 'c', 'e')]
    assert [[hit['chunkId'] for hit in row['hits']] for row in outcomes] == [
        ['a', 'b', 'c'], ['d', 'c', 'b'], ['b', 'd', 'a'], ['e', 'c', 'a']]
    assert all(row['status'] == 'OK' for row in outcomes)
    assert 'rerankScore' not in json.dumps(outcomes) and 'topScore' not in json.dumps(outcomes)
    assert all(row['rerankScore'] is not None for row in archive['vectorCandidates'])
    audit_archive(archive, outcomes)


@pytest.mark.parametrize('scores', [None, [], [{'index': 0, 'relevance_score': 0.9}],
    [{'index': i if i != 3 else 0, 'relevance_score': 0.9} for i in range(4)],
    [{'index': i, 'relevance_score': float('nan') if i == 2 else 0.9} for i in range(4)],
    [{'index': i, 'relevance_score': True if i == 2 else 0.9} for i in range(4)],
    [{'index': i if i != 3 else 10, 'relevance_score': 0.9} for i in range(4)]])
def test_bad_rerank_batch_is_discarded_whole(scores):
    class BadReranker(object):
        def rerank(self, question, documents):
            return {'scores': scores, 'latencyMs': 1}
    runner, _ = adapter(reranker=BadReranker())
    outcomes, archive = runner.search_four('question')
    assert archive['vectorRerank']['status'] == 'FALLBACK'
    assert archive['hybridRerank']['status'] == 'FALLBACK'
    assert archive['vectorRerank']['reason'] == 'INVALID_RESPONSE'
    assert outcomes[1]['hits'] == outcomes[0]['hits']
    assert outcomes[3]['hits'] == outcomes[2]['hits']
    assert all(row['rerankScore'] is None for row in archive['vectorCandidates'] + archive['fusionCandidates'])


def test_shared_golden_rule_is_used_by_one_question_candidates():
    path = Path(__file__).resolve().parents[2] / 'jchatmind/src/test/resources/retrieval-golden/hybrid/rrf.json'
    with path.open(encoding='utf-8') as handle:
        fixture = json.load(handle)['cases'][2]
    vector = [hit(row['chunkId'], row['rank'], row['distance']) for row in fixture['vector']]
    keyword = [hit(row['chunkId'], row['rank'], row['distance']) for row in fixture['keyword']]
    runner, _ = adapter(vector=vector, keyword=keyword)
    outcomes, archive = runner.search_four('one synthetic question')
    assert [row['chunkId'] for row in outcomes[2]['hits']] == fixture['expectedIds'][:3]
    assert [row['distance'] for row in outcomes[2]['hits']] == fixture['expectedDistances'][:3]
    assert [row['chunkId'] for row in archive['fusionCandidates']] == fixture['expectedIds']


def test_empty_vector_candidates_call_neither_keyword_nor_rerank():
    runner, _ = adapter(vector=[])
    outcomes, archive = runner.search_four('question')
    assert all(row['status'] == 'UNAVAILABLE' for row in outcomes)
    assert archive['vectorRerank']['reason'] == 'VECTOR_QUERY_FAILED'
    assert runner.bridge.scalar_calls == runner.bridge.query_calls == runner.reranker.calls == []


def test_keyword_query_failure_keeps_vector_lane_and_safe_diagnostics():
    runner, _ = adapter()
    def fail(sql):
        raise RuntimeError('question secret-key https://sensitive.invalid body')
    runner.bridge.query = fail
    outcomes, archive = runner.search_four('question')
    assert archive['keywordStatus'] == 'FALLBACK'
    assert outcomes[0]['status'] == outcomes[2]['status'] == 'OK'
    text = json.dumps(archive)
    assert 'secret-key' not in text and 'sensitive.invalid' not in text


def test_heading_path_filters_non_strings_like_java():
    rows = normalize_hits([dict(hit('a', 1, 0.1), headingPath=['one', None, 1, 'two']),
                           dict(hit('b', 2, 0.2), headingPath='not an array')], REV)
    assert rows[0]['headingPath'] == ['one', 'two'] and rows[1]['headingPath'] == []
