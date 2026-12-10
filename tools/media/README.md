# Offline exercise media

Each file in [poses](poses/) defines one rep in metres and degrees. X runs across the athlete, Y points up and +Z faces forward in the standing pose. Paired positions or angles specify the start and turnaround. The `turn` field sets the fraction of the rep spent reaching the turnaround. A station can add arm pivots, cable outlets, support pads or guides.

The pilot image-generation trial lost a barbell plate between poses. All 40 animations use the approved original Three.js athlete and headless Chrome so the joints, contacts and equipment share one coordinate system. The neutral opaque studio background keeps the orange, skin and steel readable on both app themes.

## Rebuild

Run from the repository root with Google Chrome, Node/npm and Python 3.10 or newer with Pillow 10.1 or newer and animated WebP support.

```sh
cd tools/media
npm ci --ignore-scripts
python3 build.py --jobs 3
python3 build.py --check
```

For a single exercise, supply its catalog ID. The first command below writes a fast eight-frame draft to a scratch directory. The second renders the complete loop and rebuilds the review sheets from the encoded WebPs.

```sh
python3 build.py --preview /tmp/exercise-review face_pull
python3 build.py face_pull
```

The encoder restores vacated pixels to the exact studio colour and compares every decoded frame with its intended quantized image. The separate check measures rig segment lengths, grip and support contacts, loop closure, effective frame cadence, orange highlight visibility, framing, byte budgets and SHA-256 hashes. It also regenerates and compares the review images in memory.

[Form review](review/README.md) links to the eight evenly spaced decoded frames for each exercise. Each numbered overview pairs the start and turnaround for eight exercises. The app loads the [source manifest](../../core/data/src/main/assets/media/manifest.json) through the catalog. New and changed WebPs start with `releaseReady=false`. An identical file keeps the lead's existing review decision.
