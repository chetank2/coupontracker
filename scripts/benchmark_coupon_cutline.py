"""Test viewport cut-line evidence and crop-level verification on archived screens."""
import argparse
import hashlib
import json
from dataclasses import dataclass
from pathlib import Path

import numpy as np
import torch
from PIL import Image

from benchmark_coupon_completeness import FINAL_CONFIDENCE
from benchmark_coupon_proposal_ranking import final_predictions
from benchmark_coupon_selective_corrections import annotated, confidence, fit_binary, scene_encoder
from check_original_coupon_corpus import iou
from evaluate_coupon_crop_detector import CLASSES, evaluate, score, totals

OFFSETS = (-0.006, 0.0, 0.006)


def cutline_features(image, box, edge, offset):
    left, _, right, _ = box
    y = box[edge * 2 + 1] + offset
    width, height = image.size
    extent = (0, (y - 0.024) * height, width, (y + 0.024) * height)
    patch = image.transform((96, 32), Image.Transform.EXTENT, extent,
                            Image.Resampling.BILINEAR, fillcolor=114)
    pixels = np.asarray(patch, dtype=np.float32) / 255
    if edge == 1:
        pixels = pixels[::-1]
    dx = np.abs(np.diff(pixels, axis=1, prepend=pixels[:, :1]))
    dy = np.abs(np.diff(pixels, axis=0, prepend=pixels[:1]))
    regions = ((0, 8), (8, 15), (15, 17), (17, 24), (24, 32))
    result = [left, right]
    columns = np.arange(96) / 96
    inside = (columns >= left) & (columns < right)
    for start, end in regions:
        for signal in (pixels, dx, dy):
            band = signal[start:end]
            result.extend(band.reshape(-1, 8, 12).mean(axis=(0, 2)))
            result.append(float(band[:, inside].mean()) if inside.any() else 0.0)
            result.append(float(band[:, ~inside].mean()) if (~inside).any() else 0.0)
    return torch.tensor(result, dtype=torch.float32)


def image_gray(path):
    with Image.open(path) as source:
        return source.convert('L')


def fit_models(data, encode):
    lines, line_targets, crops, crop_targets = [], [], [], []
    for (path, scene), known, excluded in annotated(data, 'train', lambda p: (p, encode(p))):
        image = image_gray(path)
        for cls, box in known:
            for edge in (0, 1):
                for offset in OFFSETS:
                    lines.append(cutline_features(image, box, edge, offset))
                    line_targets.append(cls == edge + 1)
        if scene is None:
            continue
        indices = {id(box): index for index, (_, _, box) in enumerate(scene.proposals)}
        emitted = final_predictions(scene.proposals, scene.baseline, scene.quality, FINAL_CONFIDENCE)
        for _, _, box in emitted:
            match = max((iou(box, label) for _, label in known), default=0.0)
            if match < 0.50 and any(iou(box, label) > 0.25 for label in excluded):
                continue
            crops.append(scene.proposal_features[indices[id(box)]])
            crop_targets.append(match < 0.50)
            if not known and not excluded:
                for edge in (0, 1):
                    lines.append(cutline_features(image, box, edge, 0.0))
                    line_targets.append(False)
    print('Cut-line samples:', len(line_targets), 'positive:', sum(line_targets), flush=True)
    print('Emitted crop samples:', len(crop_targets), 'unmatched:', sum(crop_targets), flush=True)
    return fit_binary(lines, line_targets), fit_binary(crops, crop_targets)


@dataclass
class Evidence:
    scene: object
    edge_scores: torch.Tensor
    crop_scores: dict


def read_evidence(path, encode, screen_policy, line_model, crop_model):
    scene = encode(path)
    if scene is None:
        return None
    screen_threshold = screen_policy['vetoThreshold']
    if screen_threshold is not None and confidence(scene.screen_features, screen_policy['screen']) >= screen_threshold:
        return None
    image = image_gray(path)
    features = torch.stack([
        cutline_features(image, box, edge, offset)
        for _, _, box in scene.proposals for edge in (0, 1) for offset in OFFSETS
    ])
    scores = confidence(features, line_model).reshape(len(scene.proposals), 2, -1).amax(dim=2)
    invalid = confidence(scene.proposal_features, crop_model)
    crop_scores = {id(box): float(value) for (_, _, box), value in zip(scene.proposals, invalid)}
    return Evidence(scene, scores, crop_scores)


