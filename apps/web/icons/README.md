# App icons

Sources for the PNG icons in `static/icons/` (the web manifest, notifications and, later, the Google Play app).

- `icon.svg`: the regular icon, the same drawing as `static/favicon.svg`. Rendered to `icon-192.png` and `icon-512.png`.
- `icon-maskable.svg`: full-bleed background with the plant inside the central 80% safe zone, so Android can crop
  it to any shape. Rendered to `icon-maskable-512.png`.

After changing a source, render it again at the listed sizes with any SVG renderer (for example
`rsvg-convert -w 512 -h 512 icon.svg -o ../static/icons/icon-512.png`) and commit the PNGs.
