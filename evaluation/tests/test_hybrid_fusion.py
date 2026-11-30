"""Offline Java/Python agreement on the same RRF golden file."""

import copy
import json
from pathlib import Path

import pytest

from exo_hybrid import rrf_fuse


FIXTURE = Path(__file__).resolve().parents[2] / "jchatmind/src/test/resources/retrieval-golden/hybrid/rrf.json"
with FIXTURE.open(encoding="utf-8") as source:
    CASES = json.load(source)["cases"]


@pytest.mark.parametrize("case", CASES, ids=[case["name"] for case in CASES])
def test_shared_rrf_fixture(case):
    before = copy.deepcopy(case)
    result = rrf_fuse(case["vector"], case["keyword"], case["rrfK"])
    assert [row["chunkId"] for row in result] == case["expectedIds"]
    assert [row["distance"] for row in result] == case["expectedDistances"]
    assert case == before
    for row in result:
        vector_row = next((item for item in case["vector"] if item["chunkId"] == row["chunkId"]), None)
        if vector_row is not None:
            assert row is vector_row


def test_empty_and_invalid_rank_inputs():
    assert rrf_fuse([], [], 60) == []
    for invalid in (0, -1, 1.5, True):
        with pytest.raises(ValueError):
            rrf_fuse([], [], invalid)
    for candidate in ({"chunkId": "id", "rank": 0}, {"chunkId": "", "rank": 1},
                      {"chunkId": "id", "rank": True}):
        with pytest.raises(ValueError):
            rrf_fuse([candidate], [], 60)
    row = {"chunkId": "id", "rank": 1, "distance": 0.5}
    with pytest.raises(ValueError):
        rrf_fuse([row, row], [], 60)