def predictions(evidence, line_threshold, crop_threshold, threshold):
    if evidence is None:
        return []
    scene = evidence.scene
    probabilities = scene.baseline
    if line_threshold is not None:
        edge_score, edge = evidence.edge_scores.max(dim=1)
        presence = probabilities[:, :3].sum(dim=1)
        new_score = presence * edge_score
        choose = ((evidence.edge_scores >= line_threshold).sum(dim=1) == 1) & (new_score >= threshold)
        base_score, base_class = probabilities.max(dim=1)
        choose &= (base_class != edge + 1) | (base_score < threshold)
        alternative = torch.zeros_like(probabilities)
        alternative[:, 0] = presence - new_score
        alternative[:, 3] = probabilities[:, 3]
        alternative.scatter_(1, (edge + 1)[:, None], new_score[:, None])
        probabilities = torch.where(choose[:, None], alternative, probabilities)
    emitted = final_predictions(scene.proposals, probabilities, scene.quality, threshold)
    if crop_threshold is not None:
        emitted = [item for item in emitted if evidence.crop_scores[id(item[2])] < crop_threshold]
    return emitted


def calibrate(data, encode_evidence):
    validation = list(annotated(data, 'val', encode_evidence))
    scenes = [scene for scene, _, _ in validation]
    rows = [(str(index), index, [
        dict(id=str(i), normalizedBounds=box, completeness=CLASSES[cls])
        for i, (cls, box) in enumerate(known)
    ], 'VALIDATION') for index, (_, known, _) in enumerate(validation)]

    def run(line=None, crop=None):
        return score(rows, lambda index, threshold: predictions(scenes[index], line, crop, threshold),
                     FINAL_CONFIDENCE)

    def safe(result, baseline):
        return all(
            set(b['matchedSurfaceIds']).issubset(a['matchedSurfaceIds'])
            and a['completeOnPartial'] <= b['completeOnPartial']
            and (b['expected'] or a['proposed'] <= b['proposed'])
            for a, b in zip(result, baseline)
        )

    def options(values):
        return sorted({float(v) for v in values if v >= 0.5}, reverse=True)

    baseline = run()
    clipped, line_threshold = baseline, None
    for threshold in options(v for scene in scenes if scene for v in scene.edge_scores.flatten()):
        result = run(line=threshold)
        if safe(result, baseline) and totals(result)['supportedPartialMatched'] > totals(clipped)['supportedPartialMatched']:
            clipped, line_threshold = result, threshold
    final, crop_threshold = clipped, None
    for threshold in options(v for scene in scenes if scene for v in scene.crop_scores.values()):
        result = run(line=line_threshold, crop=threshold)
        if safe(result, clipped) and totals(result)['proposed'] < totals(final)['proposed']:
            final, crop_threshold = result, threshold
    return line_threshold, crop_threshold, dict(baseline=totals(baseline), calibrated=totals(final))


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    for name in ('locator', 'visual', 'ranker', 'ocr', 'presence', 'screen_policy'):
        parser.add_argument(name, type=Path)
    sub = parser.add_subparsers(dest='command', required=True)
    train = sub.add_parser('fit')
    train.add_argument('data', type=Path)
    train.add_argument('output', type=Path)
    test = sub.add_parser('score')
    test.add_argument('policy', type=Path)
    test.add_argument('holdout', type=Path)
    test.add_argument('output', type=Path)
    args = parser.parse_args()
    torch.manual_seed(4207)
    torch.set_num_threads(3)
    scene = scene_encoder(args.locator, args.visual, args.ranker, args.ocr, args.presence)
    screen_policy = torch.load(args.screen_policy, map_location='cpu', weights_only=True)
    if args.command == 'fit':
        line, crop = fit_models(args.data, scene)
        encode = lambda path: read_evidence(path, scene, screen_policy, line, crop)
        line_threshold, crop_threshold, validation = calibrate(args.data, encode)
        print(json.dumps(dict(lineThreshold=line_threshold, cropThreshold=crop_threshold, validation=validation),
                         indent=2))
        torch.save(dict(line=line, crop=crop, lineThreshold=line_threshold, cropThreshold=crop_threshold),
                   args.output)
        return
    policy = torch.load(args.policy, map_location='cpu', weights_only=True)

    def predict(path, threshold):
        evidence = read_evidence(path, scene, screen_policy, policy['line'], policy['crop'])
        return predictions(evidence, policy['lineThreshold'], policy['cropThreshold'], threshold)

    report = evaluate(predict, FINAL_CONFIDENCE, args.holdout)
    report['correctionThresholds'] = {key: policy[key] for key in ('lineThreshold', 'cropThreshold')}
    report['artifactSha256'] = {name: hashlib.sha256(getattr(args, name).read_bytes()).hexdigest()
                                for name in ('locator', 'visual', 'ranker', 'ocr', 'presence',
                                             'screen_policy', 'policy')}
    args.output.write_text(json.dumps(report, indent=2) + '\n')
    print(json.dumps(report['groups'], indent=2))


if __name__ == '__main__':
    main()
