"""Render original rig frames in local Chrome, encode, then inspect the delivered files."""
import argparse
import base64
import hashlib
import io
import json
import subprocess
import tempfile
from bisect import bisect_right
from itertools import accumulate
from pathlib import Path

from PIL import Image, ImageChops, ImageDraw, ImageFont, ImageStat

ROOT = Path(__file__).resolve().parent
FRAMES_PER_REP = 80
PILOT = ROOT / 'pilot'
RESAMPLE = Image.Resampling.LANCZOS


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
        cmd = ['google-chrome', '--headless', '--no-sandbox', '--allow-file-access-from-files',
               '--use-angle=swiftshader', '--enable-unsafe-swiftshader', '--disable-background-networking',
               '--enable-logging=stderr', '--disable-dev-shm-usage', '--disable-extensions', '--no-first-run',
               '--user-data-dir=' + str(Path(temp) / 'profile'), '--dump-dom', path.as_uri()]
        result = subprocess.run(cmd, capture_output=True, timeout=300, check=True)
    payload = result.stdout.partition(b'<pre>')[2].partition(b'</pre>')[0]
    if not payload.startswith(b'['):
        raise RuntimeError(payload.decode() or '\n'.join(l for l in result.stderr.decode().splitlines() if 'CONSOLE' in l) or result.stderr.decode()[-1500:])
    return [Image.open(io.BytesIO(base64.b64decode(s))).convert('RGB').resize(spec['size'], RESAMPLE)
            for s in json.loads(payload)]


def encode(frames, spec, out):
    path = out / (spec['id'] + '.webp')
    boundaries = [round(i * spec['durationMs'] / len(frames)) for i in range(len(frames)+1)]
    durations = [b-a for a,b in zip(boundaries,boundaries[1:])]
    for quality in [82, 73, 63, 52]:
        frames[0].save(path, save_all=True, append_images=frames[1:], duration=durations,
                       quality=quality, method=5, loop=0, minimize_size=True)
        if path.stat().st_size <= 300_000:
            break
    return path


def decode(path, spec, preview):
    frames, times = [], []
    with Image.open(path) as img:
        assert img.format == 'WEBP' and img.info['loop'] == 0
        assert img.size == tuple(spec['size']) and img.width <= 480
        for i in range(img.n_frames):
            img.seek(i)
            frames.append(img.convert('RGB'))
            times.append(img.info['duration'])
    total = sum(times)
    assert 3000 <= total == spec['durationMs'] <= 4000
    assert all(t > 0 for t in times)
    changes = [ImageChops.difference(f, frames[i-1]) for i,f in enumerate(frames)]
    fps = sum(delta.getbbox() is not None for delta in changes)*1000/total
    if not preview:
        # A wrap should change fewer pixels than the fastest step within the rep.
        motion = [sum(ImageStat.Stat(diff).mean) for diff in changes]
        assert motion[0] <= max(motion[1:]), f'{path}: jump at seam'
        for frame in frames:
            background = Image.new('RGB', frame.size, '#e5e8e4')
            silhouette = ImageChops.difference(frame, background).convert('L').point(
                lambda value: 255 if value > 48 else 0)
            left, top, right, bottom = silhouette.getbbox()
            assert min(left, top, frame.width-right, frame.height-bottom) >= 5, f'{path}: framing'

    assert preview or (fps >= 15 and path.stat().st_size <= 300_000)
    print(f'{path.name}: {len(frames)} frames, {total} ms, {fps:.2f} fps, {path.stat().st_size} bytes', flush=True)
    ends = list(accumulate(times))
    return [frames[bisect_right(ends, i*total/8)] for i in range(8)]


def sheet(frames):
    w, h = frames[0].size
    sheet = Image.new('RGB', (4*w+15, 2*h+5), '#ffffff')
    for i, frame in enumerate(frames):
        sheet.paste(frame, ((i % 4)*(w+5), (i//4)*(h+5)))
    return sheet


def overview(items):
    # Native 360-pixel tiles simulate a 360dp viewport at mdpi.
    width, margin = 360, 12
    tile_heights = [round(width * frames[0].height / frames[0].width) + 50 for _, frames in items]
    image = Image.new('RGB', (2*(width+2*margin), sum(tile_heights)))
    draw = ImageDraw.Draw(image)
    for i, (spec, frames) in enumerate(items):
        for theme, (bg, fg) in enumerate([('#f7f8f6','#29383b'),('#182023','#e8eeeb')]):
            tile_h = tile_heights[i]
            x, y = theme*(width+2*margin), sum(tile_heights[:i])
            draw.rectangle((x,y,x+width+2*margin-1,y+tile_h-1), fill=bg)
            frame = frames[4].resize((width, round(width*frames[4].height/frames[4].width)), RESAMPLE)
            image.paste(frame,(x+margin,y+(tile_h-frame.height-24)//2))
            draw.text((x+margin,y+tile_h-24),spec['nameEn'], fill=fg,
                      font=ImageFont.load_default(size=15))
    return image


def review_image(path, image, check):
    if check:
        with Image.open(path) as stored:
            assert stored.size == image.size and stored.mode == image.mode, path
            assert ImageChops.difference(stored, image).getbbox() is None, path
    else:
        image.save(path)


def source_record(spec, path):
    return {
        'exerciseId': spec['id'], 'file': path.name, 'source': 'BUNDLED',
        'sourceName': 'GPT (OpenAI Codex), original Three.js rig rendered in Chrome',
        'sourceUrl': None, 'upstreamId': None, 'license': 'Original project artwork',
        'licenseNote': 'ساخته‌شده برای همین اپ', 'attribution': 'GPT (OpenAI Codex)',
        'reviewedAt': None, 'releaseReady': False, 'retrievedAt': None,
        'sha256': hashlib.sha256(path.read_bytes()).hexdigest()
    }


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    modes = parser.add_mutually_exclusive_group()
    modes.add_argument('--preview', action='store_true', help='eight-frame draft in --out')
    modes.add_argument('--check', action='store_true', help='check encoded media and review artifacts')
    parser.add_argument('--out', type=Path, default=PILOT)
    args = parser.parse_args()
    if args.preview and args.out.resolve() == PILOT:
        parser.error('choose a scratch directory with --out for previews')
    if not args.check:
        args.out.mkdir(parents=True, exist_ok=True)
    catalog_path = ROOT.parents[1] / 'core/data/src/main/assets/catalog.json'
    catalog = {e['id']: e for e in json.loads(catalog_path.read_text())['exercises']}
    items, sources = [], []
    for path in sorted((ROOT/'poses').glob('*.json')):
        spec = json.loads(path.read_text())
        assert spec['id'] == path.stem and spec['muscle'] == catalog[path.stem]['primaryMuscle']
        spec['nameEn'] = catalog[path.stem]['nameEn']
        webp = args.out / (path.stem + '.webp')
        if not args.check:
            frames = frames_for(spec, 8 if args.preview else FRAMES_PER_REP)
            encode(frames, spec, args.out)
        samples = decode(webp, spec, args.preview)
        review_image(args.out / (path.stem+'_sheet.png'), sheet(samples), args.check)
        items.append((spec, samples))
        sources.append(source_record(spec, webp))
    review_image(args.out / 'overview.png', overview(items), args.check)
    manifest = args.out / 'sources.json'
    if args.check:
        assert json.loads(manifest.read_text()) == sources, manifest
    else:
        manifest.write_text(json.dumps(sources, indent=2, ensure_ascii=False)+'\n')


if __name__ == '__main__':
    main()
