"""Synthetic image split tests. Never write to the repository dataset."""

import importlib.util
import json
from pathlib import Path
import random

import pytest


SCRIPT = Path(__file__).resolve().parents[1] / "coupon-training/scripts/india_model_training.py"


@pytest.fixture
def generator(tmp_path, monkeypatch):
    monkeypatch.chdir(tmp_path)  # Isolate the script's log file.
    spec = importlib.util.spec_from_file_location("india_model_training", SCRIPT)
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    module.BASE_DIR = tmp_path
    return module


def sample(root, source, filename, content):
    image = root / source / filename
    image.parent.mkdir(exist_ok=True)
    image.write_bytes(content)
    directory = root / "input" / source
    directory.mkdir(parents=True, exist_ok=True)
    annotation = directory / f"{filename}_annotations.json"
    annotation.write_text(json.dumps({
        "image_path": str(image.relative_to(root)),
        "image_width": 100, "image_height": 100,
        "regions": {"store_name": [0, 0, 50, 50]},
    }))
    return image, annotation


def snapshot(directory):
    return {p.relative_to(directory): p.read_bytes() for p in directory.rglob("*") if p.is_file()}


@pytest.mark.parametrize("layout", ["yolo", "original"])
def test_grouped_repeatable_splits(generator, tmp_path, monkeypatch, layout):
    rows = {}
    for i in range(20):
        image, annotation = sample(tmp_path, f"source{i % 2}", f"{i}.jpg", bytes([i // 2]))
        rows[image.name] = (image, annotation)
    (tmp_path / "input/ignored_aug1.json").write_text("not an annotation")
    output = tmp_path / "alternate"
    state = random.getstate()
    generator.prepare_data_for_training("input", output, format=layout)
    assert random.getstate() == state
    assert not Path(generator.TRAINING_DIR).exists()
    assert (output / "dataset.yaml").exists() == (layout == "yolo")
    if layout == "yolo":
        assert "path:" not in (output / "dataset.yaml").read_text()
    assignments = {}
    training_sources = set()
    for image in output.glob("*/images/*"):
        original, annotation = rows.pop(image.name)
        split = image.parent.parent
        assert original.read_bytes() == image.read_bytes()
        assert assignments.setdefault(image.read_bytes(), split.name) == split.name
        if split.name == "train":
            training_sources.add(original.parent.name)
        labels = split / "labels"
        if layout == "original":
            assert (labels / annotation.name).read_bytes() == annotation.read_bytes()
        else:
            assert (labels / f"{image.stem}.txt").read_text() == "0 0.25 0.25 0.5 0.5"
    assert not rows
    assert set(assignments.values()) == {"train", "val", "test"}
    assert training_sources == {"source0", "source1"}

    before = snapshot(output)
    rglob = Path.rglob
    with monkeypatch.context() as patch:
        patch.setattr(Path, "rglob", lambda p, pattern: reversed(list(rglob(p, pattern))))
        generator.prepare_data_for_training("input", output, format=layout)
        generator.prepare_data_for_training("input", "second", format=layout)
    assert snapshot(output) == before == snapshot(tmp_path / "second")


@pytest.mark.parametrize("problem", ["missing", "image", "label", "stale", "conflict"])
def test_invalid_inputs_leave_output_untouched(generator, tmp_path, problem):
    image, _ = sample(tmp_path, "source", "same.jpg", b"one")
    output = tmp_path / "output"
    output.mkdir()
    (output / "notes").write_text("keep")
    if problem == "missing":
        image.unlink()
    elif problem in ("image", "label"):
        sample(tmp_path, "other", "same.jpg" if problem == "image" else "same.png", b"two")
    else:
        destination = output / ("train" if problem == "stale" else "test") / "images"
        destination.mkdir(parents=True)
        (destination / image.name).write_bytes(b"one" if problem == "stale" else b"edited")
    before = snapshot(output)
    with pytest.raises((FileNotFoundError, FileExistsError, ValueError)):
        generator.prepare_data_for_training("input", output)
    assert before == snapshot(output)
