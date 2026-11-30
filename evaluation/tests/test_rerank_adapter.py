"""Paired evaluation contract tests: no network and no database access."""

import copy
import io
import json
from pathlib import Path
import socket
import urllib.error

import pytest

from exo_rerank import (KEY_ENV, PairedRerankAdapter, RerankClient, RerankFailure,
                        embedding_text, heading_path, rank_candidates, validate_results)


ROOT = Path(__file__).resolve().parents[2]
JAVA_FIXTURES = ROOT / "jchatmind/src/test/resources/retrieval-golden/rerank"


def test_shared_document_text_matches_java_fixture():
    cases = json.loads((JAVA_FIXTURES / "document-text.json").read_text(encoding="utf-8"))
    for case in cases:
        assert embedding_text(case["headingPath"], case["content"]) == case["expected"]


def test_provider_fixture_matches_java_copy():
    python_copy = ROOT / "evaluation/tests/fixtures/rerank-response.json"
    assert python_copy.read_bytes() == (JAVA_FIXTURES / "siliconflow-response.json").read_bytes()


class Response(object):
    def __init__(self, body, status=200):
        self.body, self.status = body, status

    def __enter__(self):
        return self

    def __exit__(self, *unused):
        return False

    def getcode(self):
        return self.status

    def read(self, size):
        return self.body


class Opener(object):
    def __init__(self, response):
        self.response, self.calls = response, []

    def open(self, request, timeout):
        self.calls.append((request, timeout))
        if isinstance(self.response, Exception):
            raise self.response
        return self.response


def client(monkeypatch, response, protocol="openai"):
    opener = Opener(response)
    monkeypatch.setenv(KEY_ENV, "synthetic-private-key")
    monkeypatch.setattr("urllib.request.build_opener", lambda *unused: opener)
    return RerankClient("https://fixture.invalid/v1", protocol=protocol), opener


def score_response(values):
    return {"results": [{"index": index, "relevance_score": value} for index, value in enumerate(values)]}


def test_request_omits_top_n_and_preserves_all_documents(monkeypatch):
    reranker, opener = client(monkeypatch, Response(json.dumps(score_response([0.3, 0.8, -2])).encode("utf-8")))
    result = reranker.rerank("private-question", ["first-body", "second-body", "third-body"])
    request, timeout = opener.calls[0]
    assert timeout == 3.0
    assert len(opener.calls) == 1
    assert request.get_method() == "POST"
    assert request.full_url.endswith("/v1/rerank")
    assert json.loads(request.data.decode("utf-8")) == {
        "model": "BAAI/bge-reranker-v2-m3", "query": "private-question",
        "documents": ["first-body", "second-body", "third-body"], "return_documents": False}
    assert request.get_header("Authorization") == "Bearer synthetic-private-key"
    assert request.get_header("User-agent")
    assert result["scores"][2]["relevance_score"] == -2


class VectorStrategy(object):
    def __init__(self, candidates):
        self.candidates, self.calls = candidates, []

    def search(self, question, top_k):
        self.calls.append((question, top_k))
        return {"status": "OK", "hits": copy.deepcopy(self.candidates),
                "embeddingLatencyMs": 2, "retrievalLatencyMs": 3}


class Reranker(object):
    def __init__(self, values=None, failure=None):
        self.values, self.failure, self.calls = values, failure, []
        self.records = []

    def rerank(self, query, documents):
        self.calls.append((query, list(documents)))
        if self.failure:
            raise self.failure
        return {"scores": score_response(self.values)["results"], "latencyMs": 4}


def candidates(count=20):
    return [{"chunkId": "chunk-%d" % index, "distance": index + 0.5, "rank": index + 1,
             "headingPath": ["heading"], "payload": "body-%d" % index} for index in range(count)]


def test_same_twenty_candidates_feed_both_outputs():
    pool = candidates()
    strategy, reranker = VectorStrategy(pool), Reranker(list(range(20)))
    pair = PairedRerankAdapter(strategy, reranker).search_pair("query")
    assert strategy.calls == [("query", 20)]
    assert len(reranker.calls) == 1 and len(reranker.calls[0][1]) == 20
    assert reranker.calls[0][1][-1] == "heading\nbody-19"
    assert [hit["chunkId"] for hit in pair["vector"]["hits"]] == ["chunk-0", "chunk-1", "chunk-2"]
    assert [hit["chunkId"] for hit in pair["rerank"]["hits"]] == ["chunk-19", "chunk-18", "chunk-17"]
    assert pair["vector"]["status"] == pair["rerank"]["status"] == "OK"
    assert [hit["vectorRank"] for hit in pair["candidates"]["candidates"]] == list(range(1, 21))
    assert pair["candidates"]["candidates"][19]["rerankScore"] == 19
    assert pool == candidates(), "The shared source pool was not mutated"


