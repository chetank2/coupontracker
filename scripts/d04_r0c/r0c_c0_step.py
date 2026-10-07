#!/usr/bin/env python3
"""One anchored C0 read-only snapshot; source inspection required before use."""

import hashlib
import argparse
import json
import os
import secrets
import selectors
import signal
import subprocess
import threading
import time
from pathlib import Path

from r0c_bounds import BoundaryError, LINE_CAP, LOGCAT_CAP, _stop, run_one
from r0c_c0 import parse_anchored

ADB = "/Users/C/Library/Android/sdk/platform-tools/adb"
SERIAL = "ZD2226NNY9"
RUNNER = "com.example.coupontracker.test/com.example.coupontracker.HiltTestRunner"
CLASS = "com.example.coupontracker.model.GemmaVisionIdentityDeviceHarnessTest#d01_postUpdatePreBackfill"
LOG_ARGV = (ADB, "-s", SERIAL, "logcat", "-b", "main", "-v", "epoch", "-v", "uid",
            "-T", "1", "CT_R0C_ANCHOR:I", "CT_C0_IDENTITY:I", "*:S")
C0_ARGV = (ADB, "-s", SERIAL, "shell", "am", "instrument", "-w", "-r",
           "-e", "class", CLASS, RUNNER)
PROCESSES = ("com.example.coupontracker", "com.example.coupontracker.test")


def pid_absent(root: Path, stage: str, remaining) -> dict[str, object]:
    evidence = {}
    for name in PROCESSES:
        result = run_one(
            (ADB, "-s", SERIAL, "shell", "pidof", name),
            root / f"c0.{stage}.pidof.{name}", remaining(), allowed_exits=(1,),
        )
        if result["stdout_bytes"] or result["stderr_bytes"]:
            raise BoundaryError(f"{name} remains at {stage}")
        evidence[name] = result
    return evidence


class LiveLog:
    def __init__(self, output: Path):
        self.output = output
        self.process = subprocess.Popen(LOG_ARGV, stdout=subprocess.PIPE, stderr=subprocess.PIPE,
                                        shell=False, start_new_session=True, bufsize=0)
        self.lines: list[str] = []
        self.error: Exception | None = None
        self.counts = {"stdout": 0, "stderr": 0}
        self.digests = {"stdout": hashlib.sha256(), "stderr": hashlib.sha256()}
        self.done = threading.Event()
        self.thread = threading.Thread(target=self._drain, daemon=True)
        self.thread.start()

    def _drain(self):
        streams = selectors.DefaultSelector()
        tails = {"stdout": b"", "stderr": b""}
        try:
            with self.output.open("xb") as recorded:
                for name, pipe in (("stdout", self.process.stdout), ("stderr", self.process.stderr)):
                    assert pipe is not None
                    os.set_blocking(pipe.fileno(), False)
                    streams.register(pipe, selectors.EVENT_READ, name)
                while streams.get_map() and not self.done.is_set():
                    for key, _ in streams.select(0.1):
                        name = key.data
                        chunk = os.read(key.fileobj.fileno(), 8192)
                        if not chunk:
                            streams.unregister(key.fileobj)
                            continue
                        self.counts[name] += len(chunk)
                        if self.counts[name] > (LOGCAT_CAP if name == "stdout" else 64 * 1024):
                            raise BoundaryError("C0 logcat output cap")
                        self.digests[name].update(chunk)
                        recorded.write(chunk)
                        pieces = (tails[name] + chunk).split(b"\n")
                        if len(pieces[-1]) > LINE_CAP or any(len(piece) > LINE_CAP for piece in pieces[:-1]):
                            raise BoundaryError("C0 logcat line cap")
                        tails[name] = pieces.pop()
                        if name == "stdout":
                            self.lines.extend(piece.decode("utf-8", errors="strict") for piece in pieces)
                if self.process.poll() is not None and not self.done.is_set():
                    raise BoundaryError("C0 logcat exited before END")
        except Exception as error:
            self.error = error
            _stop(self.process.pid, self.process)
        finally:
            streams.close()
            if self.process.stdout is not None:
                self.process.stdout.close()
            if self.process.stderr is not None:
                self.process.stderr.close()
            self.done.set()

    def wait_line(self, exact_suffix: str, deadline: float) -> None:
        while time.monotonic() < deadline:
            if self.error:
                raise self.error
            if sum(line.endswith(exact_suffix) for line in self.lines) == 1:
                return
            if sum(line.endswith(exact_suffix) for line in self.lines) > 1:
                raise BoundaryError("duplicate C0 anchor")
            if self.done.is_set():
                raise BoundaryError("C0 logcat stopped before anchor")
            time.sleep(0.02)
        raise BoundaryError("C0 anchor timeout")

    def stop(self) -> dict[str, object]:
        self.done.set()
        _stop(self.process.pid, self.process)
        self.thread.join(timeout=2)
        if self.thread.is_alive() or self.error:
            raise BoundaryError(f"C0 logcat containment failed: {self.error}")
        return {"argv": list(LOG_ARGV), "stdout_bytes": self.counts["stdout"],
                "stderr_bytes": self.counts["stderr"],
                "stdout_sha256": self.digests["stdout"].hexdigest(),
                "stderr_sha256": self.digests["stderr"].hexdigest(),
                "transcript_sha256": hashlib.sha256(self.output.read_bytes()).hexdigest()}


