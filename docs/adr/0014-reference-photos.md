# 0014. Reference photos: open-licensed, chosen for a "garden centre" look, self-hosted WebP

- Status: accepted
- Date: 2026-12-16
- Relates to: [0024](0024-plant-gallery.md) (the other photos of a plant), [0011](0011-no-scraping.md) (open sources only)

## Context and problem statement
Most users identify their plant by comparing photos. They scan search results by picture, pick one,
and enlarge the photo to check that it is their plant. The encyclopedia had no photos. The owner prefers
garden-centre-style photos (a potted plant, even light, a plain background) over typical field photos,
because they show the details people use to recognise a plant.

## Decision drivers
- Licence: only photos that may be redistributed, resized and used next to a paid service (charter §8.3)
- No scraping of commercial sites ([0011](0011-no-scraping.md)), so garden-centre photos cannot be copied
- Privacy: users' searches must not reach third parties (no hotlinking)
- Works offline; small on mobile networks
- Integrity of downloaded data (SECURITY.md §7)

## Considered options
- A. Copy garden-centre or shop photos: refused (copyright, [0011](0011-no-scraping.md))
- B. Hotlink iNaturalist/Wikimedia images: refused (third parties see users' IPs and searches; CSP `img-src 'self'`)
- C. Open-licensed iNaturalist photos, ranked for the wanted look, converted to WebP and served by us

## Decision outcome
Option C.
- **Source:** [iNaturalist](https://www.inaturalist.org/) observations with a community-agreed ID. Observations
  marked *captive/cultivated* rank first, because they are mostly potted plants in good light. Wild,
  research-grade observations are the fallback.
- **Licences:** CC0, CC BY and CC BY-SA only. No NC (sync is a paid service) and no ND (photos are resized).
  iNaturalist's API gives the licence without a version; we take it as 4.0, the version iNaturalist offers (as
  Wikimedia Commons does when it imports these photos), and link the 4.0 licence text.
- **Species check:** cultivated observations are never "research grade", so `images verify` requires that someone other
  than the observer agrees on the species (or a variety of it) and nobody disagrees. CI refuses an unverified pick.
- **Choice:** `python -m data.pipeline.images pick` ranks candidates by a verified ID and a "catalogue look" score
  (plain border, sharp centre, good exposure) and writes `data/curated/images.tsv`. Every pick was checked by eye on
  contact sheets; weak ones were replaced with `images choose` (marked `reviewed`), and plants without a usable photo
  are marked `none`.
- **Rendering is isolated:** the data release decodes the downloaded JPEGs in a job without secrets or write access.
  The job that holds the signing key only hashes, signs and publishes the result.
- **Files:** WebP, a 320 × 320 thumbnail and a detail image with a long side of at most 1024 px, without metadata.
  They are named by iNaturalist photo id and cached as immutable; the service worker keeps every photo it has
  shown, so it stays available offline.
- **Delivery and integrity:** the photos are not stored in git or in `plant.db`. The data release publishes
  `plant-images.tar` and `images.json` (SHA-384 per file). The signed manifest pins `images.json`, and the deploy
  checks every file before it serves it from `/data/plant-images/`.
- **Attribution:** `plant.db` stores licence, attribution and source per photo (`species_image` + `provenance`).
  The apps show it with every photo. That the
  file was made smaller stands in the list of sources of the plant, not at the photo (owner, 2026-12-28).

### Consequences
- Not every species gets a photo, because many iNaturalist photos are CC BY-NC. The apps show a placeholder.
- The look can be improved later with the owner's own photos under the project licence, or with Wikimedia
  Commons (needs a row in charter §8.3 first).
- The site archive grows to about 23 MB with 558 photo files, within the deploy hook's limits (50 MiB compressed,
  5,000 entries).
