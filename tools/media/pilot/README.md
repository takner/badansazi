# A3 exercise animation pilot

Open [the overview](overview.png) for the 360 px light and dark comparison. Each WebP contains one 3.6-second rep. Its companion sheet samples the **decoded WebP** at 0, 450, …, 3150 ms, left to right across the top row, then the bottom row.

## Rebuild

From the repository root, with Node/npm, Google Chrome and Python 3 with Pillow (animated WebP support) on PATH, run:

```sh
cd tools/media
npm ci --ignore-scripts
python3 build.py
python3 build.py --check
```

Three.js is a locked, build-time development dependency. Chrome renders local modules using software WebGL. Pillow encodes the animation. For a quick camera or pose trial, run `python3 build.py --preview --out /tmp/a3-preview` in the same directory. The neutral opaque background keeps steel, skin, shadows and orange highlights at consistent contrast on either app surface.

## Authoring and review

Add a catalog-matched JSON file in [poses](../poses/). Values use metres and degrees. X is the athlete’s lateral axis, Y points up, and +Z faces forward in the standing pose. Paired angles or grip positions specify the start and turnaround. `turn` is the fraction of one cycle spent on the outward phase. The arm tracks support a grip target with an elbow bend direction or an angular row. Legs can have planted shoes or hip/knee angle tracks. New apparatus or contact patterns need a corresponding rig component.

The renderer checks segment lengths, grip position along and across each handle, shoe placement, torso contact with the pad, hanging shoulder stability and closure at one full cycle. The independent `--check` reads the WebPs, measures frame cadence and wraparound change, checks framing, dimensions, duration and bytes, then compares the contact sheets, overview and SHA-256 records. Form still needs the lead’s visual review. All three [source records](sources.json) have `releaseReady=false`.

| Exercise | What to look for |
| --- | --- |
| Bench press | Both feet and the upper back stay planted. The bar descends from over the shoulders toward the lower chest and returns. [ACE form description](https://www.acefitness.org/certifiednewsarticle/3003/what-are-the-top-3-most-effective-chest-exercises/) |
| Chest-supported row | The chest stays on the inclined pad as the elbows travel behind the torso. Both dumbbells descend under control. The far dumbbell is partly hidden near contraction. [Peloton form description](https://www.onepeloton.com/blog/chest-supported-row) |
| Hanging knee raise | The head, shoulders and hands stay in place as the bent knees rise and the pelvis tucks. The toes clear the floor on return. [NASM form description](https://www.nasm.org/resource-center/blog/training/best-abs-exercises) |

## Method trial

The built-in GPT image tool produced a readable character study, but the right plate disappeared in the lowered pose. The final artwork uses the study’s warm stone and teal palette. Every delivered frame comes from the original rig, with continuous limb meshes, fitted muscle highlights and fixed-length joints.

<details><summary>Image trial prompt</summary>

Use case: scientific-educational. Create a two-frame style/motion trial for an original mobile gym guide, start and bottom of one barbell bench press, two aligned side-by-side panels. Identical locked oblique camera, body proportions, flat bench, rack, bar, small plates, shoe positions in both. Athletic adult, simplified sculpted matte warm stone anatomy, charcoal teal shorts and shoes, only the pectorals orange. Include realistic hands holding bar, forearms vertical at bottom, and the full body. Soft neutral background. No text, no grids, no arrows or logos.

</details>
