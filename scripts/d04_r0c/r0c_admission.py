#!/usr/bin/env python3
"""Bounded read-only admission for the exact R0C serial and installed APKs."""

import argparse
import hashlib
import json
import re
from pathlib import Path

from r0c_bounds import BoundaryError, run_one
from r0c_sources import verified_drivers

ADB = "/Users/C/Library/Android/sdk/platform-tools/adb"
AAPT = "/Users/C/Library/Android/sdk/build-tools/36.1.0/aapt"
APKSIGNER = "/Users/C/Library/Android/sdk/build-tools/36.1.0/apksigner"
SERIAL = "ZD2226NNY9"
PACKAGES = ("com.example.coupontracker", "com.example.coupontracker.test")
EXPECTED_HASHES = (
    "18e3e819cff88e3e815c9a2424c7b53fe2a087d5100bb7502df5972721af44c3",
    "cf4da4a93badaaa9233f8dcfbeff10b6f8416c93bab7f6de5cd7894d7e53c970",
)
SIGNER = "390cc4dd9ffd7b19777b2b3af1264edd8552fff71bf66256964268ad1757c999"


def _record(root: Path, name: str, argv: tuple[str, ...], timeout=90,
            abort=None, allowed_exits=(0,)) -> tuple[str, dict[str, object]]:
    output = root / f"admission.{name}.txt"
    meta = run_one(argv, output, timeout, abort=abort, allowed_exits=allowed_exits)
    text = output.read_text(encoding="utf-8", errors="strict")
    return text, meta


def _path(text: str) -> str:
    lines = text.strip().splitlines()
    if len(lines) != 1 or not lines[0].startswith("package:"):
        raise BoundaryError("APK path missing or split ambiguity")
    remote = lines[0].removeprefix("package:")
    if (not remote.startswith("/data/app/") or not remote.endswith("/base.apk") or
            ".." in remote or any(char.isspace() for char in remote)):
        raise BoundaryError("unreviewed APK path")
    return remote


def _hash(path: Path) -> str:
    digest = hashlib.sha256()
    with path.open("rb") as source:
        for chunk in iter(lambda: source.read(1024 * 1024), b""):
            digest.update(chunk)
    return digest.hexdigest()


def validate_users(users: str, verbose: str) -> None:
    user_lines = users.splitlines()
    if (sum("UserInfo{0:" in line for line in user_lines) != 1 or
            sum("UserInfo{10:" in line for line in user_lines) != 1):
        raise BoundaryError("user 0 or user 10 presence not proven")
    verbose_lines = verbose.splitlines()
    primary = [line for line in verbose_lines if re.match(r"^0: id=0, ", line)]
    profile = [line for line in verbose_lines if re.match(r"^1: id=10, ", line)]
    if (len(primary) != 1 or "(current)" not in primary[0] or
            len(profile) != 1 or not re.search(r"flags=(?:[A-Z_]+\|)*DISABLED(?:\|[A-Z_]+)*", profile[0]) or
            "(parentId=0)" not in profile[0] or
            any(re.match(r"^[0-9]+: id=(?!0\b|10\b)", line) for line in verbose_lines)):
        raise BoundaryError("exact user-0 and disabled user-10 topology not proven")


def validate_unlocked(window: str) -> None:
    accepted = (
        r"\bmShowingLockscreen=false\b",
        r"\bisKeyguardShowing=false\b",
        r"\bKeyguard showing: false\b",
    )
    if not any(re.search(pattern, window) for pattern in accepted) or re.search(
        r"\b(mShowingLockscreen|isKeyguardShowing)=true\b", window
    ):
        raise BoundaryError("already-unlocked state not positively proven")


