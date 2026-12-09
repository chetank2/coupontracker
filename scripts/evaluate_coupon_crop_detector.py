"""Evaluate a three-class YOLO ONNX coupon detector with frozen crop labels.

Model output is a decoded [1, 7, candidates] tensor in model-input pixels:
center x/y, width/height, then three class scores. Inference is local CPU.
"""
import argparse
import ast
import hashlib
import json
from pathlib import Path
from statistics import mean

import numpy as np
import onnxruntime as ort
from PIL import Image

from check_original_coupon_corpus import iou, normalized_bounds, one_to_one_matches

ROOT = Path(__file__).resolve().parents[1]
CLASSES = ['COMPLETE', 'PARTIAL_TOP', 'PARTIAL_BOTTOM']
KINDS = ['NUMERIC', 'MANUAL_DETAIL', 'NEGATIVE', 'UNSEEN']
YOLO_CLASSES = ['coupon_complete', 'coupon_partial_top', 'coupon_partial_bottom']


def expected(cases, detail_bounds, source_root):
    required = {str(c['catalogNumber']) for c in cases if c['oracleKind'] == 'FIELD_ONLY'}
    if detail_bounds.keys() != required:
        raise ValueError('Manual detail labels must cover exactly the field-only cases')
    for case in cases:
        kind = case['oracleKind']
        number = str(case['catalogNumber'])
        surfaces = []
        for surface in case['surfaces']:
            completeness = surface['completeness']
            if completeness == 'PARTIAL':
                edges = surface['clippedEdges']
                # The model has no horizontal-clipping class. Count these as
                # expected surfaces but do not credit a top/bottom prediction.
                completeness = (
                    f'PARTIAL_{edges[0].upper()}' if edges in (['top'], ['bottom'])
                    else 'PARTIAL_OTHER'
                )
            surfaces.append({**surface, 'completeness': completeness})
        if kind == 'FIELD_ONLY':
            surfaces = [{
                'id': f'detail-{number}', 'completeness': 'COMPLETE',
                'normalizedBounds': detail_bounds[number]
            }]
            kind = 'MANUAL_DETAIL'
        path = source_root / case['file']
        if hashlib.sha256(path.read_bytes()).hexdigest() != case['sha256']:
            raise ValueError(f'Original image hash mismatch: {case["file"]}')
        yield number, path, surfaces, kind


def unseen(sources, groups):
    for row in sources:
        if row['split'] in groups:
            shapes = [{
                'id': f'unseen-{row["id"]}-{i}',
                'normalizedBounds': item['box'],
                'completeness': CLASSES[item['cls']]
            } for i, item in enumerate(row['surfaces'])]
            path = ROOT / row['file']
            if hashlib.sha256(path.read_bytes()).hexdigest() != row['sha256']:
                raise ValueError(f'Held-out image hash mismatch: {row["id"]}')
            yield str(row['id']), path, shapes, groups[row['split']]


