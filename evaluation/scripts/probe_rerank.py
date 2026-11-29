"""Probe the rerank contract with four synthetic requests (Python 3.7, stdlib).

Run from the repository root after loading scripts/load-env.ps1. The API key is
read only from EXOBRAIN_EVAL_RERANK_API_KEY. No headers or raw exceptions are
printed. HTTP errors are observations; transport/JSON errors fail the probe.
The normal response, with volatile/private fields removed, becomes two fixtures.
Existing fixtures are never overwritten with a later live response.
"""

import json
import os
from pathlib import Path
import socket
import sys
import time
import urllib.error
import urllib.request


ENDPOINT = "https://api.siliconflow.cn/v1/rerank"
MODEL = "BAAI/bge-reranker-v2-m3"
KEY_ENV = "EXOBRAIN_EVAL_RERANK_API_KEY"
USER_AGENT = "ExoBrain-Eval/0.1 (+https://github.com/2458438169/ExoBrain)"
TIMEOUT_SECONDS = 30.0
QUERY = "PostgreSQL 的 SKIP LOCKED 有什么用"
DOCUMENTS = [
    "烘焙面包时，先把面粉和酵母混合，发酵后放入烤箱，烤至表面金黄。",
    "PostgreSQL 的 SELECT ... FOR UPDATE SKIP LOCKED 会跳过已被其他事务锁定的行，"
    "避免等待。多个工作线程可据此并发领取队列表中的不同任务。",
    "太阳系的行星围绕太阳公转，地球是其中一颗行星，月球是地球的天然卫星。",
]
OMITTED_FIELDS = frozenset((
    "id", "request_id", "requestId", "created", "created_at", "timestamp",
    "headers", "request_headers", "authorization", "api_key", "apiKey",
    "secret", "token", "account", "account_id", "user", "user_id",
    "email", "organization", "organization_id",
))
PRIVATE_ENV_NAMES = (
    KEY_ENV, "EXOBRAIN_EVAL_EMBEDDING_API_KEY", "EXOBRAIN_IT_JDBC_URL",
    "EXOBRAIN_IT_USERNAME", "EXOBRAIN_IT_PASSWORD",
)
ROOT = Path(__file__).resolve().parents[2]
FIXTURES = (
    ROOT / "jchatmind/src/test/resources/retrieval-golden/rerank/siliconflow-response.json",
    ROOT / "evaluation/tests/fixtures/rerank-response.json",
)


def field_types(value, path="$", fields=None):
    """Describe every JSON field, keeping types without exposing field values."""
    if fields is None:
        fields = {}
    if value is None:
        fields[path] = "null"
    elif isinstance(value, bool):
        fields[path] = "boolean"
    elif isinstance(value, dict):
        fields[path] = "object"
        for key, item in value.items():
            field_types(item, path + "." + key, fields)
    elif isinstance(value, list):
        fields[path] = "array"
        for index, item in enumerate(value):
            field_types(item, "%s[%d]" % (path, index), fields)
    elif isinstance(value, str):
        fields[path] = "string"
    else:
        fields[path] = "integer" if isinstance(value, int) else "number"
    return fields


def stable_response(value):
    if isinstance(value, dict):
        return {key: stable_response(item) for key, item in value.items()
                if key not in OMITTED_FIELDS}
    if isinstance(value, list):
        return [stable_response(item) for item in value]
    return value


def safe_json(value):
    """Withhold output rather than expose any configured private value."""
    text = json.dumps(value, ensure_ascii=False, indent=2, allow_nan=False) + "\n"
    for name in PRIVATE_ENV_NAMES:
        private_value = os.environ.get(name)
        if private_value and private_value in text:
            raise ValueError("Private value detected; output withheld")
    if "bearer " in text.lower():
        raise ValueError("Authorization material detected; output withheld")
    return text


def probe(name, payload, api_key):
    request = urllib.request.Request(
        ENDPOINT,
        data=json.dumps(payload, ensure_ascii=False).encode("utf-8"),
        headers={
            "Content-Type": "application/json",
            "Authorization": "Bearer " + api_key,
            "User-Agent": USER_AGENT,
        },
        method="POST",
    )
    started = time.perf_counter()
    status = None
    raw = None
    error = None
    try:
        try:
            with urllib.request.urlopen(request, timeout=TIMEOUT_SECONDS) as response:
                status = response.getcode()
                raw = response.read()
        except urllib.error.HTTPError as response:
            with response:
                status = response.code
                raw = response.read()
    except (urllib.error.URLError, socket.timeout, OSError) as failure:
        # Exception strings may include a URL or request details; emit only type.
        error = type(failure).__name__
    elapsed_ms = round((time.perf_counter() - started) * 1000.0, 3)
    body = None
    if raw is not None:
        try:
            body = json.loads(raw.decode("utf-8"))
        except (UnicodeError, ValueError):
            error = "INVALID_JSON"
    record = {
        "case": name,
        "request_body": payload,
        "http_status": status,
        "elapsed_ms": elapsed_ms,
        "response_fields": field_types(body) if error is None else {},
        "response": stable_response(body),
    }
    if error:
        record["error"] = error
    return record


def main():
    api_key = os.environ.get(KEY_ENV)
    if not api_key or not api_key.strip():
        print("%s is missing; no requests sent" % KEY_ENV, file=sys.stderr)
        return 2
    if any(path.exists() for path in FIXTURES):
        print("A fixture already exists; no requests sent or files overwritten",
              file=sys.stderr)
        return 2
    normal = {"model": MODEL, "query": QUERY, "documents": DOCUMENTS,
              "return_documents": False}
    cases = (
        ("a-normal", normal),
        ("b-top-n-1", dict(normal, top_n=1)),
        ("c-empty-documents", dict(normal, documents=[])),
        ("d-invalid-model", dict(normal, model="docask-probe-model-does-not-exist")),
    )
    records = []
    for name, payload in cases:
        record = probe(name, payload, api_key)
        print(safe_json(record), end="", flush=True)
        records.append(record)
    if any("error" in record for record in records):
        print("Transport or JSON error; fixtures were not written", file=sys.stderr)
        return 1
    body = records[0]["response"]
    if (records[0]["http_status"] != 200 or not isinstance(body, dict)
            or not isinstance(body.get("results"), list) or not body["results"]):
        print("Normal response has no successful results; fixtures were not written",
              file=sys.stderr)
        return 1
    fixture = safe_json(body).encode("utf-8")
    for path in FIXTURES:
        path.parent.mkdir(parents=True, exist_ok=True)
        with path.open("xb") as target:
            target.write(fixture)
    print("Wrote two identical sanitized fixtures (%d bytes each)" % len(fixture))
    return 0


if __name__ == "__main__":
    try:
        sys.exit(main())
    except (OSError, ValueError) as failure:
        print("Probe failed safely: %s" % type(failure).__name__, file=sys.stderr)
        sys.exit(1)
