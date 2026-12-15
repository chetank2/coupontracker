#!/usr/bin/env python3
"""Shared exact-tree and production-idempotency helpers for corpus acceptance."""

from __future__ import annotations

import argparse
import hashlib
import json
import sqlite3
import subprocess
from pathlib import Path


EMPTY_SHA256 = hashlib.sha256(b"").hexdigest()


def sha256_bytes(value: bytes) -> str:
    return hashlib.sha256(value).hexdigest()


def canonical_json(value: object) -> bytes:
    return json.dumps(value, sort_keys=True, separators=(",", ":"), ensure_ascii=False).encode()


def git(repository: Path, *args: str) -> bytes:
    return subprocess.check_output(["git", "-C", str(repository), *args])


def capture_worktree(repository: Path, patch_output: Path | None = None) -> dict:
    repository = repository.resolve()
    head = git(repository, "rev-parse", "HEAD").decode().strip()
    branch = git(repository, "branch", "--show-current").decode().strip()
    tracked_diff = git(repository, "diff", "--binary", "HEAD", "--", ".")
    if patch_output is not None:
        patch_output.write_bytes(tracked_diff)
    untracked_paths = sorted(
        path for path in git(repository, "ls-files", "--others", "--exclude-standard", "-z")
        .decode().split("\0") if path
    )
    untracked = []
    for relative in untracked_paths:
        path = repository / relative
        if path.is_symlink():
            content = path.readlink().as_posix().encode()
            kind = "symlink"
        elif path.is_file():
            content = path.read_bytes()
            kind = "file"
        else:
            continue
        untracked.append({
            "path": relative,
            "kind": kind,
            "size": len(content),
            "sha256": sha256_bytes(content),
        })
    untracked_manifest_sha = sha256_bytes(canonical_json(untracked))
    identity_payload = {
        "head": head,
        "trackedDiffSha256": sha256_bytes(tracked_diff),
        "untrackedManifestSha256": untracked_manifest_sha,
    }
    dirty = bool(tracked_diff or untracked)
    return {
        "branch": branch,
        "head": head,
        "dirty": dirty,
        "releaseGradeEligible": not dirty,
        "trackedDiffBytes": len(tracked_diff),
        "trackedDiffSha256": identity_payload["trackedDiffSha256"],
        "untrackedManifest": untracked,
        "untrackedManifestSha256": untracked_manifest_sha,
        "testedTreeSha256": sha256_bytes(canonical_json(identity_payload)),
    }


def validate_release_provenance(run: dict) -> None:
    for field in ("branch", "head", "deviceSerial", "deviceModel", "deviceApi",
                  "mainApk", "mainApkSha256", "installedMainApkSha256",
                  "installedPackageName",
                  "versionName", "versionCode", "installedAt"):
        if not run.get(field):
            raise AssertionError(f"Run provenance missing {field}")
    test_apk_required = bool(run.get("testApkRequired", bool(run.get("testApk"))))
    test_fields = ("testApk", "testApkSha256", "installedTestApkSha256",
                   "installedTestPackageName")
    if test_apk_required:
        for field in test_fields:
            if not run.get(field):
                raise AssertionError(f"Run provenance missing {field}")
    elif any(field in run for field in test_fields):
        raise AssertionError("Production-only run must not report test APK identity")
    if run.get("expectedMode") != "AUTHORITATIVE_REVIEW_ONLY":
        raise AssertionError("Run expected mode is not AUTHORITATIVE_REVIEW_ONLY")
    worktree = run.get("worktree") or {}
    required_worktree = {
        "branch", "head", "dirty", "releaseGradeEligible", "trackedDiffBytes",
        "trackedDiffSha256", "untrackedManifest", "untrackedManifestSha256",
        "testedTreeSha256",
    }
    if not required_worktree <= worktree.keys():
        raise AssertionError("Exact tested-worktree provenance is incomplete")
    if run.get("head") != worktree.get("head") or run.get("branch") != worktree.get("branch"):
        raise AssertionError("Commit identity differs from tested worktree identity")
    if len(str(run["head"])) != 40 or any(ch not in "0123456789abcdef" for ch in run["head"]):
        raise AssertionError("Run HEAD is not a commit SHA")
    sha_fields = ["mainApkSha256", "installedMainApkSha256"]
    if test_apk_required:
        sha_fields.extend(("testApkSha256", "installedTestApkSha256"))
    for field in sha_fields:
        value = str(run[field])
        if len(value) != 64 or any(ch not in "0123456789abcdef" for ch in value):
            raise AssertionError(f"Invalid SHA-256: {field}")
    if run["mainApkSha256"] != run["installedMainApkSha256"]:
        raise AssertionError("Installed main package does not match tested APK")
    if test_apk_required and run["testApkSha256"] != run["installedTestApkSha256"]:
        raise AssertionError("Installed test package does not match tested APK")
    manifest = worktree["untrackedManifest"]
    if not isinstance(manifest, list) or worktree["untrackedManifestSha256"] != \
            sha256_bytes(canonical_json(manifest)):
        raise AssertionError("Untracked-file manifest hash is invalid")
    identity_payload = {
        "head": worktree["head"],
        "trackedDiffSha256": worktree["trackedDiffSha256"],
        "untrackedManifestSha256": worktree["untrackedManifestSha256"],
    }
    if worktree["testedTreeSha256"] != sha256_bytes(canonical_json(identity_payload)):
        raise AssertionError("Tested-tree identity hash is invalid")
    dirty = int(worktree["trackedDiffBytes"]) > 0 or bool(manifest)
    if bool(worktree["dirty"]) != dirty or bool(worktree["releaseGradeEligible"]) == dirty:
        raise AssertionError("Worktree dirty/release-grade state is inconsistent")
    if run.get("apkBuiltFromTestedTreeSha256") != worktree["testedTreeSha256"]:
        raise AssertionError("APK is not bound to the recorded tested tree")
    if run.get("releaseGradeRequired") and not worktree["releaseGradeEligible"]:
        raise AssertionError("Release-grade acceptance requires an exact clean commit tree")


