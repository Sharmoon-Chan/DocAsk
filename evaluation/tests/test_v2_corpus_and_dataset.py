"""Task 10 frozen inputs only: no embedding, rerank, database or retrieval."""

import copy
import hashlib
import json
from collections import Counter
from pathlib import Path

import pytest

import exo_dataset
import rescore
import validate
from exo_common import load_json, normalize_newlines, sha256_file
from exo_corpus import CorpusSnapshot, fact_in_span
from exo_criteria import CRITERIA_BODY_WINDOW_V2, DEFINITION_V2
from exo_dataset import (dev_split_fingerprint, evidence_signature, load_questions,
                         test_split_fingerprint as holdout_fingerprint)


ROOT = Path(__file__).resolve().parents[2]
DATASET = ROOT / "evaluation/datasets/questions-v2.jsonl"
MANIFEST = ROOT / "evaluation/corpus/v2-2026-11-30/manifest.json"
FREEZE = ROOT / "evaluation/datasets/freeze-v2.json"
CRITERIA = ROOT / "evaluation/datasets/criteria-v2-q2.json"
EXTRA = ("identifier", "cross-chunk", "near-topic")
COUNTS = {"identifier": 15, "body-fact": 15, "paraphrase-zh": 10,
          "cross-chunk": 5, "near-topic": 5, "insufficient-info": 10}


@pytest.fixture
def frozen_v2():
    return CorpusSnapshot(str(MANIFEST)), load_questions(str(DATASET))


def arguments():
    args = ["--dataset", str(DATASET), "--corpus-manifest", str(MANIFEST), "--freeze", str(FREEZE)]
    for category in EXTRA:
        args.extend(["--additional-category", category])
    return args


def test_copies_are_exactly_the_thirteen_requested_sources(frozen_v2):
    snapshot, _ = frozen_v2
    public = ROOT / "docs/public-demo/v10-2026-11-11"
    learning = ROOT / "docs/interview-kb/xiaolin-2026-11-11"
    expected = {public / name for name in (
        "01_product_guide.md", "02_engineering_cases.md", "03_contribution_map.md")}
    expected.update(learning.glob("[0-9][0-9]_*.md"))
    assert len(expected) == len(snapshot.documents) == 13
    assert {ROOT / item["sourcePath"] for item in snapshot.documents} == expected
    actual = set()
    for item in snapshot.documents:
        source = ROOT / item["sourcePath"]
        copied = MANIFEST.parent / item["path"]
        assert source.read_bytes() == copied.read_bytes()
        assert item["sha256"] == hashlib.sha256(source.read_bytes()).hexdigest()
        normalized = normalize_newlines(source.read_bytes().decode("utf-8"))
        assert item["normalizedSha256"] == hashlib.sha256(normalized.encode("utf-8")).hexdigest()
        assert item["lines"] == len(normalized.split("\n"))
        actual.add(copied)
    assert actual == set((MANIFEST.parent / "docs").glob("*.md"))
    assert all(path.name not in ("agent-system-prompt.md", "README.md", "manifest.json") for path in actual)


def test_exact_categories_split_and_answerable_counts(frozen_v2):
    snapshot, questions = frozen_v2
    assert snapshot.version == "v2-2026-11-30"
    assert len(questions) == 60
    assert Counter(item["category"] for item in questions) == COUNTS
    assert Counter(item["split"] for item in questions) == {"dev": 36, "test": 24}
    assert Counter((item["split"], item["answerable"]) for item in questions) == {
        ("dev", True): 30, ("dev", False): 6, ("test", True): 20, ("test", False): 4}
    for category in COUNTS:
        assert {item["split"] for item in questions if item["category"] == category} == {"dev", "test"}


def test_evidence_hash_lines_facts_and_semantic_groups_validate(frozen_v2):
    snapshot, questions = frozen_v2
    before = exo_dataset.ALLOWED_CATEGORIES
    assert validate.validate_with_categories(questions, snapshot, str(DATASET), load_json(str(FREEZE)), EXTRA) == []
    assert exo_dataset.ALLOWED_CATEGORIES == before
    for question in questions:
        for unit in question["relevantEvidence"]:
            assert fact_in_span(snapshot, unit["docKey"], unit["startLine"], unit["endLine"], unit["facts"][0])


