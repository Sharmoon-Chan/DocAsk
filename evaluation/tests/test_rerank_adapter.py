"""Offline shared fixtures only; provider clients and evaluation follow in S4/S5."""

import json
from pathlib import Path

from exo_rerank import embedding_text


ROOT = Path(__file__).resolve().parents[2]
JAVA_FIXTURES = ROOT / "jchatmind/src/test/resources/retrieval-golden/rerank"


def test_shared_document_text_matches_java_fixture():
    cases = json.loads((JAVA_FIXTURES / "document-text.json").read_text(encoding="utf-8"))
    for case in cases:
        assert embedding_text(case["headingPath"], case["content"]) == case["expected"]


def test_provider_fixture_matches_java_copy():
    python_copy = ROOT / "evaluation/tests/fixtures/rerank-response.json"
    assert python_copy.read_bytes() == (JAVA_FIXTURES / "siliconflow-response.json").read_bytes()
