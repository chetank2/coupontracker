import hashlib
import unittest

from r0c_c0 import parse, parse_anchored

COUPON = "dd9c123b984ff7636cfbf48ac1fdc8b6a71633b5d56dbd2f7ee93106d95743d9"
H64 = "a" * 64
H16 = "b" * 16
NONCE = "0123456789abcdef0123456789abcdef"


def sample(paired=True):
    lines = [
        "row=D01 kind=PACKAGE package=com.example.coupontracker uid=123 firstInstall=1700000000000 lastUpdate=1700000000001 versionName=1.1.29 versionCode=10129",
        f"row=D01 kind=MODEL marker=true roles={3 if paired else 1} statDigest=PLACEHOLDER",
        f"row=D01 kind=ROLE role=MAIN basename=gemma-3-vision.task bytes=100 modified=1700000000002 stat={H16}",
    ]
    if paired:
        lines += [
            f"row=D01 kind=ROLE role=ENCODER basename=gemma-3-vision-encoder.task bytes=10 modified=1700000000003 stat={H16}",
            f"row=D01 kind=ROLE role=ADAPTER basename=gemma-3-vision-adapter.task bytes=11 modified=1700000000004 stat={H16}",
        ]
    role_material = "|".join(
        f"{role}:{name}:{size}:{modified}:{H16}"
        for role, name, size, modified in (
            [("MAIN", "gemma-3-vision.task", 100, 1700000000002)] +
            ([("ENCODER", "gemma-3-vision-encoder.task", 10, 1700000000003),
              ("ADAPTER", "gemma-3-vision-adapter.task", 11, 1700000000004)] if paired else [])
        )
    )
    lines[1] = lines[1].replace("PLACEHOLDER", hashlib.sha256(role_material.encode()).hexdigest()[:16])
    lines += [
        f"row=D01 kind=IDENTITY state=READY immutable={H16} record={H64}",
        "row=D01 kind=IDENTITY_RECORD schema=1 modelVersion=gemma-3n-e2b-it-int4-litert-preview source=LEGACY_BACKFILL assurance=OBSERVED_ONLY generation=bbbbbbbbbbbbbbbb aggregate=bbbbbbbbbbbbbbbb",
    ]
    for role, name, size in (
        ("MAIN", "gemma-3-vision.task", 100),
        ("ENCODER", "gemma-3-vision-encoder.task", 10),
        ("ADAPTER", "gemma-3-vision-adapter.task", 11),
    ):
        present = paired or role == "MAIN"
        lines.append(
            f"row=D01 kind=IDENTITY_COMPONENT role={role} presence={'PRESENT' if present else 'ABSENT'} "
            f"basename={name if present else 'ABSENT'} bytes={size if present else 0} "
            f"assurance={'OBSERVED_ONLY' if present else 'ABSENT'} digest={H16 if present else 'ABSENT'}"
        )
    lines += [f"row=D01 kind=TABLE table=coupons rows=7 digest={COUPON}",
              f"row=D01 kind=BUSINESS tables=1 digest={H64}"]
    return "\n".join(f"10-07 12:00:00.000 123 123 I CT_C0_IDENTITY: {line}" for line in lines)


def anchored(paired=True):
    messages = [line.split("CT_C0_IDENTITY: ", 1)[1] for line in sample(paired).splitlines()]
    output = [f"1791374400.001 shell 50 50 I CT_R0C_ANCHOR: BEGIN:{NONCE}"]
    output += [
        f"1791374400.{index + 2:03d} 123 456 456 I CT_C0_IDENTITY: {message}"
        for index, message in enumerate(messages)
    ]
    output.append(f"1791374401.001 shell 51 51 I CT_R0C_ANCHOR: END:{NONCE}")
    return "\n".join(output)