def test_paraphrases_share_gold_group_and_split(frozen_v2):
    _, questions = frozen_v2
    for item in questions:
        if item["category"] != "paraphrase-zh":
            continue
        originals = [other for other in questions if other["groupId"] == item["groupId"]
                     and other["category"] != "paraphrase-zh"]
        assert len(originals) == 1
        assert originals[0]["split"] == item["split"]
        assert evidence_signature(originals[0]) == evidence_signature(item)
    assert len({item["groupId"] for item in questions}) == 50


def test_identifier_terms_are_literal_in_question_and_corpus(frozen_v2):
    snapshot, questions = frozen_v2
    corpus = "\n".join(snapshot.text(key) for key in snapshot.doc_keys())
    for item in questions:
        if item["category"] != "identifier":
            continue
        assert item["identifierTerms"]
        for term in item["identifierTerms"]:
            assert term in item["question"] and term in corpus


def test_questions_do_not_copy_headings_or_source_questions(frozen_v2):
    snapshot, questions = frozen_v2
    headings = []
    source_questions = []
    for key in snapshot.doc_keys():
        for line in snapshot.lines(key):
            if line.startswith("#"):
                headings.append(line.lstrip("# ").strip())
            if "？" in line or "?" in line:
                source_questions.append(line.lstrip("# ").strip())
    for item in questions:
        assert item["question"] not in headings
        assert item["question"] not in source_questions
        # Q01 prefixes must not conceal a verbatim copied question.
        assert not any(heading.partition(" ")[2] == item["question"] for heading in headings if heading.startswith("Q"))


def test_cross_chunk_has_two_required_and_near_topic_has_distractor(frozen_v2):
    _, questions = frozen_v2
    for item in questions:
        required = [unit for unit in item["relevantEvidence"] if unit["role"] == "required"]
        if item["category"] == "cross-chunk":
            assert len(required) == 2
            assert required[0]["docKey"] != required[1]["docKey"]
        if item["category"] == "near-topic":
            distractors = [unit for unit in item["relevantEvidence"] if unit["role"] == "distractor"]
            assert len(required) == len(distractors) == 1
            assert required[0] != distractors[0]


def test_unanswered_keywords_absent_and_boundaries_explicit(frozen_v2):
    snapshot, questions = frozen_v2
    text = "\n".join(snapshot.text(key) for key in snapshot.doc_keys()).casefold()
    for item in questions:
        if item["answerable"]:
            continue
        assert item["category"] == "insufficient-info"
        assert len(item["absenceKeywords"]) in (2, 3)
        assert all(keyword.casefold() not in text for keyword in item["absenceKeywords"])
        assert item["rationale"]
        assert all(unit["role"] == "insufficiency" and unit["note"] for unit in item["relevantEvidence"])


def test_freeze_v2_binds_all_inputs_and_split_hashes(frozen_v2):
    snapshot, questions = frozen_v2
    freeze = load_json(str(FREEZE))
    assert freeze["datasetSha256"] == sha256_file(str(DATASET))
    assert freeze["testSplitSha256"] == holdout_fingerprint(questions)
    assert freeze["devSplitSha256"] == dev_split_fingerprint(questions)
    assert freeze["corpusManifestSha256"] == snapshot.manifest_sha256
    assert freeze["corpusDocumentSha256"] == snapshot.document_sha256()
    assert (freeze["questionCount"], freeze["answerable"], freeze["unanswerable"]) == (60, 50, 10)


def test_criteria_record_reuses_definition_with_v2_hashes_without_runs(frozen_v2):
    snapshot, questions = frozen_v2
    record = load_json(str(CRITERIA))
    old = load_json(str(ROOT / "evaluation/datasets/criteria-v2.json"))
    assert record["criteriaId"] == CRITERIA_BODY_WINDOW_V2
    assert record["definition"] == list(DEFINITION_V2) == old["definition"]
    assert record["baselineRuns"] == []
    assert record["appliesTo"]["corpusVersion"] == snapshot.version
    assert rescore.criteria_freeze_problems(record, CRITERIA_BODY_WINDOW_V2, str(DATASET), questions, snapshot, []) == []


