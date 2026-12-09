"""Train and benchmark a context classifier for coupon surface proposals."""
import argparse
import hashlib
import json
from pathlib import Path
from shutil import copyfile

import numpy as np
import torch
from PIL import Image
from torch import nn
from torch.utils.data import DataLoader, TensorDataset

from check_original_coupon_corpus import iou
from evaluate_coupon_crop_detector import evaluate, ort_predict

SIZE = 96
EDGE_HEIGHT = 32
BACKGROUND = 3
PROPOSAL_CONFIDENCE = 0.10
FINAL_CONFIDENCE = 0.50


def context(image, box):
    left, top, right, bottom = box
    dx, dy = 0.08 * (right - left), 0.18 * (bottom - top)
    extent = ((left - dx) * image.width, (top - dy) * image.height,
              (right + dx) * image.width, (bottom + dy) * image.height)
    # Preserve adjacent pixels even if they lie outside the proposed card.
    patch = image.transform((SIZE, SIZE), Image.Transform.EXTENT, extent,
                            Image.Resampling.BILINEAR, fillcolor=(114, 114, 114))
    return np.asarray(patch).transpose(2, 0, 1)


def viewport_context(image, box):
    left, top, right, bottom = box
    width, height = image.size
    margin = max(0.18 * (bottom - top), 0.035)
    columns = np.zeros((1, EDGE_HEIGHT, SIZE), dtype=np.uint8)
    first = max(0, round(left * SIZE))
    last = min(SIZE, round(right * SIZE))
    columns[:, :, first:last] = 255
    edges = []
    for index, edge in enumerate((top, bottom)):
        extent = (0, (edge - margin) * height, width, (edge + margin) * height)
        strip = image.transform((SIZE, EDGE_HEIGHT), Image.Transform.EXTENT, extent,
                                Image.Resampling.BILINEAR, fillcolor=(114, 114, 114))
        pixels = np.asarray(strip).transpose(2, 0, 1)
        if index == 1:
            pixels = pixels[:, ::-1, :]
        edges.append(np.concatenate((pixels, columns)))
    return context(image, box), np.stack(edges)


def boundary_context(image, box):
    region, viewport = viewport_context(image, box)
    left, top, right, bottom = box
    width, height = image.size
    dx = 0.12 * (right - left)
    dy = max(0.18 * (bottom - top), 0.035)
    columns = np.zeros((EDGE_HEIGHT, SIZE), dtype=np.uint8)
    inset = round(SIZE * 0.12 / 1.24)
    columns[:, inset:SIZE-inset] = 255
    local_edges = []
    for index, y in enumerate((top, bottom)):
        extent = ((left - dx) * width, (y - dy) * height,
                  (right + dx) * width, (y + dy) * height)
        gray = np.asarray(image.transform((SIZE, EDGE_HEIGHT), Image.Transform.EXTENT, extent,
                                          Image.Resampling.BILINEAR).convert('L'), dtype=np.int16)
        if index == 1:
            gray = gray[::-1]
        dx_pixels = np.abs(np.diff(gray, axis=1, prepend=gray[:, :1]))
        dy_pixels = np.abs(np.diff(gray, axis=0, prepend=gray[:1]))
        local_edges.append(np.stack((gray, (dx_pixels * 4).clip(0, 255),
                                     (dy_pixels * 4).clip(0, 255), columns)).astype(np.uint8))
    return region, np.concatenate((viewport, np.stack(local_edges)), axis=1)


def classifier(outputs=4, inputs=3):
    return nn.Sequential(
        nn.Conv2d(inputs, 16, 5, stride=2, padding=2), nn.BatchNorm2d(16), nn.ReLU(),
        nn.Conv2d(16, 32, 3, stride=2, padding=1), nn.BatchNorm2d(32), nn.ReLU(),
        nn.Conv2d(32, 48, 3, stride=2, padding=1), nn.BatchNorm2d(48), nn.ReLU(),
        nn.Conv2d(48, 64, 3, stride=2, padding=1), nn.BatchNorm2d(64), nn.ReLU(),
        nn.AdaptiveAvgPool2d((4, 3)), nn.Flatten(), nn.Linear(64 * 4 * 3, outputs),
    )


