# App icons

Sources for the PNG icons in `static/icons/` (the web manifest and, later, the Google Play app).

The icon is a snake plant in a pot with a face, wearing a lifebuoy: "Red je plant" is Dutch for "save your plant".

- `icon.svg`: the regular icon. Rendered to `icon-192.png` and `icon-512.png`.
- `icon-maskable.svg`: full-bleed background with the drawing inside the central 80% safe zone, so Android can crop
  it to any shape. Rendered to `icon-maskable-512.png`, which is also the store icon.
- `../static/favicon.svg`: the simpler version for a browser tab, with bigger eyes, no mouth and fewer bands. Below about
  32 px the details of `icon.svg` run together.

- `../src/lib/ui/mascot.svg`: `icon.svg` without its background, for the header and the plant guide.

The Android launcher has the same drawing as vector drawables (`ic_launcher_foreground.xml`, and `ic_launcher_monochrome.xml`
in one colour). Change those along with `icon-maskable.svg`.

After changing a source, render it again at the listed sizes with any SVG renderer (for example
`rsvg-convert -w 512 -h 512 icon.svg -o ../static/icons/icon-512.png`) and commit the PNGs.
