"""Add labeled scrolling views with persistent chrome to a frozen training split."""
import argparse
import hashlib
import json
import random
from pathlib import Path
from shutil import copyfile

from PIL import Image, ImageDraw

from prepare_coupon_detector_round2 import (
    ROOT, HEIGHT, WIDTH, MERCHANTS, OFFERS, PALETTES, art, normalized, text, write_sample,
)


def scrolling_screen(rng, columns, offers):
    bg, panel, accent, ink = rng.choice(PALETTES)
    top, bottom = rng.randint(78, 148), HEIGHT - rng.randint(42, 105)
    margin, gap = rng.randint(8, 25), rng.randint(6, 15)
    card_width = (WIDTH - 2 * margin - (columns - 1) * gap) // columns
    card_height = rng.randint(100, 160) if columns == 1 else rng.randint(165, 225)
    stride = card_height + gap
    canvas = Image.new('RGB', (WIDTH, stride * 12), bg)
    cards = ImageDraw.Draw(canvas)
    boxes = []
    # Start inside a card, in a gap, or near either boundary.
    offset = stride + rng.randrange(stride)
    for row in range(9):
        y = row * stride
        for column in range(columns):
            x = margin + column * (card_width + gap)
            right = x + card_width
            radius = rng.choice((2, 5, 9, 14))
            tint = rng.choice((panel, panel, '#f5eee8', '#e7ebf7'))
            cards.rounded_rectangle((x, y, right, y + card_height), radius=radius, fill=tint)
            if columns == 1:
                art(cards, rng, (x+8, y+8, x+90, y+card_height-8), accent)
                tx, ty = x + 102, y + 14
            else:
                art(cards, rng, (x+6, y+6, right-6, y+card_height//3), accent)
                tx, ty = x + 9, y + card_height//3 + 7
            if offers:
                text(cards, (tx, ty), rng.choice(MERCHANTS), '#252535', 16)
                text(cards, (tx, ty + 22), rng.choice(OFFERS), '#252535', 13)
                text(cards, (tx, y + card_height - rng.randint(23, 38)), 'View offer', accent, 13)
                visible_top = max(top, top + y - offset)
                visible_bottom = min(bottom, top + y + card_height - offset)
                if visible_bottom - visible_top >= 12:
                    cls = 1 if y < offset else 2 if top + y + card_height - offset > bottom else 0
                    boxes.append((cls, x, visible_top, right, visible_bottom))
            else:
                text(cards, (tx, ty), rng.choice(('Activity', 'Saved items', 'Profile')), '#252535', 16)
                text(cards, (tx, ty + 22), rng.choice(('Recent items', 'Your settings', 'See history')), '#252535', 13)
                text(cards, (tx, y + card_height - 27), 'View details', accent, 13)
    image = Image.new('RGB', (WIDTH, HEIGHT), rng.choice((bg, panel)))
    image.paste(canvas.crop((0, offset, WIDTH, offset + bottom - top)), (0, top))
    chrome = ImageDraw.Draw(image)
    text(chrome, (15, 7), '9:41', ink, 13)
    text(chrome, (18, 35), rng.choice(('Rewards', 'Offers')) if offers else 'Activity', ink, 26)
    if top > 103:
        for i, label in enumerate(('All', 'Latest', 'Categories')):
            x = 18 + 103 * i
            chrome.rounded_rectangle((x, top - 35, x + 90, top - 8), radius=9, fill=bg)
            text(chrome, (x + 7, top - 30), label, ink, 13)
    for i, label in enumerate(('Home', 'Browse', 'Saved', 'Account')):
        text(chrome, (23 + 103 * i, bottom + 13), label, ink, 13)
    return image, boxes


def control_screen(rng, style):
    bg, panel, accent, ink = rng.choice(PALETTES)
    image = Image.new('RGB', (WIDTH, HEIGHT), bg)
    draw = ImageDraw.Draw(image)
    text(draw, (18, 12), '9:41', ink, 13)
    if style == 0:
        # A dashboard with mixed square icons, tiles, and a footer.
        for row in range(5):
            for column in range(4):
                x, y = 21 + column * 103, 105 + row * 112
                tint = rng.choice(('#728add', '#ba87b2', '#3aa384', '#c68468', accent))
                draw.rounded_rectangle((x, y, x + 69, y + 68), radius=15, fill=tint)
                draw.ellipse((x + 23, y + 18, x + 48, y + 43), fill=panel)
                text(draw, (x + 4, y + 73), rng.choice(('Tools', 'Media', 'Notes', 'Files')), ink, 13)
        draw.rounded_rectangle((18, 688, WIDTH - 18, 752), radius=26, fill=panel)
        text(draw, (36, 709), 'Search', ink, 20)
    elif style == 1:
        # A large control with a grid of numeric or symbolic keys.
        draw.rounded_rectangle((20, 62, WIDTH - 20, 241), radius=24, fill=panel)
        text(draw, (32, 149), rng.choice(('00:00', '0', 'Enter value')), ink, 34)
        for row in range(4):
            for column in range(3):
                x, y = 31 + column * 130, 288 + row * 112
                draw.rounded_rectangle((x, y, x + 107, y + 82), radius=22, fill=panel)
                text(draw, (x + 34, y + 20), str((row * 3 + column) % 10), ink, 26)
    else:
        text(draw, (20, 47), rng.choice(('Preferences', 'Contact details', 'Manage items')), ink, 26)
        for index, label in enumerate(('Name', 'Notifications', 'Recent items', 'History')):
            y = 122 + index * 129
            draw.rounded_rectangle((20, y, WIDTH - 20, y + 105), radius=14, fill=panel)
            text(draw, (33, y + 12), label, ink, 20)
            draw.rounded_rectangle((34, y + 48, WIDTH - 36, y + 86), radius=8, outline=accent)
            text(draw, (45, y + 58), rng.choice(('Optional', 'Choose', 'No items')), ink, 13)
        text(draw, (32, 691), 'View settings', ink, 20)
    return image


def copy_split(replay, output, split):
    for kind, suffix in (('images', 'png'), ('labels', 'txt')):
        dest = output / kind / split
        dest.mkdir(parents=True, exist_ok=True)
        for source in sorted((replay / kind / split).glob(f'*.{suffix}')):
            copyfile(source, dest / source.name)


def prepare(replay, output):
    if output.exists() and (not output.is_dir() or any(output.iterdir())):
        raise ValueError('Output must be a new or empty directory')
    for split, seed, positives, negatives in (('train', 7301, 40, 12), ('val', 9503, 12, 6)):
        copy_split(replay, output, split)
        rng = random.Random(seed)
        for index in range(positives + negatives):
            image, boxes = scrolling_screen(rng, index % 2 + 1, index < positives)
            write_sample(output, split, f'boundary_scroll_{index:03d}', image, normalized(boxes, image.size))


def prepare_layout(replay, output, detail_replay, manifest):
    if output.exists() and (not output.is_dir() or any(output.iterdir())):
        raise ValueError('Output must be a new or empty directory')
    for split, seed, count in (('train', 9017, 24), ('val', 9323, 9)):
        copy_split(replay, output, split)
        rng = random.Random(seed)
        for index in range(count):
            write_sample(output, split, f'control_{index:03d}', control_screen(rng, index % 3), [])
    for image in sorted((detail_replay / 'images/train').glob('detail_*.png')):
        dest = output / 'images/train' / image.name
        if not dest.exists():
            copyfile(image, dest)
            label = image.with_suffix('.txt').name
            copyfile(detail_replay / 'labels/train' / label, output / 'labels/train' / label)
    data = json.loads(manifest.read_text())
    if data['schemaVersion'] != 1:
        raise ValueError('Unsupported archive schema')
    for row in data['archivedScreens']:
        source = ROOT / row['file']
        if row['split'] != 'train' or hashlib.sha256(source.read_bytes()).hexdigest() != row['sha256']:
            raise ValueError(f'Invalid training archive entry: {row["id"]}')
        if (output / 'images/train' / f'{row["id"]}.png').exists():
            raise ValueError(f'Duplicate training sample: {row["id"]}')
        with Image.open(source) as image:
            write_sample(output, 'train', row['id'], image.convert('RGB'), row['surfaces'])


def trim_viewport(image, boxes, edge, fraction):
    width, height = image.size
    clipped = [box for cls, box in boxes if cls == edge]
    complete = [box for cls, box in boxes if cls == 0]
    if not clipped or not complete:
        return None
    if edge == 1:
        boundary = round(min(box[1] for box in clipped) * height)
        card = min(complete, key=lambda box: box[1])
        cut = round((card[1] + fraction * (card[3] - card[1])) * height)
        removed_top, removed_bottom = boundary, cut
    else:
        boundary = round(max(box[3] for box in clipped) * height)
        card = max(complete, key=lambda box: box[3])
        cut = round((card[3] - fraction * (card[3] - card[1])) * height)
        removed_top, removed_bottom = cut, boundary
    removed = removed_bottom - removed_top
    if not 0 < removed <= 0.45 * height:
        return None
    shortened = Image.new('RGB', (width, height - removed))
    shortened.paste(image.crop((0, 0, width, removed_top)))
    shortened.paste(image.crop((0, removed_bottom, width, height)), (0, removed_top))
    visible = []
    for cls, (left, top, right, bottom) in boxes:
        top, bottom = top * height, bottom * height
        if edge == 1:
            if bottom <= cut:
                continue
            cut_card = top < cut
            top, bottom = max(top, cut) - removed, bottom - removed
        else:
            if top >= cut:
                continue
            cut_card = bottom > cut
            bottom = min(bottom, cut)
        if cut_card:
            cls = edge if cls in (0, edge) else -1
        visible.append(dict(cls=cls, box=[left, top/shortened.height, right, bottom/shortened.height]))
    return shortened, visible


def prepare_trims(replay, output):
    from benchmark_coupon_completeness import labels

    if output.exists() and (not output.is_dir() or any(output.iterdir())):
        raise ValueError('Output must be a new or empty directory')
    for split in ('train', 'val'):
        copy_split(replay, output, split)
    count = 0
    for path in sorted((replay / 'images/train').glob('*.png')):
        if path.stem.startswith(('clip_', 'list_', 'boundary_scroll_', 'trim_')):
            continue
        boxes = list(labels(replay / 'labels/train' / path.with_suffix('.txt').name))
        if not any(cls in (1, 2) for cls, _ in boxes):
            continue
        with Image.open(path) as source:
            image = source.convert('RGB')
        for edge in (1, 2):
            for index, fraction in enumerate((0.06, 0.18, 0.34)):
                sample = trim_viewport(image, boxes, edge, fraction)
                if sample is None:
                    continue
                shortened, visible = sample
                write_sample(output, 'train', f'trim_{path.stem}_{edge}_{index}', shortened, visible)
                count += 1
    print(f'Archived viewport variants: {count}')


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('replay', type=Path)
    parser.add_argument('output', type=Path)
    parser.add_argument('--detail-replay', type=Path)
    parser.add_argument('--archive', type=Path)
    parser.add_argument('--viewport-trims', action='store_true')
    args = parser.parse_args()
    if bool(args.detail_replay) != bool(args.archive):
        parser.error('--detail-replay and --archive must be used together')
    if args.viewport_trims and args.detail_replay:
        parser.error('--viewport-trims uses the existing prepared split')
    if args.viewport_trims:
        prepare_trims(args.replay, args.output)
    elif args.detail_replay:
        prepare_layout(args.replay, args.output, args.detail_replay, args.archive)
    else:
        prepare(args.replay, args.output)
