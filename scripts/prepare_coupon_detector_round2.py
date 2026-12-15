"""Build the coupon detector training set and separate rendered stress tests."""
import argparse
import hashlib
import json
import random
from collections import Counter
from pathlib import Path

from PIL import Image, ImageDraw, ImageFont

ROOT = Path(__file__).resolve().parents[1]
LABELS = ROOT / 'app/src/test/resources/corpus'
WIDTH, HEIGHT = 432, 780
FONTS = {size: ImageFont.load_default(size=size) for size in (13, 16, 20, 26, 34)}
OFFERS = (
    'Save 20% on your order', 'Get 300 off', 'Free delivery this week',
    'Buy two and save', 'Free month of membership', 'Extra 15% cashback',
)
MERCHANTS = ('Market Lane', 'Weekend Studio', 'Northline', 'Coast Goods', 'Field Supply')
PALETTES = (
    ('#eceff4', '#ffffff', '#3a57a9', '#182235'),
    ('#fcf3e8', '#fffdf9', '#95571f', '#382d25'),
    ('#e5f0ec', '#ffffff', '#097452', '#152d23'),
    ('#20232e', '#303747', '#ba9dff', '#f4f6fb'),
    ('#faf2fa', '#ffffff', '#8b328c', '#301a31'),
)


def text(draw, xy, value, color, size=16):
    draw.text(xy, value, font=FONTS[size], fill=color)


def art(draw, rng, box, accent):
    left, top, right, bottom = box
    draw.rectangle(box, fill=accent)
    for _ in range(11):
        x = rng.randrange(left, right)
        y = rng.randrange(top, bottom)
        radius = rng.randrange(8, 68)
        color = tuple(rng.randrange(35, 226) for _ in range(3))
        draw.ellipse(
            (max(left, x-radius), max(top, y-radius), min(right, x+radius), min(bottom, y+radius)),
            fill=color,
        )


def code(rng):
    return ''.join(rng.choice('ABCDEFGHJKLMNPQRSTUVWXYZ23456789') for _ in range(rng.randint(5, 12)))


