# Offline exercise media

Each JSON file in `poses/` describes one rep in metres and degrees. The local Three.js rig uses the approved pilot character, lights and neutral studio background. Chrome renders poses with software WebGL. Pillow encodes lossless animated WebP patches against a shared palette. A cleared silhouette writes the exact background colour. Each decoded frame is compared with the intended quantized image during encoding.

From the repository root, with Chrome, Node/npm and Python 3 with Pillow installed:

```sh
cd tools/media
npm ci --ignore-scripts
python3 build.py --preview /tmp/exercise-review seated_dumbbell_shoulder_press
python3 build.py seated_dumbbell_shoulder_press
python3 build.py --check
```

Omit the exercise IDs to rebuild all poses. The build writes WebPs and source records under `core/data/src/main/assets/media/`. Each PNG in `review/` shows eight equally spaced decoded frames. The numbered overview sheets pair the start with the authored turnaround. The build checks rig lengths, grip constraints, frame closure, file sizes, hashes and image framing. The review flag stays false for the lead’s form review.
