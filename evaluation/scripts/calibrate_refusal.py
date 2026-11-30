"""Offline refusal calibration. Dev freezes thresholds; test consumes them once.

Only dev candidate data is opened in dev mode. Labels and split membership come
from the frozen dataset, never from candidate rows. No model, database or app
runtime is imported or called. Python 3.7 and the standard library only.
"""

import argparse
import hashlib
import json
import math
from pathlib import Path
import sys

from exo_common import canonical_json, utc_now_iso


ROOT = Path(__file__).resolve().parents[2]
RUN_DIR = ROOT / "evaluation/runs/body-v1-rerank"
RULES = """- **拒答阈值规则（只用 dev）**：
  - 拒答条件：top1 重排分 < t。
  - a = dev 有答案题（23 题）top1 分的最小值；R = dev 无答案题（7 题）中 top1 分 < a 的那些分数。
  - R 为空：结论是「重排分在 dev 上拒不掉无答案题」，不开拒答。
  - 否则 t* = round((a + max(R)) / 2, 3)。
  - 对照：同一规则用于 L2 距离。拒答条件 top1 距离 > d；a′ = dev 有答案题 top1 距离的最大值；R′ = dev 无答案题中距离 > a′ 的那些；R′ 非空时 d* = round((a′ + min(R′)) / 2, 3)。
- **test 只评一次**：阈值写进冻结的校准记录之后才计算 test，报告 test 无答案拒掉数 / 3、有答案误拒数 / 17，两种分数都报。"""


class CalibrationError(ValueError):
    """Fixed diagnostics only, without candidate values or raw JSON fragments."""


def _read_bytes(path):
    with open(str(path), "rb") as handle:
        return handle.read()


def _sha256(data):
    return hashlib.sha256(data).hexdigest()


def _json(data):
    try:
        return json.loads(data.decode("utf-8"))
    except (UnicodeError, ValueError):
        raise CalibrationError("Invalid JSON input") from None


def _jsonl(data):
    return [_json(line) for line in data.splitlines() if line.strip()]


def _finite(value):
    if type(value) not in (int, float):
        return False
    try:
        return math.isfinite(value)
    except (OverflowError, ValueError):
        return False


def load_frozen_questions(dataset_path, freeze_path):
    raw = _read_bytes(dataset_path)
    freeze = _json(_read_bytes(freeze_path))
    if not isinstance(freeze, dict) or freeze.get("datasetSha256") != _sha256(raw):
        raise CalibrationError("Dataset does not match its frozen SHA-256")
    questions = _jsonl(raw)
    seen = set()
    for question in questions:
        if (not isinstance(question, dict) or not isinstance(question.get("id"), str)
                or not question["id"] or question["id"] in seen
                or question.get("split") not in ("dev", "test")
                or type(question.get("answerable")) is not bool):
            raise CalibrationError("Invalid frozen question identity, split or label")
        seen.add(question["id"])
    for split, total, answerable in (("dev", 30, 23), ("test", 20, 17)):
        subset = [question for question in questions if question["split"] == split]
        fingerprint = _sha256(canonical_json(sorted(subset, key=lambda row: row["id"])).encode("utf-8"))
        if (len(subset) != total or sum(question["answerable"] for question in subset) != answerable
                or fingerprint != freeze.get(split + "SplitSha256")):
            raise CalibrationError("Frozen split membership or counts do not match")
    if (freeze.get("questionCount") != 50 or freeze.get("answerable") != 40
            or freeze.get("unanswerable") != 10):
        raise CalibrationError("Unexpected frozen dataset size")
    return questions, _sha256(raw)


def load_candidates(path, questions, split):
    raw = _read_bytes(path)
    rows = _jsonl(raw)
    expected = {question["id"] for question in questions if question["split"] == split}
    seen = set()
    for row in rows:
        if (not isinstance(row, dict) or not isinstance(row.get("id"), str)
                or row["id"] not in expected or row["id"] in seen
                or row.get("rerankStatus") != "APPLIED"):
            raise CalibrationError("Candidate IDs must match the frozen split exactly and all be APPLIED")
        seen.add(row["id"])
        candidates = row.get("candidates")
        if (not isinstance(candidates, list) or len(candidates) != 20
                or row.get("candidateCount", 20) != 20):
            raise CalibrationError("Every question must have exactly 20 candidates")
        ranks, chunks = set(), set()
        for candidate in candidates:
            if not isinstance(candidate, dict):
                raise CalibrationError("Invalid candidate item")
            rank = candidate.get("vectorRank")
            chunk = candidate.get("chunkId")
            distance, score = candidate.get("distance"), candidate.get("rerankScore")
            if (type(rank) is not int or rank not in range(1, 21) or rank in ranks
                    or not isinstance(chunk, str) or not chunk or chunk in chunks
                    or not _finite(distance) or distance < 0 or not _finite(score)):
                raise CalibrationError("Invalid candidate identity, vector rank, distance or score")
            ranks.add(rank)
            chunks.add(chunk)
    if seen != expected or len(rows) != len(expected):
        raise CalibrationError("Candidate IDs must match the frozen split exactly")
    # Deliberately ignore row.split and row.answerable; the dataset owns both.
    return rows, _sha256(raw)