class ViewportClassifier(nn.Module):
    def __init__(self):
        super().__init__()
        self.surface = classifier(outputs=1)
        self.edge = nn.Sequential(
            nn.Conv2d(4, 16, 5, stride=2, padding=2), nn.BatchNorm2d(16), nn.ReLU(),
            nn.Conv2d(16, 24, 3, stride=2, padding=1), nn.BatchNorm2d(24), nn.ReLU(),
            nn.Conv2d(24, 32, 3, stride=2, padding=1), nn.BatchNorm2d(32), nn.ReLU(),
            nn.AdaptiveAvgPool2d((3, 4)), nn.Flatten(), nn.Linear(32 * 3 * 4, 1),
        )

    def forward(self, region, edges):
        clipped = self.edge(edges.flatten(0, 1)).reshape(-1, 2)
        return torch.cat((self.surface(region), clipped), dim=1)


class BoundaryClassifier(nn.Module):
    def __init__(self):
        super().__init__()
        self.surface = classifier(outputs=1)
        self.edges = nn.Sequential(
            nn.Conv2d(8, 16, 5, stride=2, padding=2), nn.BatchNorm2d(16), nn.ReLU(),
            nn.Conv2d(16, 24, 3, stride=2, padding=1), nn.BatchNorm2d(24), nn.ReLU(),
            nn.Conv2d(24, 32, 3, stride=2, padding=1), nn.BatchNorm2d(32), nn.ReLU(),
            nn.AdaptiveAvgPool2d((3, 4)), nn.Flatten(), nn.Linear(32 * 3 * 4, 24), nn.ReLU(),
        )
        self.completeness = nn.Linear(48, 3)

    def forward(self, region, edges):
        evidence = self.edges(edges.flatten(0, 1)).reshape(-1, 48)
        return torch.cat((self.surface(region), self.completeness(evidence)), dim=1)


def layout_context(image, box):
    region, edges = boundary_context(image, box)
    pixels = np.asarray(image.resize((SIZE, SIZE), Image.Resampling.BILINEAR)).transpose(2, 0, 1)
    mask = np.zeros((1, SIZE, SIZE), dtype=np.uint8)
    left, top, right, bottom = (min(SIZE, max(0, round(coordinate * SIZE))) for coordinate in box)
    mask[:, top:bottom, left:right] = 255
    return region, edges, np.concatenate((pixels, mask))


class LayoutBoundaryClassifier(BoundaryClassifier):
    def __init__(self):
        super().__init__()
        self.requires_grad_(False)
        self.layout = classifier(inputs=4)
        nn.init.zeros_(self.layout[-1].weight)
        nn.init.zeros_(self.layout[-1].bias)

    def train(self, mode=True):
        super().train(mode)
        self.surface.eval()
        self.edges.eval()
        self.completeness.eval()
        return self

    def forward(self, region, edges, layout):
        return super().forward(region, edges) + self.layout(layout)


def class_probabilities(logits, viewport, boundary=False):
    if boundary:
        surface = logits[:, :1].sigmoid()
        return torch.cat((surface * logits[:, 1:].softmax(dim=1), 1 - surface), dim=1)
    if not viewport:
        return logits.softmax(dim=1)
    surface, top, bottom = logits.sigmoid().unbind(dim=1)
    return torch.stack((
        surface * (1 - top) * (1 - bottom),
        surface * top * (1 - bottom),
        surface * (1 - top) * bottom,
        1 - surface + surface * top * bottom,
    ), dim=1)


def viewport_loss(logits, target, class_weights):
    positive = target != BACKGROUND
    edges = torch.stack((target == 1, target == 2), dim=1)
    presence_loss = nn.functional.binary_cross_entropy_with_logits(
        logits[:, 0], positive.float(), reduction='none')
    edge_loss = nn.functional.binary_cross_entropy_with_logits(
        logits[:, 1:], edges.float(), reduction='none').mean(dim=1)
    weights = class_weights[target]
    return ((presence_loss + positive * edge_loss) * weights).sum() / weights.sum()


