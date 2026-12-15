"""Exercise both training layouts entirely inside a synthetic project."""

import json
from pathlib import Path
import shutil
import subprocess
import sys

import pytest


ROOT = Path(__file__).resolve().parents[1]
TRAINING = Path("coupon-training")
INDIA = TRAINING / "data_collection"


@pytest.fixture
def project(tmp_path):
    for base in (Path("."), TRAINING, INDIA):
        scripts = base / "scripts"
        (tmp_path / scripts).mkdir(parents=True)
        names = []
        if base != INDIA:
            names.extend(["prepare_android_model", "prepare_simplified_model", "update_model_history"])
        if base != TRAINING:
            names.append("process_india_coupons")
        for name in names:
            path = scripts / f"{name}.py"
            shutil.copy2(ROOT / path, tmp_path / path)
    return tmp_path


def run(cwd, *args):
    subprocess.run([sys.executable, "-B", *args], cwd=cwd, check=True)


@pytest.mark.parametrize("base", [Path("."), TRAINING])
def test_model_entrypoints(project, base):
    scripts = project / base / "scripts"
    run(project / base, "-c", """
from scripts.prepare_simplified_model import create_coupon_patterns_file, main as patterns_main
from scripts.prepare_android_model import copy_model_to_app, prepare_model_for_android, main
from scripts.update_model_history import update_model_history
assert all(map(callable, (create_coupon_patterns_file, copy_model_to_app,
                         prepare_model_for_android, update_model_history, patterns_main, main)))
""")
    # The CLI defaults are relative to the caller, even outside the script tree.
    work = project / "work" / "caller"
    work.mkdir(parents=True)
    annotations = work.parent / "data" / "annotated"
    annotations.mkdir(parents=True)
    (annotations / "sample.json").write_text(json.dumps({"annotations": [
        {"type": "store", "left": 1, "top": 2, "width": 3, "height": 5}
    ]}))
    run(work, scripts / "prepare_simplified_model.py")
    model = work.parent / "models" / "simplified"
    patterns = model / "coupon_patterns.txt"
    assert "store:1,2,4,7" in patterns.read_text()
    run(work, scripts / "prepare_android_model.py", "pattern")
    asset = project / "app/src/main/assets/coupon_model/coupon_patterns.txt"
    assert asset.read_bytes() == patterns.read_bytes()

    run(work, scripts / "prepare_simplified_model.py",
        "--annotated-dir", "../data/annotated", "--output-dir", "custom")
    assert (work / "custom/coupon_patterns.txt").read_bytes() == patterns.read_bytes()
    run(work, scripts / "prepare_android_model.py", "pattern",
        "--pattern-file", "custom/coupon_patterns.txt", "--app-assets-dir", "assets")
    assert (work / "assets/coupon_patterns.txt").read_bytes() == patterns.read_bytes()
    (work / "input.traineddata").write_bytes(b"test model")
    run(work, scripts / "prepare_android_model.py", "tesseract", "--model-path", "input.traineddata")
    assert (work.parent / "android_model/coupon.traineddata").read_bytes() == b"test model"

    run(work, scripts / "update_model_history.py")
    run(work, scripts / "update_model_history.py", "--model-dir", "../models/simplified",
        "--pattern-file", "custom/coupon_patterns.txt")
    history = json.loads((model / "model_history.json").read_text())
    assert [entry["pattern_file"] for entry in history] == [
        str(patterns), str(work / "custom/coupon_patterns.txt")
    ]
    assert [entry["num_patterns"] for entry in history] == [1, 1]


def test_india_entrypoints_keep_separate_data_roots(project):
    roots = [(project, "root"), (project / INDIA, "training")]
    for base, name in roots:
        raw = base / "raw_images" / name
        raw.mkdir(parents=True)
        (raw / "sample.jpg").write_bytes(name.encode())
    for base, name in roots:
        run(base, "-c", """
from pathlib import Path
from scripts import process_india_coupons as india
assert Path(india.BASE_DIR) == Path.cwd()
assert Path(india.RAW_IMAGES_DIR) == Path.cwd() / "raw_images"
assert Path(india.PROCESSED_IMAGES_DIR) == Path.cwd() / "processed_images"
assert Path(india.ANNOTATIONS_DIR) == Path.cwd() / "annotations"
india.ensure_directories_exist()
""")
        run(project / "coupon-training", base / "scripts/process_india_coupons.py")
        assert (base / "processed_images/processed_sample.jpg").read_bytes() == name.encode()
        annotation = json.loads((base / "annotations/processed_sample.json").read_text())
        assert annotation["source"] == name
    assert (project / "processed_images/processed_sample.jpg").read_bytes() == b"root"