def top1_values(rows):
    return [{"id": row["id"],
             "score": max(candidate["rerankScore"] for candidate in row["candidates"]),
             "distance": min(candidate["distance"] for candidate in row["candidates"])}
            for row in rows]


def rejection_counts(values, labels, threshold, metric):
    rejected, false_rejected = 0, 0
    for row in values:
        refuses = (threshold is not None and
                   (row["score"] < threshold if metric == "score" else row["distance"] > threshold))
        if refuses:
            if labels[row["id"]]:
                false_rejected += 1
            else:
                rejected += 1
    answerable = sum(labels[row["id"]] for row in values)
    return {"unanswerableRejected": rejected, "unanswerableTotal": len(values) - answerable,
            "answerableFalseRejected": false_rejected, "answerableTotal": answerable}


def choose_thresholds(values, labels):
    positive = [row for row in values if labels[row["id"]]]
    negative = [row for row in values if not labels[row["id"]]]
    if not positive or not negative:
        raise CalibrationError("Calibration requires both answerable and unanswerable dev questions")
    a = min(row["score"] for row in positive)
    r = [row["score"] for row in negative if row["score"] < a]
    maximum_r = max(r) if r else None
    score_midpoint = (a + maximum_r) / 2 if r else None
    t_star = round(score_midpoint, 3) if r else None
    a_prime = max(row["distance"] for row in positive)
    r_prime = [row["distance"] for row in negative if row["distance"] > a_prime]
    minimum_r_prime = min(r_prime) if r_prime else None
    distance_midpoint = (a_prime + minimum_r_prime) / 2 if r_prime else None
    d_star = round(distance_midpoint, 3) if r_prime else None
    return {
        "score": {"a": a, "maxR": maximum_r, "midpointBeforeRounding": score_midpoint,
                  "tStar": t_star, "enabled": bool(r),
                  "dev": rejection_counts(values, labels, t_star, "score")},
        "distance": {"aPrime": a_prime, "minRPrime": minimum_r_prime,
                     "midpointBeforeRounding": distance_midpoint, "dStar": d_star, "enabled": bool(r_prime),
                     "dev": rejection_counts(values, labels, d_star, "distance")}}


def _require_new(path):
    if Path(path).exists():
        raise CalibrationError("Output already exists; refusing to repeat or overwrite")


def _exclusive_write(path, payload):
    # The preflight guard gives a clear error; mode x still prevents a concurrent overwrite.
    with open(str(path), "x", encoding="utf-8", newline="\n") as handle:
        handle.write(json.dumps(payload, ensure_ascii=False, indent=2, allow_nan=False) + "\n")


def calibrate_dev(args):
    _require_new(args.calibration)
    questions, dataset_sha = load_frozen_questions(args.dataset, args.freeze)
    rows, dev_sha = load_candidates(args.dev_candidates, questions, "dev")
    labels = {question["id"]: question["answerable"] for question in questions if question["split"] == "dev"}
    result = choose_thresholds(top1_values(rows), labels)
    payload = {"schemaVersion": 1, "mode": "dev", "frozenAt": utc_now_iso(),
               "ruleSource": {"taskBriefCommit": "7d6c23e", "path": "docs/development/tasks/09-rerank-and-refusal.md"},
               "rules": RULES,
               "top1Definition": {"score": "max of all 20 candidate rerankScore values",
                                  "distance": "min of all 20 candidate L2 distance values",
                                  "scoreRefusal": "top1Score < tStar; equality is accepted",
                                  "distanceRefusal": "top1Distance > dStar; equality is accepted"},
               "inputs": {"datasetSha256": dataset_sha, "devCandidatesSha256": dev_sha,
                          "freezeSha256": _sha256(_read_bytes(args.freeze))},
               "devQuestions": {"total": 30, "answerable": 23, "unanswerable": 7},
               "score": result["score"], "distance": result["distance"]}
    _exclusive_write(args.calibration, payload)
    return payload


def candidate_pool_fingerprint(dev_rows, test_rows, questions):
    # run_rerank.py fingerprints archives in original frozen-question order, not
    # dev+test file concatenation order. Preserve the original candidate order too.
    by_id = {row["id"]: row for row in dev_rows + test_rows}
    pool = [{"id": question["id"], "candidates": [
        {key: candidate[key] for key in ("chunkId", "vectorRank", "distance")}
        for candidate in by_id[question["id"]]["candidates"]]} for question in questions]
    return _sha256(canonical_json(pool).encode("utf-8"))


