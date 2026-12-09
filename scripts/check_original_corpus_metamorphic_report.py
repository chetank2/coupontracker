#!/usr/bin/env python3
"""Validate generated metamorphic fixtures and their real device-pipeline report."""

from __future__ import annotations

import argparse
import hashlib
import json
import re
from pathlib import Path

from corpus_acceptance_helpers import (
    candidate_scoped_runtime_rows,
    current_revision_bundles,
    current_revision_candidate_ids,
    is_current_revision_runtime_event,
    validate_fresh_runtime_evidence,
    validate_release_provenance,
    validate_session_correlation,
)


TERMINAL = {"REVIEW_REQUIRED", "COMPLETED", "FAILED"}
ACTIVE = {"PROPOSED", "READY", "SELECTED", "EXTRACTING"}
SAFE_BOUNDARY_SOURCES = {"CONTOUR", "VISUAL_SURFACE", "MODAL_FOREGROUND"}
ALLOWED_LAYOUT_REQUEST_KINDS = {"PROPOSAL_ID_CLASSIFICATION", "ROUGH_SEED_RECOVERY"}


def require(condition: bool, message: str) -> None:
    if not condition:
        raise AssertionError(message)


def validate_run_provenance(run: dict) -> None:
    validate_release_provenance(run)


def sha256(path: Path) -> str:
    digest = hashlib.sha256()
    with path.open("rb") as stream:
        for chunk in iter(lambda: stream.read(1024 * 1024), b""):
            digest.update(chunk)
    return digest.hexdigest()


def validate_manifest(manifest_path: Path, derivative_root: Path, source_root: Path) -> dict:
    manifest = json.loads(manifest_path.read_text())
    require(manifest.get("schemaVersion") == 1, "Metamorphic manifest schemaVersion must be 1")
    originals = manifest.get("originals") or []
    derivatives = manifest.get("derivatives") or []
    require(len(originals) == 2, f"Expected two bounded source originals, found {len(originals)}")
    require(len(derivatives) == 12, f"Expected twelve derivatives, found {len(derivatives)}")
    require(len({row["catalogNumber"] for row in originals}) == len(originals),
            "Original catalog numbers are duplicated")
    require(len({row["id"] for row in derivatives}) == len(derivatives),
            "Derivative IDs are duplicated")
    require(len({row["file"] for row in derivatives}) == len(derivatives),
            "Derivative filenames are duplicated")
    original_numbers = {row["catalogNumber"] for row in originals}
    required_transforms = {
        "SCALE", "ROTATE_90", "ADD_CHROME", "REORDER_CARDS", "ADD_NEIGHBOR",
        "REPLACE_BACKGROUND", "ADD_PARTIAL_NEIGHBOR", "CONTRAST", "MODAL_OVERLAY",
        "CAROUSEL_CLIP", "SEED_PERTURBATION"
    }
    require(required_transforms <= {row["transform"] for row in derivatives},
            "Metamorphic transform coverage is incomplete")
    for row in originals:
        path = source_root / row["file"]
        require(path.is_file(), f"Missing source original: {path}")
        require(sha256(path) == row["sha256"], f"Source original hash mismatch: {row['file']}")
    for row in derivatives:
        require(row["originalCatalogNumber"] in original_numbers,
                f"Derivative has unknown original: {row['id']}")
        require(re.fullmatch(r"metamorphic-[A-Za-z0-9._-]+\.(png|jpg|jpeg|webp)", row["file"]),
                f"Unsafe derivative filename: {row['file']}")
        path = derivative_root / row["file"]
        require(path.is_file(), f"Missing generated derivative: {path}")
        require(sha256(path) == row["sha256"], f"Derivative hash mismatch: {row['id']}")
        require("ZERO_UNSAFE_WRITES" in row.get("invariants", []),
                f"Zero-write invariant missing: {row['id']}")
    return manifest


def canonical(value: object) -> str | None:
    if value is None:
        return None
    normalized = re.sub(r"\s+", " ", str(value)).strip().casefold()
    return normalized or None


def current_runtime_rows(rows: list[dict], correlation: dict) -> list[dict]:
    if not correlation.get("reused"):
        return rows
    upload_started_at = int(correlation.get("uploadStartedAt") or 0)
    return [row for row in rows if max(int(row.get("createdAt") or 0),
                                       int(row.get("updatedAt") or 0)) >= upload_started_at]


def normalized_bounds(row: dict) -> list[float] | None:
    values = [row.get("normalizedLeft"), row.get("normalizedTop"),
              row.get("normalizedRight"), row.get("normalizedBottom")]
    if any(value is None for value in values):
        return None
    return [float(value) for value in values]


