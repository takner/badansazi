"""Lead review sheets, composited from delivered transparent WebPs."""

import json
from pathlib import Path

from PIL import Image, ImageDraw, ImageFont

CARDS = ('#FFFFFF', '#181D23')


def tile(page, frame, x, y, width, height, dark):
    frame = frame.copy()
    frame.thumbnail((width, height), Image.Resampling.LANCZOS)
    page.paste(CARDS[dark], (x, y, x + width, y + height))
    page.paste(frame, (x + (width - frame.width) // 2, y + (height - frame.height) // 2), frame)


def export(items, media, directory):
    directory.mkdir(exist_ok=True, parents=True)
    approved = json.loads(Path(__file__).with_name('approved-motion.json').read_text())
    new = [item for item in items if item[0]['id'] not in approved]
    for start in range(0, len(new), 8):
        batch = new[start:start + 8]
        image = Image.new('RGB', (2 * 810, ((len(batch) + 1) // 2) * 274), '#e4e9ef')
        draw = ImageDraw.Draw(image)
        for i, (spec, samples, peak) in enumerate(batch):
            x, y = (i % 2) * 810, (i // 2) * 274
            for j, frame in enumerate((samples[0], samples[2], peak)):
                tile(image, frame, x + j * 270, y, 270, 242, j % 2)
            draw.text((x + 12, y + 247), spec['id'], fill='#181d23', font=ImageFont.load_default(size=18))
        image.save(directory / f'new-{1 + start // 8:02}.png')

    page = Image.new('RGB', (5 * 228, ((len(items) + 4) // 5) * 124), '#e4e9ef')
    draw = ImageDraw.Draw(page)
    for i, (spec, _, _) in enumerate(items):
        key = spec['id']
        x, y = (i % 5) * 228, (i // 5) * 124
        with Image.open(media / (key + '.poster.webp')) as frame:
            for dark in range(2):
                tile(page, frame, x + 10 + dark * 104, y, 104, 100, dark)
        draw.text((x + 10, y + 104), key, fill='#181d23', font=ImageFont.load_default(size=11))
    page.save(directory / 'posters.png')
