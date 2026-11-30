"""Paired rerank evaluation, Python 3.7/stdlib. No thresholds or retries.

Private provider/transport details never enter diagnostics. Proxy selection is
left to urllib and the environment loaded by scripts/load-env.ps1.
"""

import copy
import json
import math
import os
import socket
import time
import urllib.error
import urllib.request

from exo_runtime import ServiceUnavailable


KEY_ENV = "EXOBRAIN_EVAL_RERANK_API_KEY"
MODEL = "BAAI/bge-reranker-v2-m3"
USER_AGENT = "ExoBrain-Eval/0.1 (+https://github.com/2458438169/ExoBrain)"


def embedding_text(heading_path, content):
    if not heading_path:
        return content
    return " > ".join(heading_path) + "\n" + content


def heading_path(metadata_value):
    """Match ChunkMetadata.decode: only an array's string elements are headings."""
    if not isinstance(metadata_value, list):
        return []
    return [value for value in metadata_value if isinstance(value, str)]


class RerankFailure(Exception):
    def __init__(self, reason, http_status=None, latency_ms=0):
        self.reason = reason
        self.http_status = http_status
        self.latency_ms = latency_ms
        super(RerankFailure, self).__init__("Rerank failed: %s" % reason)


def validate_results(response, candidate_count):
    """Read just index/score; require every candidate exactly once before use."""
    results = response.get("results") if isinstance(response, dict) else None
    if not isinstance(results, list) or len(results) != candidate_count:
        raise RerankFailure("INVALID_RESPONSE")
    seen = set()
    scores = []
    for result in results:
        if not isinstance(result, dict):
            raise RerankFailure("INVALID_RESPONSE")
        index, score = result.get("index"), result.get("relevance_score")
        if (type(index) is not int or index < 0 or index >= candidate_count or index in seen
                or type(score) not in (int, float)):
            raise RerankFailure("INVALID_RESPONSE")
        try:
            finite = math.isfinite(score)
        except (OverflowError, ValueError):
            finite = False
        if not finite:
            raise RerankFailure("INVALID_RESPONSE")
        seen.add(index)
        scores.append({"index": index, "relevance_score": score})
    return scores


class _NoRedirect(urllib.request.HTTPRedirectHandler):
    def redirect_request(self, request, fp, code, message, headers, new_url):
        return None


class RerankClient(object):
    def __init__(self, base_url, model=MODEL, timeout_ms=3000, protocol="openai",
                 api_key_env=KEY_ENV):
        if api_key_env != KEY_ENV or not os.environ.get(KEY_ENV):
            raise RerankFailure("MISSING_CREDENTIAL")
        self.base_url = base_url.rstrip("/")
        self.model = model
        self.timeout_ms = int(timeout_ms)
        self.protocol = protocol
        self.records = []
        # Default ProxyHandler remains environment controlled; only redirects change.
        self._opener = urllib.request.build_opener(_NoRedirect())

    def rerank(self, query, documents):
        if not documents:
            return {"scores": [], "latencyMs": 0, "httpStatus": None}
        started = time.perf_counter()
        status = None
        reason = None
        scores = None
        try:
            if self.protocol != "openai":
                raise RerankFailure("UNSUPPORTED_PROTOCOL")
            payload = {"model": self.model, "query": query, "documents": list(documents),
                       "return_documents": False}
            request = urllib.request.Request(
                self.base_url + "/rerank", data=json.dumps(payload, ensure_ascii=False).encode("utf-8"),
                headers={"Authorization": "Bearer " + os.environ[KEY_ENV],
                         "Content-Type": "application/json", "User-Agent": USER_AGENT}, method="POST")
            with self._opener.open(request, timeout=self.timeout_ms / 1000.0) as response:
                status = response.getcode()
                if status < 200 or status >= 300:
                    raise RerankFailure("PROVIDER_ERROR")
                raw = response.read(1024 * 1024 + 1)
                if len(raw) > 1024 * 1024:
                    raise RerankFailure("INVALID_RESPONSE")
            try:
                body = json.loads(raw.decode("utf-8"))
            except (UnicodeError, ValueError):
                raise RerankFailure("INVALID_RESPONSE") from None
            scores = validate_results(body, len(documents))
        except urllib.error.HTTPError as failure:
            status = failure.code
            failure.close()  # Do not read an error body or print echoed request information.
            reason = "PROVIDER_ERROR"
        except RerankFailure as failure:
            reason = failure.reason
        except (socket.timeout, TimeoutError):
            reason = "TIMEOUT"
        except urllib.error.URLError as failure:
            reason = "TIMEOUT" if isinstance(failure.reason, (socket.timeout, TimeoutError)) else "PROVIDER_ERROR"
        except Exception:
            reason = "PROVIDER_ERROR"
        latency_ms = (time.perf_counter() - started) * 1000.0
        if reason is None and latency_ms > self.timeout_ms:
            reason = "TIMEOUT"
        self.records.append({"type": "rerank", "status": "FALLBACK" if reason else "APPLIED",
                             "reason": reason, "httpStatus": status, "latencyMs": latency_ms,
                             "candidateCount": len(documents), "attempts": 1})
        if reason:
            raise RerankFailure(reason, status, latency_ms) from None
        return {"scores": scores, "latencyMs": latency_ms, "httpStatus": status}


