"""Offline synthetic calibration cases; never open the real S4 test archive."""

import argparse
import builtins
import copy
import hashlib
import json
from pathlib import Path

import pytest

import calibrate_refusal as calibration
from exo_common import canonical_json


def write_json(path, value):
    Path(path).write_text(json.dumps(value, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")


def write_rows(path, rows):
    Path(path).write_text("".join(json.dumps(row, ensure_ascii=False) + "\n" for row in rows), encoding="utf-8")


def read_json(path):
    return json.loads(Path(path).read_text(encoding="utf-8"))


def sha(path):
    return hashlib.sha256(Path(path).read_bytes()).hexdigest()


def row(question_id, score, distance):
    # Maximum relevance is neither the first candidate nor necessarily vector rank 1.
    pool = [{"chunkId": question_id + "-chunk-%d" % index, "vectorRank": index + 1,
             "distance": distance + index * 0.01,
             "rerankScore": score if index == 7 else score - 0.1 - index * 0.01}
            for index in range(20)]
    return {"id": question_id, "split": "untrusted", "answerable": "untrusted",
            "rerankStatus": "APPLIED", "candidateCount": 20, "candidates": list(reversed(pool))}


@pytest.fixture
def inputs(tmpdir):
    base = Path(str(tmpdir))
    args = argparse.Namespace(dataset=str(base / "questions-v1.jsonl"), freeze=str(base / "freeze.json"),
        dev_candidates=str(base / "candidates-dev.jsonl"), test_candidates=str(base / "candidates-test.jsonl"),
        manifest=str(base / "manifest.json"), calibration=str(base / "refusal-calibration.json"),
        test_out=str(base / "refusal-test.json"))
    questions = []
    archives = {"dev": [], "test": []}
    for split, count, positives in (("dev", 30, 23), ("test", 20, 17)):
        for index in range(count):
            question_id = split + "-%02d" % index
            positive = index < positives
            questions.append({"id": question_id, "split": split, "answerable": positive})
            score = 0.8 + index * 0.001 if positive else [0.2, 0.4, 0.6, 0.7, 0.75, 0.9, 0.99][index - positives]
            distance = 0.5 + index * 0.01 if positive else 0.75 + (index - positives) * 0.05
            archives[split].append(row(question_id, score, distance))
    # Fingerprint order must follow the dataset, not dev-file plus test-file order.
    questions = questions[::2] + questions[1::2]
    write_rows(args.dataset, questions)
    freeze = {"datasetSha256": sha(args.dataset), "questionCount": 50, "answerable": 40, "unanswerable": 10}
    for split in ("dev", "test"):
        subset = sorted([item for item in questions if item["split"] == split], key=lambda item: item["id"])
        freeze[split + "SplitSha256"] = hashlib.sha256(canonical_json(subset).encode("utf-8")).hexdigest()
    write_json(args.freeze, freeze)
    write_rows(args.dev_candidates, archives["dev"])
    write_rows(args.test_candidates, archives["test"])
    by_id = {item["id"]: item for item in archives["dev"] + archives["test"]}
    # Independently reproduce run_rerank.py's exact data shape and canonical hash.
    pool = [{"id": question["id"], "candidates": [
        {key: candidate[key] for key in ("chunkId", "vectorRank", "distance")}
        for candidate in by_id[question["id"]]["candidates"]]} for question in questions]
    write_json(args.manifest, {"datasetSha256": sha(args.dataset), "index": {
        "candidatePoolSha256": hashlib.sha256(canonical_json(pool).encode("utf-8")).hexdigest()}})
    return args, questions, archives


def forbid_test_open(monkeypatch, args):
    original = builtins.open
    opened = []

    def guarded(path, *positional, **kwargs):
        resolved = str(Path(path).resolve())
        assert resolved != str(Path(args.test_candidates).resolve()), "Test candidates were opened before permission"
        opened.append(resolved)
        return original(path, *positional, **kwargs)

    monkeypatch.setattr(builtins, "open", guarded)
    return opened


def test_preregistered_score_and_distance_midpoints_and_strict_equality():
    values = [{"id": "positive-a", "score": 0.8004, "distance": 0.9002},
              {"id": "positive-b", "score": 0.9, "distance": 0.8},
              {"id": "negative-a", "score": 0.5002, "distance": 1.1004},
              {"id": "negative-b", "score": 0.9, "distance": 0.7}]
    labels = {item["id"]: item["id"].startswith("positive") for item in values}
    result = calibration.choose_thresholds(values, labels)
    assert result["score"]["a"] == 0.8004
    assert result["score"]["maxR"] == 0.5002
    assert result["score"]["midpointBeforeRounding"] == pytest.approx(0.6503)
    assert result["score"]["tStar"] == 0.650
    assert result["distance"]["aPrime"] == 0.9002
    assert result["distance"]["minRPrime"] == 1.1004
    assert result["distance"]["midpointBeforeRounding"] == pytest.approx(1.0003)
    assert result["distance"]["dStar"] == 1.000
    for metric, threshold in (("score", 0.65), ("distance", 1.0)):
        equal = [{"id": "same", "score": 0.65, "distance": 1.0}]
        counts = calibration.rejection_counts(equal, {"same": False}, threshold, metric)
        assert counts["unanswerableRejected"] == 0
    assert result["score"]["dev"]["unanswerableRejected"] == 1
    assert result["distance"]["dev"]["unanswerableRejected"] == 1
    assert result["score"]["dev"]["answerableFalseRejected"] == 0


def test_dev_counts_use_rounded_thresholds_even_when_rounding_false_rejects():
    values = [{"id": "yes", "score": 0.8008, "distance": 1.0002},
              {"id": "no", "score": 0.8006, "distance": 1.0004}]
    result = calibration.choose_thresholds(values, {"yes": True, "no": False})
    assert result["score"]["tStar"] == 0.801
    assert result["distance"]["dStar"] == 1.0
    assert result["score"]["dev"]["answerableFalseRejected"] == 1
    assert result["distance"]["dev"]["answerableFalseRejected"] == 1


@pytest.mark.parametrize("score_separates,distance_separates", [(False, True), (True, False), (False, False)])
def test_empty_separation_disables_each_threshold_independently(score_separates, distance_separates):
    values = [{"id": "yes", "score": 0.8, "distance": 0.9},
              {"id": "no", "score": 0.2 if score_separates else 0.8,
               "distance": 1.2 if distance_separates else 0.9}]
    result = calibration.choose_thresholds(values, {"yes": True, "no": False})
    assert result["score"]["enabled"] is score_separates
    assert result["distance"]["enabled"] is distance_separates
    if not score_separates:
        assert result["score"]["tStar"] is None and result["score"]["maxR"] is None
        assert result["score"]["dev"]["unanswerableRejected"] == 0
    if not distance_separates:
        assert result["distance"]["dStar"] is None and result["distance"]["minRPrime"] is None
        assert result["distance"]["dev"]["unanswerableRejected"] == 0


def test_top1_uses_batch_maximum_score_and_minimum_vector_distance():
    candidates = [row("one", 0.91, 0.42)]
    values = calibration.top1_values(candidates)
    assert values == [{"id": "one", "score": 0.91, "distance": 0.42}]
    assert candidates[0]["candidates"][0]["rerankScore"] != 0.91
    assert candidates[0]["candidates"][0]["distance"] != 0.42


def test_dev_mode_never_opens_test_candidates_and_ignores_row_labels(monkeypatch, inputs):
    args, questions, archives = inputs
    opened = forbid_test_open(monkeypatch, args)
    result = calibration.calibrate_dev(args)
    assert str(Path(args.dev_candidates).resolve()) in opened
    assert result["devQuestions"] == {"total": 30, "answerable": 23, "unanswerable": 7}
    assert result["score"]["dev"]["unanswerableTotal"] == 7
    assert result["score"]["dev"]["answerableTotal"] == 23
    assert result["inputs"]["datasetSha256"] == sha(args.dataset)
    assert result["inputs"]["devCandidatesSha256"] == sha(args.dev_candidates)
    assert result["rules"] == calibration.RULES
    assert not Path(args.test_out).exists()


@pytest.mark.parametrize("case", ["missing", "extra", "duplicate", "fallback", "nineteen", "twenty-one",
    "wrong-candidate-count", "null-score", "boolean-score", "nonfinite-score", "negative-distance",
    "nonfinite-distance", "duplicate-rank", "duplicate-chunk"])
def test_dev_rejects_incomplete_duplicate_or_invalid_candidates(case, monkeypatch, inputs):
    args, questions, archives = inputs
    rows = copy.deepcopy(archives["dev"])
    if case == "missing":
        rows.pop()
    elif case == "extra":
        rows.append(row("not-a-frozen-dev-id", 0.2, 1.2))
    elif case == "duplicate":
        rows.append(copy.deepcopy(rows[0]))
    elif case == "fallback":
        rows[0]["rerankStatus"] = "FALLBACK"
    elif case == "nineteen":
        rows[0]["candidates"].pop()
    elif case == "twenty-one":
        rows[0]["candidates"].append(copy.deepcopy(rows[0]["candidates"][0]))
    elif case == "wrong-candidate-count":
        rows[0]["candidateCount"] = 19
    elif case == "null-score":
        rows[0]["candidates"][0]["rerankScore"] = None
    elif case == "boolean-score":
        rows[0]["candidates"][0]["rerankScore"] = True
    elif case == "nonfinite-score":
        rows[0]["candidates"][0]["rerankScore"] = float("inf")
    elif case == "negative-distance":
        rows[0]["candidates"][0]["distance"] = -1
    elif case == "nonfinite-distance":
        rows[0]["candidates"][0]["distance"] = float("nan")
    elif case == "duplicate-rank":
        rows[0]["candidates"][0]["vectorRank"] = rows[0]["candidates"][1]["vectorRank"]
    elif case == "duplicate-chunk":
        rows[0]["candidates"][0]["chunkId"] = rows[0]["candidates"][1]["chunkId"]
    write_rows(args.dev_candidates, rows)
    forbid_test_open(monkeypatch, args)
    with pytest.raises(calibration.CalibrationError):
        calibration.calibrate_dev(args)
    assert not Path(args.calibration).exists()


@pytest.mark.parametrize("case", ["missing", "dataset-hash", "dev-hash", "freeze-hash", "threshold-tampered"])
def test_test_preconditions_fail_without_opening_test_archive(case, monkeypatch, inputs):
    args, questions, archives = inputs
    if case != "missing":
        result = calibration.calibrate_dev(args)
        if case == "dataset-hash":
            result["inputs"]["datasetSha256"] = "0" * 64
        elif case == "dev-hash":
            result["inputs"]["devCandidatesSha256"] = "0" * 64
        elif case == "freeze-hash":
            result["inputs"]["freezeSha256"] = "0" * 64
        elif case == "threshold-tampered":
            result["score"]["tStar"] += 0.01
        write_json(args.calibration, result)
    forbid_test_open(monkeypatch, args)
    with pytest.raises(calibration.CalibrationError):
        calibration.evaluate_test(args)
    assert not Path(args.test_out).exists()


def test_pool_fingerprint_matches_runner_order_and_mismatch_refuses_output(inputs):
    args, questions, archives = inputs
    expected = read_json(args.manifest)["index"]["candidatePoolSha256"]
    assert calibration.candidate_pool_fingerprint(archives["dev"], archives["test"], questions) == expected
    calibration.calibrate_dev(args)
    manifest = read_json(args.manifest)
    manifest["index"]["candidatePoolSha256"] = "0" * 64
    write_json(args.manifest, manifest)
    with pytest.raises(calibration.CalibrationError, match="fingerprint"):
        calibration.evaluate_test(args)
    assert not Path(args.test_out).exists()


@pytest.mark.parametrize("case", ["missing", "extra", "duplicate", "fallback"])
def test_test_candidates_must_match_frozen_split_exactly(case, inputs):
    args, questions, archives = inputs
    calibration.calibrate_dev(args)
    rows = copy.deepcopy(archives["test"])
    if case == "missing":
        rows.pop()
    elif case == "extra":
        rows.append(row("not-test", 0.8, 0.5))
    elif case == "duplicate":
        rows.append(copy.deepcopy(rows[0]))
    else:
        rows[0]["rerankStatus"] = "FALLBACK"
    write_rows(args.test_candidates, rows)
    with pytest.raises(calibration.CalibrationError):
        calibration.evaluate_test(args)
    assert not Path(args.test_out).exists()


@pytest.mark.parametrize("mode", ["dev", "test"])
def test_existing_output_is_never_overwritten_or_re_evaluated(mode, monkeypatch, inputs):
    args, questions, archives = inputs
    if mode == "test":
        calibration.calibrate_dev(args)
    path = args.calibration if mode == "dev" else args.test_out
    Path(path).write_text("immutable sentinel\n", encoding="utf-8")
    before = Path(path).read_bytes()
    forbid_test_open(monkeypatch, args)
    with pytest.raises(calibration.CalibrationError, match="already exists"):
        (calibration.calibrate_dev if mode == "dev" else calibration.evaluate_test)(args)
    assert Path(path).read_bytes() == before


def test_synthetic_test_evaluates_frozen_thresholds_once_without_reporting_scores(inputs):
    args, questions, archives = inputs
    frozen = calibration.calibrate_dev(args)
    result = calibration.evaluate_test(args)
    assert result["testQuestions"] == {"total": 20, "answerable": 17, "unanswerable": 3}
    assert result["score"]["tStar"] == frozen["score"]["tStar"]
    assert result["distance"]["dStar"] == frozen["distance"]["dStar"]
    # All three synthetic negatives lie below the frozen t*, and above d*.
    assert result["score"]["test"]["unanswerableRejected"] == 3
    assert result["score"]["test"]["answerableFalseRejected"] == 0
    assert result["distance"]["test"]["unanswerableRejected"] == 3
    assert result["distance"]["test"]["answerableFalseRejected"] == 0
    assert result["inputs"]["calibrationSha256"] == sha(args.calibration)
    assert result["inputs"]["testCandidatesSha256"] == sha(args.test_candidates)
    assert "rerankScore" not in json.dumps(result)
    before = Path(args.test_out).read_bytes()
    with pytest.raises(calibration.CalibrationError):
        calibration.evaluate_test(args)
    assert Path(args.test_out).read_bytes() == before


def test_exclusive_write_also_guards_a_creation_race(tmpdir):
    path = Path(str(tmpdir)) / "frozen.json"
    calibration._require_new(path)
    path.write_text("created elsewhere\n", encoding="utf-8")
    with pytest.raises(FileExistsError):
        calibration._exclusive_write(path, {"overwrite": True})
    assert path.read_text(encoding="utf-8") == "created elsewhere\n"


def test_registered_rule_text_is_verbatim_from_task_brief():
    task = calibration.ROOT / "docs/development/tasks/09-rerank-and-refusal.md"
    assert calibration.RULES in task.read_text(encoding="utf-8")
