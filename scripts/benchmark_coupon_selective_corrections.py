"""Calibrate selective clip and negative-screen corrections against a frozen baseline."""
import argparse
import hashlib
import json
from dataclasses import dataclass
from pathlib import Path

import torch
from torch import nn

from benchmark_coupon_proposal_ranking import final_predictions
from benchmark_coupon_split_evidence import PRESENCE_FEATURES, SplitEvidence, evidence_encoder
from benchmark_coupon_completeness import FINAL_CONFIDENCE, class_probabilities, labels
from check_original_coupon_corpus import iou
from evaluate_coupon_crop_detector import CLASSES, evaluate, score, totals


@dataclass
class Scene:
    proposals: list
    baseline: torch.Tensor
    alternate: torch.Tensor
    quality: torch.Tensor
    eligible: torch.Tensor
    clip_features: torch.Tensor
    screen_features: torch.Tensor
    proposal_features: torch.Tensor


def scene_encoder(locator, visual, ranker, ocr, presence):
    encode = evidence_encoder(locator, visual, ranker, ocr)
    saved = torch.load(presence, map_location='cpu', weights_only=True)
    mean, scale = saved['mean'], saved['scale']
    model = SplitEvidence(mean.numel()).eval()
    model.load_state_dict(saved['state'])

    def scene(path):
        proposals, logits, features = encode(path)
        if not proposals:
            return None
        with torch.inference_mode():
            correction = model((features - mean) / scale)
            base_logits = logits.clone()
            base_logits[:, :1] += correction[:, :1]
            baseline = class_probabilities(base_logits, True, True)
            alternate_logits = base_logits.clone()
            alternate_logits[:, 1:4] += correction[:, 1:4]
            alternate = class_probabilities(alternate_logits, True, True)
            confidence, cls = alternate.max(dim=1)
            base_confidence, base_cls = baseline.max(dim=1)
            eligible = ((cls == 1) | (cls == 2)) & (confidence >= FINAL_CONFIDENCE)
            eligible &= (cls != base_cls) | (base_confidence < FINAL_CONFIDENCE)
            quality = correction[:, 4].sigmoid()
            clip = torch.cat((features[:, 1 + PRESENCE_FEATURES:], baseline, alternate), dim=1)
            presence_features = features[:, 1:1 + PRESENCE_FEATURES]
            screen = torch.cat((presence_features.mean(dim=0), presence_features.amax(dim=0),
                                baseline.amax(dim=0)))
            proposal_features = torch.cat((presence_features, baseline), dim=1)
            return Scene(proposals, baseline, alternate, quality, eligible, clip, screen, proposal_features)

    return scene


def fit_binary(samples, outcomes):
    x, y = torch.stack(samples), torch.tensor(outcomes, dtype=torch.float32)
    if not y.any() or y.all():
        raise ValueError('A verifier needs both positive and negative training examples')
    mean, scale = x.mean(dim=0), x.std(dim=0, unbiased=False).clamp_min(0.05)
    x = ((x - mean) / scale).clamp(-5, 5)
    model = nn.Linear(x.shape[1], 1)
    optimizer = torch.optim.LBFGS(model.parameters(), max_iter=60, line_search_fn='strong_wolfe')
    weights = torch.where(y > 0, 0.5 / y.mean(), 0.5 / (1 - y.mean()))

    def objective():
        optimizer.zero_grad()
        logits = model(x).flatten()
        loss = nn.functional.binary_cross_entropy_with_logits(logits, y, weight=weights)
        loss = loss + 0.02 * model.weight.square().sum()
        loss.backward()
        return loss

    optimizer.step(objective)
    return dict(mean=mean, scale=scale, weight=model.weight.detach().flatten(), bias=model.bias.detach())


def confidence(features, model):
    standardized = ((features - model['mean']) / model['scale']).clamp(-5, 5)
    return (standardized @ model['weight'] + model['bias']).sigmoid()


def annotated(data, split, encode):
    for path in sorted((data / 'images' / split).glob('*.png')):
        truth = list(labels(data / 'labels' / split / path.with_suffix('.txt').name))
        known = [(cls, box) for cls, box in truth if cls >= 0]
        excluded = [box for cls, box in truth if cls < 0]
        yield encode(path), known, excluded


def fit_verifiers(data, encode):
    clip_samples, clip_labels, screen_samples, screen_labels = [], [], [], []
    for scene, known, excluded in annotated(data, 'train', encode):
        if scene is None:
            continue
        if known or not excluded:
            screen_samples.append(scene.screen_features)
            screen_labels.append(not known)
        for index in scene.eligible.nonzero().flatten().tolist():
            box = scene.proposals[index][2]
            overlap, cls = max(((iou(box, target), cls) for cls, target in known), default=(0, -1))
            if overlap < 0.5 and any(iou(box, target) > 0.25 for target in excluded):
                continue
            clip_samples.append(scene.clip_features[index])
            clip_labels.append(overlap >= 0.5 and int(scene.alternate[index].argmax()) == cls)
    print('Clip verifier examples:', len(clip_labels), 'positive:', sum(clip_labels), flush=True)
    print('Screen verifier examples:', len(screen_labels), 'negative screens:', sum(screen_labels), flush=True)
    return fit_binary(clip_samples, clip_labels), fit_binary(screen_samples, screen_labels)


