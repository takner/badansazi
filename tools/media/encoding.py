"""Lossless WebP patches. Clearing a moving silhouette writes the studio colour explicitly."""

import io
import itertools
import struct
from pathlib import Path

from PIL import Image, ImageChops

BACKGROUND = (229, 232, 228)
MUSCLE_RAMP = (
    (137, 65, 22),
    (170, 80, 25),
    (197, 91, 27),
    (223, 105, 32),
    (244, 121, 39),
    (255, 139, 49),
    (255, 155, 65),
)


def chunk(tag, data):
    return tag + struct.pack('<I', len(data)) + data + bytes(len(data) % 2)


def u24(n):
    return n.to_bytes(3, 'little')


def encode_frames(frames, durations, colors):
    w, h = frames[0].size
    atlas = Image.new('RGB', (w * 2, h * 4))
    for i in range(8):
        atlas.paste(frames[i * len(frames) // 8], ((i % 2) * w, (i // 2) * h))
    palette = atlas.quantize(colors=colors).getpalette()
    # The target can cover less than 0.1% of a wide station view. Median cut
    # alone can merge the orange with skin or upholstery. Reserve lit and
    # shaded swatches from the rig's orange material if the palette missed it.
    swatches = zip(palette[::3], palette[1::3], palette[2::3])
    if not any(r >= 196 and r - g >= 75 and g - b >= 45 for r, g, b in swatches):
        palette.extend(itertools.chain.from_iterable(MUSCLE_RAMP))
    # Make the exact studio colour available even when the palette builder averaged it.
    palette[:3] = BACKGROUND
    palette_image = Image.new('P', (1, 1))
    palette_image.putpalette(palette)
    previous = None
    payload = chunk(b'VP8X', bytes([0x12, 0, 0, 0]) + u24(w - 1) + u24(h - 1))
    payload += chunk(b'ANIM', bytes([228, 232, 229, 255, 0, 0]))
    expected = []
    for frame, duration in zip(frames, durations):
        rgb = frame.quantize(palette=palette_image, dither=Image.Dither.NONE).convert('RGB')

        studio = Image.new('RGB', frame.size, frame.getpixel((0, 0)))
        channels = ImageChops.difference(frame, studio).split()
        background_mask = ImageChops.lighter(
            ImageChops.lighter(channels[0], channels[1]), channels[2]
        ).point(lambda value: 255 if value <= 1 else 0)
        rgb.paste(BACKGROUND, (0, 0, w, h), background_mask)
        if previous is None:
            box = (0, 0, w, h)
            patch = rgb
        else:
            diff = ImageChops.difference(rgb, previous)
            channels = diff.split()
            mask = ImageChops.lighter(ImageChops.lighter(channels[0], channels[1]), channels[2])
            # Retain almost identical shades until their cumulative change is visible.
            # A vacated pixel must always be restored to its exact studio colour.
            background = Image.new('RGB', rgb.size, BACKGROUND)
            delta_bg = ImageChops.difference(rgb, background)
            to_background = delta_bg.convert('L').point(lambda a: 0 if a else 255)
            dirty = ImageChops.lighter(
                mask.point(lambda a: 255 if a > 7 else 0),
                ImageChops.multiply(to_background, mask.point(lambda a: 255 if a else 0)),
            )
            rgb = Image.composite(rgb, previous, dirty)
            mask = dirty
            x, y, right, bottom = mask.getbbox() or (0, 0, 1, 1)
            box = (x & ~1, y & ~1, right, bottom)
            patch = rgb.crop(box)
            patch.putalpha(mask.crop(box).point(lambda a: 255 if a else 0))
        data = io.BytesIO()
        patch.save(data, format='WEBP', lossless=True, method=4)
        subchunks = data.getvalue()[12:]
        assert subchunks[:4] == b'VP8L'
        x, y, r, b = box
        header = (
            u24(x // 2) + u24(y // 2) + u24(r - x - 1) + u24(b - y - 1) + u24(duration) + bytes([0])
        )
        payload += chunk(b'ANMF', header + subchunks)
        expected.append(rgb)
        previous = rgb
    result = b'RIFF' + struct.pack('<I', len(payload) + 4) + b'WEBP' + payload
    return result, expected


def encode(frames, spec, out):
    boundaries = [round(i * spec['durationMs'] / len(frames)) for i in range(len(frames) + 1)]
    durations = [b - a for a, b in itertools.pairwise(boundaries)]
    for colors in (160, 96, 64, 48, 32):
        data, expected = encode_frames(frames, durations, colors)
        if len(data) <= 300_000:
            with Image.open(io.BytesIO(data)) as im:
                for i, target in enumerate(expected):
                    im.seek(i)
                    assert ImageChops.difference(im.convert('RGB'), target).getbbox() is None
            path = Path(out) / (spec['id'] + '.webp')
            path.write_bytes(data)
            return path
    raise ValueError(f'{spec["id"]} exceeds 300 KB at {len(data)} bytes')