def boundary_loss(logits, target, class_weights):
    positive = target != BACKGROUND
    presence = nn.functional.binary_cross_entropy_with_logits(
        logits[:, 0], positive.float(), reduction='none')
    completeness = nn.functional.cross_entropy(
        logits[:, 1:], target.clamp(max=2), reduction='none')
    weights = class_weights[target]
    return ((presence + positive * completeness) * weights).sum() / weights.sum()


def labels(path):
    for line in path.read_text().splitlines():
        cls, x, y, w, h = line.split()
        x, y, w, h = map(float, (x, y, w, h))
        yield int(cls), (x - w/2, y - h/2, x + w/2, y + h/2)


def prepare_geometry(data, output):
    if output.exists() and (not output.is_dir() or any(output.iterdir())):
        raise ValueError('Output must be a new or empty directory')
    for split in ('train', 'val'):
        images = sorted((data / 'images' / split).glob('*.png'))
        if not images:
            raise ValueError(f'Missing images: {split}')
        image_dir, label_dir = (output / name / split for name in ('images', 'labels'))
        image_dir.mkdir(parents=True)
        label_dir.mkdir(parents=True)
        for image in images:
            label = image.with_suffix('.txt').name
            boxes = (data / 'labels' / split / label).read_text().splitlines()
            copyfile(image, image_dir / image.name)
            (label_dir / label).write_text(''.join(f'0 {box.split(maxsplit=1)[1]}\n' for box in boxes))
    (output / 'data.yaml').write_text(f'path: {output.resolve()}\ntrain: images/train\nval: images/val\n'
                                      'names: [coupon_surface]\n')


def feature_tensors(features):
    columns = zip(*features) if isinstance(features[0], tuple) else (features,)
    return tuple(torch.from_numpy(np.stack(column)) for column in columns)


def examples(data, split, mine, extract, positive_iou=0.60):
    rng = np.random.default_rng(4207 if split == 'train' else 8131)
    features, classes = [], []
    for path in sorted((data / 'images' / split).glob('*.png')):
        annotations = list(labels(data / 'labels' / split / path.with_suffix('.txt').name))
        truth = [(cls, box) for cls, box in annotations if cls >= 0]
        ignored = [box for cls, box in annotations if cls < 0]
        with Image.open(path) as source:
            image = source.convert('RGB')

        def add(cls, box):
            features.append(extract(image, box))
            classes.append(cls)

        for cls, box in truth:
            add(cls, box)
            if split == 'train':
                left, top, right, bottom = box
                scale = np.array([right - left, bottom - top] * 2)
                for _ in range(4):
                    add(cls, np.asarray(box) + rng.uniform(-0.06, 0.06, size=4) * scale)
        for _, _, box in mine(path, PROPOSAL_CONFIDENCE):
            overlap, cls = max(((iou(box, target), cls) for cls, target in truth),
                               default=(0, BACKGROUND))
            if overlap >= positive_iou:
                add(cls, box)
            elif overlap <= 0.25 and not any(iou(box, excluded) > 0.25 for excluded in ignored):
                add(BACKGROUND, box)
        if not annotations:
            for _ in range(8):
                w, h = rng.uniform((0.25, 0.10), (0.9, 0.6))
                x, y = rng.uniform(0, (1-w, 1-h))
                add(BACKGROUND, (x, y, x+w, y+h))
    return TensorDataset(*feature_tensors(features), torch.tensor(classes))