def run_c0(root: Path, expected_uid: int) -> None:
    if (not root.is_dir() or root.is_symlink() or expected_uid < 10000 or
            not (root / "admission.ok").is_file()):
        raise BoundaryError("C0 root or UID invalid")
    claim = root / "c0.attempt"
    with claim.open("x") as handle:
        handle.write("CONSUMED\n")
        handle.flush()
        os.fsync(handle.fileno())
    nonce = secrets.token_hex(16)
    deadline = time.monotonic() + 180
    def remaining() -> int:
        left = deadline - time.monotonic()
        if left <= 0:
            raise BoundaryError("C0 total timeout")
        return max(1, int(left))
    live = LiveLog(root / "c0.logcat")
    pid_evidence = {}
    try:
        for phase in ("BEGIN", "END"):
            if phase == "END":
                result = run_one(
                    C0_ARGV, root / "c0.instrumentation", remaining(),
                    abort=lambda: live.done.is_set() or live.error is not None,
                )
            marker = f"{phase}:{nonce}"
            anchor_argv = (ADB, "-s", SERIAL, "shell", "-T", "-n", "log",
                           "-p", "i", "-t", "CT_R0C_ANCHOR", marker)
            run_one(
                anchor_argv, root / f"c0.{phase.lower()}.adb", remaining(),
                abort=lambda: live.done.is_set() or live.error is not None,
            )
            live.wait_line(f"CT_R0C_ANCHOR: {marker}", deadline)
            if phase == "BEGIN":
                pid_evidence["after_begin"] = pid_absent(root, "after-begin", remaining)
        remaining()
        time.sleep(min(0.2, max(0, deadline - time.monotonic())))
        log_meta = live.stop()
        snapshot = parse_anchored((root / "c0.logcat").read_text(), nonce, expected_uid)
        # The instrumentation transcript must attest the exact one-test completion.
        transcript = (root / "c0.instrumentation").read_text()
        lines = [line.strip() for line in transcript.splitlines()]
        if (lines.count("OK (1 test)") != 1 or
                [line for line in lines if line.startswith("INSTRUMENTATION_CODE: ")] !=
                ["INSTRUMENTATION_CODE: -1"] or
                {line for line in lines if line.startswith("INSTRUMENTATION_STATUS: class=")} !=
                {"INSTRUMENTATION_STATUS: class=com.example.coupontracker.model.GemmaVisionIdentityDeviceHarnessTest"} or
                {line for line in lines if line.startswith("INSTRUMENTATION_STATUS: test=")} !=
                {"INSTRUMENTATION_STATUS: test=d01_postUpdatePreBackfill"} or
                any(token in transcript for token in ("FAILURES!!!", "INSTRUMENTATION_FAILED",
                                                     "INSTRUMENTATION_ABORTED", "INSTRUMENTATION_STATUS: stack="))):
            raise BoundaryError("C0 JUnit result missing")
        pid_evidence["after_c0"] = pid_absent(root, "after-c0", remaining)
        with (root / "c0.json").open("x") as handle:
            json.dump(snapshot, handle, sort_keys=True)
            handle.write("\n")
        with (root / "c0.ok").open("x") as handle:
            json.dump({"instrumentation": result, "logcat": log_meta,
                       "pid_absence": pid_evidence}, handle, sort_keys=True)
            handle.write("\n")
    except BaseException:
        if not live.done.is_set():
            live.stop()
        raise


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("--root", type=Path, required=True)
    args = parser.parse_args()
    admission = json.loads((args.root / "admission.json").read_text())
    if admission["serial"] != SERIAL:
        raise BoundaryError("admission serial mismatch")
    run_c0(args.root, admission["target_uid"])
