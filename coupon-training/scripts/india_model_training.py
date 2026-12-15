#!/usr/bin/env python3
"""
Model Training Integration for Indian Coupon Recognition

This script prepares the augmented data for model training:
- Splits the data into training, validation, and test sets
- Converts annotations to the required format
- Generates configuration files for training
"""

import hashlib
import os
import json
import random
import shutil
import argparse
import logging
from pathlib import Path
from tqdm import tqdm

# Set up logging
logging.basicConfig(
    level=logging.INFO,
    format='%(asctime)s - %(name)s - %(levelname)s - %(message)s',
    handlers=[
        logging.FileHandler("india_model_training.log"),
        logging.StreamHandler()
    ]
)
logger = logging.getLogger("india_model_training")

# Base directories
BASE_DIR = os.path.join('coupon-training', 'data', 'reddit_india')
AUGMENTED_DIR = os.path.join(BASE_DIR, 'augmented')
TRAINING_DIR = os.path.join(BASE_DIR, 'training')

SPLITS = ("train", "val", "test")


def split_annotations(annotation_files, train_split, val_split, format):
    """Keep every copy of the same image together, independent of traversal order."""
    groups = {}
    image_names = set()
    label_names = set()
    for path in annotation_files:
        annotation = json.loads(path.read_text())
        image = Path(BASE_DIR) / annotation["image_path"]
        label = image.with_suffix(".txt").name if format == "yolo" else path.name
        if image.name.casefold() in image_names or label.casefold() in label_names:
            raise ValueError(f"Duplicate output name for {path}")
        image_names.add(image.name.casefold())
        label_names.add(label.casefold())
        digest = hashlib.sha256(image.read_bytes()).digest()
        groups.setdefault(digest, []).append((image, path, annotation, label))

    ordered = sorted(groups.values(), key=lambda group: min(row[0].name for row in group))
    random.Random(0).shuffle(ordered)
    ordered.sort(key=len, reverse=True)

    total = len(annotation_files)
    train_count, val_count = int(total * train_split), int(total * val_split)
    remaining = dict(zip(SPLITS, (train_count, val_count, total - train_count - val_count)))
    assignments = {split: [] for split in SPLITS}
    sources = set()
    pending = []
    for group in ordered:
        parents = {row[0].parent for row in group}
        if parents - sources and len(group) <= remaining["train"]:
            assignments["train"].extend(group)
            remaining["train"] -= len(group)
            sources.update(parents)
        else:
            pending.append(group)
    for group in pending:
        # SPLITS order breaks quota ties. An indivisible group can exceed a quota.
        split = max(SPLITS, key=remaining.get)
        assignments[split].extend(group)
        remaining[split] -= len(group)
    return assignments


def convert_annotation_to_yolo(annotation, class_mapping):
    """Convert annotation to YOLO format."""
    image_width = annotation["image_width"]
    image_height = annotation["image_height"]
    regions = annotation["regions"]
    
    yolo_annotations = []
    
    for region_name, coords in regions.items():
        if region_name in class_mapping:
            class_id = class_mapping[region_name]
            
            # Convert coordinates to YOLO format
            x_min, y_min, x_max, y_max = coords
            
            # Normalize coordinates
            x_center = (x_min + x_max) / 2 / image_width
            y_center = (y_min + y_max) / 2 / image_height
            width = (x_max - x_min) / image_width
            height = (y_max - y_min) / image_height
            
            # Add to annotations
            yolo_annotations.append(f"{class_id} {x_center} {y_center} {width} {height}")
    
    return yolo_annotations

def prepare_data_for_training(augmented_dir, training_dir, train_split=0.7, val_split=0.15, test_split=0.15, format="yolo"):
    """Prepare data for model training."""
    annotation_files = [
        path for path in Path(augmented_dir).rglob("*")
        if path.is_file() and path.name.lower().endswith("_annotations.json")
    ]
    if not annotation_files:
        raise ValueError(f"No annotations found in {augmented_dir}")
    assignments = split_annotations(annotation_files, train_split, val_split, format)
    output = Path(training_dir)

    # Define class mapping
    class_mapping = {
        "store_name": 0,
        "coupon_code": 1,
        "expiry_date": 2,
        "description": 3,
        "amount": 4,
        "min_purchase": 5
    }
    
    # Validate the complete plan before touching any existing dataset.
    files = {}
    for split, rows in assignments.items():
        for image, path, annotation, label in rows:
            files[output / split / "images" / image.name] = image
            files[output / split / "labels" / label] = (
                "\n".join(convert_annotation_to_yolo(annotation, class_mapping)).encode()
                if format == "yolo" else path
            )

    files[output / "class_mapping.json"] = json.dumps(class_mapping, indent=4).encode()
    if format == "yolo":
        files[output / "dataset.yaml"] = yolo_dataset_yaml(class_mapping).encode()

    directories = [output / split / kind for split in SPLITS for kind in ("images", "labels")]
    for directory in directories:
        if directory.is_symlink() or directory.parent.is_symlink():
            raise FileExistsError(f"Linked output directory: {directory}")
        if directory.exists():
            for existing in directory.iterdir():
                if existing not in files:
                    raise FileExistsError(f"Unexpected output {existing}. Use a clean output directory.")
    for target, source in files.items():
        if target.is_symlink():
            raise FileExistsError(f"Linked output file: {target}")
        if target.exists():
            expected = source.read_bytes() if isinstance(source, Path) else source
            if target.read_bytes() != expected:
                raise FileExistsError(f"Conflicting output {target}. Use a clean output directory.")

    for directory in directories:
        directory.mkdir(parents=True, exist_ok=True)
    for target, source in tqdm(files.items(), desc="Preparing training data"):
        if target.exists():
            continue
        if isinstance(source, Path):
            shutil.copy(source, target)
        else:
            target.write_bytes(source)
    logger.info("Data preparation complete.")


def yolo_dataset_yaml(class_mapping):
    """Create dataset.yaml file for YOLO training."""
    return f"""# YOLOv5 dataset configuration
train: train/images
val: val/images
test: test/images

# Classes
nc: {len(class_mapping)}  # number of classes
names: {list(class_mapping.keys())}  # class names
"""


def main():
    """Main function to prepare data for model training."""
    parser = argparse.ArgumentParser(description='Prepare data for Indian coupon recognition model training.')
    parser.add_argument('--input-dir', default=AUGMENTED_DIR, help='Directory containing augmented images and annotations')
    parser.add_argument('--output-dir', default=TRAINING_DIR, help='Directory to save prepared data')
    parser.add_argument('--train-split', type=float, default=0.7, help='Proportion of data to use for training')
    parser.add_argument('--val-split', type=float, default=0.15, help='Proportion of data to use for validation')
    parser.add_argument('--test-split', type=float, default=0.15, help='Proportion of data to use for testing')
    parser.add_argument('--format', choices=['yolo', 'original'], default='yolo', help='Format to convert annotations to')
    args = parser.parse_args()
    
    prepare_data_for_training(
        args.input_dir, 
        args.output_dir, 
        args.train_split, 
        args.val_split, 
        args.test_split, 
        args.format
    )

if __name__ == "__main__":
    main()
