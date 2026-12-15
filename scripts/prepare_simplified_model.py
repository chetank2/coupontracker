#!/usr/bin/env python3
"""Compatibility entry point for the shared training tool."""

from pathlib import Path
from runpy import run_path

_script = Path(__file__).resolve().parents[1] / "coupon-training" / "scripts" / Path(__file__).name
_tool = run_path(str(_script))
create_coupon_patterns_file = _tool["create_coupon_patterns_file"]
main = _tool["main"]


if __name__ == "__main__":
    main()
