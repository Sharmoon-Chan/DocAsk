"""One-pass paired sorting evaluation. S5 alone calibrates/refuses from archives.

Outputs follow run.py's manifest/results/summary format. Real question queries
are never retried or re-run; pre-existing start markers prevent accidental replay.
"""

import argparse
import copy
import json
import math
import os
from pathlib import Path
import sys
import time

from exo_common import (EvalError, append_jsonl, canonical_json, latency_stats, load_json,
                        relpath, round_floats, sha256_file, sha256_text, utc_now_iso,
                        write_json, write_jsonl)
from exo_corpus import CorpusSnapshot, section_table
from exo_dataset import dataset_stats, load_questions, test_split_fingerprint, validate_questions
from exo_rerank import KEY_ENV, MODEL, PairedRerankAdapter, RerankClient, RerankFailure
from exo_runtime import BodyV1Strategy, PsqlBridge, ServiceUnavailable, document_keys_by_name
from run import build_embedder, build_summary, environment_info, git_info, load_config


ROOT = Path(__file__).resolve().parents[2]


class _SafeEmbedder(object):
    def __init__(self, client):
        self.client = client

    def embed(self, text):
        try:
            result = self.client.embed(text)
            if any(not math.isfinite(number) for vector in result["vectors"] for number in vector):
                raise ValueError("Invalid vector")
            return result
        except Exception:
            # Legacy client exceptions/records can contain original provider details.
            raise ServiceUnavailable("Embedding request failed") from None


def parse_args(argv):
    parser = argparse.ArgumentParser(description="Single-pass paired vector/rerank sorting evaluation")
    parser.add_argument("--config", required=True)
    parser.add_argument("--dataset", default="evaluation/datasets/questions-v1.jsonl")
    parser.add_argument("--corpus-manifest", default="evaluation/corpus/v1-2026-10-14/manifest.json")
    parser.add_argument("--freeze", default="evaluation/datasets/freeze.json")
    parser.add_argument("--baseline-out", default="evaluation/runs/body-v1-sf")
    parser.add_argument("--rerank-out", default="evaluation/runs/body-v1-rerank")
    return parser.parse_args(argv)


def checked_config(path):
    config = load_config(path)
    embedding, rerank, run = (config.get(key) or {} for key in ("embedding", "rerank", "run"))
    for block in (embedding, rerank):
        if any(key in block for key in ("apiKey", "api_key", "key", "token", "proxy", "proxies")):
            raise EvalError("Only environment variable names are allowed for credentials")
        if block.get("baseUrl") != "https://api.siliconflow.cn/v1":
            raise EvalError("Evaluation endpoint must match the registered SiliconFlow endpoint")
    if (embedding.get("model") != "BAAI/bge-m3" or embedding.get("expectedDimension") != 1024
            or embedding.get("maxRetries") != 0 or rerank.get("model") != MODEL
            or rerank.get("apiKeyEnv") != KEY_ENV or rerank.get("timeoutMs") != 3000
            or run.get("candidateK") != 20 or run.get("topK") != 3):
        raise EvalError("Parameters must match the registered single-pass evaluation")
    if (config.get("pgvector") or {}).get("database") != "exobrain_eval09":
        raise EvalError("Only the isolated eval09 database is allowed")
    return config


