"""Import only the reviewed e891 driver bytes from the same packet directory."""

import hashlib
import importlib
import sys
from pathlib import Path

HASHES = {
    "run_c1_device_matrix.py": "5b0857f396ea0c84135373a78d088724bd06b1f4218d5e95d0cc32d1792d6339",
    "run_d_admission_deadline_recovery.py": "21d3f3d204c6f1934311f2736b09d6158d4ab3b3bd2df32dc3d8ac8b954fb8b8",
}


def verified_drivers():
    directory = Path(__file__).resolve().parent
    for name, expected in HASHES.items():
        path = directory / name
        if not path.is_file() or path.is_symlink() or hashlib.sha256(path.read_bytes()).hexdigest() != expected:
            raise RuntimeError(f"frozen driver mismatch: {name}")
    if str(directory) not in sys.path:
        sys.path.insert(0, str(directory))
    sys.modules.pop("run_c1_device_matrix", None)
    sys.modules.pop("run_d_admission_deadline_recovery", None)
    return (importlib.import_module("run_c1_device_matrix"),
            importlib.import_module("run_d_admission_deadline_recovery"))
