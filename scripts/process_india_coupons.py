#!/usr/bin/env python3
"""Run the shared India processor against the repository-level data directories."""

from os.path import abspath
from pathlib import Path
from runpy import run_path

_root = Path(abspath(__file__)).parents[1]
_script = _root / "coupon-training" / "data_collection" / "scripts" / "process_india_coupons.py"
_tool = run_path(str(_script), init_globals={"_data_root": str(_root)})
BASE_DIR = _tool["BASE_DIR"]
RAW_IMAGES_DIR = _tool["RAW_IMAGES_DIR"]
PROCESSED_IMAGES_DIR = _tool["PROCESSED_IMAGES_DIR"]
ANNOTATIONS_DIR = _tool["ANNOTATIONS_DIR"]
ensure_directories_exist = _tool["ensure_directories_exist"]
process_images = _tool["process_images"]


if __name__ == "__main__":
    process_images()
