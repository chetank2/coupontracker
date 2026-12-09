#!/usr/bin/env python3
"""Focused tests for exact-tree and session-correlation acceptance helpers."""

import subprocess
import tempfile
import unittest
from pathlib import Path

from corpus_acceptance_helpers import (
    canonical_json,
    capture_worktree,
    candidate_scoped_runtime_rows,
    choose_correlated_session,
    current_revision_bundles,
    current_revision_candidate_ids,
    has_fresh_runtime_evidence,
    is_current_revision_runtime_event,
    sha256_bytes,
    validate_fresh_runtime_evidence,
    validate_release_provenance,
    validate_session_correlation,
)


class WorktreeIdentityTest(unittest.TestCase):
    def test_dirty_identity_is_deterministic_and_content_sensitive(self) -> None:
        with tempfile.TemporaryDirectory() as directory:
            repo = Path(directory)
            subprocess.run(["git", "init", "-q", repo], check=True)
            subprocess.run(["git", "-C", repo, "config", "user.email", "test@example.com"], check=True)
            subprocess.run(["git", "-C", repo, "config", "user.name", "Test"], check=True)
            (repo / "tracked.txt").write_text("base\n")
            subprocess.run(["git", "-C", repo, "add", "tracked.txt"], check=True)
            subprocess.run(["git", "-C", repo, "commit", "-qm", "base"], check=True)
            clean = capture_worktree(repo)
            self.assertFalse(clean["dirty"])
            self.assertTrue(clean["releaseGradeEligible"])

            (repo / "tracked.txt").write_text("changed\n")
            (repo / "untracked.txt").write_text("one\n")
            first = capture_worktree(repo)
            second = capture_worktree(repo)
            self.assertEqual(first, second)
            self.assertTrue(first["dirty"])
            self.assertFalse(first["releaseGradeEligible"])

            (repo / "untracked.txt").write_text("two\n")
            self.assertNotEqual(first["testedTreeSha256"], capture_worktree(repo)["testedTreeSha256"])


class ReleaseProvenanceTest(unittest.TestCase):
    def report(self, test_apk_required: bool) -> dict:
        empty_manifest: list[dict] = []
        worktree = {
            "branch": "feature",
            "head": "a" * 40,
            "dirty": False,
            "releaseGradeEligible": True,
            "trackedDiffBytes": 0,
            "trackedDiffSha256": "b" * 64,
            "untrackedManifest": empty_manifest,
            "untrackedManifestSha256": sha256_bytes(canonical_json(empty_manifest)),
        }
        worktree["testedTreeSha256"] = sha256_bytes(canonical_json({
            "head": worktree["head"],
            "trackedDiffSha256": worktree["trackedDiffSha256"],
            "untrackedManifestSha256": worktree["untrackedManifestSha256"],
        }))
        report = {
            "branch": worktree["branch"],
            "head": worktree["head"],
            "deviceSerial": "device",
            "deviceModel": "model",
            "deviceApi": "35",
            "mainApk": "app-debug.apk",
            "mainApkSha256": "c" * 64,
            "installedMainApkSha256": "c" * 64,
            "installedPackageName": "com.example.coupontracker",
            "versionName": "1",
            "versionCode": "1",
            "installedAt": "1",
            "expectedMode": "AUTHORITATIVE_REVIEW_ONLY",
            "testApkRequired": test_apk_required,
            "worktree": worktree,
            "apkBuiltFromTestedTreeSha256": worktree["testedTreeSha256"],
            "releaseGradeRequired": True,
        }
        if test_apk_required:
            report.update({
                "testApk": "app-debug-androidTest.apk",
                "testApkSha256": "d" * 64,
                "installedTestApkSha256": "d" * 64,
                "installedTestPackageName": "com.example.coupontracker.test",
            })
        return report

    def test_production_file_provider_run_does_not_require_test_apk(self) -> None:
        validate_release_provenance(self.report(test_apk_required=False))

    def test_instrumented_run_still_requires_matching_test_apk(self) -> None:
        report = self.report(test_apk_required=True)
        validate_release_provenance(report)
        report["installedTestApkSha256"] = "e" * 64
        with self.assertRaisesRegex(AssertionError, "Installed test package"):
            validate_release_provenance(report)

    def test_production_only_run_rejects_stale_test_identity(self) -> None:
        report = self.report(test_apk_required=False)
        report["testApk"] = "stale.apk"
        with self.assertRaisesRegex(AssertionError, "must not report test APK"):
            validate_release_provenance(report)


