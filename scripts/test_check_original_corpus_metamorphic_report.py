#!/usr/bin/env python3
"""Focused self-tests for candidate-local metamorphic acceptance helpers."""

import unittest
from pathlib import Path

from corpus_acceptance_helpers import EMPTY_SHA256, canonical_json, sha256_bytes
from check_original_corpus_metamorphic_report import (
    one_to_one_surface_candidates,
    surface_bundles,
    validate_run_provenance,
)


def surface(surface_id: str, left: float, right: float) -> dict:
    return {
        "id": surface_id,
        "completeness": "COMPLETE",
        "action": "EXTRACT",
        "normalizedBounds": [left, 0.1, right, 0.5],
    }


def candidate(candidate_id: str, left: float, right: float) -> dict:
    return {
        "candidateId": candidate_id,
        "regionType": "CARD",
        "completeness": "COMPLETE",
        "normalizedLeft": left,
        "normalizedTop": 0.1,
        "normalizedRight": right,
        "normalizedBottom": 0.5,
    }


def bundle(candidate_id: str, value: str) -> dict:
    return {
        "candidateId": candidate_id,
        "acceptedFieldEvidence": [{
            "candidateId": candidate_id,
            "fieldType": "CODE",
            "proposedValue": value,
            "absenceState": None,
            "source": "OCR",
            "status": "ACCEPTED",
        }],
    }


class SurfaceCandidateMatchingTest(unittest.TestCase):
    def test_one_candidate_cannot_satisfy_two_surfaces(self) -> None:
        surfaces = [surface("left", 0.1, 0.4), surface("right", 0.2, 0.5)]
        matches = one_to_one_surface_candidates(surfaces, [candidate("only", 0.1, 0.5)])

        self.assertEqual(1, len(matches))
        self.assertEqual({"only"}, set(matches.values()))

    def test_surface_identity_detects_bundle_swap_hidden_by_global_flattening(self) -> None:
        expected = {"surfaces": [surface("left", 0.1, 0.4), surface("right", 0.6, 0.9)]}
        candidates = [candidate("c-left", 0.1, 0.4), candidate("c-right", 0.6, 0.9)]
        baseline = {
            "candidates": candidates,
            "currentBundles": [bundle("c-left", "LEFT"), bundle("c-right", "RIGHT")],
        }
        swapped = {
            "candidates": candidates,
            "currentBundles": [bundle("c-left", "RIGHT"), bundle("c-right", "LEFT")],
        }

        baseline_by_surface = surface_bundles(baseline, expected)
        swapped_by_surface = surface_bundles(swapped, expected)

        self.assertEqual(
            {item for values in baseline_by_surface.values() for item in values},
            {item for values in swapped_by_surface.values() for item in values},
        )
        self.assertNotEqual(baseline_by_surface, swapped_by_surface)

    def test_superseded_candidate_is_not_used_as_current_surface_bundle(self) -> None:
        expected = {"surfaces": [surface("target", 0.1, 0.4)]}
        case = {
            "candidates": [
                candidate("old", 0.1, 0.4),
                candidate("current", 0.6, 0.9),
            ],
            "currentBundles": [bundle("current", "CURRENT")],
        }

        self.assertEqual({}, surface_bundles(case, expected))


class RunProvenanceTest(unittest.TestCase):
    def valid_run(self) -> dict:
        manifest_sha = sha256_bytes(canonical_json([]))
        worktree = {
            "branch": "feature/test",
            "head": "a" * 40,
            "dirty": False,
            "releaseGradeEligible": True,
            "trackedDiffBytes": 0,
            "trackedDiffSha256": EMPTY_SHA256,
            "untrackedManifest": [],
            "untrackedManifestSha256": manifest_sha,
            "testedTreeSha256": sha256_bytes(canonical_json({
                "head": "a" * 40,
                "trackedDiffSha256": EMPTY_SHA256,
                "untrackedManifestSha256": manifest_sha,
            })),
        }
        return {
            "branch": worktree["branch"],
            "head": worktree["head"],
            "deviceSerial": "device-1",
            "deviceModel": "Moto",
            "deviceApi": "35",
            "expectedMode": "AUTHORITATIVE_REVIEW_ONLY",
            "mainApk": "app.apk",
            "mainApkSha256": "b" * 64,
            "installedMainApkSha256": "b" * 64,
            "testApk": "test.apk",
            "testApkSha256": "c" * 64,
            "installedTestApkSha256": "c" * 64,
            "installedPackageName": "com.example.coupontracker",
            "installedTestPackageName": "com.example.coupontracker.test",
            "versionName": "1.0",
            "versionCode": "1",
            "installedAt": "now",
            "worktree": worktree,
            "apkBuiltFromTestedTreeSha256": worktree["testedTreeSha256"],
            "releaseGradeRequired": True,
        }

    def test_complete_provenance_passes(self) -> None:
        validate_run_provenance(self.valid_run())

    def test_missing_device_or_invalid_apk_hash_fails(self) -> None:
        for mutation in ({"deviceModel": ""}, {"mainApkSha256": "short"}):
            run = self.valid_run() | mutation
            with self.subTest(mutation=mutation), self.assertRaises(AssertionError):
                validate_run_provenance(run)


class MetamorphicRunnerWiringTest(unittest.TestCase):
    def test_session_correlation_persists_selected_layout_revision(self) -> None:
        runner = Path(__file__).with_name("run_original_corpus_metamorphic.sh").read_text()

        self.assertIn(
            'SELECT layoutRevision FROM coupon_processing_sessions WHERE sessionId=',
            runner,
        )
        self.assertIn('--argjson layoutRevision "${selected_layout_revision}"', runner)
        self.assertIn('layoutRevision:$layoutRevision,uploadStartedAt:$uploadStartedAt', runner)


if __name__ == "__main__":
    unittest.main()
