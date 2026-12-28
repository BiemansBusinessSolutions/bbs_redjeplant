# 0024. A gallery per plant: iNaturalist's files through our server, ordered by likes without accounts

- Status: accepted
- Date: 2026-12-28
- Relates to: [0014](0014-reference-photos.md) (reference photos)

## Context and problem statement
The owner wants a gallery of photos for each plant, which users can like or dislike. Most liked photos come first. Voting
must stay in the background, and we collect as little about users as we can.

## Considered options
- A. Render the gallery photos like the reference photos and put them in the site archive: refused. 2,600 photos in two
  sizes do not fit in the archive that the deploy hook accepts (50 MiB, 5,000 entries); the reference photos fill it already.
- B. Load them from iNaturalist: refused, a third party would see who looks at which plant.
- C. The server gets each photo from iNaturalist when somebody first asks for it, and keeps it.

## Decision outcome
Option C.
- **Choice:** `data/curated/gallery.tsv`, from the same candidates, licences and species check as the reference photos,
  ranked with the recognition model and then checked by eye. At most 11 per plant.
- **Files:** iNaturalist's own JPEGs ("large" and "medium") without any change, so the licences ask for nothing more than the
  name, the licence and the source, which the apps show with each photo.
- **What the server fetches:** only files in `src/gallery.json`, which `scripts/fetch-plant-db.sh` makes from the signed
  plant DB. It takes a JPEG of at most 1024 px and 4 MiB, from one fixed address, and never follows a redirect. The files are
  in `.deploy/gallery/`, outside the releases, and may be deleted at any time.
- **Likes:** `PUT /v1/gallery/votes/<photo>` with `{"voter": <32 hex digits>, "vote": 1 | 0 | -1}`, and
  `GET /v1/gallery/scores/<species>`. The device makes another random `voter` for every photo. So a device has one vote per
  photo and can take it back, and the server cannot tell which votes belong together. No time is kept.
- **Abuse:** an address can vote 300 times a day, and 10 times on one photo. Someone with many addresses can still move a photo up
  or down. That only changes an order, so it is not worth an account.
- **Order:** by score; photos with the same score keep the order of the data, in which the reference photo is first. The order
  is made when the gallery opens, so that photos do not jump while somebody votes.

### Consequences
- The first visitor of a photo waits a little longer, and needs iNaturalist's storage to be up.
- If iNaturalist removes a photo that nobody has opened yet, the gallery leaves it out.
- All photos together take at most about 2 GB on the server.
