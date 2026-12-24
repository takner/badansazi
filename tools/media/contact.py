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
    label = ImageFont.load_default(size=18)
    for start in range(0, len(new), 9):
        batch = new[start:start + 9]
        for dark, bg in enumerate(CARDS):
            image = Image.new('RGB', (960, len(batch) * 312), bg)
            draw = ImageDraw.Draw(image)
            for i, (spec, samples, peak) in enumerate(batch):
                y = i * 312
                # New movements reach the turnaround halfway through the loop.
                assert spec['turn'] == 0.5
                for j, frame in enumerate((samples[0], samples[2], peak)):
                    tile(image, frame, j * 320, y, 320, 280, dark)
                draw.rectangle((0, y + 280, 959, y + 311), fill=('#e4e9ef', '#272f39')[dark])
                draw.text((14, y + 285), spec['id'], fill=CARDS[1 - dark], font=label)
            prefix = 'new-dark' if dark else 'new'
            image.save(directory / f'{prefix}-{1 + start // 9:02}.png')

    page = Image.new('RGB', (5 * 228, ((len(items) + 4) // 5) * 138), '#e4e9ef')
    draw = ImageDraw.Draw(page)
    for i, (spec, _, _) in enumerate(items):
        key = spec['id']
        x, y = (i % 5) * 228, (i // 5) * 138
        with Image.open(media / (key + '.poster.webp')) as frame:
            for dark in range(2):
                tile(page, frame, x + 10 + dark * 104, y, 104, 114, dark)
        draw.text((x + 10, y + 118), key, fill='#181d23', font=ImageFont.load_default(size=11))
    page.save(directory / 'posters.png')
