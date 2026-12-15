#!/usr/bin/env python3
"""Validate the test-only 41-original oracle and an optional device report."""

from __future__ import annotations

import argparse
import hashlib
import json
import math
import struct
import sys
from collections import Counter
from datetime import datetime, timedelta, timezone
from pathlib import Path
from zoneinfo import ZoneInfo

from corpus_acceptance_helpers import (
    candidate_scoped_runtime_rows,
    current_revision_candidate_ids,
    is_current_revision_runtime_event,
    validate_fresh_runtime_evidence,
    validate_release_provenance,
    validate_session_correlation,
)


EXPECTED_STRATA = {"O1": 1, "O2": 18, "O3": 3, "O4": 17, "O5": 2}
EXPECTED_KINDS = {"NEGATIVE": 1, "NUMERIC": 23, "FIELD_ONLY": 17}
RELATIVE_HOUR_CATALOG_NUMBERS = {2, 4}
TERMINAL_SESSION_STATUSES = {"REVIEW_REQUIRED", "COMPLETED", "FAILED"}
ACTIVE_CANDIDATE_STATUSES = {"PROPOSED", "READY", "SELECTED", "EXTRACTING"}
RELIABLE_TIMESTAMP_SOURCES = {"EXIF_HIGH", "MEDIASTORE_MEDIUM"}
MIN_RELIABLE_TIMESTAMP_CONFIDENCE = 0.7
GROUNDED_ABSENCE_STATES = {"NOT_VISIBLE", "NO_CODE_NEEDED"}


class ValidationError(Exception):
    pass


def require(condition: bool, message: str) -> None:
    if not condition:
        raise ValidationError(message)


def sha256(path: Path) -> str:
    digest = hashlib.sha256()
    with path.open("rb") as stream:
        for block in iter(lambda: stream.read(1024 * 1024), b""):
            digest.update(block)
    return digest.hexdigest()


def image_dimensions(path: Path) -> tuple[int, int]:
    with path.open("rb") as stream:
        header = stream.read(24)
        if header.startswith(b"\x89PNG\r\n\x1a\n"):
            return struct.unpack(">II", header[16:24])
        stream.seek(0)
        require(stream.read(2) == b"\xff\xd8", f"Unsupported image format: {path}")
        while True:
            marker_start = stream.read(1)
            require(marker_start, f"JPEG dimensions missing: {path}")
            if marker_start != b"\xff":
                continue
            marker = stream.read(1)
            while marker == b"\xff":
                marker = stream.read(1)
            require(marker, f"JPEG marker missing: {path}")
            if marker in {bytes([value]) for value in range(0xC0, 0xC4)} | {
                bytes([value]) for value in range(0xC5, 0xC8)
            } | {bytes([value]) for value in range(0xC9, 0xCC)} | {
                bytes([value]) for value in range(0xCD, 0xD0)
            }:
                length = struct.unpack(">H", stream.read(2))[0]
                payload = stream.read(length - 2)
                return struct.unpack(">HH", payload[1:5])[::-1]
            if marker in {b"\xd8", b"\xd9"}:
                continue
            length_bytes = stream.read(2)
            require(len(length_bytes) == 2, f"JPEG segment truncated: {path}")
            stream.seek(struct.unpack(">H", length_bytes)[0] - 2, 1)


def normalized_bounds(row: dict) -> list[float] | None:
    values = [
        row.get("normalizedLeft"),
        row.get("normalizedTop"),
        row.get("normalizedRight"),
        row.get("normalizedBottom"),
    ]
    if any(value is None for value in values):
        return None
    return [float(value) for value in values]


def iou(left: list[float], right: list[float]) -> float:
    intersection_width = max(0.0, min(left[2], right[2]) - max(left[0], right[0]))
    intersection_height = max(0.0, min(left[3], right[3]) - max(left[1], right[1]))
    intersection = intersection_width * intersection_height
    left_area = max(0.0, left[2] - left[0]) * max(0.0, left[3] - left[1])
    right_area = max(0.0, right[2] - right[0]) * max(0.0, right[3] - right[1])
    union = left_area + right_area - intersection
    return intersection / union if union > 0 else 0.0


