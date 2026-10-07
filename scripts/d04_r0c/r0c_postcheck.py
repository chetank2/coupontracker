#!/usr/bin/env python3
"""Final read-only device and host ADB-listener identity after R0C baseline."""

import argparse
import json
import re
from pathlib import Path

from r0c_bounds import BoundaryError, run_one

ADB = "/Users/C/Library/Android/sdk/platform-tools/adb"
LSOF = "/usr/sbin/lsof"
SERIAL = "ZD2226NNY9"


def postcheck(root: Path) -> None:
    if not (root / "baseline.ok").is_file():
        raise BoundaryError("baseline not complete")
    claim = root / "postcheck.attempt"
    claim.open("x").close()
    listing = root / "postcheck.devices.txt"
    device = run_one((ADB, "devices", "-l"), listing, 90)
    lines = [line for line in listing.read_text().splitlines() if line.strip()]
    if (len(lines) != 2 or lines[0] != "List of devices attached" or
            not re.fullmatch(r"ZD2226NNY9\s+device\s+.*", lines[1])):
        raise BoundaryError("final device identity mismatch")
    listener = root / "postcheck.listener.txt"
    host = run_one((LSOF, "-nP", "-iTCP:5037", "-sTCP:LISTEN"), listener, 90)
    sockets = [line for line in listener.read_text().splitlines() if line.strip()]
    records = [line.split() for line in sockets[1:]]
    if (len(records) < 1 or not sockets[0].startswith("COMMAND ") or
            any(len(record) < 2 or record[0] != "adb" for record in records) or
            len({record[1] for record in records}) != 1):
        raise BoundaryError("ADB listener identity mismatch")
    with (root / "postcheck.ok").open("x") as handle:
        json.dump({"devices": device, "listener": host}, handle, sort_keys=True)
        handle.write("\n")


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("--root", type=Path, required=True)
    args = parser.parse_args()
    postcheck(args.root)
