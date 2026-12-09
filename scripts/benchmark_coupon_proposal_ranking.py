"""Rank alternative coupon proposals with frozen visual evidence and list geometry."""
import argparse
import hashlib
import json
import math
from pathlib import Path

import torch
from PIL import Image
from torch import nn
from torch.utils.data import DataLoader, TensorDataset

from benchmark_coupon_completeness import (
    BACKGROUND, FINAL_CONFIDENCE, PROPOSAL_CONFIDENCE, LayoutBoundaryClassifier,
    boundary_loss, class_probabilities, feature_tensors, labels, layout_context,
)
from check_original_coupon_corpus import iou
from evaluate_coupon_crop_detector import CLASSES, evaluate, ort_predict, score, totals

POOL_IOU = 0.75
FINAL_IOU = 0.40
MATCH_IOU = 0.50


def interval_iou(a, b, c, d):
    intersection = max(0.0, min(b, d) - max(a, c))
    return intersection / max(b - a + d - c - intersection, 1e-6)


def geometry_features(index, proposals):
    _, confidence, (left, top, right, bottom) = proposals[index]
    width, height = right - left, bottom - top
    found = [None, None, None]
    for other_index, (_, other_confidence, (l, t, r, b)) in enumerate(proposals):
        if other_index == index:
            continue
        if b <= top or t >= bottom:
            slot = 0 if b <= top else 1
            gap = top - b if slot == 0 else t - bottom
            alignment = interval_iou(left, right, l, r)
            gap_ratio = gap / height
        elif r <= left or l >= right:
            slot = 2
            gap = max(left - r, l - right)
            alignment = interval_iou(top, bottom, t, b)
            gap_ratio = gap / width
        else:
            continue
        affinity = alignment * other_confidence / (1 + gap_ratio)
        if affinity > (found[slot][0] if found[slot] else 0):
            found[slot] = (affinity, alignment, math.log(width / (r - l)),
                           math.log(height / (b - t)), math.log1p(gap_ratio))
    data = [confidence, left, top, right, bottom, math.log(width), math.log(height)]
    for neighbor in found:
        data.extend(neighbor if neighbor else (0.0,) * 5)
    return data


def edge_profile(edges):
    values = []
    for start, end in ((4, 12), (12, 16), (16, 20), (20, 28)):
        values.extend((
            edges[:, :, 5, start:end, 5:14].mean(dim=(2, 3)),
            edges[:, :, 5, start:end, 82:91].mean(dim=(2, 3)),
            edges[:, :, 6, start:end, 14:82].mean(dim=(2, 3)),
            edges[:, :, 6, start:end, :8].mean(dim=(2, 3)),
        ))
    return torch.stack(values, dim=2).flatten(1)


def scene_encoder(locator, weights, scene_evidence=False, split_evidence=False):
    propose = ort_predict(locator, ['coupon_surface'], tiled=True, preserve_full=True, proposal_iou=POOL_IOU)
    vision = LayoutBoundaryClassifier().eval()
    vision.load_state_dict(torch.load(weights, map_location='cpu', weights_only=True))

    def encode(path):
        proposals = propose(path, PROPOSAL_CONFIDENCE)
        if not proposals:
            return proposals, None, None
        with Image.open(path) as source:
            image = source.convert('RGB')
        features = feature_tensors([layout_context(image, box) for _, _, box in proposals])
        with torch.inference_mode():
            region, edges, layout = (feature.float() / 255 for feature in features)
            if scene_evidence or split_evidence:
                surface = vision.surface[:-1](region)
                boundary = vision.edges(edges.flatten(0, 1)).reshape(-1, 48)
                visual = torch.cat((vision.surface[-1](surface), vision.completeness(boundary)), dim=1)
                embeddings = (surface.reshape(-1, 64, 4, 3).mean(dim=(2, 3)), boundary)
                if split_evidence:
                    global_layout = vision.layout[:-1](layout)
                    visual = visual + vision.layout[-1](global_layout)
                    embeddings += (global_layout.reshape(-1, 64, 4, 3).mean(dim=(2, 3)), edge_profile(edges))
                else:
                    visual = visual + vision.layout(layout)
            else:
                visual = vision(region, edges, layout)
                embeddings = ()
        geometry = torch.tensor([geometry_features(i, proposals) for i in range(len(proposals))])
        return proposals, visual, torch.cat((visual, geometry, *embeddings), dim=1)

    return encode


