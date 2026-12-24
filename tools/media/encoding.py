"""Lossless WebP replacement patches on a transparent canvas."""

import io
import itertools
import struct
from pathlib import Path

from PIL import Image, ImageChops

# Reserve both warm ramps even for the smallest muscle on a wide machine.
WARM = [(i, round(i * 176 / 255), 0) for i in (120, 154, 184, 210, 233, 255)]
WARM += [(255, 189, 30), (255, 198, 70)]
WARM += [(i, round(i * .87), round(i * .63)) for i in (140, 175, 210, 239, 255)]
WARM += [(255, 237, 174)]


def chunk(tag, data):
    return tag + struct.pack('<I', len(data)) + data + bytes(len(data) % 2)


def u24(n):
    return n.to_bytes(3, 'little')


def encode_frames(frames, durations, colors):
    w, h = frames[0].size
    # The same cool grey ramp across frames prevents palette shimmer.
    palette = [(i, min(255, round(i * 1.07)), min(255, round(i * 1.16)))
               for i in range(28, 238, 210 // colors)] + WARM
    palette_image = Image.new('P', (1, 1))
    palette_image.putpalette(list(itertools.chain.from_iterable(palette)))
    previous = None
    payload = chunk(b'VP8X', bytes([0x12, 0, 0, 0]) + u24(w - 1) + u24(h - 1))
    payload += chunk(b'ANIM', bytes(6))
    expected = []
    for frame, duration in zip(frames, durations):
        rgb = frame.convert('RGB').quantize(palette=palette_image, dither=Image.Dither.NONE).convert('RGB')
        alpha = frame.getchannel('A')
        # Keep edge luminance from the unassociated source. A dark matte on
        # every translucent pixel produces a sawtooth outline on white cards.
        edge = alpha.point(lambda a: 255 if a < 245 else 0)
        tone = frame.convert('L').point(lambda x: min(224, 16 + round((x-16)/42)*42))
        rgb.paste(Image.merge('RGB', (tone, tone, tone)), (0, 0, w, h), edge)
        rgb.paste((0, 0, 0), (0, 0, w, h), alpha.point(lambda a: 255 if a < 10 else 0))
        rgb.putalpha(alpha.point(lambda a: 0 if a < 10 else 255 if a >= 245 else round(a/17)*17))
        if previous is None:
            box = (0, 0, w, h)
        else:
            diff = ImageChops.difference(rgb, previous)
            x, y, right, bottom = diff.getbbox(alpha_only=False) or (0, 0, 1, 1)
            box = (x & ~1, y & ~1, right, bottom)
        # NO_BLEND replaces the entire rectangle including newly transparent pixels.
        patch = rgb.crop(box)
        data = io.BytesIO()
        patch.save(data, format='WEBP', lossless=True, method=4)
        subchunks = data.getvalue()[12:]
        assert subchunks[:4] == b'VP8L'
        x, y, r, b = box
        header = (
            u24(x // 2) + u24(y // 2) + u24(r - x - 1) + u24(b - y - 1) + u24(duration) + bytes([2])
        )
        payload += chunk(b'ANMF', header + subchunks)
        expected.append(rgb)
        previous = rgb
    result = b'RIFF' + struct.pack('<I', len(payload) + 4) + b'WEBP' + payload
    return result, expected


def encode(frames, spec, out):
    boundaries = [round(i * spec['durationMs'] / len(frames)) for i in range(len(frames) + 1)]
    durations = [b - a for a, b in itertools.pairwise(boundaries)]
    for colors in (23, 14, 10):
        data, expected = encode_frames(frames, durations, colors)
        if len(data) <= 300_000:
            with Image.open(io.BytesIO(data)) as im:
                for i, target in enumerate(expected):
                    im.seek(i)
                    assert ImageChops.difference(im.convert('RGBA'), target).getbbox(alpha_only=False) is None
            path = Path(out) / (spec['id'] + '.webp')
            path.write_bytes(data)
            peak = round(len(frames) * spec['turn'] * spec.get('poster', 1))
            poster = frames[peak].copy()
            poster.thumbnail((256, 248), Image.Resampling.LANCZOS)
            poster_path = path.with_suffix('.poster.webp')
            poster.save(poster_path, quality=93, method=6)
            assert poster_path.stat().st_size <= 20_000
            return path
    raise ValueError(f'{spec["id"]} exceeds 300 KB at {len(data)} bytes')
