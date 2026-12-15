#!/usr/bin/env python3
"""Focused self-tests for original-corpus acceptance helpers."""

import unittest
from pathlib import Path

from check_original_coupon_corpus import (
    coupon_snapshots_equal,
    field_bundle_matches,
    has_reliable_timestamp,
)


class CouponSnapshotTest(unittest.TestCase):
    def test_row_and_key_order_do_not_change_snapshot(self) -> None:
        before = [{"id": 1, "store": "A"}, {"id": 2, "store": "B"}]
        after = [{"store": "B", "id": 2}, {"store": "A", "id": 1}]

        self.assertTrue(coupon_snapshots_equal(before, after))

    def test_same_count_update_is_detected(self) -> None:
        before = [{"id": 1, "store": "A", "code": "ONE"}]
        after = [{"id": 1, "store": "A", "code": "TWO"}]

        self.assertFalse(coupon_snapshots_equal(before, after))

    def test_insert_delete_and_merge_are_detected(self) -> None:
        baseline = [{"id": 1, "store": "A"}, {"id": 2, "store": "B"}]
        mutations = {
            "insert": baseline + [{"id": 3, "store": "C"}],
            "delete": [baseline[0]],
            "merge": [{"id": 1, "store": "A / B"}],
        }

        for mutation, rows in mutations.items():
            with self.subTest(mutation=mutation):
                self.assertFalse(coupon_snapshots_equal(baseline, rows))


class ReliableTimestampTest(unittest.TestCase):
    def session(self, source: str, confidence: object, capture: object = 1) -> dict:
        return {
            "timestampSource": source,
            "timestampConfidence": confidence,
            "captureTimestamp": capture,
        }

    def test_production_sources_are_accepted_at_threshold(self) -> None:
        self.assertTrue(has_reliable_timestamp(self.session("EXIF_HIGH", 0.7)))
        self.assertTrue(has_reliable_timestamp(self.session("MEDIASTORE_MEDIUM", "0.7")))

    def test_weak_or_unaccepted_timestamp_is_rejected(self) -> None:
        sessions = [
            self.session("EXIF_HIGH", 0.6999),
            self.session("MEDIASTORE_MEDIUM", 0.69),
            self.session("FILESYSTEM_LOW", 1.0),
            self.session("IMPORT_TIME_LOW", 1.0),
            self.session("EXIF_HIGH", 1.0, None),
            self.session("EXIF_HIGH", "invalid"),
        ]

        for session in sessions:
            with self.subTest(session=session):
                self.assertFalse(has_reliable_timestamp(session))


class TypedAbsenceTest(unittest.TestCase):
    EXPECTED = {
        "store": {"state": "UNKNOWN", "value": None},
        "offer": {"state": "UNKNOWN", "value": None},
        "code": {"state": "NOT_VISIBLE", "value": None},
        "expiry": {"state": "UNKNOWN", "value": None},
    }

    @staticmethod
    def evidence(absence: str) -> list[dict]:
        return [{
            "candidateId": "candidate-1",
            "fieldType": "CODE",
            "proposedValue": None,
            "absenceState": absence,
            "source": "VLM_VISUAL_STATE",
            "status": "ACCEPTED",
        }]

    def test_matching_typed_absence_passes(self) -> None:
        self.assertTrue(field_bundle_matches(
            self.EXPECTED, "candidate-1", self.evidence("NOT_VISIBLE"), {}
        ))

    def test_missing_typed_absence_fails(self) -> None:
        self.assertFalse(field_bundle_matches(self.EXPECTED, "candidate-1", [], {}))

    def test_wrong_typed_absence_fails(self) -> None:
        self.assertFalse(field_bundle_matches(
            self.EXPECTED, "candidate-1", self.evidence("NO_CODE_NEEDED"), {}
        ))


class ProductionUploadRunnerTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls) -> None:
        cls.runner = (Path(__file__).resolve().parent / "run_original_coupon_corpus.sh").read_text()

    def test_stages_hash_verified_fixture_in_production_file_provider(self) -> None:
        self.assertIn('TARGET_AUTHORITY="${TARGET_PACKAGE}.fileprovider"', self.runner)
        self.assertIn(
            "run-as ${TARGET_PACKAGE} mkdir -p 'files/${TARGET_FIXTURE_DIRECTORY}'",
            self.runner,
        )
        self.assertIn('run-as ${TARGET_PACKAGE} sha256sum', self.runner)
        self.assertIn(
            'content://${TARGET_AUTHORITY}/files/${TARGET_FIXTURE_DIRECTORY}/${file}',
            self.runner,
        )

    def test_launches_real_production_share_entrypoint(self) -> None:
        self.assertIn('android.intent.action.SEND', self.runner)
        self.assertIn('${TARGET_PACKAGE}/${TARGET_ACTIVITY}', self.runner)
        self.assertIn("testApkRequired:false", self.runner)

    def test_has_no_test_apk_or_temporary_receiver_dependency(self) -> None:
        forbidden = (
            "assembleDebugAndroidTest",
            "TEST_PACKAGE",
            "TEST_RECEIVER",
            "TEST_ACTION",
            "TEST_AUTHORITY",
            "am instrument",
            "TemporaryCorpusUiFeederTest",
            "am broadcast",
            '"testApk":',
            '"installedTest',
        )
        for token in forbidden:
            with self.subTest(token=token):
                self.assertNotIn(token, self.runner)


if __name__ == "__main__":
    unittest.main()
