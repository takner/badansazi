# Offline exercise media

Each file in [poses](poses/) defines one rep in metres and degrees. X runs across the athlete, Y points up and +Z faces forward in the standing pose. Paired positions or angles specify the start and turnaround. The `turn` field sets the fraction of the rep spent reaching the turnaround. A station can add arm pivots, cable outlets, support pads or guides.

The 98 loops and posters use an original Three.js mannequin in headless Chrome. The first entry for each exercise in [muscles.json](muscles.json) is the saffron target. The other entries are pale helpers. These lists mirror the muscle tables in the spec and are checked against the catalog when its new fields are present.

[views.json](views.json) holds framing, poster and equipment choices for existing exercises so the original pose files stay intact. New poses include those choices directly. The poster fraction runs from start (0) to turnaround (1, the default). [approved-motion.json](approved-motion.json) stores hashes of all sampled joint positions and angles from the 40 original poses at revision `2913556`. The pose check compares these before and after applying the overrides. The single motion exception is `barbell_deadlift`. Its render leads with knee extension to clear the shins while keeping both endpoints and the bar’s horizontal position fixed.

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

Delivery uses 320 px wide frames and 54 or 56 samples per loop. The pose checks still use the original sampling grid. They trace limb centre lines and sample shoe interiors against the station geometry. Grips, cuffs and flexible toes have contact allowances. The lead reviews the decoded images for form and any remaining surface intersections.

The encoder stores lossless replacement rectangles with quantized colour and alpha. It compares every decoded frame with the expected RGBA pixels, including areas vacated by a limb. The separate check verifies the rig and motion references, frame cadence, target visibility, framing, budgets, digests and [review sheets](review/README.md).

To export the new exercises at start, midpoint and turnaround and all posters on both cards, run `python3 build.py --check --jobs 4 --sheets /tmp/exercise-review`. Use `--refresh` in place of `--check` to rebuild the in-repository sheets and [source manifest](../../core/data/src/main/assets/media/manifest.json) after a batch encode. A changed animation or poster clears the pair’s release approval.

## Move pictures

[moves.js](moves.js) defines 15 stretches, 4 balance drills, 12 home moves and 4 posture moves. All 35 use the same rig as the loops. A stretch highlights its working side. The balance entries have no catalog muscle target, so saffron marks the sole of each planted shoe. Each still has a source and digest in [moves/manifest.json](../../core/data/src/main/assets/media/moves/manifest.json).

Use `python3 build.py --moves --jobs 4` to regenerate the stills alone. A full build or check includes them. Use `--catalog PATH` to check the exercise and move assignments against another checkout. With `--sheets`, the moves and home sheets include a 96 px preview beside each larger image. The home sheets include the four posture moves. The new3 and new4 sheets show the two most recent groups of exercises with their posters.
