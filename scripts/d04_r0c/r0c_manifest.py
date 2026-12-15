#!/usr/bin/env python3
"""Construct the closed 21-key manifest after independently verified admission."""

import argparse
import hashlib
import json
from pathlib import Path

from r0c_sources import verified_drivers

FIXED = {
    "c1TargetApkSha256": "18e3e819cff88e3e815c9a2424c7b53fe2a087d5100bb7502df5972721af44c3",
    "c1TestApkSha256": "cf4da4a93badaaa9233f8dcfbeff10b6f8416c93bab7f6de5cd7894d7e53c970",
    "c1TargetSignerSha256": "390cc4dd9ffd7b19777b2b3af1264edd8552fff71bf66256964268ad1757c999",
    "c1TestSignerSha256": "390cc4dd9ffd7b19777b2b3af1264edd8552fff71bf66256964268ad1757c999",
    "c1ExpectedCommit": "f8e6a64279973fb0c18602931a889763450a38f2",
    "c1ExpectedTree": "fa1003eeb39d34405bb2c1e76fffc66ebb5d8c45",
    "c1ExpectedHarnessCommit": "e891a3184b69f00a0c244b46a8908e9283970108",
    "c1ExpectedHarnessTree": "7471564d014e1643f8a64c9861d21505afd44e4b",
    "c1ExpectedPackage": "com.example.coupontracker",
    "c1ExpectedVersionCode": "10129",
    "c1ExpectedVersionName": "1.1.29",
    "c1ExpectedLastUpdateTime": "0",
    "c1ExpectedSerial": "ZD2226NNY9",
    "c1ExpectedModel": "moto g82 5G",
    "c1ExpectedApi": "33",
    "c1ExpectedAppDigest": "0" * 64,
    "c1ExpectedAppTableContract": "0" * 64,
    "c1WorkBaselineAuthority": "POST_BOOTSTRAP_ROW_LOCAL_V1",
}
C0 = {
    "identity_record_sha256": "c1ExpectedIdentityRecordSha256",
    "immutable_prefix": "c1ExpectedImmutableIdentityPrefix",
    "model_stat_sha256": "c1ExpectedModelStatSha256",
}


def compile_manifest(c0: dict[str, object], apk: dict[str, str], output: Path) -> str:
    c1, _ = verified_drivers()
    if set(apk) != {"target_sha256", "test_sha256", "target_signer_sha256", "test_signer_sha256"}:
        raise ValueError("APK evidence fields mismatch")
    for evidence_key, manifest_key in (
        ("target_sha256", "c1TargetApkSha256"),
        ("test_sha256", "c1TestApkSha256"),
        ("target_signer_sha256", "c1TargetSignerSha256"),
        ("test_signer_sha256", "c1TestSignerSha256"),
    ):
        if apk[evidence_key] != FIXED[manifest_key]:
            raise ValueError("APK identity mismatch")
    if c0.get("coupon_rows") != 7 or set(C0) - c0.keys():
        raise ValueError("C0 snapshot incomplete")
    values = dict(FIXED)
    for evidence_key, manifest_key in C0.items():
        values[manifest_key] = c0[evidence_key]
    manifest = {key: values[key] for key in c1.CANONICAL_KEYS}
    with output.open("x", encoding="utf-8") as handle:
        json.dump(manifest, handle, indent=2)
        handle.write("\n")
    if c1.load_manifest(output) != manifest:
        raise ValueError("C1 manifest normalization changed values")
    return hashlib.sha256(output.read_bytes()).hexdigest()


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("--root", type=Path, required=True)
    args = parser.parse_args()
    root = args.root
    if not root.is_dir() or root.is_symlink() or not (root / "admission.ok").is_file() or not (root / "c0.ok").is_file():
        raise ValueError("admission or C0 not sealed")
    sha = compile_manifest(
        json.loads((root / "c0.json").read_text()),
        json.loads((root / "verified-apks.json").read_text()),
        root / "bootstrap.json",
    )
    print(f"bootstrap_sha256={sha}")