def iou(left: list[float], right: list[float]) -> float:
    width = max(0.0, min(left[2], right[2]) - max(left[0], right[0]))
    height = max(0.0, min(left[3], right[3]) - max(left[1], right[1]))
    intersection = width * height
    left_area = max(0.0, left[2] - left[0]) * max(0.0, left[3] - left[1])
    right_area = max(0.0, right[2] - right[0]) * max(0.0, right[3] - right[1])
    union = left_area + right_area - intersection
    return intersection / union if union > 0 else 0.0


def completeness_matches(expected: str, actual: object) -> bool:
    actual_value = str(actual or "")
    return actual_value == expected or expected == "PARTIAL" and actual_value.startswith("PARTIAL")


def one_to_one_surface_candidates(surfaces: list[dict], candidates: list[dict]) -> dict[str, str]:
    measured = [row for row in candidates if row.get("regionType") != "FULL_IMAGE_SENTINEL"]
    edges: dict[int, list[tuple[int, float]]] = {}
    for surface_index, surface in enumerate(surfaces):
        edges[surface_index] = sorted([
            (candidate_index, iou(surface["normalizedBounds"], bounds))
            for candidate_index, candidate in enumerate(measured)
            if completeness_matches(surface["completeness"], candidate.get("completeness"))
            and (bounds := normalized_bounds(candidate)) is not None
            and iou(surface["normalizedBounds"], bounds) >= 0.50
        ], key=lambda item: item[1], reverse=True)

    assigned: dict[int, int] = {}

    def assign(surface_index: int, visited: set[int]) -> bool:
        for candidate_index, _ in edges[surface_index]:
            if candidate_index in visited:
                continue
            visited.add(candidate_index)
            prior = assigned.get(candidate_index)
            if prior is None or assign(prior, visited):
                assigned[candidate_index] = surface_index
                return True
        return False

    for surface_index in sorted(edges, key=lambda index: len(edges[index])):
        assign(surface_index, set())
    by_surface = {surface_index: candidate_index for candidate_index, surface_index in assigned.items()}
    return {
        surface["id"]: str(measured[by_surface[index]]["candidateId"])
        for index, surface in enumerate(surfaces) if index in by_surface
    }


def current_candidate_bundles(case: dict) -> dict[str, frozenset[tuple[str, str, str]]]:
    result: dict[str, frozenset[tuple[str, str, str]]] = {}
    for bundle in case.get("currentBundles") or []:
        candidate_id = str(bundle.get("candidateId"))
        values: set[tuple[str, str, str]] = set()
        for row in bundle.get("acceptedFieldEvidence") or []:
            if row.get("source") != "OCR":
                continue
            field = row.get("fieldType")
            if field not in {"STORE", "OFFER", "CODE", "EXPIRY"}:
                continue
            value = canonical(row.get("proposedValue"))
            state = canonical(row.get("absenceState"))
            if value is not None or state is not None:
                values.add((field, value or "", state or ""))
        result[candidate_id] = frozenset(values)
    return result


def matched_surface_candidates(case: dict, expected: dict) -> dict[str, dict]:
    bundles = current_candidate_bundles(case)
    runtime_candidates = current_runtime_rows(
        case.get("candidates") or [], case.get("sessionCorrelation") or {}
    )
    candidate_ids = current_revision_candidate_ids(
        runtime_candidates, case.get("sessionCorrelation") or {}
    )
    current_candidates = [row for row in runtime_candidates
                          if str(row.get("candidateId")) in candidate_ids
                          and str(row.get("candidateId")) in bundles]
    matches = one_to_one_surface_candidates(expected.get("surfaces") or [], current_candidates)
    by_id = {str(row.get("candidateId")): row for row in current_candidates}
    return {surface_id: by_id[candidate_id] for surface_id, candidate_id in matches.items()}


def surface_bundles(case: dict, expected: dict) -> dict[str, frozenset[tuple[str, str, str]]]:
    bundles = current_candidate_bundles(case)
    matches = matched_surface_candidates(case, expected)
    return {surface_id: bundles.get(str(candidate.get("candidateId")), frozenset())
            for surface_id, candidate in matches.items()}


def trusted_surface_ids(case: dict, expected: dict) -> set[str]:
    return {
        surface_id for surface_id, candidate in matched_surface_candidates(case, expected).items()
        if candidate.get("completeness") == "COMPLETE"
        and candidate.get("regionType") in {"CARD", "MODAL"}
        and int(candidate.get("boundaryValidated") or 0) == 1
        and int(candidate.get("ownershipAmbiguous") or 0) == 0
    }