def run_pairs(config, args):
    snapshot = CorpusSnapshot(args.corpus_manifest)
    snapshot.verify()
    questions = load_questions(args.dataset)
    freeze = load_json(args.freeze)
    problems = validate_questions(questions, snapshot, dataset_path=os.path.abspath(args.dataset), freeze=freeze)
    if problems or len(questions) != 50:
        raise EvalError("Frozen evaluation inputs are invalid")
    dirs = [Path(args.baseline_out), Path(args.rerank_out)]
    # Do all local validation before reserving a single-run marker or querying models.
    for directory in dirs:
        for filename in ("run-started.json", "results.jsonl", "manifest.json", "candidates-dev.jsonl", "candidates-test.jsonl"):
            if (directory / filename).exists():
                raise EvalError("Evaluation evidence already exists; do not re-run question queries")
    pg = config["pgvector"]
    bridge = PsqlBridge(container=pg["container"], user=os.environ[pg["userEnv"]], database=pg["database"])
    kb = config["index"]["kbId"]
    # UUID validation ensures the read-only SQL below contains no untrusted SQL syntax.
    import uuid
    kb = str(uuid.UUID(kb))
    scope_sql = ("SELECT active_revision_id::text FROM exobrain_kb_index_state WHERE kb_id='%s'::uuid" % kb)
    revision = bridge.scalar(scope_sql)
    if revision != config["index"]["revision"]:
        raise EvalError("Active index revision differs from the captured index")
    client, key_env = build_embedder(config)
    if key_env != "EXOBRAIN_EVAL_EMBEDDING_API_KEY":
        raise EvalError("Unexpected embedding credential variable")
    strategy = BodyV1Strategy(snapshot, bridge, _SafeEmbedder(client), top_k=3, kb_id=kb,
                              use_active_revision=True, doc_key_by_name=document_keys_by_name(snapshot))
    if strategy.index_row_count() != 23:
        raise EvalError("Expected 23 active chunks")
    reranker = RerankClient(config["rerank"]["baseUrl"], model=MODEL, timeout_ms=3000, api_key_env=KEY_ENV)
    adapter = PairedRerankAdapter(strategy, reranker, candidate_k=20, top_k=3)
    started = time.time()
    started_at = utc_now_iso()
    marker = {"startedAt": started_at, "code": git_info(), "indexRevision": revision,
              "note": "Single pass. Existing evidence must not be overwritten or re-queried."}
    for directory in dirs:
        directory.mkdir(parents=True, exist_ok=True)
        with (directory / "run-started.json").open("x", encoding="utf-8") as handle:
            json.dump(marker, handle, ensure_ascii=False, indent=2)
            handle.write("\n")
    results = [[], []]
    archives = []
    issues = []
    logs = []
    for number, question in enumerate(questions, 1):
        pair = adapter.search_pair(question["question"])
        archive = dict(pair["candidates"], id=question["id"], split=question["split"])
        archives.append(archive)
        append_jsonl(str(dirs[1] / ("candidates-%s.jsonl" % question["split"])), archive)
        for index, key in enumerate(("vector", "rerank")):
            outcome = copy.deepcopy(pair[key])
            # Scores belong exclusively in the split archives; public reports/results
            # retain ranking and hit order without displaying any test score.
            for hit in outcome["hits"]:
                hit.pop("rerankScore", None)
                hit["indexRevision"] = revision
            row = {"schemaVersion": 1, "id": question["id"], "split": question["split"],
                   "groupId": question.get("groupId"), "category": question["category"],
                   "answerable": question["answerable"], "question": question["question"],
                   "variant": ("body-v1-sf", "body-v1-rerank")[index],
                   "status": outcome["status"], "errorCode": outcome.get("errorCode"), "message": None,
                   "hitCount": len(outcome["hits"]), "hits": outcome["hits"],
                   "embeddingLatencyMs": outcome.get("embeddingLatencyMs", 0),
                   "retrievalLatencyMs": outcome["retrievalLatencyMs"]}
            if outcome.get("ranking"):
                row["ranking"] = outcome["ranking"]
            results[index].append(row)
            append_jsonl(str(dirs[index] / "results.jsonl"), row)
        if archive["rerankStatus"] not in ("APPLIED", "OFF"):
            issues.append({"id": question["id"], "stage": archive["rerankStatus"], "reason": archive.get("reason")})
        line = "%02d/50 %s vector=%s rerank=%s" % (number, question["id"], pair["vector"]["status"], archive["rerankStatus"])
        print(line, flush=True)
        logs.append(line)
    # Detect any concurrent index mutation without issuing another question query.
    if bridge.scalar(scope_sql) != revision:
        issues.append({"id": None, "stage": "INDEX", "reason": "REVISION_CHANGED"})
    pool_fingerprint = sha256_text(canonical_json([
        {"id": row["id"], "candidates": [{key: hit[key] for key in ("chunkId", "vectorRank", "distance")}
                                        for hit in row["candidates"]]} for row in archives]))
    rerank_latency = latency_stats([row["latencyMs"] for row in archives if row["rerankStatus"] == "APPLIED"])
    source_hashes = {name: sha256_file(str(Path(__file__).parent / name)) for name in ("run_rerank.py", "exo_rerank.py")}
    for index, directory in enumerate(dirs):
        variant = ("body-v1-sf", "body-v1-rerank")[index]
        summary = build_summary(questions, results[index], [1, 3])
        summary["counts"] = dataset_stats(questions)
        summary["variant"] = variant
        summary["rerankLatency"] = rerank_latency if index else None
        summary["index"] = {"rowCount": 23, "candidatePoolSha256": pool_fingerprint}
        write_json(str(directory / "summary.json"), round_floats(summary, 6))
        failures = []
        for kind in ("serviceFailures", "answerableMisses", "unanswerableWithHits"):
            failures.extend(dict(row, type=kind) for row in summary["failures"][kind])
        write_jsonl(str(directory / "failures.jsonl"), failures)
        safe_requests = [{key: value for key, value in record.items() if key in (
            "type", "model", "inputCount", "attempts", "latencyMs", "promptTokens", "totalTokens", "status")}
                         for record in client.records]
        if index:
            safe_requests.extend(reranker.records)
        write_jsonl(str(directory / "requests.jsonl"), safe_requests)
        write_json(str(directory / "sections.json"), section_table(snapshot))
        manifest = {"schemaVersion": 1, "runId": variant + "-" + started_at.replace(":", "").replace("-", ""),
                    "startedAt": started_at, "finishedAt": utc_now_iso(), "wallClockSeconds": time.time() - started,
                    "code": git_info(), "sourceSha256": source_hashes, "corpusVersion": snapshot.version,
                    "corpusManifestPath": relpath(args.corpus_manifest), "corpusManifestSha256": snapshot.manifest_sha256,
                    "corpusDocumentSha256": snapshot.document_sha256(), "sectionCount": snapshot.section_count(),
                    "datasetPath": relpath(args.dataset), "datasetSha256": sha256_file(args.dataset),
                    "datasetTestSplitSha256": test_split_fingerprint(questions), "questionCount": len(questions),
                    "variant": variant, "embedding": client.describe(), "embeddingApiKeyEnv": key_env,
                    "rerank": {"baseUrl": config["rerank"]["baseUrl"], "model": MODEL, "timeoutMs": 3000,
                               "apiKeyEnv": KEY_ENV, "maxRetries": 0},
                    "strategy": dict(strategy.describe(), variant=variant, candidateK=20),
                    "index": {"indexVersion": "body-v1", "indexRevision": revision, "kbId": kb, "rowCount": 23,
                              "candidatePoolSha256": pool_fingerprint},
                    "database": {"database": pg["database"], "container": pg["container"],
                                 "postgresVersion": bridge.scalar("SELECT version()"),
                                 "pgvectorVersion": bridge.scalar("SELECT extversion FROM pg_extension WHERE extname='vector'")},
                    "execution": {"concurrency": 1, "topK": 3, "candidateK": 20, "kValues": [1, 3],
                                  "warmup": None, "cache": "none", "vectorQueries": len(questions),
                                  "note": "No score refusal. Each question queried once; paired shared candidates."},
                    "environment": environment_info(), "issues": issues,
                    "outputs": {"results": relpath(str(directory / "results.jsonl")),
                                "summary": relpath(str(directory / "summary.json")),
                                "candidateArchives": [relpath(str(dirs[1] / ("candidates-%s.jsonl" % split))) for split in ("dev", "test")]}}
        write_json(str(directory / "manifest.json"), round_floats(manifest, 6))
        (directory / "run.log").write_text("\n".join(logs) + "\n", encoding="utf-8")
    write_json(str(dirs[1] / "issues.json"), issues)
    print("Completed single pass; failures/fallbacks=%d; no refusal decisions computed" % len(issues))
    for issue in issues:
        print("Issue %s: %s/%s" % (issue["id"], issue["stage"], issue["reason"]))
    return 4 if issues else 0


def main(argv=None):
    args = parse_args(argv)
    try:
        return run_pairs(checked_config(args.config), args)
    except Exception as error:
        # Fixed diagnostics; never print arbitrary provider or config exception text.
        print("Paired evaluation stopped safely: %s" % type(error).__name__, file=sys.stderr)
        return 3


if __name__ == "__main__":
    sys.exit(main())