def ort_predict(model, class_names=YOLO_CLASSES, *, tiled=False, preserve_full=False,
                quadrants=False, proposal_iou=0.4):
    if not 0 < proposal_iou <= 1:
        raise ValueError('proposal_iou must be in (0, 1]')
    opts = ort.SessionOptions()
    opts.intra_op_num_threads = 3
    opts.inter_op_num_threads = 1
    session = ort.InferenceSession(str(model), opts, providers=['CPUExecutionProvider'])
    first, = session.get_inputs()
    batch, channels, input_h, input_w = first.shape
    if batch != 1 or channels != 3 or first.type != 'tensor(float)' or not (
        isinstance(input_h, int) and isinstance(input_w, int) and min(input_h, input_w) > 0
    ):
        raise ValueError(f'Expected a fixed float RGB NCHW model input, got {first.shape}')
    names = ast.literal_eval(session.get_modelmeta().custom_metadata_map.get('names', '{}'))
    expected_names = dict(enumerate(class_names))
    if names != expected_names:
        raise ValueError(f'Model class order differs from benchmark: {names}')

    def predict_image(image, threshold):
        width, height = image.size
        scale = min(input_w / width, input_h / height)
        size = max(1, round(width * scale)), max(1, round(height * scale))
        left, top = (input_w - size[0]) // 2, (input_h - size[1]) // 2
        padded = Image.new('RGB', (input_w, input_h), (114, 114, 114))
        padded.paste(image.resize(size, Image.Resampling.BILINEAR), (left, top))
        tensor = np.asarray(padded, dtype=np.float32).transpose(2, 0, 1)[None] / 255
        output, = session.run(None, {first.name: tensor})
        channels, rows = output[0].shape
        if channels != 4 + len(class_names):
            raise ValueError(f'Unexpected output shape for {class_names}: {(channels, rows)}')
        items = output[0].T
        classes = items[:, 4:].argmax(axis=1)
        scores = items[:, 4:].max(axis=1)
        detections = []
        for i in np.argsort(scores)[::-1]:
            score = float(scores[i])
            if score < threshold:
                break
            if not np.isfinite(items[i]).all():
                continue
            cx, cy, box_width, box_height = (float(v) for v in items[i, :4])
            box = [
                (cx - box_width / 2 - left) / (scale * width),
                (cy - box_height / 2 - top) / (scale * height),
                (cx + box_width / 2 - left) / (scale * width),
                (cy + box_height / 2 - top) / (scale * height),
            ]
            box = [min(1.0, max(0.0, value)) for value in box]
            cls = int(classes[i])
            if box[0] >= box[2] or box[1] >= box[3]:
                continue
            if any(prior_class == cls and iou(box, prior_box) > proposal_iou
                   for prior_class, _, prior_box in detections):
                continue
            detections.append((cls, score, box))
            if len(detections) == 50:
                break
        return detections

    def predict(path, threshold):
        with Image.open(path) as source:
            image = source.convert('RGB')
        detections = predict_image(image, threshold)
        width, height = image.size
        if not tiled or height <= width:
            return detections
        tile_height = round(height * 0.60)

        def tile_detections(tile_width):
            tile_scale = min(input_w / tile_width, input_h / tile_height)
            x_margin = 8 / (tile_width * tile_scale)
            y_margin = 8 / (tile_height * tile_scale)
            for y in (0, height - tile_height):
                for x in sorted({0, width - tile_width}):
                    tile = image.crop((x, y, x + tile_width, y + tile_height))
                    for cls, confidence, (left, top, right, bottom) in predict_image(tile, threshold):
                        if ((x > 0 and left < x_margin) or
                            (x + tile_width < width and right > 1 - x_margin) or
                            (y > 0 and top < y_margin) or
                            (y + tile_height < height and bottom > 1 - y_margin)):
                            continue
                        if tile_width != width:
                            left = (x + left * tile_width) / width
                            right = (x + right * tile_width) / width
                        yield cls, confidence, [
                            left, (y + top * tile_height) / height,
                            right, (y + bottom * tile_height) / height,
                        ]

        # A zoomed view can add a small card without replacing a full-image panel.
        merged = detections if preserve_full else []
        vertical = list(tile_detections(width))
        batches = [vertical if preserve_full else detections + vertical]
        if quadrants:
            batches.append(tile_detections(round(width * 0.60)))
        for batch in batches:
            for cls, confidence, box in sorted(batch, key=lambda row: row[1], reverse=True):
                if len(merged) >= 50:
                    return merged
                if any(prior_class == cls and iou(box, prior_box) > proposal_iou
                       for prior_class, _, prior_box in merged):
                    continue
                merged.append((cls, confidence, box))
        return merged

    return predict


def score(rows, predict, threshold):
    output = []
    for number, path, surfaces, kind in rows:
        detections = predict(path, threshold)
        actual = []
        for index, (cls, confidence, box) in enumerate(detections):
            left, top, right, bottom = box
            actual.append(dict(
                candidateId=index, completeness=CLASSES[cls], score=confidence,
                normalizedLeft=left, normalizedTop=top, normalizedRight=right, normalizedBottom=bottom
            ))
        matches = one_to_one_matches(surfaces, actual)
        full = {surface['id'] for surface in surfaces if surface['completeness'] == 'COMPLETE'}
        partial = [s for s in surfaces if s['completeness'] != 'COMPLETE']
        supported_partial = {
            surface['id'] for surface in partial if surface['completeness'] in CLASSES
        }
        clipped_by_edge = {
            edge: {s['id'] for s in partial if s['completeness'] == f'PARTIAL_{edge.upper()}'}
            for edge in ('top', 'bottom')
        }
        full_on_partial = sum(
            item['completeness'] == 'COMPLETE' and any(
                iou(s['normalizedBounds'], normalized_bounds(item)) >= 0.5
                for s in partial
            ) for item in actual
        )
        output.append(dict(
            case=number, kind=kind, expected=len(surfaces), proposed=len(actual),
            completeOnPartial=full_on_partial, matched=len(matches), fullExpected=len(full),
            matchedSurfaceIds=sorted(matches),
            supportedPartialExpected=len(supported_partial),
            supportedPartialMatched=len(supported_partial & matches.keys()),
            partialByEdge={edge: {'expected': len(ids), 'matched': len(ids & matches.keys())}
                           for edge, ids in clipped_by_edge.items()},
            fullMatched=len(full & matches.keys()), ious=[m['iou'] for m in matches.values()], detections=actual
        ))
    return output