def test_default_cli_paths_and_vocabulary_are_unchanged():
    args = validate.parse_args([])
    assert Path(args.dataset).as_posix() == "evaluation/datasets/questions-v1.jsonl"
    assert Path(args.corpus_manifest).as_posix() == "evaluation/corpus/v1-2026-10-14/manifest.json"
    assert Path(args.freeze_out).as_posix() == "evaluation/datasets/freeze.json"
    assert args.additional_category == []
    rescoring = rescore.parse_args(["--run", "fixture"])
    assert Path(rescoring.dataset).as_posix() == "evaluation/datasets/questions-v1.jsonl"
    assert Path(rescoring.criteria_freeze).as_posix() == "evaluation/datasets/criteria-v2.json"
    assert Path(rescoring.out).as_posix() == "evaluation/runs/body-window-v2-report"
    assert rescoring.additional_category == []
    assert not set(EXTRA) & set(exo_dataset.ALLOWED_CATEGORIES)


def test_validate_cli_accepts_only_explicit_new_categories(capsys):
    before = exo_dataset.ALLOWED_CATEGORIES
    assert validate.main(arguments()) == 0
    assert exo_dataset.ALLOWED_CATEGORIES == before
    assert validate.main(arguments()[:-6]) == 2  # No opt-in extension means v1 rules still apply.
    assert exo_dataset.ALLOWED_CATEGORIES == before


def test_extra_vocabulary_does_not_bypass_gold_or_unknown_category_checks(frozen_v2):
    snapshot, questions = frozen_v2
    modified = copy.deepcopy(questions)
    modified[0]["category"] = "unregistered-category"
    modified[1]["relevantEvidence"][0]["sourceHash"] = "incorrect"
    problems = validate.validate_with_categories(modified, snapshot, additional_categories=EXTRA)
    assert any("category" in error for error in problems)
    assert any("hash" in error for error in problems)


def test_vocabulary_restored_after_validator_exception(monkeypatch, frozen_v2):
    snapshot, questions = frozen_v2
    before = exo_dataset.ALLOWED_CATEGORIES

    def failure(*args, **kwargs):
        assert set(EXTRA) <= set(exo_dataset.ALLOWED_CATEGORIES)
        raise RuntimeError("synthetic validator failure")

    monkeypatch.setattr(validate, "validate_questions", failure)
    with pytest.raises(RuntimeError):
        validate.validate_with_categories(questions, snapshot, additional_categories=EXTRA)
    assert exo_dataset.ALLOWED_CATEGORIES == before


def test_rescore_accepts_opt_in_categories_without_touching_default_paths():
    args = rescore.parse_args(["--run", "fixture", "--dataset", str(DATASET),
        "--corpus-manifest", str(MANIFEST), "--freeze", str(FREEZE), "--criteria-freeze", str(CRITERIA),
        "--out", "fixture-report", "--additional-category", "identifier", "--additional-category", "cross-chunk",
        "--additional-category", "near-topic"])
    assert tuple(args.additional_category) == EXTRA
    assert args.out == "fixture-report" and args.criteria_freeze == str(CRITERIA)


def test_rescore_v2_cli_on_synthetic_results_without_any_retrieval(tmpdir, frozen_v2):
    from exo_common import round_floats, write_json, write_jsonl
    from exo_scoring import build_summary

    snapshot, questions = frozen_v2
    run_dir = Path(str(tmpdir)) / "synthetic-only"
    run_dir.mkdir()
    results = [{"id": question["id"], "status": "NO_MATCH", "hits": []} for question in questions]
    write_jsonl(str(run_dir / "results.jsonl"), results)
    write_json(str(run_dir / "summary.json"), round_floats(build_summary(questions, results, [1, 3]), 6))
    write_json(str(run_dir / "manifest.json"), {
        "runId": "offline-synthetic-no-query", "variant": "synthetic-only",
        "datasetSha256": sha256_file(str(DATASET)), "datasetTestSplitSha256": holdout_fingerprint(questions),
        "corpusManifestSha256": snapshot.manifest_sha256, "execution": {"topK": 3, "kValues": [1, 3]}})
    args = ["--run", str(run_dir), "--dataset", str(DATASET), "--corpus-manifest", str(MANIFEST),
            "--freeze", str(FREEZE), "--criteria-freeze", str(CRITERIA),
            "--out", str(Path(str(tmpdir)) / "synthetic-report")]
    for category in EXTRA:
        args.extend(["--additional-category", category])
    assert rescore.main(args) == 0
    report = load_json(str(run_dir / "summary.body-window-v2.json"))
    assert report["counts"]["total"] == 60
    assert report["counts"]["byCategory"] == COUNTS
    assert not set(EXTRA) & set(exo_dataset.ALLOWED_CATEGORIES)
