"""Render original rig frames in local Chrome, encode, then inspect the delivered files."""

import argparse
import base64
import hashlib
import io
import json
import subprocess
import tempfile
import xml.etree.ElementTree as ET
from bisect import bisect_right
from concurrent.futures import ThreadPoolExecutor
from itertools import accumulate
from pathlib import Path

from encoding import encode
from PIL import Image, ImageChops, ImageDraw, ImageFont, ImageStat

ROOT = Path(__file__).resolve().parent

ASSETS = ROOT.parents[1] / 'core/data/src/main/assets'
MEDIA = ASSETS / 'media'
REVIEW = ROOT / 'review'
RESAMPLE = Image.Resampling.LANCZOS


def delivery(spec):
    # Sample the original time curve at the delivery cadence. Keep the rig
    # checks on their original full grid, independent of the WebP settings.
    w, h = spec['size']
    width = spec.get('width', 320)
    spec['size'] = [width, round(h * width / w)]
    return 54 if spec['durationMs'] < 3600 else 56


def frames_for(spec, count):
    base = ROOT.as_uri() + '/'
    html = f'''<meta charset="utf-8"><script type="importmap">
    {{"imports": {{"three": "{base}node_modules/three/build/three.module.js"}}}}</script>
    <body><pre></pre><script type="module">
    import {{render}} from "{base}render.js";
    try {{
      document.querySelector("pre").textContent=JSON.stringify(render({json.dumps(spec)}, {count}));
    }} catch(e) {{document.querySelector("pre").textContent=e.stack;}}
    </script></body>'''
    with tempfile.TemporaryDirectory(prefix='exercise-render-') as temp:
        path = Path(temp) / 'render.html'
        path.write_text(html)
        cmd = [
            'google-chrome',
            '--headless',
            '--no-sandbox',
            '--allow-file-access-from-files',
            '--use-angle=swiftshader',
            '--enable-unsafe-swiftshader',
            '--disable-background-networking',
            '--enable-logging=stderr',
            '--disable-dev-shm-usage',
            '--disable-extensions',
            '--no-first-run',
            '--user-data-dir=' + str(Path(temp) / 'profile'),
            '--dump-dom',
            path.as_uri(),
        ]
        result = subprocess.run(cmd, capture_output=True, timeout=300, check=True)
    payload = result.stdout.partition(b'<pre>')[2].partition(b'</pre>')[0]
    if not payload.startswith(b'['):
        raise RuntimeError(
            payload.decode()
            or '\n'.join(l for l in result.stderr.decode().splitlines() if 'CONSOLE' in l)
            or result.stderr.decode()[-1500:]
        )
    return [
        Image.open(io.BytesIO(base64.b64decode(s)))
        .convert('RGBA')
        .resize(spec['size'], Image.Resampling.BILINEAR)
        for s in json.loads(payload)
    ]


def decode(path, spec):
    frames, times = [], []
    with Image.open(path) as img:
        assert img.format == 'WEBP' and img.info['loop'] == 0
        assert img.size == tuple(spec['size']) and img.width <= 480
        assert img.n_frames == spec['steps']
        for i in range(img.n_frames):
            img.seek(i)
            frames.append(img.convert('RGBA'))
            times.append(img.info['duration'])
    total = sum(times)
    assert 3000 <= total == spec['durationMs'] <= 4000
    assert all(t > 0 for t in times)
    changes = [ImageChops.difference(f, frames[i - 1]) for i, f in enumerate(frames)]
    fps = sum(delta.getbbox(alpha_only=False) is not None for delta in changes) * 1000 / total
    # A wrap should change fewer pixels than the fastest step within the rep.
    motion = [sum(ImageStat.Stat(diff).mean) for diff in changes]
    assert motion[0] <= max(motion[1:]), f'{path}: jump at seam'
    for frame in frames:
        alpha = frame.getchannel('A')
        assert alpha.getextrema() == (0, 255), f'{path}: missing transparency'
        silhouette = alpha.point(lambda a: 255 if a > 128 else 0)
        colors = frame.getcolors(256)
        assert colors is not None, f'{path}: frame exceeds its shared palette'
        target_pixels = sum(
            n for n, (r, g, b, a) in colors if a == 255 and r >= 115 and r - g >= 36 and g - b >= 75
        )
        assert target_pixels >= 12, f'{path}: muscle highlight disappeared ({target_pixels})'
        left, top, right, bottom = silhouette.getbbox()
        assert min(left, top, frame.width - right, frame.height - bottom) >= 5, f'{path}: framing'

    assert fps >= 15 and path.stat().st_size <= 300_000, (path, fps)
    poster = path.with_suffix('.poster.webp')
    assert poster.stat().st_size <= 20_000, poster
    with Image.open(poster) as still:
        assert still.format == 'WEBP' and still.n_frames == 1 and still.width >= 104
        assert still.getchannel('A').getextrema() == (0, 255), poster
        assert any(
            r - g >= 30 and g - b >= 65 and a > 200
            for _, (r, g, b, a) in still.getcolors(still.width * still.height)
        ), f'{poster}: highlight'


    print(
        f'{path.name}: {len(frames)} frames, {total} ms, {fps:.2f} fps, {path.stat().st_size} bytes',
        flush=True,
    )
    ends = list(accumulate(times))
    return [frames[bisect_right(ends, i * total / 8)] for i in range(8)], frames[
        bisect_right(ends, spec['turn'] * total)
    ]


