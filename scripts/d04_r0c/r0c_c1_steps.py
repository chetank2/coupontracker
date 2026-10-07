#!/usr/bin/env python3
"""Once-only C1 capture/baseline calls using the byte-verified committed driver."""

import argparse
import json
import os
from pathlib import Path

from r0c_bounds import BoundaryError, run_one
from r0c_sources import verified_drivers

SERIAL = "ZD2226NNY9"
ADB = "/Users/C/Library/Android/sdk/platform-tools/adb"
COUPON_SHA = "dd9c123b984ff7636cfbf48ac1fdc8b6a71633b5d56dbd2f7ee93106d95743d9"
ALLOWED = {"C1-CAPTURE": (90, "c0.ok"), "C1-BASELINE": (180, "capture.ok")}


def run_step(selector: str, root: Path, manifest_path: Path | None) -> None:
    if selector not in ALLOWED or not root.is_dir() or root.is_symlink():
        raise BoundaryError("unreviewed selector or root")
    c1, _ = verified_drivers()
    timeout, prerequisite = ALLOWED[selector]
    if not (root / prerequisite).is_file():
        raise BoundaryError(f"missing prerequisite: {prerequisite}")
    bootstrap = c1.load_manifest(root / "bootstrap.json")
    if (bootstrap["c1ExpectedLastUpdateTime"] != "0" or
            bootstrap["c1ExpectedAppDigest"] != "0" * 64 or
            bootstrap["c1ExpectedAppTableContract"] != "0" * 64):
        raise BoundaryError("bootstrap placeholders not closed")
    if selector == "C1-CAPTURE":
        if manifest_path is not None:
            raise BoundaryError("capture cannot take manifest")
        manifest = None
    else:
        if manifest_path != root / "after-capture.json":
            raise BoundaryError("baseline manifest path not in packet root")
        manifest = c1.load_manifest(manifest_path)
        if manifest["c1ExpectedSerial"] != SERIAL:
            raise BoundaryError("serial mismatch")
        if manifest["c1ExpectedAppDigest"] != "0" * 64 or manifest["c1ExpectedAppTableContract"] != "0" * 64:
            raise BoundaryError("baseline app fields must remain closed")
    claim = root / (selector.lower() + ".attempt")
    with claim.open("x") as handle:
        handle.write("CONSUMED\n")
        handle.flush()
        os.fsync(handle.fileno())
    command = tuple(c1.build_command(ADB, manifest, selector, SERIAL if selector == "C1-CAPTURE" else None))
    output = root / (selector.lower() + ".transcript")
    result = run_one(command, output, timeout)
    transcript = output.read_text(encoding="utf-8")
    if not c1.instrumentation_succeeded(selector, transcript):
        raise BoundaryError("C1 semantic or JUnit failure")
    pid_absence = {}
    for name in ("com.example.coupontracker", "com.example.coupontracker.test"):
        pid_output = root / f"{selector.lower()}.pidof.{name}"
        observed = run_one((ADB, "-s", SERIAL, "shell", "pidof", name),
                           pid_output, 90, allowed_exits=(1,))
        if observed["stdout_bytes"] or observed["stderr_bytes"]:
            raise BoundaryError("target or test PID survived C1")
        pid_absence[name] = observed
    result["pid_absence"] = pid_absence
    if selector == "C1-CAPTURE":
        identity = c1.parse_package_identity(transcript)
        c0 = json.loads((root / "c0.json").read_text())
        if (identity["serial"] != SERIAL or identity["lastUpdateTime"] != int(c0["last_update_millis"]) or
                identity["packageName"] != "com.example.coupontracker" or
                identity["versionCode"] != 10129 or identity["versionName"] != "1.1.29"):
            raise BoundaryError("captured package identity mismatch")
        c1.refresh_package_identity(root / "bootstrap.json", output, root / "after-capture.json")
        with (root / "capture.ok").open("x") as handle:
            handle.write(json.dumps(result, sort_keys=True) + "\n")
    else:
        c1.parse_database_evidence(transcript)
        rows = [
            match for marker in c1._selector_evidence(transcript, c1.BASELINE_STATUS_KEY)
            if (match := c1.BASELINE_TABLE.fullmatch(marker)) and
            match.group(1) == "app" and match.group(2) == "coupons"
        ]
        if len(rows) != 1 or rows[0].group(3) != "7" or rows[0].group(4) != COUPON_SHA:
            raise BoundaryError("seven-row C1 digest mismatch")
        c1.refresh_database_evidence(root / "after-capture.json", output, root / "after-baseline.json")
        with (root / "baseline.ok").open("x") as handle:
            handle.write(json.dumps(result, sort_keys=True) + "\n")


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("selector", choices=tuple(ALLOWED))
    parser.add_argument("--root", type=Path, required=True)
    parser.add_argument("--manifest", type=Path)
    args = parser.parse_args()
    run_step(args.selector, args.root, args.manifest)