def matching_identity(session: dict, content_hash: str, pipeline: str, mode: str) -> bool:
    return session.get("sourceContentHash") == content_hash \
        and session.get("pipelineVersion") == pipeline \
        and session.get("effectiveMode") == mode


def choose_correlated_session(
    before: list[dict],
    after: list[dict],
    content_hash: str,
    pipeline: str,
    mode: str,
) -> tuple[str, bool] | None:
    reusable = [row for row in before if matching_identity(row, content_hash, pipeline, mode)
                and row.get("status") != "COMPLETED"]
    reusable.sort(key=lambda row: (int(row.get("updatedAt") or 0),
                                   int(row.get("createdAt") or 0)), reverse=True)
    if reusable:
        selected_id = str(reusable[0]["sessionId"])
        if any(str(row.get("sessionId")) == selected_id
               and matching_identity(row, content_hash, pipeline, mode) for row in after):
            return selected_id, True
        return None
    before_ids = {str(row.get("sessionId")) for row in before}
    created = [row for row in after if matching_identity(row, content_hash, pipeline, mode)
               and str(row.get("sessionId")) not in before_ids]
    if len(created) != 1:
        return None
    return str(created[0]["sessionId"]), False


def validate_session_correlation(correlation: dict, session: dict) -> None:
    before = correlation.get("matchingSessionsBefore")
    if not isinstance(before, list):
        raise AssertionError("Session-correlation pre-upload snapshot is missing")
    selected = choose_correlated_session(
        before,
        before + [session],
        str(session.get("sourceContentHash") or ""),
        str(session.get("pipelineVersion") or ""),
        str(session.get("effectiveMode") or ""),
    )
    if selected is None:
        raise AssertionError("Session correlation does not match production idempotency")
    if correlation.get("selectedSessionId") != selected[0] \
            or bool(correlation.get("reused")) != selected[1] \
            or str(session.get("sessionId")) != selected[0] \
            or correlation.get("layoutRevision") is None \
            or correlation.get("layoutRevision") != session.get("layoutRevision"):
        raise AssertionError("Reported session/reuse identity is inconsistent")


def current_revision_candidate_ids(candidates: list[dict], correlation: dict) -> set[str]:
    return {
        str(row.get("candidateId")) for row in candidates
        if row.get("layoutRevision") == correlation.get("layoutRevision")
    }


def candidate_scoped_runtime_rows(
    rows: list[dict],
    candidate_ids: set[str],
    correlation: dict,
) -> list[dict]:
    upload_started_at = int(correlation.get("uploadStartedAt") or 0)
    return [
        row for row in rows
        if str(row.get("candidateId")) in candidate_ids
        and (not correlation.get("reused") or
             max(int(row.get("createdAt") or 0), int(row.get("updatedAt") or 0))
             >= upload_started_at)
    ]