def admit(root: Path) -> None:
    if not root.is_dir() or root.is_symlink():
        raise BoundaryError("evidence root invalid")
    _, d = verified_drivers()
    with (root / "admission.attempt").open("x") as handle:
        handle.write("CONSUMED\n")
    ledger = {}
    listing, ledger["devices"] = _record(root, "devices", (ADB, "devices", "-l"))
    lines = [line for line in listing.splitlines() if line.strip()]
    if (len(lines) != 2 or lines[0] != "List of devices attached" or
            not re.fullmatch(r"ZD2226NNY9\s+device\s+.*", lines[1])):
        raise BoundaryError("exact one authorized device not present")
    checks = (
        ("state", ("get-state",), "device"),
        ("model", ("shell", "getprop", "ro.product.model"), "moto g82 5G"),
        ("api", ("shell", "getprop", "ro.build.version.sdk"), "33"),
        ("user", ("shell", "am", "get-current-user"), "0"),
    )
    for name, tail, expected in checks:
        actual, ledger[name] = _record(root, name, (ADB, "-s", SERIAL) + tail)
        if actual.strip() != expected:
            raise BoundaryError(f"{name} mismatch")
    users, ledger["users"] = _record(root, "users", (ADB, "-s", SERIAL, "shell", "pm", "list", "users"))
    verbose, ledger["users_verbose"] = _record(
        root, "users-verbose", (ADB, "-s", SERIAL, "shell", "cmd", "user", "list", "-v", "--all"))
    validate_users(users, verbose)
    window, ledger["window_policy"] = _record(
        root, "window-policy", (ADB, "-s", SERIAL, "shell", "dumpsys", "window", "policy"))
    validate_unlocked(window)
    target_package, ledger["target_package"] = _record(
        root, "target.package", (ADB, "-s", SERIAL, "shell", "dumpsys", "package", PACKAGES[0]))
    uids = re.findall(r"\buserId=([0-9]+)\b", target_package)
    if len(set(uids)) != 1 or not uids or int(uids[0]) < 10000:
        raise BoundaryError("installed target UID not unique")
    instrumentation, ledger["instrumentation"] = _record(
        root, "instrumentation", (ADB, "-s", SERIAL, "shell", "pm", "list", "instrumentation",
                                  "com.example.coupontracker"))
    runner_lines = [line for line in instrumentation.splitlines() if line.strip()]
    if len(runner_lines) != 2 or any(
        not line.startswith("instrumentation:com.example.coupontracker.test/")
        for line in runner_lines
    ):
        raise BoundaryError("target-filtered runner count or package mismatch")
    d.validate_installed_runners(instrumentation)
    for package in PACKAGES:
        pid_text, ledger[f"pid_absent_{package}"] = _record(
            root, f"pidof.{package}", (ADB, "-s", SERIAL, "shell", "pidof", package),
            allowed_exits=(1,),
        )
        if pid_text:
            raise BoundaryError("target or test process present before C0")
    evidence = {}
    for index, package in enumerate(PACKAGES):
        label = "target" if index == 0 else "test"
        path_output, ledger[f"{label}_path"] = _record(
            root, f"{label}.path", (ADB, "-s", SERIAL, "shell", "pm", "path", package))
        remote = _path(path_output)
        local = root / f"{label}.base.apk"
        _, ledger[f"{label}_pull"] = _record(
            root, f"{label}.pull", (ADB, "-s", SERIAL, "pull", remote, str(local)),
            timeout=180, abort=lambda: local.exists() and local.stat().st_size > 300 * 1024 * 1024)
        if not local.is_file() or local.is_symlink() or _hash(local) != EXPECTED_HASHES[index]:
            raise BoundaryError(f"{label} APK byte identity mismatch")
        signer, ledger[f"{label}_signer"] = _record(
            root, f"{label}.signer", (APKSIGNER, "verify", "--print-certs", str(local)))
        if len(re.findall(r"Signer #1 certificate SHA-256 digest: ([0-9a-f]{64})", signer)) != 1 or SIGNER not in signer:
            raise BoundaryError(f"{label} signer mismatch")
        badge, ledger[f"{label}_badge"] = _record(
            root, f"{label}.badge", (AAPT, "dump", "badging", str(local)))
        package_lines = [line for line in badge.splitlines() if line.startswith("package: ")]
        if len(package_lines) != 1 or f"name='{package}'" not in package_lines[0]:
            raise BoundaryError(f"{label} package mismatch")
        if index == 0 and ("versionCode='10129'" not in package_lines[0] or
                           "versionName='1.1.29'" not in package_lines[0]):
            raise BoundaryError("target version mismatch")
        if index == 1:
            manifest_xml, ledger["test_manifest"] = _record(
                root, "test.manifest",
                (AAPT, "dump", "xmltree", str(local), "AndroidManifest.xml"))
            d.validate_packaged_runners(manifest_xml)
        evidence[f"{label}_sha256"] = EXPECTED_HASHES[index]
        evidence[f"{label}_signer_sha256"] = SIGNER
        evidence[f"{label}_remote_base_apk"] = remote
    with (root / "verified-apks.json").open("x") as handle:
        json.dump(evidence, handle, sort_keys=True)
        handle.write("\n")
    with (root / "admission.json").open("x") as handle:
        json.dump({"serial": SERIAL, "target_uid": int(uids[0])}, handle, sort_keys=True)
        handle.write("\n")
    with (root / "admission.ok").open("x") as handle:
        json.dump(ledger, handle, sort_keys=True)
        handle.write("\n")


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("--root", type=Path, required=True)
    args = parser.parse_args()
    admit(args.root)