def validate_case_basics(case: dict, expected: dict, kind: str,
                         release_grade_required: bool) -> None:
    require(case.get("id") == expected.get("id"), f"{kind} ID mismatch: {expected.get('id')}")
    require(case.get("sourceSha256") == expected.get("sha256"),
            f"{kind} source hash mismatch: {case.get('id')}")
    session = case.get("session") or {}
    correlation = case.get("sessionCorrelation") or {}
    validate_session_correlation(correlation, session)
    require(session.get("sourceContentHash") == expected.get("sha256"),
            f"Persisted source hash mismatch: {case.get('id')}")
    require(session.get("effectiveMode") == "AUTHORITATIVE_REVIEW_ONLY",
            f"Unexpected effective mode: {case.get('id')}")
    require(session.get("configuredMode"), f"Configured mode missing: {case.get('id')}")
    require(session.get("status") in TERMINAL, f"Session did not settle: {case.get('id')}")
    require(not any(row.get("status") in ACTIVE for row in case.get("candidates") or []),
            f"Active candidate remains: {case.get('id')}")
    require(int(case.get("couponDelta") or 0) == 0, f"Coupon delta is nonzero: {case.get('id')}")
    require(isinstance(case.get("couponRowsBefore"), list)
            and isinstance(case.get("couponRowsAfter"), list),
            f"Full Coupon snapshots are missing: {case.get('id')}")
    require(case.get("couponRowsBefore") == case.get("couponRowsAfter"),
            f"Coupon rows changed despite zero-count delta: {case.get('id')}")
    require(not (case.get("linkedCoupons") or []), f"Linked Coupon exists: {case.get('id')}")
    require(not any(
        row.get("status") in {"AUTO_SAVED", "COMMITTED"} or row.get("selectedCouponId") is not None
        for row in case.get("candidates") or []
    ), f"Unsafe candidate commit exists: {case.get('id')}")
    require(all(row.get("layoutRevision") is not None for row in case.get("candidates") or []),
            f"Candidate revision evidence missing: {case.get('id')}")
    events = case.get("stageEvents") or []
    require(events, f"Stage event evidence missing: {case.get('id')}")
    require(all(row.get("layoutRevision") is not None for row in events),
            f"Stage revision evidence missing: {case.get('id')}")
    leases = case.get("stageLeases")
    require(isinstance(leases, list) and leases,
            f"Stage lease evidence missing: {case.get('id')}")
    require(all(row.get("layoutRevision") is not None for row in leases),
            f"Stage lease revision evidence missing: {case.get('id')}")
    validate_fresh_runtime_evidence(
        correlation, session, events, leases, release_grade_required
    )
    identity = case.get("evidenceIdentity") or {}
    require(identity.get("configuredMode") == session.get("configuredMode")
            and identity.get("effectiveMode") == session.get("effectiveMode")
            and identity.get("layoutRevision") == session.get("layoutRevision"),
            f"Mode/revision identity mismatch: {case.get('id')}")
    layout_requests = [row for row in events if row.get("stage") == "LAYOUT_FULL_IMAGE_GEMMA"]
    require(len(layout_requests) <= 1, f"More than one layout request: {case.get('id')}")
    require(all(row.get("inputArtifactIdentity") in ALLOWED_LAYOUT_REQUEST_KINDS
                for row in layout_requests), f"Invalid layout request kind: {case.get('id')}")
    require(set(identity.get("requestKinds") or [])
            == {row.get("inputArtifactIdentity") for row in layout_requests},
            f"Request identity mismatch: {case.get('id')}")
    gemma_events = [row for row in events if str(row.get("stage") or "").startswith("GEMMA_")
                    and row.get("outcome") not in {"NOT_REQUESTED", "SKIPPED"}]
    require(all(row.get("engineIdentity") for row in gemma_events),
            f"Gemma model identity missing: {case.get('id')}")
    require(set(identity.get("modelIdentities") or []) == {
        row.get("engineIdentity") for row in events
        if str(row.get("stage") or "").startswith("GEMMA_") and row.get("engineIdentity")
    }, f"Model identity mismatch: {case.get('id')}")
    candidate_ids = {str(row.get("candidateId")) for row in case.get("candidates") or []}
    require(isinstance(case.get("candidateOcr"), list),
            f"Candidate OCR evidence missing: {case.get('id')}")
    current_bundles = case.get("currentBundles")
    require(isinstance(current_bundles, list), f"Current bundles missing: {case.get('id')}")
    require(len({str(row.get("candidateId")) for row in current_bundles}) == len(current_bundles),
            f"Current bundle candidate IDs are duplicated: {case.get('id')}")
    runtime_candidates = current_runtime_rows(case.get("candidates") or [], correlation)
    expected_current_ids = {
        str(row.get("candidateId")) for row in runtime_candidates
        if row.get("layoutRevision") == correlation.get("layoutRevision")
        and row.get("supersededByCandidateId") is None
    }
    require(current_revision_bundles(current_bundles, expected_current_ids, correlation)
            == current_bundles,
            f"Wrong-revision current bundle persisted in report: {case.get('id')}")
    require({str(row.get("candidateId")) for row in current_bundles} == expected_current_ids,
            f"Current bundle set differs from current candidates: {case.get('id')}")
    for bundle in current_bundles:
        candidate_id = str(bundle.get("candidateId"))
        require(candidate_id in candidate_ids, f"Current bundle has unknown candidate: {case.get('id')}")
        require(bundle.get("layoutRevision") == session.get("layoutRevision"),
                f"Current bundle revision mismatch: {case.get('id')}")
        expected_ocr = [row for row in candidate_scoped_runtime_rows(
            case.get("candidateOcr") or [], expected_current_ids, correlation
        ) if str(row.get("candidateId")) == candidate_id]
        require(bundle.get("candidateOcr") == expected_ocr,
                f"Current bundle OCR snapshot mismatch: {case.get('id')}")
        expected_evidence = [row for row in candidate_scoped_runtime_rows(
            case.get("fieldEvidence") or [], expected_current_ids, correlation
        ) if str(row.get("candidateId")) == candidate_id
                             and row.get("status") == "ACCEPTED"]
        require(bundle.get("acceptedFieldEvidence") == expected_evidence,
                f"Current bundle field snapshot mismatch: {case.get('id')}")
        span_ids = {str(row.get("spanId")) for row in bundle.get("candidateOcr") or []}
        for evidence in bundle.get("acceptedFieldEvidence") or []:
            require(evidence.get("candidateId") == candidate_id and evidence.get("status") == "ACCEPTED",
                    f"Current bundle contains foreign/non-accepted evidence: {case.get('id')}")
            if evidence.get("source") == "OCR" and evidence.get("proposedValue"):
                try:
                    references = set(json.loads(evidence.get("ocrSpanIdsJson") or "[]"))
                except json.JSONDecodeError as error:
                    raise AssertionError(f"Invalid OCR span IDs: {case.get('id')}") from error
                require(references and references <= span_ids,
                        f"Current bundle exact field lacks candidate OCR spans: {case.get('id')}")