def sheet(frames):
    w, h = frames[0].size
    sheet = Image.new('RGB', (4 * w + 15, 2 * h + 5), '#ffffff')
    for i, frame in enumerate(frames):
        sheet.paste(frame, ((i % 4) * (w + 5), (i // 4) * (h + 5)), frame)
    return sheet


def overview(items):
    image = Image.new('RGB', (1000, 4 * 205 + 26), '#eff2ef')
    draw = ImageDraw.Draw(image)
    for col, title in enumerate(('Start', 'Peak', 'Start', 'Peak')):
        dark = title == 'Peak'
        if dark:
            draw.rectangle((250 * col, 0, 250 * (col + 1) - 1, image.height), fill='#273438')
        draw.text(
            (250 * col + 14, 4),
            title,
            fill='#f5f7f4' if dark else '#344d50',
            font=ImageFont.load_default(size=15),
        )
    for i, (spec, frames, peak) in enumerate(items):
        x, y = (i // 4) * 500, (i % 4) * 205 + 26
        for j, frame in enumerate((frames[0], peak)):
            tile = frame.copy()
            tile.thumbnail((245, 177), RESAMPLE)
            image.paste(tile, (x + 250 * j + (250 - tile.width) // 2, y + (177 - tile.height) // 2), tile)
        draw.rectangle((x, y + 178, x + 499, y + 204), fill='#eff2ef')
        draw.text(
            (x + 14, y + 181), spec['nameEn'], fill='#253d40', font=ImageFont.load_default(size=17)
        )
    return image


def review_image(path, image, check):
    if check:
        with Image.open(path) as stored:
            assert stored.size == image.size and stored.mode == image.mode, path
            assert ImageChops.difference(stored, image).getbbox() is None, path
    else:
        image.save(path)


def source_record(spec, path, move=False):
    return {
        ('moveId' if move else 'exerciseId'): spec['id'],
        'file': path.name,
        **({} if move else {
            'posterFile': path.with_suffix('.poster.webp').name,
            'posterSha256': hashlib.sha256(path.with_suffix('.poster.webp').read_bytes()).hexdigest(),
        }),
        'source': 'BUNDLED',
        'sourceName': 'GPT (OpenAI Codex), original Three.js rig rendered in Chrome',
        'sourceUrl': None,
        'upstreamId': None,
        'license': 'Original project artwork',
        'licenseNote': 'ساخته‌شده برای همین اپ',
        'attribution': 'GPT (OpenAI Codex)',
        'reviewedAt': None,
        'reviewNote': None,
        'releaseReady': False,
        'retrievedAt': None,
        'sha256': hashlib.sha256(path.read_bytes()).hexdigest(),
    }


def carry_review(record, previous):
    # An approval covers exactly the bytes seen by the reviewer.
    if not all(previous.get(key) == record.get(key) for key in ('sha256', 'posterSha256')):
        return
    for field in ('reviewedAt', 'releaseReady', 'reviewNote', 'reviewer'):
        if field in previous:
            record[field] = previous[field]
    if record['releaseReady']:
        assert record['reviewedAt'] and record.get('reviewer'), record['file']


def check_figure(targets):
    body = ASSETS / 'body'
    svg = (body / 'figure.svg').read_bytes()
    record = json.loads((body / 'figure.source.json').read_text())
    assert record['file'] == 'figure.svg' and record['sha256'] == hashlib.sha256(svg).hexdigest()
    root = ET.fromstring(svg)
    assert root.get('viewBox') and [g.get('data-side') for g in root] == ['front', 'back']
    muscles = [path.get('data-muscle') for path in root.findall('.//*[@data-muscle]')]
    assert len(muscles) == 21 and set(muscles) == {m for group in targets.values() for m in group}


def held_moves(args, catalog):
    folder = MEDIA / 'moves'
    manifest = folder / 'manifest.json'
    moves = json.loads(subprocess.check_output(['node', str(ROOT / 'check-moves.js')]))
    assert len({s['id'] for s in moves}) == len(moves) == 35
    if 'moves' in catalog:
        entries = {e['id']: e for e in catalog['moves'] if not e.get('careful')}
        assert entries.keys() == {s['id'] for s in moves}
        for spec in moves:
            entry = entries[spec['id']]
            assert entry['kind'] == spec['kind'] and entry['muscles'] == spec['targets'], spec['id']

    def render_hold(spec):
        frame = frames_for(spec, 1)[0]
        frame.save(folder / (spec['id'] + '.webp'), quality=94, method=6)

    if not args.check and not args.refresh:
        folder.mkdir(exist_ok=True)
        with ThreadPoolExecutor(max_workers=args.jobs) as pool:
            list(pool.map(render_hold, moves))
    # The approved toes versions are preserved originals from the earlier rig.
    variants = [dict(spec, minStep=2) for spec in moves if spec['id'] in ('plank', 'side_plank')]
    old = {r['file']: r for r in json.loads(manifest.read_text())} if manifest.exists() else {}
    records = []
    for spec in moves + variants:
        key = spec['id'] + ('_' + str(spec['minStep']) if 'minStep' in spec else '')
        path = folder / (key + '.webp')
        assert path.stat().st_size <= 25_000, path
        with Image.open(path) as image:
            assert image.format == 'WEBP' and image.n_frames == 1 and image.size == tuple(spec['size'])
            assert image.getchannel('A').getextrema() == (0, 255)
            thumb = image.resize((96, 96), RESAMPLE)
            l, t, r, b = thumb.getchannel('A').point(lambda a: 255 if a > 128 else 0).getbbox()
            assert min(l, t, 96 - r, 96 - b) >= 1, key
            warm = sum(n for n, (r, g, b, a) in thumb.getcolors(96 * 96)
                       if r - g > 23 and g - b > 40 and a > 120)
            assert warm >= (4 if spec['targets'] else 1), (key, warm)
        record = source_record(spec, path, move=True)
        carry_review(record, old.get(path.name, {}))
        if 'minStep' in spec:
            record['minStep'] = spec['minStep']
        records.append(record)
    assert {p.name for p in folder.glob('*.webp')} == {r['file'] for r in records}
    if args.check:
        assert json.loads(manifest.read_text()) == records
    else:
        manifest.write_text(json.dumps(records, indent=2, ensure_ascii=False) + '\n')
    print(f'{len(records)} held poses, WebPs and source records checked')
    if args.sheets:
        from contact import export_moves
        export_moves(moves, folder, args.sheets)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('ids', nargs='*', help='pose ids to render, default all')
    parser.add_argument('--preview', type=Path, help='render draft sheets into a scratch directory')
    parser.add_argument(
        '--check', action='store_true', help='verify all bundled media and review images'
    )
    parser.add_argument('--jobs', type=int, default=2)
    parser.add_argument('--refresh', action='store_true', help='rebuild reviews from existing encodes')
    parser.add_argument('--sheets', type=Path, help='also export review contact sheets')
    parser.add_argument('--moves', action='store_true', help='only process move stills')
    parser.add_argument('--catalog', type=Path, default=ASSETS / 'catalog.json')
    args = parser.parse_args()
    catalog_data = json.loads(args.catalog.read_text())
    if args.moves:
        if args.preview or args.ids:
            parser.error('--moves operates on all stills and cannot be combined with --preview or exercise IDs')
        held_moves(args, catalog_data)
        return
    targets = json.loads((ROOT / 'muscles.json').read_text())
    views = json.loads((ROOT / 'views.json').read_text())
    catalog = {e['id']: e for e in catalog_data['exercises']}
    if 'moves' in catalog_data:
        assert catalog.keys() == targets.keys()
    specs = {}
    for path in sorted((ROOT / 'poses').glob('*.json')):
        spec = json.loads(path.read_text())
        key = path.stem
        assert spec['id'] == key
        spec.update(views.get(key, {}))
        spec['steps'] = delivery(spec)
        spec['targets'] = targets[key]
        entry = catalog.get(key, {})
        if 'muscle' in entry:
            assert entry['muscle'] == targets[key][0] and set(entry['helpers']) == set(targets[key][1:])
        if 'muscle' in spec and entry:
            assert spec['muscle'] == entry['primaryMuscle']
        # New captions and ordering must reproduce before and after the catalog merge.
        spec['nameEn'] = entry['nameEn'] if 'muscle' in spec else key.replace('_', ' ').title()
        specs[path.stem] = spec
    if args.preview:
        args.preview.mkdir(parents=True, exist_ok=True)
    else:
        MEDIA.mkdir(exist_ok=True)
        REVIEW.mkdir(exist_ok=True)

    def render_one(key):
        spec = specs[key]
        if args.preview:
            raw = frames_for(spec, 8)
            sheet(raw).save(args.preview / (key + '.png'))
        else:
            raw = frames_for(spec, spec['steps'])
            encode(raw, spec, MEDIA)

    if not args.check and not args.refresh:
        with ThreadPoolExecutor(max_workers=args.jobs) as pool:
            list(pool.map(render_one, args.ids or specs))
    if args.preview:
        return
    poses = subprocess.Popen(['node', str(ROOT / 'check-poses.js')]) if args.check else None
    if not args.ids or args.check:
        held_moves(args, catalog_data)
    manifest = MEDIA / 'manifest.json'
    previous = (
        {r['exerciseId']: r for r in json.loads(manifest.read_text())} if manifest.exists() else {}
    )
    files = {p.stem for p in MEDIA.glob('*.webp') if not p.name.endswith('.poster.webp')}
    assert files <= specs.keys()
    assert {p.name.removesuffix('.poster.webp') for p in MEDIA.glob('*.poster.webp')} == files
    if args.check:
        check_figure(targets)
        assert files == specs.keys() == targets.keys() and catalog.keys() <= files
    approved = json.loads((ROOT / 'approved-motion.json').read_text())
    legacy = [k for k in catalog if k in approved]
    keys = [key for key in dict.fromkeys([*legacy, *targets]) if key in files]

    def inspect(key):
        path = MEDIA / (key + '.webp')
        spec = specs[key]
        samples, peak = decode(path, spec)
        review_image(REVIEW / (key + '.png'), sheet(samples), args.check)
        record = source_record(spec, path)
        carry_review(record, previous.get(key, {}))
        return (spec, samples, peak), record

    with ThreadPoolExecutor(max_workers=args.jobs) as pool:
        items, sources = map(list, zip(*pool.map(inspect, keys)))
    if poses:
        assert poses.wait() == 0
    web = ROOT.parents[1] / 'web/program/media'
    extras = json.loads((web / 'manifest.json').read_text())
    total = sum((MEDIA / (k + '.webp')).stat().st_size for k in keys)
    assert total + sum((web / r['file']).stat().st_size for r in extras) <= 30_000_000
    if args.sheets:
        from contact import export
        export(items, MEDIA, args.sheets)
    for i in range(0, len(items), 8):
        review_image(
            REVIEW / f'overview-{1 + i // 8:02}.png', overview(items[i : i + 8]), args.check
        )
    if args.check:
        assert json.loads(manifest.read_text()) == sources
    else:
        manifest.write_text(json.dumps(sources, indent=2, ensure_ascii=False) + '\n')


if __name__ == '__main__':
    main()