def labeled_scenes(data, split, encode):
    for path in sorted((data / 'images' / split).glob('*.png')):
        truth = list(labels(data / 'labels' / split / path.with_suffix('.txt').name))
        known = [(cls, box) for cls, box in truth if cls >= 0]
        excluded = [box for cls, box in truth if cls < 0]
        yield (*encode(path), known, excluded)


def examples(scenes):
    rows = []
    for proposals, logits, features, known, excluded in scenes:
        for index, (_, _, box) in enumerate(proposals):
            overlap, cls = max(((iou(box, target), cls) for cls, target in known),
                               default=(0.0, BACKGROUND))
            if overlap < MATCH_IOU and any(iou(box, target) > 0.25 for target in excluded):
                continue
            rows.append((features[index], logits[index], cls if overlap >= MATCH_IOU else BACKGROUND, overlap))
    if not rows:
        raise ValueError('No proposal examples')
    features, logits, targets, overlap = zip(*rows)
    return TensorDataset(torch.stack(features), torch.stack(logits), torch.tensor(targets),
                         torch.tensor(overlap))


def ranker(inputs):
    model = nn.Sequential(nn.Linear(inputs, 48), nn.ReLU(), nn.Linear(48, 5))
    nn.init.zeros_(model[-1].weight)
    nn.init.zeros_(model[-1].bias)
    return model


def validation_metrics(scenes, model, mean, scale):
    def predict(index, threshold):
        proposals, logits, features, _, _ = scenes[index]
        if not proposals:
            return []
        adjusted = model((features - mean) / scale)
        probabilities = class_probabilities(logits + adjusted[:, :4], True, True)
        return final_predictions(proposals, probabilities, adjusted[:, 4].sigmoid(), threshold)

    rows = [(str(index), index, [
        dict(id=str(i), normalizedBounds=box, completeness=CLASSES[cls])
        for i, (cls, box) in enumerate(known)
    ], 'VALIDATION') for index, (_, _, _, known, _) in enumerate(scenes)]
    report = totals(score(rows, predict, FINAL_CONFIDENCE))
    negatives = sum(not surfaces for _, _, surfaces, _ in rows)
    partial = report['supportedPartialExpected']
    return [
        report['fullMatches'] / max(1, report['fullBoxes']),
        *(v['matched'] / max(1, v['expected']) for v in report['partialByEdge'].values()),
        1 - report['negativeScreensWithProposals'] / max(1, negatives),
        report['matched'] / max(1, report['proposed']),
        max(0, 1 - report['completeOnPartial'] / max(1, partial)),
    ]


