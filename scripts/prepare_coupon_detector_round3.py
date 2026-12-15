"""Replay the previous training split with new real crop labels and a fresh holdout."""
import argparse
import hashlib
import json
from collections import Counter
from pathlib import Path
from shutil import copyfile

from PIL import Image

from prepare_coupon_detector_round2 import LABELS, ROOT, write_sample


def read_rows(path):
    manifest = json.loads(path.read_text())
    if manifest['schemaVersion'] != 1:
        raise ValueError(f'Unsupported label schema: {path}')
    return manifest['archivedScreens']


def fingerprint(path):
    with Image.open(path) as source:
        image = source.convert('RGB')
        pixels = hashlib.sha256(image.tobytes()).digest()
        small = image.convert('L').resize((17, 16), Image.Resampling.LANCZOS).tobytes()
    bits = 0
    for y in range(16):
        for x in range(16):
            offset = y * 17 + x
            bits = (bits << 1) | (small[offset] > small[offset + 1])
    return pixels, bits


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('replay', type=Path, help='Prepared dataset from a previous round')
    parser.add_argument('output', type=Path)
    parser.add_argument('--labels', type=Path, default=LABELS / 'coupon_crop_detector_round3.json')
    parser.add_argument('--regression-holdout', type=Path, action='append', default=[])
    parser.add_argument('--keep-replay-training', action='store_true',
                        help='Replay all training examples when the source is already balanced')
    args = parser.parse_args()
    out = args.output.resolve()
    if out.exists() and (not out.is_dir() or any(out.iterdir())):
        parser.error('output must be a new or empty directory')

    added = read_rows(args.labels)
    if len({row['id'] for row in added}) != len(added):
        raise ValueError('Label IDs must be unique')
    if {row['split'] for row in added} != {'train', 'fresh_real'}:
        raise ValueError('Expected new training and fresh test labels')
    training = [row for row in added if row['split'] == 'train']
    holdout = [row for row in added if row['split'] == 'fresh_real']
    if {row['family'] for row in training} & {row['family'] for row in holdout}:
        raise ValueError('A new layout family spans training and the fresh test')
    for row in added:
        if hashlib.sha256((ROOT / row['file']).read_bytes()).hexdigest() != row['sha256']:
            raise ValueError(f'Image differs from labels: {row["id"]}')
        for surface in row['surfaces']:
            left, top, right, bottom = surface['box']
            if surface['cls'] not in range(3) or not (0 <= left < right <= 1 and 0 <= top < bottom <= 1):
                raise ValueError(f'Invalid box: {row["id"]}')

    # Keep all real examples and existing clip labels. Replay fewer rendered
    # examples so the real captures have more influence than in round two.
    replay = {}
    for split in ('train', 'val'):
        images = sorted((args.replay / 'images' / split).glob('*.png'))
        if not images:
            raise ValueError(f'Missing replay images: {split}')
        if split == 'train' and not args.keep_replay_training:
            retained = [image for image in images if image.stem.startswith(('archive_', 'clip_'))]
            for prefix, count in (('detail_', 20), ('list_', 12), ('negative_', 6)):
                rendered = [image for image in images if image.stem.startswith(prefix)]
                retained.extend(rendered[:count])
            images = retained
        replay[split] = images

    oracle = json.loads((ROOT / 'app/src/androidTest/assets/oracle/original_coupon_corpus.json').read_text())
    old_holdout = read_rows(args.replay / 'holdout.json')
    for path in args.regression_holdout:
        old_holdout.extend(read_rows(path))
    scored_paths = [ROOT / 'Coupons ' / row['file'] for row in oracle['cases']]
    scored_paths += [ROOT / row['file'] for row in old_holdout + holdout]
    scored = {path: fingerprint(path) for path in scored_paths}
    train_val = replay['train'] + replay['val'] + [ROOT / row['file'] for row in training]
    for path in train_val:
        pixels, bits = fingerprint(path)
        for test_path, (test_pixels, test_bits) in scored.items():
            if pixels == test_pixels or (bits ^ test_bits).bit_count() <= 12:
                raise ValueError(f'Training or validation image resembles a scored image: {path} and {test_path}')

    for split, images in replay.items():
        image_dir = out / 'images' / split
        label_dir = out / 'labels' / split
        image_dir.mkdir(parents=True)
        label_dir.mkdir(parents=True)
        for image in images:
            label = image.with_suffix('.txt').name
            copyfile(image, image_dir / image.name)
            copyfile(args.replay / 'labels' / split / label, label_dir / label)
    for row in training:
        if (out / 'images' / 'train' / f'{row["id"]}.png').exists():
            raise ValueError(f'New label ID would replace a replay image: {row["id"]}')
        with Image.open(ROOT / row['file']) as image:
            write_sample(out, 'train', row['id'], image.convert('RGB'), row['surfaces'])
    (out / 'data.yaml').write_text(f'path: {out}\ntrain: images/train\nval: images/val\n'
                                 'names: [coupon_complete, coupon_partial_top, coupon_partial_bottom]\n')
    (out / 'holdout.json').write_text(json.dumps(dict(schemaVersion=1, archivedScreens=holdout), indent=2) + '\n')
    print(f'Checked {len(train_val)} training and validation images against {len(scored)} scored images')
    for split, rows in (('New training', training), ('Fresh holdout', holdout)):
        print(split, dict(Counter(row['family'] for row in rows)),
              dict(Counter(box['cls'] for row in rows for box in row['surfaces'])))


if __name__ == '__main__':
    main()
