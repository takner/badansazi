# Badansazi — B1 Clickable Workout Prototype

Interactive offline HTML/CSS/JS prototype for reviewing the workout flow on a phone before Compose implementation (task `B1`).

## How to open on a phone

- Copy **`prototype.html`** (single self-contained file with CSS, JS, and Vazirmatn OFL font inlined) to your Android phone and open it in Chrome/Firefox. It needs no internet connection and no sibling files.
- For desktop inspection or editing, open `index.html` (which references `styles.css`, `app.js`, and `fonts/Vazirmatn-Variable.woff2`).

## What to test

Use the compact dark bar at the top (**آزمایش B1**, not part of the real app) to switch:
- **سبک ۱ (ابزار دقیق)** vs **سبک ۲ (کنتراست بالا)** — two visual directions for the active session screen.
- **روشن / تیره** — light and dark themes.
- **۱۰۰٪ / ۱۳۰٪** — system font scale check.
- **سناریوها** — jump directly to Home, Empty Home, Preview (Full/Short + Substitute + Empty-filtered), Standing Warm-up & Ramp-up, Cluster Set (`2+2+2`, part 1 & part 3), Normal Set, Rest Timer, First-Time No-History (with equipment-derived numeric keypad), Pain + Substitute, Interrupted Resume, DB Save Error, and Session Summary.

## Font license

`fonts/Vazirmatn-Variable.woff2` is Vazirmatn v33.003 from the official repository (`rastikerdar/vazirmatn`), licensed under the SIL Open Font License 1.1 (`fonts/OFL.txt`). Temporary until the owner supplies the Dana font files and license.