def fit(data, encode, output, scene_evidence=False):
    train = examples(labeled_scenes(data, 'train', encode))
    val_scenes = list(labeled_scenes(data, 'val', encode))
    val = examples(val_scenes)
    train_features, _, train_targets, _ = train.tensors
    counts = train_targets.bincount(minlength=4)
    if counts.min().item() == 0 or val.tensors[2].bincount(minlength=4).min().item() == 0:
        raise ValueError('Both splits must contain all four classes')
    mean = train_features.mean(dim=0)
    scale = train_features.std(dim=0, unbiased=False).clamp_min(0.05)
    model = ranker(mean.numel())
    optimizer = torch.optim.AdamW(model.parameters(), lr=0.003)
    weights = counts.sum() / (4 * counts.float())
    batches = DataLoader(train, batch_size=64, shuffle=True)

    def losses(features, logits, target, overlap):
        corrected = model((features - mean) / scale)
        decision_logits = logits + corrected[:, :4]
        loss = boundary_loss(decision_logits, target, weights)
        quality = nn.functional.binary_cross_entropy_with_logits(corrected[:, 4], overlap)
        return decision_logits, loss + quality

    best = (-1.0, float('-inf'))
    print('Proposal samples:', counts.tolist(), flush=True)
    for epoch in range(1, 41):
        for batch in batches:
            optimizer.zero_grad()
            _, loss = losses(*batch)
            loss.backward()
            optimizer.step()
        with torch.inference_mode():
            logits, loss = losses(*val.tensors)
            confidence, prediction = class_probabilities(logits, True, True).max(dim=1)
            prediction = prediction.masked_fill(confidence < FINAL_CONFIDENCE, -1)
            truth = val.tensors[2]
            recall = torch.stack([(prediction[truth == c] == c).float().mean() for c in range(4)])
            metrics = validation_metrics(val_scenes, model, mean, scale) if scene_evidence else recall.tolist()
            metric = (sum(metrics) / len(metrics), -float(loss))
        if metric > best:
            best = metric
            torch.save(dict(state=model.state_dict(), mean=mean, scale=scale), output)
        print(epoch, [round(x, 3) for x in metrics], flush=True)


def final_predictions(proposals, probabilities, quality, threshold):
    confidence, classes = probabilities.max(dim=1)
    order = (confidence * quality).argsort(descending=True)
    accepted = []
    for index in order.tolist():
        cls, score, box = int(classes[index]), float(confidence[index]), proposals[index][2]
        if cls == BACKGROUND or score < threshold:
            continue
        if any(iou(box, previous) > FINAL_IOU for _, _, previous in accepted):
            continue
        accepted.append((cls, score, box))
    return accepted


def candidate(encode, weights):
    saved = torch.load(weights, map_location='cpu', weights_only=True)
    mean, scale = saved['mean'], saved['scale']
    model = ranker(mean.numel()).eval()
    model.load_state_dict(saved['state'])

    def predict(path, threshold):
        proposals, logits, features = encode(path)
        if not proposals:
            return []
        with torch.inference_mode():
            corrected = model((features - mean) / scale)
            probabilities = class_probabilities(logits + corrected[:, :4], True, True)
            return final_predictions(proposals, probabilities, corrected[:, 4].sigmoid(), threshold)

    return predict


def main():
    ap = argparse.ArgumentParser(description=__doc__)
    ap.add_argument('locator', type=Path)
    ap.add_argument('visual_classifier', type=Path)
    ap.add_argument('--scene-evidence', action='store_true')
    sub = ap.add_subparsers(dest='command', required=True)
    train = sub.add_parser('fit')
    train.add_argument('data', type=Path)
    train.add_argument('output', type=Path)
    test = sub.add_parser('score')
    test.add_argument('ranker', type=Path)
    test.add_argument('holdout', type=Path)
    test.add_argument('output', type=Path)
    args = ap.parse_args()
    torch.manual_seed(4207)
    torch.set_num_threads(3)
    encode = scene_encoder(args.locator, args.visual_classifier, scene_evidence=args.scene_evidence)
    if args.command == 'fit':
        fit(args.data, encode, args.output, scene_evidence=args.scene_evidence)
        return
    report = evaluate(candidate(encode, args.ranker), FINAL_CONFIDENCE, args.holdout)
    report['artifactSha256'] = {key: hashlib.sha256(path.read_bytes()).hexdigest()
                                for key, path in (('geometry', args.locator),
                                                  ('classifier', args.visual_classifier),
                                                  ('ranker', args.ranker))}
    report.update(proposalConfidence=PROPOSAL_CONFIDENCE, proposalIoU=POOL_IOU, finalIoU=FINAL_IOU)
    if args.scene_evidence:
        report['sceneEvidence'] = True
    args.output.write_text(json.dumps(report, indent=2) + '\n')
    print(json.dumps(report['groups'], indent=2))


if __name__ == '__main__':
    main()