def totals(rows):
    pos = [r for r in rows if r['expected']]
    neg = [r for r in rows if not r['expected']]
    ious = [value for row in rows for value in row['ious']]
    return dict(
        screens=len(rows), fullBoxes=sum(r['fullExpected'] for r in rows),
        fullMatches=sum(r['fullMatched'] for r in rows), expected=sum(r['expected'] for r in rows),
        proposed=sum(r['proposed'] for r in rows), matched=sum(r['matched'] for r in rows),
        completeOnPartial=sum(r['completeOnPartial'] for r in rows),
        supportedPartialExpected=sum(r['supportedPartialExpected'] for r in rows),
        supportedPartialMatched=sum(r['supportedPartialMatched'] for r in rows),
        partialByEdge={edge: {key: sum(r['partialByEdge'][edge][key] for r in rows)
                              for key in ('expected', 'matched')}
                       for edge in ('top', 'bottom')},
        screensWithFullMatch=sum(bool(r['fullMatched']) for r in pos),
        negativeScreensWithProposals=sum(bool(r['proposed']) for r in neg),
        meanMatchIoU=round(mean(ious), 3) if ious else None
    )


def evaluate(predict, confidence, holdout_path=None):
    cases = json.loads((ROOT / 'app/src/androidTest/assets/oracle/original_coupon_corpus.json').read_text())['cases']
    benchmark = json.loads((ROOT / 'app/src/test/resources/corpus/coupon_crop_detector_benchmark.json').read_text())
    if benchmark['schemaVersion'] != 1:
        raise ValueError('Unsupported benchmark label schema')
    holdout = json.loads(holdout_path.read_text()) if holdout_path else benchmark
    if holdout['schemaVersion'] != 1:
        raise ValueError('Unsupported holdout schema')
    holdout_groups = (
        {'fresh_real': 'FRESH_REAL', 'fresh_rendered': 'FRESH_RENDERED'}
        if holdout_path else {'unseen': 'UNSEEN'}
    )
    holdout_rows = holdout['archivedScreens']
    holdout_hashes = [row['sha256'] for row in holdout_rows if row['split'] in holdout_groups]
    if len(holdout_hashes) != len(set(holdout_hashes)) or (
        set(holdout_hashes) & {case['sha256'] for case in cases}
    ):
        raise ValueError('Holdout duplicates another scored image')
    all_rows = score(expected(cases, benchmark['detailPanelBounds'], ROOT / 'Coupons '), predict, confidence)
    all_rows += score(unseen(holdout_rows, holdout_groups), predict, confidence)
    kinds = KINDS[:-1] + list(holdout_groups.values())
    groups = {kind: totals([row for row in all_rows if row['kind'] == kind]) for kind in kinds}
    return dict(confidence=confidence, groups=groups, cases=all_rows)


if __name__ == '__main__':
    ap = argparse.ArgumentParser(description=__doc__)
    ap.add_argument('model', type=Path)
    ap.add_argument('output', type=Path)
    ap.add_argument('--confidence', type=float, default=0.25)
    ap.add_argument('--holdout', type=Path, help='Use a new hash-pinned holdout manifest')
    args = ap.parse_args()
    if not 0 < args.confidence <= 1:
        ap.error('--confidence must be in (0, 1]')
    report = evaluate(ort_predict(args.model), args.confidence, args.holdout)
    report['modelSha256'] = hashlib.sha256(args.model.read_bytes()).hexdigest()
    args.output.write_text(json.dumps(report, indent=2) + '\n')
    print(json.dumps(report['groups'], indent=2))
