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
    export_exercises(items, media, directory, 'new3', (
        'high_to_low_cable_fly', 'cable_external_rotation', 'incline_bench_y_raise'
    ))
    export_exercises(items, media, directory, 'new4', (
        'horizontal_cable_triceps_extension', 'supported_dumbbell_calf_raise'
    ))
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


def export_moves(moves, folder, directory):
    directory.mkdir(exist_ok=True, parents=True)
    home = [spec for spec in moves if spec['kind'] in ('HOME', 'POSTURE')]
    export_stills(home, folder, directory, 'home')
    export_stills([spec for spec in moves if spec not in home], folder, directory, 'moves')


def export_stills(moves, folder, directory, name):
    label = ImageFont.load_default(size=16)
    for dark, theme in enumerate(('light', 'dark')):
        page = Image.new('RGB', (4 * 334, ((len(moves) + 3) // 4) * 260), CARDS[dark])
        draw = ImageDraw.Draw(page)
        for i, spec in enumerate(moves):
            x, y = i % 4 * 334, i // 4 * 260
            with Image.open(folder / (spec['id'] + '.webp')) as frame:
                tile(page, frame, x, y, 228, 228, dark)
                tile(page, frame, x + 228, y + 124, 96, 96, dark)
            draw.rectangle((x, y + 228, x + 333, y + 259), fill=('#e4e9ef', '#272f39')[dark])
            draw.text((x + 12, y + 233), spec['id'], fill=CARDS[1 - dark], font=label)
        page.save(directory / f'{name}-{theme}.png')


def export_exercises(items, media, directory, name, ids):
    poses = {spec['id']: (samples, peak) for spec, samples, peak in items}
    if not poses.keys() >= set(ids):
        return
    for dark, theme in enumerate(('light', 'dark')):
        page = Image.new('RGB', (1080, len(ids) * 312), CARDS[dark])
        draw = ImageDraw.Draw(page)
        for i, key in enumerate(ids):
            samples, peak = poses[key]
            y = 312 * i
            for j, frame in enumerate((samples[0], samples[2], peak)):
                tile(page, frame, j * 320, y, 320, 280, dark)
            with Image.open(media / (key + '.poster.webp')) as poster:
                tile(page, poster, 968, y + 88, 104, 104, dark)
            draw.rectangle((0, y + 280, 1079, y + 311), fill=('#e4e9ef', '#272f39')[dark])
            draw.text((14, y + 285), key, fill=CARDS[1 - dark], font=ImageFont.load_default(size=18))
        page.save(directory / f'{name}-{theme}.png')