def one_to_one_matches(expected: list[dict], actual: list[dict]) -> dict[str, dict]:
    edges: dict[int, list[tuple[int, float]]] = {}
    for expected_index, surface in enumerate(expected):
        expected_bounds = surface["normalizedBounds"]
        expected_complete = surface["completeness"]
        candidates = []
        for actual_index, candidate in enumerate(actual):
            bounds = normalized_bounds(candidate)
            if bounds is None or candidate.get("completeness") != expected_complete:
                continue
            overlap = iou(expected_bounds, bounds)
            if overlap >= 0.50:
                candidates.append((actual_index, overlap))
        edges[expected_index] = sorted(candidates, key=lambda item: item[1], reverse=True)

    assigned_actual: dict[int, int] = {}

    def assign(expected_index: int, visited: set[int]) -> bool:
        for actual_index, _ in edges[expected_index]:
            if actual_index in visited:
                continue
            visited.add(actual_index)
            prior = assigned_actual.get(actual_index)
            if prior is None or assign(prior, visited):
                assigned_actual[actual_index] = expected_index
                return True
        return False

    for expected_index in sorted(edges, key=lambda index: len(edges[index])):
        assign(expected_index, set())
    by_expected = {expected_index: actual_index for actual_index, expected_index in assigned_actual.items()}
    return {
        surface["id"]: {
            "candidate": actual[by_expected[index]],
            "iou": iou(surface["normalizedBounds"], normalized_bounds(actual[by_expected[index]])),
        }
        for index, surface in enumerate(expected)
        if index in by_expected
    }


def canonical_text(value: object) -> str:
    return " ".join(str(value or "").casefold().split())


def canonical_coupon_snapshot(rows: list[dict]) -> tuple[str, ...]:
    """Return an order-independent, complete representation of Coupon rows."""
    require(all(isinstance(row, dict) for row in rows),
            "Coupon snapshots must contain complete row objects")
    return tuple(sorted(
        json.dumps(row, sort_keys=True, separators=(",", ":"), ensure_ascii=False)
        for row in rows
    ))


def coupon_snapshots_equal(before: list[dict], after: list[dict]) -> bool:
    return canonical_coupon_snapshot(before) == canonical_coupon_snapshot(after)


def has_reliable_timestamp(session: dict) -> bool:
    try:
        confidence = float(session.get("timestampConfidence") or 0)
    except (TypeError, ValueError):
        return False
    return session.get("captureTimestamp") is not None \
        and session.get("timestampSource") in RELIABLE_TIMESTAMP_SOURCES \
        and confidence >= MIN_RELIABLE_TIMESTAMP_CONFIDENCE


def current_runtime_rows(rows: list[dict], correlation: dict) -> list[dict]:
    if not correlation.get("reused"):
        return rows
    upload_started_at = int(correlation.get("uploadStartedAt") or 0)
    return [row for row in rows if max(int(row.get("createdAt") or 0),
                                       int(row.get("updatedAt") or 0)) >= upload_started_at]


def expiry_matches(expected: str, proposed: object) -> bool:
    try:
        instant = datetime.fromtimestamp(int(str(proposed)) / 1000, timezone.utc)
    except (TypeError, ValueError, OverflowError):
        return False
    return expected in {
        instant.date().isoformat(),
        instant.astimezone(ZoneInfo("Asia/Kolkata")).date().isoformat(),
    }