class C0ParserTest(unittest.TestCase):
    def test_anchored_uid_pid_and_window(self):
        self.assertEqual(parse_anchored(anchored(), NONCE, 123)["c0_pid"], 456)
        bad = [
            anchored().splitlines()[1] + "\n" + anchored(),
            anchored().replace(f"BEGIN:{NONCE}", "BEGIN:" + "f" * 32),
            anchored().replace(" 123 456 456 I CT_C0_IDENTITY", " 124 456 456 I CT_C0_IDENTITY", 1),
            anchored().replace(" 123 456 456 I CT_C0_IDENTITY", " 123 457 456 I CT_C0_IDENTITY", 1),
            anchored() + "\n1791374402.000 123 456 456 I CT_C0_IDENTITY: row=D01 kind=OTHER",
            anchored().replace(f"END:{NONCE}", f"BEGIN:{NONCE}"),
            anchored().rsplit("\n", 1)[0],
            anchored().replace("shell 50", "123 50"),
            anchored().replace("1791374400.002", "1791374399.002", 1),
        ]
        for case in bad:
            with self.subTest(case=case[-120:]), self.assertRaises(ValueError):
                parse_anchored(case, NONCE, 123)

    def test_digest_sorted_by_role(self):
        actual = parse(sample())
        material = (
            "ADAPTER|PRESENT|gemma-3-vision-adapter.task|11|1700000000004\n"
            "ENCODER|PRESENT|gemma-3-vision-encoder.task|10|1700000000003\n"
            "MAIN|PRESENT|gemma-3-vision.task|100|1700000000002\n"
        )
        self.assertEqual(actual["model_stat_sha256"], hashlib.sha256(material.encode()).hexdigest())

    def test_absent_roles(self):
        actual = parse(sample(False))
        material = (
            "ADAPTER|ABSENT||-1|-1\n"
            "ENCODER|ABSENT||-1|-1\n"
            "MAIN|PRESENT|gemma-3-vision.task|100|1700000000002\n"
        )
        self.assertEqual(actual["model_stat_sha256"], hashlib.sha256(material.encode()).hexdigest())

    def test_rejects_stale_duplicate_wrong_path_seconds_and_digest(self):
        good = sample()
        bad = [
            good + "\n" + good,
            good.replace("gemma-3-vision.task", "other.task"),
            good.replace("modified=1700000000002", "modified=1700000000"),
            good.replace("role=MAIN", "role=ADAPTER", 1),
            good.replace("bytes=100", "bytes=101", 1),
            good.replace(COUPON, "not-a-digest"),
            good.replace("kind=BUSINESS", "kind=OTHER"),
        ]
        for case in bad:
            with self.subTest(case=case[:80]), self.assertRaises(ValueError):
                parse(case)

    def test_rejects_malformed_identity_record_body(self):
        good = sample()
        record = next(line for line in good.splitlines() if "kind=IDENTITY_RECORD" in line)
        bad = (
            "row=D01 kind=IDENTITY_RECORD garbage",
            "row=D01 kind=IDENTITY_RECORD schema=1 modelVersion=gemma-3n-e2b-it-int4-litert-preview source=LEGACY_BACKFILL assurance=OBSERVED_ONLY generation=bbbbbbbbbbbbbbbb",
            "row=D01 kind=IDENTITY_RECORD schema=1 modelVersion=gemma-3n-e2b-it-int4-litert-preview source=LEGACY_BACKFILL assurance=OBSERVED_ONLY generation=bbbbbbbbbbbbbbbb aggregate=bbbbbbbbbbbbbbbb extra=true",
            "row=D01 kind=IDENTITY_RECORD schema=1 modelVersion=gemma-3n-e2b-it-int4-litert-preview source=LEGACY_BACKFILL assurance=OBSERVED_ONLY generation=not-a-digest aggregate=bbbbbbbbbbbbbbbb",
            "row=D01 kind=IDENTITY_RECORD schema=2 modelVersion=gemma-3n-e2b-it-int4-litert-preview source=LEGACY_BACKFILL assurance=OBSERVED_ONLY generation=bbbbbbbbbbbbbbbb aggregate=bbbbbbbbbbbbbbbb",
            "row=D01 kind=IDENTITY_RECORD schema=1 modelVersion=other source=LEGACY_BACKFILL assurance=OBSERVED_ONLY generation=bbbbbbbbbbbbbbbb aggregate=bbbbbbbbbbbbbbbb",
            "row=D01 kind=IDENTITY_RECORD schema=1 modelVersion=gemma-3n-e2b-it-int4-litert-preview source=UNKNOWN assurance=OBSERVED_ONLY generation=bbbbbbbbbbbbbbbb aggregate=bbbbbbbbbbbbbbbb",
        )
        for body in bad:
            with self.subTest(body=body), self.assertRaises(ValueError):
                parse(good.replace(record, record.split("CT_C0_IDENTITY: ")[0] + "CT_C0_IDENTITY: " + body))


if __name__ == "__main__":
    unittest.main()