def sticky_edge_pairs(data):
    pairs = []
    for path in sorted((data / 'images' / 'train').glob('*.png')):
        if path.stem.startswith(('clip_', 'list_')):
            continue  # Use photographed or captured chrome for the simulated cut.
        truth = list(labels(data / 'labels' / 'train' / path.with_suffix('.txt').name))
        clipped = {cls - 1: box for cls, box in truth if cls in (1, 2)}
        whole = [box for cls, box in truth if cls == 0]
        if not clipped or not whole:
            continue
        with Image.open(path) as source:
            image = source.convert('RGB')
        for edge, observed_box in clipped.items():
            _, observed = viewport_context(image, observed_box)
            exterior = observed[edge, :3, :EDGE_HEIGHT // 2]
            for box in whole:
                _, intact = viewport_context(image, box)
                for fraction in (0.04, 0.12, 0.30):
                    cut = list(box)
                    height = box[3] - box[1]
                    cut[1 + 2 * edge] += height * fraction * (1 if edge == 0 else -1)
                    _, simulated = viewport_context(image, cut)
                    simulated[edge, :3, :EDGE_HEIGHT // 2] = exterior
                    pairs.append((intact[edge], simulated[edge]))
    if not pairs:
        raise ValueError('Sticky-edge training needs real captures with whole and clipped cards')
    return torch.from_numpy(np.asarray(pairs))


def fit(data, proposal_miner, output, viewport=False, sticky_pairs=False, boundary=False,
        initialize_layout=None, quadrants=False):
    layout = initialize_layout is not None
    if layout:
        model = LayoutBoundaryClassifier()
        base_weights = torch.load(initialize_layout, map_location='cpu', weights_only=True)
        expected = {key for key in model.state_dict() if not key.startswith('layout.')}
        if set(base_weights) != expected:
            raise ValueError('Expected an unmodified boundary classifier checkpoint')
        model.load_state_dict(base_weights, strict=False)
    else:
        model = BoundaryClassifier() if boundary else ViewportClassifier() if viewport else classifier()
    if viewport:
        mine = ort_predict(proposal_miner, ['coupon_surface'], tiled=True, preserve_full=sticky_pairs or boundary,
                           quadrants=quadrants)
    else:
        mine = ort_predict(proposal_miner)
    extract = layout_context if layout else boundary_context if boundary else viewport_context if viewport else context
    train, val = (examples(data, split, mine, extract, 0.50 if boundary else 0.60)
                  for split in ('train', 'val'))
    counts = train.tensors[-1].bincount(minlength=4)
    if counts.min().item() == 0 or val.tensors[-1].bincount(minlength=4).min().item() == 0:
        raise ValueError('Training and validation must contain all four labels')
    weights = counts.sum() / (4 * counts.float())
    loss = nn.CrossEntropyLoss(weight=weights)
    if viewport:
        def loss(logits, target):
            return (boundary_loss if boundary else viewport_loss)(logits, target, weights)
    optimizer = torch.optim.AdamW(model.parameters(), lr=0.0005 if layout else 0.001)
    batches = DataLoader(train, batch_size=64, shuffle=True)
    *val_features, val_labels = val.tensors
    pairs = sticky_edge_pairs(data) if sticky_pairs else None
    if pairs is not None:
        print(f'Simulated sticky-edge pairs: {len(pairs)}', flush=True)
    best = (-1.0, float('-inf'))
    for epoch in range(1, 19):
        model.train()
        for *features, target in batches:
            optimizer.zero_grad()
            logits = model(*(pixels.float() / 255 for pixels in features))
            batch_loss = loss(logits, target)
            if pairs is not None:
                patches = pairs[torch.randint(len(pairs), (32,))].float() / 255
                intact, clipped = model.edge(patches.flatten(0, 1)).reshape(-1, 2).unbind(dim=1)
                batch_loss = batch_loss + 0.25 * nn.functional.softplus(1 + intact - clipped).mean()
            batch_loss.backward()
            optimizer.step()
        model.eval()
        with torch.inference_mode():
            batches_of_features = zip(*(feature.split(64) for feature in val_features))
            logits = torch.cat([model(*(pixels.float() / 255 for pixels in batch))
                                for batch in batches_of_features])
            confidence, prediction = class_probabilities(logits, viewport, boundary).max(dim=1)
            if boundary:
                prediction = prediction.masked_fill(confidence < FINAL_CONFIDENCE, -1)
            recall = torch.stack([(prediction[val_labels == c] == c).float().mean()
                                  for c in range(4)])
            score = (float(recall.mean()), -float(loss(logits, val_labels)))
        print(epoch, counts.tolist(), [round(float(value), 3) for value in recall], flush=True)
        if score > best:
            best = score
            torch.save(model.state_dict(), output)


def candidate(geometry, weights, viewport=False, preserve_full=False, boundary=False,
              layout=False, quadrants=False):
    propose = ort_predict(geometry, ['coupon_surface'], tiled=viewport, preserve_full=preserve_full,
                          quadrants=quadrants)
    extract = layout_context if layout else boundary_context if boundary else viewport_context if viewport else context
    model = LayoutBoundaryClassifier() if layout else BoundaryClassifier() if boundary else ViewportClassifier() if viewport else classifier()
    model.load_state_dict(torch.load(weights, map_location='cpu', weights_only=True))
    model.eval()

    def predict(path, threshold):
        regions = propose(path, PROPOSAL_CONFIDENCE)
        if not regions:
            return []
        with Image.open(path) as source:
            image = source.convert('RGB')
        features = feature_tensors([extract(image, box) for _, _, box in regions])
        with torch.inference_mode():
            logits = model(*(pixels.float() / 255 for pixels in features))
            confidence, classes = class_probabilities(logits, viewport, boundary).max(dim=1)
        return [(int(cls), float(conf), box)
                for (_, _, box), cls, conf in zip(regions, classes, confidence)
                if int(cls) != BACKGROUND and float(conf) >= threshold]

    return predict


def main():
    ap = argparse.ArgumentParser(description=__doc__)
    sub = ap.add_subparsers(dest='command', required=True)
    prep = sub.add_parser('prepare-geometry')
    prep.add_argument('data', type=Path)
    prep.add_argument('output', type=Path)
    train = sub.add_parser('fit')
    train.add_argument('data', type=Path)
    train.add_argument('proposal_miner', type=Path)
    train.add_argument('output', type=Path)
    train.add_argument('--viewport', action='store_true')
    train.add_argument('--sticky-pairs', action='store_true')
    train.add_argument('--boundary', action='store_true')
    train.add_argument('--initialize-layout', type=Path)
    train.add_argument('--quadrants', action='store_true')
    test = sub.add_parser('score')
    test.add_argument('geometry', type=Path)
    test.add_argument('weights', type=Path)
    test.add_argument('holdout', type=Path)
    test.add_argument('output', type=Path)
    test.add_argument('--viewport', action='store_true')
    test.add_argument('--preserve-full', action='store_true')
    test.add_argument('--boundary', action='store_true')
    test.add_argument('--layout', action='store_true')
    test.add_argument('--quadrants', action='store_true')
    args = ap.parse_args()
    if args.command == 'prepare-geometry':
        prepare_geometry(args.data, args.output)
        return
    torch.manual_seed(4207)
    torch.set_num_threads(3)
    if args.boundary and not args.viewport:
        ap.error('--boundary requires --viewport')
    if args.quadrants and not args.viewport:
        ap.error('--quadrants requires --viewport')
    if args.command == 'fit':
        if args.sticky_pairs and not args.viewport:
            ap.error('--sticky-pairs requires --viewport')
        if args.boundary and args.sticky_pairs:
            ap.error('--boundary uses full rendered views instead of --sticky-pairs')
        if args.initialize_layout and not args.boundary:
            ap.error('--initialize-layout requires --boundary')
        fit(args.data, args.proposal_miner, args.output, viewport=args.viewport,
            sticky_pairs=args.sticky_pairs, boundary=args.boundary, initialize_layout=args.initialize_layout,
            quadrants=args.quadrants)
        return
    if args.preserve_full and not args.viewport:
        ap.error('--preserve-full requires --viewport')
    if args.layout and not args.boundary:
        ap.error('--layout requires --boundary')
    predict = candidate(args.geometry, args.weights, viewport=args.viewport, preserve_full=args.preserve_full,
                        boundary=args.boundary, layout=args.layout, quadrants=args.quadrants)
    report = evaluate(predict, FINAL_CONFIDENCE, args.holdout)
    if args.viewport:
        report['viewportContext'] = True
    if args.preserve_full:
        report['preserveFullView'] = True
    if args.boundary:
        report['boundaryClassifier'] = True
    if args.layout:
        report['layoutContext'] = True
    if args.quadrants:
        report['quadrantProposals'] = True
    report['proposalConfidence'] = PROPOSAL_CONFIDENCE
    report['artifactSha256'] = {name: hashlib.sha256(path.read_bytes()).hexdigest()
                                for name, path in (('geometry', args.geometry), ('classifier', args.weights))}
    args.output.write_text(json.dumps(report, indent=2) + '\n')
    print(json.dumps(report['groups'], indent=2))


if __name__ == '__main__':
    main()
