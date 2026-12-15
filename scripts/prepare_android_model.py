#!/usr/bin/env python3
"""Compatibility entry point for the shared training tool."""

from pathlib import Path
from runpy import run_path

_script = Path(__file__).resolve().parents[1] / "coupon-training" / "scripts" / Path(__file__).name
_tool = run_path(str(_script))
copy_model_to_app = _tool["copy_model_to_app"]
prepare_model_for_android = _tool["prepare_model_for_android"]
main = _tool["main"]


if __name__ == "__main__":
    main()