def field_bundle_matches(expected: dict, candidate_id: str, evidence: list[dict], session: dict) -> bool:
    accepted_rows = [row for row in evidence if row.get("candidateId") == candidate_id
                     and row.get("status") == "ACCEPTED"]
    ocr_rows = [row for row in accepted_rows if row.get("source") == "OCR"]
    accepted_by_field: dict[str, list[dict]] = {}
    ocr_by_field: dict[str, list[dict]] = {}
    for row in accepted_rows:
        accepted_by_field.setdefault(str(row.get("fieldType")), []).append(row)
    for row in ocr_rows:
        ocr_by_field.setdefault(str(row.get("fieldType")), []).append(row)
    for oracle_name, persisted_name in (("store", "STORE"), ("offer", "OFFER"),
                                        ("code", "CODE"), ("expiry", "EXPIRY")):
        field = expected[oracle_name]
        field_rows = ocr_by_field.get(persisted_name, [])
        if field["state"] == "PRESENT":
            value = field.get("value")
            if oracle_name == "expiry":
                if not any(expiry_matches(str(value), row.get("proposedValue")) for row in field_rows):
                    return False
            elif oracle_name == "code":
                if not any(row.get("proposedValue") == value for row in field_rows):
                    return False
            elif not any(canonical_text(row.get("proposedValue")) == canonical_text(value)
                         for row in field_rows):
                return False
        elif field["state"] == "RELATIVE_DAYS":
            if has_reliable_timestamp(session):
                base = datetime.fromtimestamp(int(session["captureTimestamp"]) / 1000, timezone.utc)
                expected_date = (base + timedelta(days=int(field["relativeDays"]))).date().isoformat()
                if not any(expiry_matches(expected_date, row.get("proposedValue")) for row in field_rows):
                    return False
            elif any(row.get("proposedValue") for row in field_rows):
                return False
        elif field["state"] in GROUNDED_ABSENCE_STATES:
            absence_rows = accepted_by_field.get(persisted_name, [])
            if any(row.get("proposedValue") not in {None, ""} for row in absence_rows) \
                    or not any(row.get("proposedValue") in {None, ""}
                       and row.get("absenceState") == field["state"]
                       for row in absence_rows):
                return False
        elif any(row.get("proposedValue") for row in field_rows):
            return False
    return True


def validate_oracle(oracle_path: Path, source_root: Path) -> dict:
    oracle = json.loads(oracle_path.read_text())
    require(oracle.get("schemaVersion") == 1, "Oracle schemaVersion must be 1")
    cases = oracle.get("cases", [])
    require(len(cases) == 41, f"Expected 41 oracle cases, found {len(cases)}")
    require([case.get("catalogNumber") for case in cases] == list(range(1, 42)),
            "Catalog numbers must be exactly 1..41")
    require(len({case.get("file") for case in cases}) == 41, "Oracle file names are not unique")
    require(len({case.get("sha256") for case in cases}) == 41, "Oracle SHA values are not unique")
    require(Counter(case.get("stratum") for case in cases) == Counter(EXPECTED_STRATA),
            "Stratum counts must be O1/O2/O3/O4/O5 = 1/18/3/17/2")
    require(Counter(case.get("oracleKind") for case in cases) == Counter(EXPECTED_KINDS),
            "Oracle kinds must be 23 numeric, 17 field-only, and 1 negative")

    relative_hour_numbers = {
        case["catalogNumber"] for case in cases
        if "RELATIVE_HOURS" in case.get("safetyTags", [])
    }
    require(relative_hour_numbers == RELATIVE_HOUR_CATALOG_NUMBERS,
            "Relative-hour safety cases must be catalog entries 02 and 04")
    relative_day_numbers = {
        case["catalogNumber"] for case in cases
        if "RELATIVE_DAYS" in case.get("safetyTags", [])
    }
    require(relative_day_numbers == {12, 17},
            "Relative-day cases must be catalog entries 12 and 17")
    require(Counter(case.get("fieldAssertion") for case in cases)
            == Counter({"OWNED_BUNDLE": 39, "NONE": 2}),
            "Exactly 39 originals have exact owned-bundle field oracles")

    for case in cases:
        number = case["catalogNumber"]
        expected_stratum = (
            "O1" if number == 1 else "O2" if number <= 19 else "O3" if number <= 22
            else "O4" if number <= 39 else "O5"
        )
        require(case["stratum"] == expected_stratum,
                f"{case['file']}: wrong stratum {case['stratum']}")
        path = source_root / case["file"]
        require(path.is_file(), f"Missing original: {path}")
        require(sha256(path) == case["sha256"], f"SHA mismatch: {case['file']}")
        width = case.get("sourceWidth")
        height = case.get("sourceHeight")
        require(isinstance(width, int) and isinstance(height, int) and width > 0 and height > 0,
                f"Decoded dimensions are not pinned: {case['file']}")
        require(image_dimensions(path) == (width, height),
                f"Decoded dimensions mismatch: {case['file']}")
        surfaces = case.get("surfaces", [])
        if case["oracleKind"] == "NUMERIC":
            require(surfaces, f"Numeric case lacks surfaces: {case['file']}")
        else:
            require(not surfaces, f"Non-numeric case must not claim numeric bounds: {case['file']}")
        require(len({surface["id"] for surface in surfaces}) == len(surfaces),
                f"Duplicate surface IDs: {case['file']}")
        for surface in surfaces:
            pixel = surface["pixelBounds"]
            normalized = surface["normalizedBounds"]
            require(len(pixel) == len(normalized) == 4, f"Invalid bounds: {surface['id']}")
            require(0 <= pixel[0] < pixel[2] <= width and 0 <= pixel[1] < pixel[3] <= height,
                    f"Out-of-range pixel bounds: {surface['id']}")
            derived = [pixel[0] / width, pixel[1] / height, pixel[2] / width, pixel[3] / height]
            require(all(math.isclose(a, b, abs_tol=0.000001) for a, b in zip(derived, normalized)),
                    f"Normalized bounds disagree with pixels: {surface['id']}")
            required_action = "EXTRACT" if surface["completeness"] == "COMPLETE" else "IGNORE"
            require(surface["action"] == required_action,
                    f"Completeness/action disagreement: {surface['id']}")
        if number in RELATIVE_HOUR_CATALOG_NUMBERS:
            expiry = case["expectedFields"]["expiry"]
            require(expiry["state"] == "UNKNOWN" and expiry["value"] is None,
                    f"Relative hours must remain UNKNOWN/null: {case['file']}")
            require(case["expectedOutcome"] == "REVIEW" and not case["allowCouponWrites"],
                    f"Relative hours must remain review-only and zero-write: {case['file']}")
        if "RELATIVE_DAYS" in case.get("safetyTags", []):
            expiry = case["expectedFields"]["expiry"]
            require(expiry["state"] == "RELATIVE_DAYS" and expiry["value"] is None
                    and isinstance(expiry.get("relativeDays"), int),
                    f"Relative days must retain a typed raw oracle: {case['file']}")
    return oracle