def rank_candidates(candidates, indexed_scores, top_k=3):
    valid = validate_results({"results": indexed_scores}, len(candidates))
    by_index = dict((item["index"], item["relevance_score"]) for item in valid)
    order = sorted(range(len(candidates)), key=lambda index: (-by_index[index], index))
    hits = []
    for rank, index in enumerate(order[:top_k], 1):
        hit = copy.deepcopy(candidates[index])
        hit["rank"] = rank
        hit["rerankScore"] = by_index[index]
        hits.append(hit)
    return hits


class PairedRerankAdapter(object):
    def __init__(self, vector_strategy, reranker, candidate_k=20, top_k=3):
        self.vector_strategy = vector_strategy
        self.reranker = reranker
        self.candidate_k = int(candidate_k)
        self.top_k = int(top_k)

    def search_pair(self, question):
        started = time.perf_counter()
        try:
            outcome = self.vector_strategy.search(question, top_k=self.candidate_k)
            if outcome.get("status") == "UNAVAILABLE":
                raise ServiceUnavailable("Vector query failed")
            candidates = copy.deepcopy(outcome.get("hits") or [])
            for hit in candidates:
                distance = hit.get("distance")
                if type(distance) not in (int, float) or not math.isfinite(distance) or distance < 0:
                    raise ServiceUnavailable("Invalid vector distance")
            # SQL is already ordered by distance; keep input order for equal distances.
            candidates.sort(key=lambda hit: hit["distance"])
            for rank, hit in enumerate(candidates, 1):
                hit["rank"] = rank
                hit["headingPath"] = heading_path(hit.get("headingPath"))
        except Exception:
            unavailable = {"status": "UNAVAILABLE", "errorCode": "VECTOR_QUERY_FAILED", "hits": [],
                           "retrievalLatencyMs": (time.perf_counter() - started) * 1000.0}
            return {"vector": dict(unavailable), "rerank": dict(unavailable), "candidates": {
                "rerankStatus": "UNAVAILABLE", "reason": "VECTOR_QUERY_FAILED", "latencyMs": None,
                "candidates": []}}
        vector_latency = outcome.get("retrievalLatencyMs", 0)
        vector_hits = copy.deepcopy(candidates[:self.top_k])
        base = {"status": "OK" if candidates else "NO_MATCH", "errorCode": None,
                "embeddingLatencyMs": outcome.get("embeddingLatencyMs", 0),
                "retrievalLatencyMs": vector_latency, "hits": vector_hits}
        if not candidates:
            return {"vector": base, "rerank": copy.deepcopy(base), "candidates": {
                "rerankStatus": "OFF", "latencyMs": None, "candidates": []}}
        state, reason, scores, elapsed = "APPLIED", None, None, 0
        try:
            documents = [embedding_text(hit["headingPath"], hit.get("payload", "")) for hit in candidates]
            response = self.reranker.rerank(question, documents)
            scores = validate_results({"results": response["scores"]}, len(candidates))
            elapsed = response["latencyMs"]
            reranked_hits = rank_candidates(candidates, scores, self.top_k)
        except RerankFailure as failure:
            state, reason, elapsed = "FALLBACK", failure.reason, failure.latency_ms
            reranked_hits = copy.deepcopy(vector_hits)
        score_by_index = dict((item["index"], item["relevance_score"]) for item in scores or []) if state == "APPLIED" else {}
        archive = {"rerankStatus": state, "reason": reason, "latencyMs": elapsed,
                   "candidateCount": len(candidates), "candidates": [
                       {"chunkId": hit["chunkId"], "vectorRank": index + 1,
                        "distance": hit["distance"], "rerankScore": score_by_index.get(index)}
                       for index, hit in enumerate(candidates)]}
        ranked = dict(base, hits=reranked_hits, retrievalLatencyMs=vector_latency + elapsed,
                      ranking={"pipeline": "vector", "reranker": state, "candidates": len(candidates),
                               "latencyMs": elapsed, "reason": reason})
        return {"vector": base, "rerank": ranked, "candidates": archive}