def render(family, rng):
    bg, panel, accent, ink = rng.choice(PALETTES)
    image = Image.new('RGB', (WIDTH, HEIGHT), bg)
    draw = ImageDraw.Draw(image)
    text(draw, (16, 9), '9:41', ink, 13)
    text(draw, (15, 43), rng.choice(('Rewards', 'Wallet', 'Benefits', 'Your offers')), ink, 26)
    text(draw, (363, 45), '•••', ink)
    boxes = []
    if family == 'detail':
        header_bottom = rng.randint(220, 370)
        art(draw, rng, (0, 86, WIDTH-1, header_bottom), accent)
        text(draw, (22, 127), rng.choice(MERCHANTS), '#ffffff', 26)
        left, top = rng.randint(8, 33), header_bottom - rng.randint(4, 30)
        right, bottom = WIDTH-left, top+rng.randint(216, 286)
        draw.rounded_rectangle((left, top, right, bottom), radius=rng.randint(5, 16), fill=panel)
        text(draw, (left+16, top+16), rng.choice(OFFERS), ink, 26)
        text(draw, (left+17, top+62), 'Available on eligible orders', ink)
        if rng.random() < 0.85:
            draw.rounded_rectangle((left+14, top+104, right-14, top+152), 11, fill=bg)
            text(draw, (left+28, top+118), code(rng), ink, 20)
            text(draw, (right-75, top+121), 'COPY', accent, 13)
        draw.rounded_rectangle((left+14, bottom-64, right-14, bottom-12), 19, fill=accent)
        text(draw, (left+30, bottom-47), rng.choice(('Redeem', 'Claim now', 'Apply offer')), '#ffffff', 20)
        boxes.append((0, left, top, right, bottom))
        for y in range(bottom+12, HEIGHT-46, 50):
            draw.rounded_rectangle((left, y, right, y+43), 7, fill=panel)
            text(draw, (left+14, y+11), rng.choice(('Terms', 'Eligibility', 'Offer details')), ink)
    elif family in ('list', 'ticket_stress'):
        viewport = 91 if family == 'list' else 126
        canvas = Image.new('RGB', (WIDTH, HEIGHT+340), bg)
        cards = ImageDraw.Draw(canvas)
        first = rng.randint(5, 65)
        stride = rng.randint(214, 276)
        margin = rng.randint(7, 33) if family == 'list' else rng.randint(49, 79)
        shift = stride + rng.randint(-125, 92)
        for index in range(6):
            y = first + index * stride
            h = stride - rng.randint(8, 22)
            card = (margin, y, WIDTH-margin, y+h)
            cards.rounded_rectangle(card, radius=7 if family == 'list' else 19, fill=panel)
            if family == 'list':
                art(cards, rng, (margin+1, y+1, WIDTH-margin-1, y+max(38, h//3)), accent)
                text(cards, (margin+14, y+h//3+8), rng.choice(OFFERS), ink, 20)
                text(cards, (margin+14, y+h//3+47), rng.choice(MERCHANTS), ink)
                text(cards, (margin+14, y+h-52), 'Code ' + code(rng), ink, 16)
                text(cards, (WIDTH-margin-104, y+h-29), 'Redeem now', accent, 13)
            else:
                cards.rectangle((margin, y+17, margin+23, y+h-17), fill=accent)
                for cut in range(y+24, y+h-10, 19):
                    cards.ellipse((WIDTH-margin-7, cut, WIDTH-margin+5, cut+9), fill=bg)
                text(cards, (margin+34, y+20), rng.choice(MERCHANTS).upper(), accent, 20)
                text(cards, (margin+34, y+60), rng.choice(OFFERS), ink)
                text(cards, (margin+34, y+112), code(rng), ink, 26)
                text(cards, (margin+34, y+h-40), 'Apply at checkout', accent)
            # Translate the rendered card to the scroll viewport, then label
            # the visible intersection. A clipped card cannot retain class 0.
            top, bottom = y-shift+viewport, y+h-shift+viewport
            visible_top, visible_bottom = max(viewport, top), min(HEIGHT, bottom)
            if visible_bottom - visible_top >= 28:
                cls = 1 if top < viewport else 2 if bottom > HEIGHT else 0
                boxes.append((cls, margin, visible_top, WIDTH-margin, visible_bottom))
        image.paste(canvas.crop((0, shift, WIDTH, shift+HEIGHT-viewport)), (0, viewport))
    else:
        # Similar surfaces and buttons with ordinary navigation or account content.
        for index in range(rng.randint(3, 6)):
            y = 100 + index * rng.randint(105, 118)
            draw.rounded_rectangle((14, y, WIDTH-14, y+92), radius=11, fill=panel)
            text(draw, (30, y+14), rng.choice(('Settings', 'Profile', 'Downloads', 'Recent activity')), ink, 20)
            text(draw, (30, y+54), rng.choice(('Manage preferences', 'No items yet', 'View details')), ink)
            if rng.random() < 0.5:
                text(draw, (WIDTH-103, y+56), 'Open', accent)
    return image, boxes


def normalized(boxes, size):
    width, height = size
    return [{'cls': cls, 'box': [left/width, top/height, right/width, bottom/height]}
            for cls, left, top, right, bottom in boxes]


def write_sample(out, split, name, image, shapes):
    image_path = out / 'images' / split / f'{name}.png'
    image_path.parent.mkdir(parents=True, exist_ok=True)
    image.save(image_path)
    if split in ('train', 'val'):
        label_path = out / 'labels' / split / f'{name}.txt'
        label_path.parent.mkdir(parents=True, exist_ok=True)
        lines = []
        for shape in shapes:
            left, top, right, bottom = shape['box']
            lines.append(f"{shape['cls']} {(left+right)/2:.8f} {(top+bottom)/2:.8f} "
                         f"{right-left:.8f} {bottom-top:.8f}")
        label_path.write_text(''.join(line+'\n' for line in lines))
    return image_path


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('output', type=Path)
    out = parser.parse_args().output.resolve()
    if out.exists() and (not out.is_dir() or any(out.iterdir())):
        parser.error('output must be a new or empty directory')
    prior = json.loads((LABELS/'coupon_crop_detector_benchmark.json').read_text())['archivedScreens']
    round2 = json.loads((LABELS/'coupon_crop_detector_round2.json').read_text())
    added = round2['archivedScreens']
    derivation_sources = set(round2['clippedDerivationSourceIds'])
    originals = json.loads((ROOT/'app/src/androidTest/assets/oracle/original_coupon_corpus.json').read_text())['cases']
    scored_hashes = {r['sha256'] for r in originals} | {r['sha256'] for r in added if r['split']=='fresh_real'}
    holdout = []
    for row in prior + added:
        source = ROOT / row['file']
        digest = hashlib.sha256(source.read_bytes()).hexdigest()
        if digest != row['sha256']:
            raise ValueError(f'Archived image differs from labels: {row["id"]}')
        if row['split'] == 'fresh_real':
            holdout.append(row)
            continue
        if digest in scored_hashes:
            raise ValueError(f'Training image is also in evaluation: {row["id"]}')
        # The previous holdout has already been evaluated, so it is training
        # data for this round. Only the new families are held out.
        split = 'val' if row['split'] == 'val' else 'train'
        with Image.open(source) as original:
            image = original.convert('RGB')
        write_sample(out, split, f'archive_{row["id"]}', image, row['surfaces'])
        if row['id'] not in derivation_sources:
            continue
        # New clipped-list labels from independent archived, already boxed screens.
        # Slice through labeled cards and map only their visible portions.
        for j, fraction in enumerate((0.12, 0.19, 0.27)):
            y0, y1 = int(image.height*fraction), int(image.height*(0.86-fraction/4))
            crop = image.crop((0, y0, image.width, y1))
            shapes = []
            for shape in row['surfaces']:
                left, top, right, bottom = shape['box']
                py0, py1 = top*image.height, bottom*image.height
                visible0, visible1 = max(py0,y0), min(py1,y1)
                if visible1-visible0 < image.height*0.04:
                    continue
                cls = 1 if py0 < y0 else 2 if py1 > y1 else shape['cls']
                shapes.append(dict(cls=cls, box=[left,(visible0-y0)/(y1-y0),right,(visible1-y0)/(y1-y0)]))
            write_sample(out,'train',f'clip_{row["id"]}_{j}',crop,shapes)

    sizes = {
        'train': (('detail', 42), ('list', 38), ('negative', 14)),
        'val': (('detail', 6), ('list', 6), ('negative', 4)),
        'fresh_rendered': (('ticket_stress', 8),),
    }
    for split, groups in sizes.items():
        rng = random.Random({'train': 4207, 'val': 8131, 'fresh_rendered': 99563}[split])
        for family, count in groups:
            for j in range(count):
                image, boxes = render(family, rng)
                shapes = normalized(boxes, image.size)
                name = f'{family}_{j:03d}'
                path = write_sample(out, split, name, image, shapes)
                if split == 'fresh_rendered':
                    holdout.append(dict(id=name, split=split, family=family, file=str(path),
                                        sha256=hashlib.sha256(path.read_bytes()).hexdigest(), surfaces=shapes))
    (out/'data.yaml').write_text(f"path: {out}\ntrain: images/train\nval: images/val\n"
                                 "names: [coupon_complete, coupon_partial_top, coupon_partial_bottom]\n")
    (out/'holdout.json').write_text(json.dumps(dict(schemaVersion=1, archivedScreens=holdout),indent=2)+'\n')
    print({split:len(list((out/'images'/split).glob('*.png'))) for split in sizes})
    print('Holdout', dict(Counter(row['split'] for row in holdout)))


if __name__ == '__main__':
    main()