def current_revision_bundles(
    bundles: list[dict],
    candidate_ids: set[str],
    correlation: dict,
) -> list[dict]:
    return [row for row in bundles
            if str(row.get("candidateId")) in candidate_ids
            and row.get("layoutRevision") == correlation.get("layoutRevision")]


def is_current_revision_runtime_event(row: dict, correlation: dict) -> bool:
    return str(row.get("sessionId") or "") == str(correlation.get("selectedSessionId") or "") \
        and row.get("layoutRevision") == correlation.get("layoutRevision") \
        and (not correlation.get("reused") or
             int(row.get("startedAt") or 0) >= int(correlation.get("uploadStartedAt") or 0))


def has_fresh_runtime_evidence(
    correlation: dict,
    session: dict,
    events: list[dict],
    leases: list[dict],
) -> bool:
    try:
        upload_started_at = int(correlation.get("uploadStartedAt"))
    except (TypeError, ValueError):
        return False
    if upload_started_at <= 0:
        return False
    session_id = str(session.get("sessionId") or "")
    revision = correlation.get("layoutRevision")
    if revision != session.get("layoutRevision"):
        return False
    if not correlation.get("reused"):
        return int(session.get("createdAt") or 0) >= upload_started_at
    fresh_event = any(
        str(row.get("sessionId") or "") == session_id
        and row.get("layoutRevision") == revision
        and int(row.get("startedAt") or 0) >= upload_started_at
        for row in events
    )
    fresh_lease = any(
        str(row.get("sessionId") or "") == session_id
        and row.get("layoutRevision") == revision
        and max(int(row.get("leaseStartedAt") or 0), int(row.get("updatedAt") or 0))
        >= upload_started_at
        for row in leases
    )
    return fresh_event or fresh_lease


def validate_fresh_runtime_evidence(
    correlation: dict,
    session: dict,
    events: list[dict],
    leases: list[dict],
    release_grade_required: bool,
) -> None:
    fresh = has_fresh_runtime_evidence(correlation, session, events, leases)
    if correlation.get("freshRuntimeEvidence") is not fresh:
        raise AssertionError("Reported fresh-runtime evidence flag is inconsistent")
    if release_grade_required and not fresh:
        raise AssertionError("Release-grade acceptance lacks post-upload runtime evidence")


def read_sessions(database: Path, content_hash: str, pipeline: str, mode: str) -> list[dict]:
    connection = sqlite3.connect(database)
    connection.row_factory = sqlite3.Row
    try:
        rows = connection.execute(
            """SELECT sessionId,sourceContentHash,pipelineVersion,effectiveMode,status,
                      createdAt,updatedAt
               FROM coupon_processing_sessions
               WHERE sourceContentHash=? AND pipelineVersion=? AND effectiveMode=?
               ORDER BY updatedAt DESC,createdAt DESC""",
            (content_hash, pipeline, mode),
        ).fetchall()
        return [dict(row) for row in rows]
    finally:
        connection.close()


def main() -> int:
    parser = argparse.ArgumentParser()
    subparsers = parser.add_subparsers(dest="command", required=True)
    capture = subparsers.add_parser("capture-worktree")
    capture.add_argument("--repository", type=Path, required=True)
    capture.add_argument("--output", type=Path, required=True)
    capture.add_argument("--patch-output", type=Path)
    correlate = subparsers.add_parser("correlate-session")
    correlate.add_argument("--before-db", type=Path, required=True)
    correlate.add_argument("--after-db", type=Path, required=True)
    correlate.add_argument("--content-hash", required=True)
    correlate.add_argument("--pipeline", required=True)
    correlate.add_argument("--mode", required=True)
    args = parser.parse_args()
    if args.command == "capture-worktree":
        result = capture_worktree(args.repository, args.patch_output)
        args.output.write_text(json.dumps(result, sort_keys=True, indent=2) + "\n")
        return 0
    before = read_sessions(args.before_db, args.content_hash, args.pipeline, args.mode)
    after = read_sessions(args.after_db, args.content_hash, args.pipeline, args.mode)
    selected = choose_correlated_session(
        before, after, args.content_hash, args.pipeline, args.mode
    )
    if selected:
        print(f"{selected[0]}\t{str(selected[1]).lower()}")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
