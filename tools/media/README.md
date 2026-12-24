# Offline exercise media

Each file in [poses](poses/) defines one rep in metres and degrees. X runs across the athlete, Y points up and +Z faces forward in the standing pose. Paired positions or angles specify the start and turnaround. The `turn` field sets the fraction of the rep spent reaching the turnaround. A station can add arm pivots, cable outlets, support pads or guides.

The 74 loops and posters use an original Three.js mannequin in headless Chrome. The first entry for each exercise in [muscles.json](muscles.json) is the saffron target. The other entries are pale helpers. These lists mirror the muscle tables in the spec and are checked against the catalog when its new fields are present.

[views.json](views.json) holds framing and poster choices for existing exercises so the original pose files stay intact. New poses include those choices directly. The poster fraction runs from start (0) to turnaround (1, the default). [approved-motion.json](approved-motion.json) stores hashes of all sampled joint positions and angles from the 40 original poses at revision `2913556`.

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

The encoder stores lossless replacement rectangles with quantized colour and alpha. It compares every decoded frame with the expected RGBA pixels, including areas vacated by a limb. The separate check verifies the rig and motion references, frame cadence, target visibility, framing, budgets, digests and [review sheets](review/README.md).

To export the new exercises at start, midpoint and turnaround and all posters on both cards, run `python3 build.py --check --jobs 4 --sheets /tmp/exercise-review`. Use `--refresh` in place of `--check` to rebuild the in-repository sheets and [source manifest](../../core/data/src/main/assets/media/manifest.json) after a batch encode. A changed animation or poster clears the pair’s release approval.
