#!/usr/bin/env python3
"""Offline checks and SHA inventory after the one-shot R0C bootstrap."""

import argparse
import hashlib
import json
from pathlib import Path

from r0c_bounds import BoundaryError
from r0c_sources import verified_drivers

SERIAL = "ZD2226NNY9"
COUPON_SHA = "dd9c123b984ff7636cfbf48ac1fdc8b6a71633b5d56dbd2f7ee93106d95743d9"


def finalize(root: Path) -> dict[str, object]:
    c1, _ = verified_drivers()
    required = ("admission.ok", "c0.ok", "capture.ok", "baseline.ok", "postcheck.ok",
                "admission.json", "verified-apks.json", "c0.json",
                "bootstrap.json", "after-capture.json", "after-baseline.json")
    if not all((root / name).is_file() for name in required):
        raise BoundaryError("R0C stages incomplete")
    initial, captured, final = (
        c1.load_manifest(root / name)
        for name in ("bootstrap.json", "after-capture.json", "after-baseline.json")
    )
    if (initial["c1ExpectedLastUpdateTime"] != "0" or
            initial["c1ExpectedAppDigest"] != "0" * 64 or
            initial["c1ExpectedAppTableContract"] != "0" * 64):
        raise BoundaryError("bootstrap placeholders changed")
    changed_package = set(c1.PACKAGE_MANIFEST_FIELDS.values())
    changed_app = set(c1.DATABASE_MANIFEST_FIELDS["app"])
    package_delta = {key for key in initial if initial[key] != captured[key]}
    if (not package_delta <= changed_package or
            "c1ExpectedLastUpdateTime" not in package_delta or
            {key for key in captured if captured[key] != final[key]} != changed_app):
        raise BoundaryError("manifest refresh field set mismatch")
    if c1.execute(["--manifest", str(root / "after-baseline.json"),
                   "--selector", "C1-D00", "--validate-only"]) != 0:
        raise BoundaryError("offline D00 validation failed")
    # Host seal is an inventory for an independent Tester, not self-approval.
    inventory = {}
    for path in sorted(root.iterdir()):
        if path.is_file() and not path.is_symlink() and path.name != "r0c-host-seal.json":
            inventory[path.name] = hashlib.sha256(path.read_bytes()).hexdigest()
    seal = {"serial": SERIAL, "coupon_table_sha256": COUPON_SHA,
            "manifest_sha256": c1.manifest_digest(final), "files": inventory}
    with (root / "r0c-host-seal.json").open("x") as handle:
        json.dump(seal, handle, sort_keys=True, indent=2)
        handle.write("\n")
    return seal


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("--root", type=Path, required=True)
    args = parser.parse_args()
    finalize(args.root)
