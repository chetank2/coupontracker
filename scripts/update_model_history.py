#!/usr/bin/env python3
"""Compatibility entry point for the shared training tool."""

from pathlib import Path
from runpy import run_path

_script = Path(__file__).resolve().parents[1] / "coupon-training" / "scripts" / Path(__file__).name
if __name__ == "__main__":
    run_path(str(_script), run_name="__main__")
else:
    update_model_history = run_path(str(_script))["update_model_history"]