def predictions(scene, clip_confidence, clip_threshold, threshold):
    probabilities = scene.baseline
    if clip_threshold is not None:
        use_clip = scene.eligible & (clip_confidence >= clip_threshold)
        probabilities = torch.where(use_clip[:, None], scene.alternate, probabilities)
    return final_predictions(scene.proposals, probabilities, scene.quality, threshold)


def calibrate(data, encode, clip_model, screen_model):
    scenes = list(annotated(data, 'val', encode))
    rows = [(str(index), index, [
        dict(id=str(i), normalizedBounds=box, completeness=CLASSES[cls])
        for i, (cls, box) in enumerate(known)
    ], 'VALIDATION') for index, (_, known, _) in enumerate(scenes)]
    clip_scores, screen_scores = [], []
    for scene, _, _ in scenes:
        clip_scores.append(confidence(scene.clip_features, clip_model) if scene else None)
        screen_scores.append(float(confidence(scene.screen_features, screen_model)) if scene else 0.0)

    def run(clip_threshold=None, veto_threshold=None):
        def predict(index, threshold):
            scene = scenes[index][0]
            if scene is None or (veto_threshold is not None and screen_scores[index] >= veto_threshold):
                return []
            return predictions(scene, clip_scores[index], clip_threshold, threshold)
        return score(rows, predict, FINAL_CONFIDENCE)

    baseline = run()
    original = totals(baseline)
    eligible = sorted({float(value) for (scene, _, _), values in zip(scenes, clip_scores) if scene
                       for value in values[scene.eligible] if value >= 0.5}, reverse=True)
    best_clip, clip_threshold, clipped = (original['supportedPartialMatched'], 0, 0), None, baseline
    for threshold in eligible:
        result = run(clip_threshold=threshold)
        if any(not set(b['matchedSurfaceIds']).issubset(a['matchedSurfaceIds'])
               for a, b in zip(result, baseline)):
            continue
        summary = totals(result)
        if (summary['completeOnPartial'] > original['completeOnPartial'] or
            summary['negativeScreensWithProposals'] > original['negativeScreensWithProposals'] or
            summary['supportedPartialMatched'] <= original['supportedPartialMatched']):
            continue
        metric = (summary['supportedPartialMatched'], -summary['completeOnPartial'], -summary['proposed'])
        if metric > best_clip:
            best_clip, clip_threshold, clipped = metric, threshold, result

    best_veto = totals(clipped)['negativeScreensWithProposals']
    veto_threshold, final = None, clipped
    for threshold in sorted({x for x in screen_scores if x >= 0.5}, reverse=True):
        if any(value >= threshold and known for value, (_, known, _) in zip(screen_scores, scenes)):
            continue
        result = run(clip_threshold, threshold)
        negatives = totals(result)['negativeScreensWithProposals']
        if negatives < best_veto:
            best_veto, veto_threshold, final = negatives, threshold, result
    return clip_threshold, veto_threshold, dict(baseline=original, calibrated=totals(final))


def candidate(encode, policy):
    def predict(path, threshold):
        scene = encode(path)
        if scene is None:
            return []
        veto = policy['vetoThreshold']
        if veto is not None and confidence(scene.screen_features, policy['screen']) >= veto:
            return []
        clip = policy['clipThreshold']
        clip_confidence = confidence(scene.clip_features, policy['clip']) if clip is not None else None
        return predictions(scene, clip_confidence, clip, threshold)
    return predict


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    for key in ('locator', 'visual', 'ranker', 'ocr', 'presence'):
        parser.add_argument(key, type=Path)
    sub = parser.add_subparsers(dest='command', required=True)
    train = sub.add_parser('fit')
    train.add_argument('data', type=Path)
    train.add_argument('output', type=Path)
    test = sub.add_parser('score')
    test.add_argument('policy', type=Path)
    test.add_argument('holdout', type=Path)
    test.add_argument('output', type=Path)
    args = parser.parse_args()
    torch.set_num_threads(3)
    torch.manual_seed(4207)
    encode = scene_encoder(args.locator, args.visual, args.ranker, args.ocr, args.presence)
    if args.command == 'fit':
        clip, screen = fit_verifiers(args.data, encode)
        clip_threshold, veto_threshold, validation = calibrate(args.data, encode, clip, screen)
        print(json.dumps(dict(clipThreshold=clip_threshold, vetoThreshold=veto_threshold, validation=validation),
                         indent=2))
        torch.save(dict(clip=clip, screen=screen, clipThreshold=clip_threshold, vetoThreshold=veto_threshold),
                   args.output)
        return
    policy = torch.load(args.policy, map_location='cpu', weights_only=True)
    report = evaluate(candidate(encode, policy), FINAL_CONFIDENCE, args.holdout)
    report['correctionThresholds'] = {key: policy[key] for key in ('clipThreshold', 'vetoThreshold')}
    report['artifactSha256'] = {key: hashlib.sha256(getattr(args, key).read_bytes()).hexdigest()
                                for key in ('locator', 'visual', 'ranker', 'ocr', 'presence', 'policy')}
    args.output.write_text(json.dumps(report, indent=2) + '\n')
    print(json.dumps(report['groups'], indent=2))


if __name__ == '__main__':
    main()