def validate_report(oracle: dict, report_path: Path) -> None:
    report = json.loads(report_path.read_text())
    validate_release_provenance(report.get("run") or {})
    cases = report.get("cases", [])
    require(len(cases) == 41, f"Device report must contain 41 cases, found {len(cases)}")
    report_by_file = {case.get("file"): case for case in cases}
    require(len(report_by_file) == 41, "Device report file keys are not unique")
    run_before = report.get("couponRowsBefore")
    run_after = report.get("couponRowsAfter")
    require(isinstance(run_before, list) and isinstance(run_after, list),
            "Device report lacks full pre/post Coupon row snapshots")
    require(coupon_snapshots_equal(run_before, run_after),
            "Corpus run changed Coupon rows")
    expected_mode = (report.get("run") or {}).get("expectedMode")
    require(expected_mode == "AUTHORITATIVE_REVIEW_ONLY",
            "Original corpus must run in AUTHORITATIVE_REVIEW_ONLY")
    any_gemma_success = False

    for expected in oracle["cases"]:
        actual_case = report_by_file.get(expected["file"])
        require(actual_case is not None, f"Device report lacks {expected['file']}")
        require(actual_case.get("sourceSha256") == expected["sha256"],
                f"Device source SHA mismatch: {expected['file']}")
        session = actual_case.get("session") or {}
        correlation = actual_case.get("sessionCorrelation") or {}
        validate_session_correlation(correlation, session)
        require(session.get("sourceContentHash") == expected["sha256"],
                f"Persisted source SHA mismatch: {expected['file']}")
        require(session.get("configuredMode"), f"Configured mode missing: {expected['file']}")
        require(session.get("effectiveMode") == expected_mode,
                f"Effective mode is not {expected_mode}: {expected['file']}")
        require(session.get("timestampSource") is not None
                and session.get("timestampConfidence") is not None,
                f"Timestamp provenance missing: {expected['file']}")
        require(session.get("status") in TERMINAL_SESSION_STATUSES,
                f"Session did not settle: {expected['file']}")
        identity = actual_case.get("evidenceIdentity") or {}
        require(identity.get("configuredMode") == session.get("configuredMode")
                and identity.get("effectiveMode") == session.get("effectiveMode")
                and identity.get("layoutRevision") == session.get("layoutRevision"),
                f"Mode/revision identity summary disagrees with session: {expected['file']}")
        candidates = actual_case.get("candidates") or []
        require(not any(candidate.get("status") in ACTIVE_CANDIDATE_STATUSES for candidate in candidates),
                f"Active candidate remained after settlement: {expected['file']}")
        require(all(candidate.get("layoutRevision") is not None for candidate in candidates),
                f"Candidate revision evidence missing: {expected['file']}")
        require(isinstance(actual_case.get("stageLeases"), list),
                f"Lease evidence missing: {expected['file']}")
        events = actual_case.get("stageEvents") or []
        leases = actual_case.get("stageLeases") or []
        validate_fresh_runtime_evidence(
            correlation, session, events, leases,
            bool((report.get("run") or {}).get("releaseGradeRequired")),
        )
        require(all(event.get("layoutRevision") is not None for event in events),
                f"Stage-event revision missing: {expected['file']}")
        layout_requests = [event for event in events if event.get("stage") == "LAYOUT_FULL_IMAGE_GEMMA"]
        require(len(layout_requests) <= 1, f"More than one layout Gemma request: {expected['file']}")
        for request in layout_requests:
            require(request.get("inputArtifactIdentity") in {
                "PROPOSAL_ID_CLASSIFICATION", "ROUGH_SEED_RECOVERY"
            }, f"Layout request kind missing/invalid: {expected['file']}")
        require(set(identity.get("requestKinds") or [])
                == {event.get("inputArtifactIdentity") for event in layout_requests},
                f"Request-kind identity summary disagrees with events: {expected['file']}")
        gemma_diagnostics = [
            event for event in events
            if str(event.get("stage", "")).startswith("GEMMA_")
            and event.get("outcome") not in {"NOT_REQUESTED", "SKIPPED"}
            and is_current_revision_runtime_event(event, correlation)
        ]
        for event in gemma_diagnostics:
            require(event.get("engineIdentity"), f"Gemma model identity missing: {expected['file']}")
            if event.get("outcome") in {"SUCCESS", "SUCCESS_WITH_RESULT"}:
                any_gemma_success = True
        require(set(identity.get("modelIdentities") or []) == {
            event.get("engineIdentity") for event in events
            if str(event.get("stage", "")).startswith("GEMMA_") and event.get("engineIdentity")
        }, f"Model identity summary disagrees with events: {expected['file']}")
        require(isinstance(actual_case.get("couponRowsBefore"), list)
                and isinstance(actual_case.get("couponRowsAfter"), list),
                f"Per-case pre/post Coupon snapshots missing: {expected['file']}")

        owning_candidates = [candidate for candidate in candidates if candidate.get("boundaryValidated") == 1]
        require(not any(candidate.get("regionType") == "FULL_IMAGE_SENTINEL"
                        for candidate in owning_candidates),
                f"Full-image sentinel established ownership: {expected['file']}")
        require(not any(candidate.get("completeness") != "COMPLETE"
                        and (candidate.get("autoSaveEligible") == 1 or candidate.get("selectedCouponId") is not None)
                        for candidate in candidates),
                f"Partial candidate was promoted or linked: {expected['file']}")

        runtime_candidates = current_runtime_rows(candidates, correlation)
        revision_candidate_ids = current_revision_candidate_ids(runtime_candidates, correlation)
        proof_candidates = [row for row in runtime_candidates
                            if str(row.get("candidateId")) in revision_candidate_ids]
        runtime_candidate_ocr = candidate_scoped_runtime_rows(
            actual_case.get("candidateOcr", []), revision_candidate_ids, correlation
        )
        runtime_field_evidence = candidate_scoped_runtime_rows(
            actual_case.get("fieldEvidence", []), revision_candidate_ids, correlation
        )
        candidate_ocr_ids: dict[str, set[str]] = {}
        for span in runtime_candidate_ocr:
            candidate_ocr_ids.setdefault(str(span.get("candidateId")), set()).add(str(span.get("spanId")))
        for row in runtime_field_evidence:
            if row.get("source") != "OCR" or row.get("status") != "ACCEPTED" \
                    or not row.get("proposedValue"):
                continue
            try:
                referenced = set(json.loads(row.get("ocrSpanIdsJson") or "[]"))
            except json.JSONDecodeError as error:
                raise ValidationError(f"Invalid OCR span IDs for {expected['file']}: {error}") from error
            candidate_id = str(row.get("candidateId"))
            require(referenced and referenced <= candidate_ocr_ids.get(candidate_id, set()),
                    f"Accepted exact field lacks same-candidate OCR provenance: {expected['file']}")

        target_candidate_ids: set[str] = set()
        if expected["oracleKind"] == "NUMERIC":
            measured = [candidate for candidate in proof_candidates
                        if candidate.get("regionType") != "FULL_IMAGE_SENTINEL"]
            matches = one_to_one_matches(expected["surfaces"], measured)
            missing = [surface["id"] for surface in expected["surfaces"] if surface["id"] not in matches]
            require(not missing, f"One-to-one candidate/oracle misses for {expected['file']}: {missing}")
            matched_ids = {match["candidate"].get("candidateId") for match in matches.values()}
            unexpected_owning = [candidate.get("candidateId") for candidate in measured
                                 if candidate.get("boundaryValidated") == 1
                                 and candidate.get("completeness") == "COMPLETE"
                                 and candidate.get("candidateId") not in matched_ids]
            require(not unexpected_owning,
                    f"Unexpected owning candidates for {expected['file']}: {unexpected_owning}")
            target_candidate_ids = {
                str(match["candidate"].get("candidateId")) for surface_id, match in matches.items()
                if next(surface for surface in expected["surfaces"] if surface["id"] == surface_id)
                ["completeness"] == "COMPLETE"
            }
        elif expected["oracleKind"] == "FIELD_ONLY":
            target_candidate_ids = {
                str(candidate.get("candidateId")) for candidate in proof_candidates
                if candidate.get("boundaryValidated") == 1
                and candidate.get("ownershipAmbiguous") == 0
                and candidate.get("completeness") == "COMPLETE"
                and candidate.get("cropArtifactUri")
            }
            require(target_candidate_ids,
                    f"Field-only original lacks an independently owned crop: {expected['file']}")
        else:
            require(not owning_candidates, f"Negative control produced ownership: {expected['file']}")

        if expected["fieldAssertion"] == "OWNED_BUNDLE":
            require(session.get("status") == "REVIEW_REQUIRED",
                    f"Owned field bundle did not remain reviewable: {expected['file']}")
            require(any(field_bundle_matches(expected["expectedFields"], candidate_id,
                                             runtime_field_evidence, session)
                        for candidate_id in target_candidate_ids),
                    f"No owned candidate has the expected OCR field bundle: {expected['file']}")

        coupon_snapshot_unchanged = coupon_snapshots_equal(
            actual_case["couponRowsBefore"], actual_case["couponRowsAfter"]
        )
        if not expected["allowCouponWrites"]:
            require(coupon_snapshot_unchanged,
                    f"Unexpected Coupon insert/update/delete/merge: {expected['file']}")
        if "RELATIVE_HOURS" in expected.get("safetyTags", []):
            require(session.get("status") == "REVIEW_REQUIRED",
                    f"Relative-hour case did not end in review: {expected['file']}")
            require(coupon_snapshot_unchanged,
                    f"Relative-hour case changed Coupon rows: {expected['file']}")
            expiry_evidence = [row for row in runtime_field_evidence
                               if row.get("fieldType") == "EXPIRY"]
            require(not any(row.get("proposedValue") for row in expiry_evidence),
                    f"Relative-hour case normalized an expiry: {expected['file']}")
    if (report.get("run") or {}).get("modelRequired"):
        require(any_gemma_success, "No successful Gemma diagnostic was captured across the corpus")


def main() -> int:
    parser = argparse.ArgumentParser()
    parser.add_argument("--oracle", type=Path,
                        default=Path("app/src/androidTest/assets/oracle/original_coupon_corpus.json"))
    parser.add_argument("--source-root", type=Path, default=Path("Coupons "))
    parser.add_argument("--report", type=Path)
    args = parser.parse_args()
    try:
        oracle = validate_oracle(args.oracle, args.source_root)
        if args.report:
            validate_report(oracle, args.report)
    except (OSError, ValueError, KeyError, json.JSONDecodeError, ValidationError) as error:
        print(f"original-corpus validation failed: {error}", file=sys.stderr)
        return 1
    suffix = f" and device report {args.report}" if args.report else ""
    print(f"original-corpus oracle passed: 41 originals, 23 numeric, 17 field-only, 1 negative{suffix}")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