class SessionCorrelationTest(unittest.TestCase):
    HASH = "hash"
    PIPELINE = "candidate-v3"
    MODE = "AUTHORITATIVE_REVIEW_ONLY"

    def row(self, session_id: str, status: str, updated: int = 1, **overrides: object) -> dict:
        return {
            "sessionId": session_id,
            "sourceContentHash": overrides.get("sourceContentHash", self.HASH),
            "pipelineVersion": overrides.get("pipelineVersion", self.PIPELINE),
            "effectiveMode": overrides.get("effectiveMode", self.MODE),
            "status": status,
            "layoutRevision": overrides.get("layoutRevision", 2),
            "createdAt": overrides.get("createdAt", updated),
            "updatedAt": updated,
        }

    def test_reuses_latest_non_completed_matching_session(self) -> None:
        before = [self.row("older", "FAILED", 2), self.row("latest", "REVIEW_REQUIRED", 3)]
        after = [self.row("older", "FAILED", 2), self.row("latest", "COMPLETED", 4)]
        self.assertEqual(
            ("latest", True),
            choose_correlated_session(before, after, self.HASH, self.PIPELINE, self.MODE),
        )

    def test_stale_completed_or_wrong_identity_does_not_correlate(self) -> None:
        stale = self.row("stale", "COMPLETED", 5)
        wrong_mode = self.row("wrong", "REVIEW_REQUIRED", 6, effectiveMode="SHADOW")
        self.assertIsNone(choose_correlated_session(
            [stale], [stale, wrong_mode], self.HASH, self.PIPELINE, self.MODE
        ))

    def test_new_matching_session_is_selected_after_stale_completed_session(self) -> None:
        stale = self.row("stale", "COMPLETED", 5)
        created = self.row("new", "ACCEPTED", 6)
        self.assertEqual(
            ("new", False),
            choose_correlated_session([stale], [stale, created], self.HASH, self.PIPELINE, self.MODE),
        )

    def test_reported_reuse_must_match_selected_session(self) -> None:
        reusable = self.row("reuse", "REVIEW_REQUIRED", 3)
        settled = self.row("reuse", "COMPLETED", 4)
        validate_session_correlation({
            "matchingSessionsBefore": [reusable],
            "selectedSessionId": "reuse",
            "reused": True,
            "layoutRevision": settled.get("layoutRevision"),
        }, settled)
        with self.assertRaises(AssertionError):
            validate_session_correlation({
                "matchingSessionsBefore": [reusable],
                "selectedSessionId": "unrelated",
                "reused": False,
                "layoutRevision": settled.get("layoutRevision"),
            }, settled)


class FreshRuntimeEvidenceTest(unittest.TestCase):
    def session(self, created: int = 100, revision: int = 2) -> dict:
        return {"sessionId": "selected", "createdAt": created, "layoutRevision": revision}

    def correlation(self, reused: bool, upload: int = 200) -> dict:
        return {
            "selectedSessionId": "selected",
            "layoutRevision": 2,
            "reused": reused,
            "uploadStartedAt": upload,
        }

    def test_old_reused_terminal_session_is_not_fresh(self) -> None:
        events = [{"sessionId": "selected", "layoutRevision": 2, "startedAt": 150}]
        correlation = self.correlation(True) | {"freshRuntimeEvidence": False}
        self.assertFalse(has_fresh_runtime_evidence(correlation, self.session(), events, []))
        with self.assertRaises(AssertionError):
            validate_fresh_runtime_evidence(
                correlation, self.session(), events, [], release_grade_required=True
            )

    def test_reused_session_with_current_revision_retry_is_fresh(self) -> None:
        events = [{"sessionId": "selected", "layoutRevision": 2, "startedAt": 201}]
        correlation = self.correlation(True) | {"freshRuntimeEvidence": True}
        self.assertTrue(has_fresh_runtime_evidence(correlation, self.session(), events, []))
        validate_fresh_runtime_evidence(
            correlation, self.session(), events, [], release_grade_required=True
        )

    def test_new_session_created_after_upload_is_fresh(self) -> None:
        self.assertTrue(has_fresh_runtime_evidence(
            self.correlation(False), self.session(created=201), [], []
        ))

    def test_unrelated_later_event_is_not_fresh(self) -> None:
        events = [{"sessionId": "other", "layoutRevision": 2, "startedAt": 250}]
        self.assertFalse(has_fresh_runtime_evidence(
            self.correlation(True), self.session(), events, []
        ))


class CurrentRevisionProofTest(unittest.TestCase):
    CORRELATION = {
        "selectedSessionId": "selected",
        "layoutRevision": 3,
        "reused": True,
        "uploadStartedAt": 200,
    }

    def test_wrong_revision_candidate_and_bundle_are_rejected(self) -> None:
        candidates = [
            {"candidateId": "wrong", "layoutRevision": 2},
            {"candidateId": "current", "layoutRevision": 3},
        ]
        candidate_ids = current_revision_candidate_ids(candidates, self.CORRELATION)
        self.assertEqual({"current"}, candidate_ids)
        bundles = [
            {"candidateId": "wrong", "layoutRevision": 2},
            {"candidateId": "current", "layoutRevision": 3},
        ]
        self.assertEqual(
            [bundles[1]], current_revision_bundles(bundles, candidate_ids, self.CORRELATION)
        )

    def test_wrong_revision_candidate_ocr_and_field_evidence_are_rejected(self) -> None:
        rows = [
            {"candidateId": "wrong", "createdAt": 250},
            {"candidateId": "current", "createdAt": 250},
            {"candidateId": "current", "createdAt": 150},
        ]
        self.assertEqual(
            [rows[1]],
            candidate_scoped_runtime_rows(rows, {"current"}, self.CORRELATION),
        )

    def test_wrong_revision_gemma_event_is_rejected_and_current_revision_passes(self) -> None:
        wrong = {"sessionId": "selected", "layoutRevision": 2, "startedAt": 250}
        current = {"sessionId": "selected", "layoutRevision": 3, "startedAt": 250}
        self.assertFalse(is_current_revision_runtime_event(wrong, self.CORRELATION))
        self.assertTrue(is_current_revision_runtime_event(current, self.CORRELATION))


if __name__ == "__main__":
    unittest.main()