def evaluate_test(args):
    _require_new(args.test_out)
    if not Path(args.calibration).is_file():
        raise CalibrationError("Frozen dev calibration is required before opening test candidates")
    calibration_raw = _read_bytes(args.calibration)
    calibration = _json(calibration_raw)
    if (not isinstance(calibration, dict) or calibration.get("schemaVersion") != 1
            or calibration.get("mode") != "dev" or calibration.get("rules") != RULES):
        raise CalibrationError("Invalid frozen calibration record")
    questions, dataset_sha = load_frozen_questions(args.dataset, args.freeze)
    inputs = calibration.get("inputs") or {}
    # Check all recorded input hashes before any test candidate read.
    dev_raw = _read_bytes(args.dev_candidates)
    if (inputs.get("datasetSha256") != dataset_sha
            or inputs.get("devCandidatesSha256") != _sha256(dev_raw)
            or inputs.get("freezeSha256") != _sha256(_read_bytes(args.freeze))):
        raise CalibrationError("Frozen calibration input hashes do not match")
    dev_rows, _ = load_candidates(args.dev_candidates, questions, "dev")
    labels = {question["id"]: question["answerable"] for question in questions}
    expected = choose_thresholds(top1_values(dev_rows), labels)
    if any(calibration.get(key) != expected[key] for key in ("score", "distance")):
        raise CalibrationError("Frozen dev thresholds or counts differ from the registered rule")
    manifest = _json(_read_bytes(args.manifest))
    if not isinstance(manifest, dict) or manifest.get("datasetSha256") != dataset_sha:
        raise CalibrationError("Evaluation manifest does not match the frozen dataset")
    test_rows, test_sha = load_candidates(args.test_candidates, questions, "test")
    fingerprint = candidate_pool_fingerprint(dev_rows, test_rows, questions)
    if fingerprint != (manifest.get("index") or {}).get("candidatePoolSha256"):
        raise CalibrationError("Candidate pool fingerprint differs from the evaluation manifest")
    values = top1_values(test_rows)
    payload = {"schemaVersion": 1, "mode": "test", "evaluatedAt": utc_now_iso(),
               "inputs": dict(inputs, calibrationSha256=_sha256(calibration_raw),
                              testCandidatesSha256=test_sha, candidatePoolSha256=fingerprint,
                              manifestSha256=_sha256(_read_bytes(args.manifest))),
               "testQuestions": {"total": 20, "answerable": 17, "unanswerable": 3},
               "score": {"tStar": calibration["score"]["tStar"], "enabled": calibration["score"]["enabled"],
                         "test": rejection_counts(values, labels, calibration["score"]["tStar"], "score")},
               "distance": {"dStar": calibration["distance"]["dStar"], "enabled": calibration["distance"]["enabled"],
                            "test": rejection_counts(values, labels, calibration["distance"]["dStar"], "distance")},
               "note": "One offline evaluation of archived test candidates; no model/database query; no test scores reported."}
    _exclusive_write(args.test_out, payload)
    return payload


def parse_args(argv):
    parser = argparse.ArgumentParser(description="Offline dev calibration and once-only frozen test refusal")
    parser.add_argument("--mode", required=True, choices=("dev", "test"))
    parser.add_argument("--dataset", default=str(ROOT / "evaluation/datasets/questions-v1.jsonl"))
    parser.add_argument("--freeze", default=str(ROOT / "evaluation/datasets/freeze.json"))
    parser.add_argument("--dev-candidates", default=str(RUN_DIR / "candidates-dev.jsonl"))
    parser.add_argument("--test-candidates", default=str(RUN_DIR / "candidates-test.jsonl"))
    parser.add_argument("--manifest", default=str(RUN_DIR / "manifest.json"))
    parser.add_argument("--calibration", default=str(RUN_DIR / "refusal-calibration.json"))
    parser.add_argument("--test-out", default=str(RUN_DIR / "refusal-test.json"))
    return parser.parse_args(argv)


def main(argv=None):
    args = parse_args(argv)
    try:
        result = calibrate_dev(args) if args.mode == "dev" else evaluate_test(args)
    except (CalibrationError, OSError) as error:
        detail = str(error) if isinstance(error, CalibrationError) else "File access failed; output not overwritten"
        print("Refusal evaluation refused: " + detail, file=sys.stderr)
        return 2
    if args.mode == "dev":
        score, distance = result["score"], result["distance"]
        print("Dev score: a=%r max(R)=%r midpoint=%r t*=%r" % (
            score["a"], score["maxR"], score["midpointBeforeRounding"], score["tStar"]))
        print("Dev distance: a'=%r min(R')=%r midpoint=%r d*=%r" % (
            distance["aPrime"], distance["minRPrime"], distance["midpointBeforeRounding"], distance["dStar"]))
    for key in ("score", "distance"):
        counts = result[key][args.mode]
        print("%s %s: rejected %d/%d; false rejected %d/%d" % (
            args.mode, key, counts["unanswerableRejected"], counts["unanswerableTotal"],
            counts["answerableFalseRejected"], counts["answerableTotal"]))
    print("Created frozen output exclusively; no existing run files changed")
    return 0


if __name__ == "__main__":
    sys.exit(main())