def test_ties_keep_vector_rank_and_scores_stay_raw():
    pool = candidates(5)
    scores = [{"index": index, "relevance_score": value} for index, value in [(4, -2), (3, 2.5), (2, 2.5), (1, 0), (0, -2)]]
    hits = rank_candidates(pool, scores)
    assert [hit["chunkId"] for hit in hits] == ["chunk-2", "chunk-3", "chunk-1"]
    assert [hit["rerankScore"] for hit in hits] == [2.5, 2.5, 0]
    assert [hit["rank"] for hit in hits] == [1, 2, 3]
    assert [hit["distance"] for hit in hits] == [2.5, 3.5, 1.5]


def invalid_batches():
    bad = [None, [], {}, {"results": None}, {"results": {}}, {"results": []},
           {"results": [{}]}, {"results": [{}, {}, {}]}, {"results": [None, {}]}, {"results": [1, {}]}]
    for index in (None, True, 0.5, "0", -1, 2, 2147483648, 1):
        bad.append({"results": [{"index": index, "relevance_score": 99}, {"index": 1, "relevance_score": 0.1}]})
    bad.append({"results": [{"relevance_score": 99}, {"index": 1, "relevance_score": 0.1}]})
    for value in (None, True, "0.5", float("nan"), float("inf"), float("-inf"), 10 ** 1000):
        bad.append({"results": [{"index": 0, "relevance_score": value}, {"index": 1, "relevance_score": 0.1}]})
    bad.append({"results": [{"index": 0}, {"index": 1, "relevance_score": 0.1}]})
    return bad


@pytest.mark.parametrize("case", invalid_batches())
def test_invalid_batch_falls_back_wholly(case, monkeypatch):
    with pytest.raises(RerankFailure) as error:
        validate_results(case, 2)
    assert error.value.reason == "INVALID_RESPONSE"
    reranker, opener = client(monkeypatch, Response(json.dumps(case).encode("utf-8")))
    pair = PairedRerankAdapter(VectorStrategy(candidates(2)), reranker).search_pair("private-question")
    assert len(opener.calls) == 1
    assert pair["candidates"]["rerankStatus"] == "FALLBACK"
    assert pair["candidates"]["reason"] == "INVALID_RESPONSE"
    assert all(hit["rerankScore"] is None for hit in pair["candidates"]["candidates"])
    assert pair["vector"]["hits"] == pair["rerank"]["hits"]


@pytest.mark.parametrize("case,reason", [("http", "PROVIDER_ERROR"), ("timeout", "TIMEOUT"),
    ("url-timeout", "TIMEOUT"), ("json", "INVALID_RESPONSE"), ("empty", "INVALID_RESPONSE"),
    ("connect", "PROVIDER_ERROR"), ("unknown", "PROVIDER_ERROR"), ("ollama", "UNSUPPORTED_PROTOCOL"),
    ("redirect", "PROVIDER_ERROR")])
def test_http_timeout_protocol_failures_are_safe(case, reason, monkeypatch, capsys):
    private = "private-question private-body synthetic-private-key Authorization https://fixture.invalid"
    responses = {"http": urllib.error.HTTPError("https://fixture.invalid", 500, private, {}, io.BytesIO(private.encode("utf-8"))),
                 "timeout": socket.timeout(private), "url-timeout": urllib.error.URLError(socket.timeout(private)),
                 "json": Response(private.encode("utf-8")), "empty": Response(b""),
                 "connect": urllib.error.URLError(private), "unknown": RuntimeError(private),
                 "ollama": Response(b"{}"), "redirect": Response(b"", status=302)}
    reranker, opener = client(monkeypatch, responses[case], protocol="ollama" if case == "ollama" else "openai")
    with pytest.raises(RerankFailure) as failure:
        reranker.rerank("private-question", ["private-body"])
    assert failure.value.reason == reason
    assert len(opener.calls) == (0 if case == "ollama" else 1)
    diagnostic = str(failure.value) + repr(failure.value) + json.dumps(reranker.records) + str(capsys.readouterr())
    for text in ("private-question", "private-body", "synthetic-private-key", "Authorization", "https://fixture.invalid"):
        assert text not in diagnostic
    assert failure.value.__cause__ is None


def test_empty_candidates_skip_reranker():
    reranker = Reranker([])
    pair = PairedRerankAdapter(VectorStrategy([]), reranker).search_pair("query")
    assert reranker.calls == []
    assert pair["vector"]["hits"] == pair["rerank"]["hits"] == []
    assert pair["candidates"]["rerankStatus"] == "OFF"


@pytest.mark.parametrize("value,expected", [(None, []), ("heading", []), ({"bad": "shape"}, []),
    ([], []), (["A", None, 3, True, {"ignored": 1}, "中"], ["A", "中"])])