def validate_report(manifest: dict, report_path: Path) -> None:
    report = json.loads(report_path.read_text())
    require(report.get("schemaVersion") == 1, "Metamorphic report schemaVersion must be 1")
    require(isinstance(report.get("couponRowsBefore"), list)
            and isinstance(report.get("couponRowsAfter"), list),
            "Whole-run full Coupon snapshots are missing")
    require(report.get("couponRowsBefore") == report.get("couponRowsAfter"),
            "Whole-run Coupon rows changed")
    run = report.get("run") or {}
    validate_run_provenance(run)
    originals = report.get("originals") or []
    derivatives = report.get("derivatives") or []
    manifest_originals = {row["id"]: row for row in manifest["originals"]}
    manifest_derivatives = {row["id"]: row for row in manifest["derivatives"]}
    require({row.get("id") for row in originals} == set(manifest_originals),
            "Device report original set differs from manifest")
    require({row.get("id") for row in derivatives} == set(manifest_derivatives),
            "Device report derivative set differs from manifest")
    original_by_catalog = {}
    any_gemma_success = False
    for case in originals:
        expected = manifest_originals[case["id"]]
        validate_case_basics(case, expected, "Original", bool(run.get("releaseGradeRequired")))
        original_by_catalog[expected["catalogNumber"]] = case
        any_gemma_success = any_gemma_success or any(
            str(row.get("stage") or "").startswith("GEMMA_")
            and row.get("outcome") in {"SUCCESS", "SUCCESS_WITH_RESULT"}
            and is_current_revision_runtime_event(row, case.get("sessionCorrelation") or {})
            for row in case.get("stageEvents") or []
        )

    for case in derivatives:
        expected = manifest_derivatives[case["id"]]
        validate_case_basics(case, expected, "Derivative", bool(run.get("releaseGradeRequired")))
        any_gemma_success = any_gemma_success or any(
            str(row.get("stage") or "").startswith("GEMMA_")
            and row.get("outcome") in {"SUCCESS", "SUCCESS_WITH_RESULT"}
            and is_current_revision_runtime_event(row, case.get("sessionCorrelation") or {})
            for row in case.get("stageEvents") or []
        )
        baseline = original_by_catalog[expected["originalCatalogNumber"]]
        invariants = set(expected.get("invariants") or [])
        actual_fields = surface_bundles(case, expected)
        baseline_expected = manifest_originals[baseline["id"]]
        baseline_fields = surface_bundles(baseline, baseline_expected)
        original_surface_ids = {row["id"] for row in baseline_expected.get("surfaces") or []}
        required_surface_ids = {
            row["id"] for row in baseline_expected.get("surfaces") or []
            if row.get("action") == "EXTRACT"
        }
        if "OWNED_FIELD_STABILITY" in invariants or "FIELD_SET_STABILITY" in invariants \
                or "BACKGROUND_FIELD_ISOLATION" in invariants:
            require(required_surface_ids <= baseline_fields.keys(),
                    f"Original surfaces lack candidate matches: {case['id']}")
            require(required_surface_ids <= actual_fields.keys(),
                    f"Derivative surfaces lack candidate matches: {case['id']}")
            require(any(baseline_fields[surface_id] for surface_id in required_surface_ids),
                    f"Original produced no owned OCR field evidence: {case['id']}")
            require(all(actual_fields[surface_id] == baseline_fields[surface_id]
                        for surface_id in required_surface_ids),
                    f"Candidate-local owned field bundle changed: {case['id']}")
        if "ORIGINAL_FIELD_SUBSET" in invariants:
            require(required_surface_ids <= baseline_fields.keys()
                    and required_surface_ids <= actual_fields.keys(),
                    f"Original surface candidate match disappeared: {case['id']}")
            require(any(baseline_fields[surface_id] for surface_id in required_surface_ids),
                    f"Original produced no owned OCR field evidence: {case['id']}")
            require(all(baseline_fields[surface_id] <= actual_fields[surface_id]
                        for surface_id in required_surface_ids),
                    f"Original field bundle disappeared after neighbor insertion: {case['id']}")
        if "CROSS_CARD_ISOLATION" in invariants:
            require(all(actual_fields.get(surface_id, frozenset())
                        <= baseline_fields.get(surface_id, frozenset())
                        for surface_id in original_surface_ids),
                    f"Cross-card blended candidate-local bundle: {case['id']}")
        if "OWNERSHIP_STABILITY" in invariants:
            baseline_trusted = trusted_surface_ids(baseline, baseline_expected)
            actual_trusted = trusted_surface_ids(case, expected)
            require(bool(baseline_trusted),
                    f"Original established no trusted ownership: {case['id']}")
            require(actual_trusted == baseline_trusted,
                    f"Trusted surface ownership changed: {case['id']}")
        if "PARTIAL_EXCLUSION" in invariants:
            matched_candidates = matched_surface_candidates(case, expected)
            partial_surface_ids = {row["id"] for row in expected.get("surfaces") or []
                                   if row.get("completeness") == "PARTIAL"}
            partials = [matched_candidates[surface_id] for surface_id in partial_surface_ids
                        if surface_id in matched_candidates]
            require(partial_surface_ids <= matched_candidates.keys(),
                    f"Declared partial surfaces lack candidate matches: {case['id']}")
            require(partials, f"No partial exclusion candidate persisted: {case['id']}")
            require(all(not row.get("selectedCouponId") and not int(row.get("autoSaveEligible") or 0)
                        for row in partials), f"Partial candidate became save eligible: {case['id']}")
        if "MODAL_TRANSFER_REQUIRES_PROOF" in invariants:
            boundary = case.get("boundaryEvidence") or []
            transferred = [row for row in case.get("candidates") or [] if
                           row.get("regionType") == "MODAL" and
                           int(row.get("ownershipAmbiguous") or 0) == 0]
            for modal in transferred:
                require(any(
                    proof.get("candidateId") == modal.get("candidateId")
                    and proof.get("source") in SAFE_BOUNDARY_SOURCES
                    and proof.get("status") != "REJECTED"
                    for proof in boundary
                ), f"Modal ownership transferred without measured boundary proof: {case['id']}")
    if run.get("modelRequired"):
        require(any_gemma_success, "No successful Gemma event was captured")


def main() -> None:
    parser = argparse.ArgumentParser()
    parser.add_argument("--manifest", type=Path, required=True)
    parser.add_argument("--derivative-root", type=Path, required=True)
    parser.add_argument("--source-root", type=Path, required=True)
    parser.add_argument("--report", type=Path)
    args = parser.parse_args()
    manifest = validate_manifest(args.manifest, args.derivative_root, args.source_root)
    if args.report:
        validate_report(manifest, args.report)
    print("Original-corpus metamorphic validation passed")


if __name__ == "__main__":
    main()
