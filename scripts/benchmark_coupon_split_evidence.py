"""Benchmark separate learned presence and clipping corrections."""
import argparse
import hashlib
import json
import math
from pathlib import Path

import numpy as np
import torch
from torch import nn
from torch.utils.data import DataLoader

from benchmark_coupon_proposal_ranking import (
    FINAL_CONFIDENCE, boundary_loss, class_probabilities, evaluate, examples,
    final_predictions, labeled_scenes, ranker, scene_encoder, validation_metrics,
)

HASH_BINS = 256
PRESENCE_FEATURES = 22 + 64 + 64 + HASH_BINS + 2 + 2


def text_features(lines, box):
    left, top, right, bottom = box
    terms, line_count, coverage = [], 0, 0.0
    for line in lines:
        l, t, r, b = line['bounds']
        intersection = max(0, min(right, r) - max(left, l)) * max(0, min(bottom, b) - max(top, t))
        if intersection <= 0 or intersection < 0.5 * (r - l) * (b - t):
            continue
        line_count += 1
        coverage += intersection / ((right - left) * (bottom - top))
        terms.extend(line['terms'])
    bins = np.asarray(terms, dtype=np.int64) % HASH_BINS
    counts = np.bincount(bins, minlength=HASH_BINS)
    features = np.zeros(HASH_BINS + 2, dtype=np.float32)
    features[:HASH_BINS] = np.log1p(counts) / math.sqrt(max(1, len(terms)))
    features[-2:] = math.log1p(line_count), coverage
    return torch.from_numpy(features)


def evidence_encoder(locator, visual, previous, ocr):
    encode = scene_encoder(locator, visual, split_evidence=True)
    checkpoint = torch.load(previous, map_location='cpu', weights_only=True)
    mean, scale = checkpoint['mean'], checkpoint['scale']
    base = ranker(mean.numel()).eval()
    base.load_state_dict(checkpoint['state'])
    screens = json.loads(ocr.read_text())

    def evidence(path):
        proposals, logits, features = encode(path)
        if not proposals:
            return proposals, None, None
        with torch.inference_mode():
            adjusted = base((features[:, :26] - mean) / scale)
            logits = logits + adjusted[:, :4]
            quality = adjusted[:, 4:5]
            geometry, surface, edges, layout, profile = features[:, 4:].split((22, 64, 48, 64, 32), dim=1)
            lines = screens[str(path.resolve())]
            text = torch.stack([text_features(lines, box) for _, _, box in proposals])
            presence = torch.cat((geometry, surface, layout, text, logits[:, :1], quality), dim=1)
            completeness = torch.cat((geometry, edges, profile, logits[:, 1:], quality), dim=1)
            return proposals, logits, torch.cat((quality, presence, completeness), dim=1)

    return evidence


def head(inputs, outputs):
    layer = nn.Sequential(nn.Linear(inputs, 48), nn.ReLU(), nn.Linear(48, outputs))
    nn.init.zeros_(layer[-1].weight)
    nn.init.zeros_(layer[-1].bias)
    return layer


class SplitEvidence(nn.Module):
    def __init__(self, inputs):
        super().__init__()
        self.presence = head(PRESENCE_FEATURES, 1)
        self.completeness = head(inputs - PRESENCE_FEATURES - 1, 3)

    def forward(self, features):
        quality, presence, completeness = features.split(
            (1, PRESENCE_FEATURES, features.shape[1] - PRESENCE_FEATURES - 1), dim=1)
        return torch.cat((self.presence(presence), self.completeness(completeness), quality), dim=1)


def fit(data, encode, output):
    training = examples(labeled_scenes(data, 'train', encode))
    validation = list(labeled_scenes(data, 'val', encode))
    features, _, targets, _ = training.tensors
    counts = targets.bincount(minlength=4)
    if counts.min().item() == 0:
        raise ValueError('All four classes are required for training')
    mean = features.mean(dim=0)
    scale = features.std(dim=0, unbiased=False).clamp_min(0.05)
    # The locator-quality logit passes through exactly to final ranking.
    mean[0], scale[0] = 0, 1
    model = SplitEvidence(mean.numel())
    optimizer = torch.optim.AdamW(model.parameters(), lr=0.001)
    weights = counts.sum() / (4 * counts.float())
    batches = DataLoader(training, batch_size=64, shuffle=True)
    best = -1.0
    print('Proposal samples:', counts.tolist(), flush=True)
    for epoch in range(1, 41):
        for features, logits, target, _ in batches:
            optimizer.zero_grad()
            corrected = model((features - mean) / scale)
            boundary_loss(logits + corrected[:, :4], target, weights).backward()
            optimizer.step()
        with torch.inference_mode():
            metrics = validation_metrics(validation, model, mean, scale)
        metric = sum(metrics) / len(metrics)
        if metric > best:
            best = metric
            torch.save(dict(state=model.state_dict(), mean=mean, scale=scale, epoch=epoch), output)
        print(epoch, [round(x, 3) for x in metrics], flush=True)


def candidate(encode, weights):
    saved = torch.load(weights, map_location='cpu', weights_only=True)
    mean, scale = saved['mean'], saved['scale']
    model = SplitEvidence(mean.numel()).eval()
    model.load_state_dict(saved['state'])

    def predict(path, threshold):
        proposals, logits, features = encode(path)
        if not proposals:
            return []
        with torch.inference_mode():
            adjusted = model((features - mean) / scale)
            probabilities = class_probabilities(logits + adjusted[:, :4], True, True)
            return final_predictions(proposals, probabilities, adjusted[:, 4].sigmoid(), threshold)

    return predict


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    for key in ('locator', 'visual', 'previous', 'ocr'):
        parser.add_argument(key, type=Path)
    sub = parser.add_subparsers(dest='command', required=True)
    train = sub.add_parser('fit')
    train.add_argument('data', type=Path)
    train.add_argument('output', type=Path)
    test = sub.add_parser('score')
    test.add_argument('weights', type=Path)
    test.add_argument('holdout', type=Path)
    test.add_argument('output', type=Path)
    args = parser.parse_args()
    torch.set_num_threads(3)
    torch.manual_seed(4207)
    encode = evidence_encoder(args.locator, args.visual, args.previous, args.ocr)
    if args.command == 'fit':
        fit(args.data, encode, args.output)
        return
    report = evaluate(candidate(encode, args.weights), FINAL_CONFIDENCE, args.holdout)
    report['artifactSha256'] = {key: hashlib.sha256(getattr(args, key).read_bytes()).hexdigest()
                                for key in ('locator', 'visual', 'previous', 'ocr', 'weights')}
    args.output.write_text(json.dumps(report, indent=2) + '\n')
    print(json.dumps(report['groups'], indent=2))


if __name__ == '__main__':
    main()
