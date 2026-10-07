#!/usr/bin/env python3
"""Bound one reviewed subprocess and its descendants; no shell or retry."""

import hashlib
import os
import selectors
import signal
import subprocess
import time
from pathlib import Path

STDOUT_CAP = 4 * 1024 * 1024
STDERR_CAP = 64 * 1024
LINE_CAP = 8 * 1024
LOGCAT_CAP = 1024 * 1024


class BoundaryError(RuntimeError):
    pass


def _stop(group: int, process: subprocess.Popen) -> None:
    try:
        os.killpg(group, signal.SIGTERM)
    except ProcessLookupError:
        pass
    try:
        process.wait(timeout=2)
    except subprocess.TimeoutExpired:
        try:
            os.killpg(group, signal.SIGKILL)
        except ProcessLookupError:
            pass
        process.wait(timeout=2)
    # A shell or helper can leave children after its parent exits.
    try:
        os.killpg(group, signal.SIGKILL)
    except ProcessLookupError:
        pass


def run_one(argv: tuple[str, ...], output: Path, timeout: int, stdout_cap: int = STDOUT_CAP,
            stderr_cap: int = STDERR_CAP, abort=None, allowed_exits=(0,)) -> dict[str, object]:
    if not argv or not 1 <= timeout <= 180 or output.exists() or output.is_symlink():
        raise BoundaryError("unreviewed command, timeout, or output")
    if any(not isinstance(arg, str) or not arg or "\x00" in arg for arg in argv):
        raise BoundaryError("invalid argv")
    process = subprocess.Popen(argv, stdout=subprocess.PIPE, stderr=subprocess.PIPE,
                               shell=False, start_new_session=True, bufsize=0)
    group = process.pid
    streams = selectors.DefaultSelector()
    counts = {"stdout": 0, "stderr": 0}
    digests = {"stdout": hashlib.sha256(), "stderr": hashlib.sha256()}
    tails = {"stdout": b"", "stderr": b""}
    caps = {"stdout": stdout_cap, "stderr": stderr_cap}
    start = time.monotonic()
    try:
        with output.open("xb") as recorded:
            for name, pipe in (("stdout", process.stdout), ("stderr", process.stderr)):
                assert pipe is not None
                os.set_blocking(pipe.fileno(), False)
                streams.register(pipe, selectors.EVENT_READ, name)
            while streams.get_map() or process.poll() is None:
                if abort is not None and abort():
                    raise BoundaryError("concurrent evidence stream failed")
                if time.monotonic() - start >= timeout:
                    raise BoundaryError("timeout")
                for key, _ in streams.select(timeout=0.1):
                    name = key.data
                    chunk = os.read(key.fileobj.fileno(), 8192)
                    if not chunk:
                        streams.unregister(key.fileobj)
                        continue
                    counts[name] += len(chunk)
                    if counts[name] > caps[name]:
                        raise BoundaryError(f"{name} cap exceeded")
                    parts = (tails[name] + chunk).split(b"\n")
                    if any(len(part) > LINE_CAP for part in parts):
                        raise BoundaryError(f"{name} line cap exceeded")
                    tails[name] = parts[-1]
                    digests[name].update(chunk)
                    recorded.write(chunk)
            result = process.wait(timeout=1)
            if result not in allowed_exits:
                raise BoundaryError(f"exit={result}")
    except BaseException:
        _stop(group, process)
        raise
    finally:
        streams.close()
        if process.stdout is not None:
            process.stdout.close()
        if process.stderr is not None:
            process.stderr.close()
    return {"argv": list(argv), "exit": result, "stdout_bytes": counts["stdout"],
            "stderr_bytes": counts["stderr"], "stdout_sha256": digests["stdout"].hexdigest(),
            "stderr_sha256": digests["stderr"].hexdigest(),
            "transcript_sha256": hashlib.sha256(output.read_bytes()).hexdigest()}