def test_heading_path_matches_java(value, expected):
    assert heading_path(value) == expected
    pool = candidates(1)
    pool[0]["headingPath"] = value
    reranker = Reranker([0.5])
    PairedRerankAdapter(VectorStrategy(pool), reranker).search_pair("query")
    assert reranker.calls[0][1] == [embedding_text(expected, "body-0")]


def test_vector_baseline_is_three_smallest_candidate_distances():
    pool = candidates(5)
    shuffled = [pool[index] for index in (4, 1, 3, 0, 2)]
    pair = PairedRerankAdapter(VectorStrategy(shuffled), Reranker([0.9] * 5)).search_pair("query")
    assert [hit["distance"] for hit in pair["vector"]["hits"]] == [0.5, 1.5, 2.5]
    assert [hit["chunkId"] for hit in pair["vector"]["hits"]] == ["chunk-0", "chunk-1", "chunk-2"]


def test_unknown_fields_and_null_document_are_ignored():
    body = score_response([0.5, 0.9])
    body["id"], body["meta"] = "volatile", {"tokens": 3}
    for entry in body["results"]:
        entry["document"] = None
    assert validate_results(body, 2) == score_response([0.5, 0.9])["results"]


def test_vector_failure_is_safe_and_never_calls_reranker():
    class FailedVector(object):
        def search(self, question, top_k):
            raise RuntimeError("synthetic-private-key private-body https://fixture.invalid")
    reranker = Reranker([])
    pair = PairedRerankAdapter(FailedVector(), reranker).search_pair("private-question")
    assert pair["vector"]["status"] == pair["rerank"]["status"] == "UNAVAILABLE"
    assert reranker.calls == []
    assert "synthetic-private" not in json.dumps(pair)


def test_runner_writes_compatible_results_and_refuses_replay(monkeypatch, tmpdir):
    import argparse
    import run_rerank as runner
    from exo_common import load_json
    from exo_dataset import load_questions
    from rescore import load_run, run_problems
    from compare import load_run as load_comparison, comparability

    class Bridge(object):
        def __init__(self, **kwargs):
            assert kwargs["database"] == "exobrain_eval09"

        def scalar(self, sql):
            return "revision" if "active_revision_id" in sql else "fixture-version"

    class Strategy(VectorStrategy):
        def __init__(self, *args, **kwargs):
            assert kwargs["use_active_revision"] is True
            super(Strategy, self).__init__(candidates())

        def index_row_count(self):
            return 23

        def describe(self):
            return {"topK": 3}

    class Embedder(object):
        records = []

        def describe(self):
            return {"model": "BAAI/bge-m3"}

    monkeypatch.setenv("FIXTURE_DB_USER", "local-fixture")
    monkeypatch.setattr(runner, "PsqlBridge", Bridge)
    monkeypatch.setattr(runner, "BodyV1Strategy", Strategy)
    monkeypatch.setattr(runner, "build_embedder", lambda config: (Embedder(), "EXOBRAIN_EVAL_EMBEDDING_API_KEY"))
    monkeypatch.setattr(runner, "RerankClient", lambda *args, **kwargs: Reranker(list(range(20))))
    args = argparse.Namespace(dataset=str(ROOT / "evaluation/datasets/questions-v1.jsonl"),
        corpus_manifest=str(ROOT / "evaluation/corpus/v1-2026-10-14/manifest.json"),
        freeze=str(ROOT / "evaluation/datasets/freeze.json"),
        baseline_out=str(tmpdir.join("baseline")), rerank_out=str(tmpdir.join("rerank")))
    config = {"pgvector": {"container": "fixture", "database": "exobrain_eval09", "userEnv": "FIXTURE_DB_USER"},
              "index": {"kbId": "11111111-1111-4111-8111-111111111111", "revision": "revision"},
              "rerank": {"baseUrl": "https://api.siliconflow.cn/v1"}}
    assert runner.run_pairs(config, args) == 0
    questions, freeze = load_questions(args.dataset), load_json(args.freeze)
    for directory in (args.baseline_out, args.rerank_out):
        run = load_run(directory)
        assert run_problems(run, questions, freeze) == []
        assert len(run["results"]) == 50
        assert "rerankScore" not in (Path(directory) / "results.jsonl").read_text(encoding="utf-8")
    assert all(row["same"] for row in comparability(load_comparison(args.baseline_out), load_comparison(args.rerank_out)))
    archive_rows = [json.loads(line) for line in (Path(args.rerank_out) / "candidates-test.jsonl").read_text(encoding="utf-8").splitlines()]
    assert len(archive_rows) == 20
    assert all(len(row["candidates"]) == 20 for row in archive_rows)
    assert all("rerankScore" in hit for row in archive_rows for hit in row["candidates"])
    with pytest.raises(runner.EvalError):
        runner.run_pairs(config, args)
