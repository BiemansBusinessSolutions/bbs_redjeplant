import io
import tempfile
import unittest
from dataclasses import replace
from pathlib import Path

from data.pipeline import images
from data.pipeline.images import Chosen, GalleryPhoto, ImageError
from data.tests.test_curated import plant

HEADER = "\t".join(images.HEADER) + "\n"
PHOTO = {"id": 11, "licence": "cc-by", "attribution": "(c) A. Gardener, some rights reserved (CC BY)",
         "width": 2048, "height": 1536, "observation": 5, "captive": True, "faves": 1, "position": 0,
         "id_check": {"agree": 1, "disagree": 0, "ok": True, "on": "2026-12-16"}}
CACHE = {"Monstera deliciosa": {"taxon_id": 1, "taxon_name": "Monstera deliciosa", "retrieved_on": "2026-12-16",
                                "photos": [PHOTO, dict(PHOTO, id=12, licence="cc-by-nc")]}}


def tsv(*rows: str) -> Path:
    path = Path(tempfile.mkdtemp()) / "images.tsv"
    path.write_text(HEADER + "".join(r + "\n" for r in rows), encoding="utf-8")
    return path


class CuratedFileTest(unittest.TestCase):
    def test_round_trip(self):
        chosen = [Chosen("Monstera deliciosa", "inaturalist", 11, 1024, 768, "auto")]
        path = tsv()
        images.write_chosen(chosen, path)
        self.assertEqual(chosen, images.load_chosen(path))

    def test_rejects_bad_rows(self):
        for row in ("Monstera deliciosa\tflickr\t11\t1024\t768\tauto",
                    "Monstera deliciosa\tinaturalist\t11\t1024\t768\tmaybe",
                    "Monstera deliciosa\tinaturalist\tx\t1024\t768\tauto",
                    "Monstera deliciosa\tinaturalist\t11\t4000\t768\tauto",
                    "Monstera deliciosa\tinaturalist\t11\t1024"):
            with self.subTest(row=row), self.assertRaises(ImageError):
                images.load_chosen(tsv(row))

    def test_rejects_duplicates(self):
        row = "Monstera deliciosa\tinaturalist\t11\t1024\t768\tauto"
        with self.assertRaises(ImageError):
            images.load_chosen(tsv(row, row))

    def test_file_names(self):
        c = Chosen("Monstera deliciosa", "inaturalist", 11, 1024, 768, "auto")
        self.assertEqual(("inat-11-t.webp", "inat-11-d.webp"), (c.thumb_name, c.detail_name))


class CheckTest(unittest.TestCase):
    def test_allowed_photo_passes(self):
        self.assertEqual([], images.check([Chosen("Monstera deliciosa", "inaturalist", 11, 1024, 768, "auto")],
                                          [plant()], CACHE))

    def test_non_commercial_licence_fails(self):
        errors = images.check([Chosen("Monstera deliciosa", "inaturalist", 12, 1024, 768, "auto")], [plant()], CACHE)
        self.assertIn("licence", errors[0])

    def test_two_plants_sharing_a_photo_fail(self):
        other = plant(scientific_name="Monstera adansonii")
        cache = dict(CACHE, **{"Monstera adansonii": CACHE["Monstera deliciosa"]})
        chosen = [Chosen("Monstera deliciosa", "inaturalist", 11, 1024, 768, "auto"),
                  Chosen("Monstera adansonii", "inaturalist", 11, 1024, 768, "reviewed")]
        self.assertIn("share photo 11", images.check(chosen, [plant(), other], cache)[0])

    def test_none_rows_need_no_photo(self):
        self.assertEqual([], images.check([Chosen("Monstera deliciosa", "inaturalist", 0, 0, 0, "none")], [plant()], CACHE))

    def test_unknown_photo_and_plant_fail(self):
        self.assertEqual(1, len(images.check([Chosen("Monstera deliciosa", "inaturalist", 99, 1024, 768, "auto")],
                                             [plant()], CACHE)))
        self.assertEqual(1, len(images.check([Chosen("Ficus nonexistens", "inaturalist", 11, 1024, 768, "auto")],
                                             [plant()], CACHE)))


class GalleryTest(unittest.TestCase):
    PHOTO = GalleryPhoto("Monstera deliciosa", 11, "jpg", 1024, 768)

    def errors(self, *gallery, chosen=()):
        return images.check_gallery(list(gallery), list(chosen), [plant()], CACHE)

    def test_round_trip_keeps_the_order_of_a_plant(self):
        path = Path(tempfile.mkdtemp()) / "gallery.tsv"
        photos = [replace(self.PHOTO, photo_id=12), self.PHOTO, replace(self.PHOTO, scientific_name="Aloe vera", extension="jpeg")]
        images.write_gallery(photos, path)
        self.assertEqual([photos[2], photos[0], photos[1]], images.load_gallery(path))

    def test_rejects_bad_rows(self):
        path = Path(tempfile.mkdtemp()) / "gallery.tsv"
        for row in ("Aloe vera\t11\tpng\t1024\t768", "Aloe vera\tx\tjpg\t1024\t768", "Aloe vera\t11\tjpg\t2048\t768",
                    "Aloe vera\t11\tjpg\t1024"):
            path.write_text("\t".join(images.GALLERY_HEADER) + "\n" + row + "\n", encoding="utf-8")
            with self.subTest(row=row), self.assertRaises(ImageError):
                images.load_gallery(path)

    def test_same_rules_as_the_reference_photos(self):
        self.assertEqual([], self.errors(self.PHOTO))
        self.assertIn("licence", self.errors(replace(self.PHOTO, photo_id=12))[0])
        self.assertIn("not in inaturalist.json", self.errors(replace(self.PHOTO, photo_id=99))[0])
        self.assertIn("not a curated plant", self.errors(replace(self.PHOTO, scientific_name="Ficus nonexistens"))[0])

    def test_a_photo_is_used_once(self):
        self.assertIn("already used", self.errors(self.PHOTO, self.PHOTO)[0])
        reference = Chosen("Monstera deliciosa", "inaturalist", 11, 1024, 768, "auto")
        self.assertIn("already used", self.errors(self.PHOTO, chosen=[reference])[0])


class ParseTest(unittest.TestCase):
    def test_taxon_matches_name_or_synonym(self):
        response = {"results": [
            {"id": 1, "name": "Sansevieria", "matched_term": "Sansevieria", "is_active": True},
            {"id": 67710, "name": "Sansevieria trifasciata", "matched_term": "Dracaena trifasciata", "is_active": True}]}
        self.assertEqual({"taxon_id": 67710, "taxon_name": "Sansevieria trifasciata"},
                         images.parse_taxon(response, ["Dracaena trifasciata"]))
        self.assertIsNone(images.parse_taxon(response, ["Dracaena marginata"]))

    def test_own_name_beats_a_group_that_matches_on_it(self):
        response = {"results": [
            {"id": 1654329, "name": "Antirrhinum", "matched_term": "Antirrhinum majus", "is_active": True},
            {"id": 48969, "name": "Antirrhinum majus", "matched_term": "Antirrhinum majus", "is_active": True}]}
        self.assertEqual({"taxon_id": 48969, "taxon_name": "Antirrhinum majus"},
                         images.parse_taxon(response, ["Antirrhinum majus"]))

    def test_only_open_licences_with_sizes(self):
        response = {"results": [{"id": 5, "faves_count": 2, "photos": [
            {"id": 1, "license_code": "cc-by", "attribution": "a", "original_dimensions": {"width": 800, "height": 600}},
            {"id": 2, "license_code": "cc-by-nc", "attribution": "b", "original_dimensions": {"width": 800, "height": 600}},
            {"id": 3, "license_code": "cc0", "attribution": "c", "original_dimensions": None}]}]}
        photos = images.parse_photos(response, captive=True)
        self.assertEqual([1], [p["id"] for p in photos])
        self.assertEqual({"observation": 5, "faves": 2, "captive": True, "position": 0},
                         {k: photos[0][k] for k in ("observation", "faves", "captive", "position")})

    def test_id_check_needs_an_independent_agreeing_id(self):
        def obs(ids, disagreements=0, taxon=(5, [1, 2])):
            return {"user": {"id": 1}, "taxon": {"id": taxon[0], "ancestor_ids": taxon[1]},
                    "num_identification_disagreements": disagreements,
                    "identifications": [{"user": {"id": u}, "current": cur, "taxon": {"id": t, "ancestor_ids": a}}
                                        for u, cur, t, a in ids]}
        own = (1, True, 5, [1, 2])
        self.assertFalse(images.parse_id_check(obs([own]), 5)["ok"])                       # only the observer
        self.assertTrue(images.parse_id_check(obs([own, (2, True, 5, [1, 2])]), 5)["ok"])  # someone agrees
        self.assertTrue(images.parse_id_check(obs([own, (2, True, 9, [1, 2, 5])]), 5)["ok"])  # a variety of it
        self.assertFalse(images.parse_id_check(obs([own, (2, False, 5, [1, 2])]), 5)["ok"])  # withdrawn
        self.assertFalse(images.parse_id_check(obs([own, (2, True, 5, [1, 2])], disagreements=1), 5)["ok"])
        self.assertFalse(images.parse_id_check(obs([own, (2, True, 5, [1, 2])], taxon=(7, [1, 2])), 5)["ok"])

    def test_unverified_photo_fails_the_check(self):
        cache = {"Monstera deliciosa": dict(CACHE["Monstera deliciosa"], photos=[dict(PHOTO, id_check={"ok": False})])}
        errors = images.check([Chosen("Monstera deliciosa", "inaturalist", 11, 1024, 768, "auto")], [plant()], cache)
        self.assertIn("verified", errors[0])

    def test_detail_size_keeps_aspect(self):
        self.assertEqual((1024, 768), images.detail_size(2048, 1536))
        self.assertEqual((768, 1024), images.detail_size(1536, 2048))
        self.assertEqual((800, 600), images.detail_size(800, 600))

    def test_rank_prefers_cultivated_well_scored_photos(self):
        wild = dict(PHOTO, id=1, captive=False)
        potted = dict(PHOTO, id=2)
        self.assertEqual([2, 1], [p["id"] for p in images.rank([wild, potted], {1: 10.0, 2: 10.0})])


try:
    import PIL  # noqa: F401
    HAS_PIL = True
except ImportError:
    HAS_PIL = False


@unittest.skipUnless(HAS_PIL, "Pillow is not installed")
class RenderTest(unittest.TestCase):
    def jpeg(self, size=(1024, 768)) -> bytes:
        from PIL import Image
        buf = io.BytesIO()
        Image.new("RGB", size, (40, 120, 60)).save(buf, "JPEG", exif=Image.Exif())
        return buf.getvalue()

    def test_sizes_format_and_no_metadata(self):
        from PIL import Image
        thumb, detail = images.render_one(self.jpeg(), 1024, 768)
        for data, size in ((thumb, (320, 320)), (detail, (1024, 768))):
            img = Image.open(io.BytesIO(data))
            self.assertEqual(("WEBP", size), (img.format, img.size))
            self.assertNotIn("exif", img.info)

    def test_wrong_aspect_is_refused(self):
        with self.assertRaises(ImageError):
            images.render_one(self.jpeg(), 768, 1024)

    def test_look_score_prefers_plain_background(self):
        from PIL import Image, ImageDraw
        plain = Image.new("L", (240, 240), 230)
        ImageDraw.Draw(plain).ellipse((70, 70, 170, 170), fill=40)
        busy = plain.copy()
        draw = ImageDraw.Draw(busy)
        for x in range(0, 240, 6):
            draw.line((x, 0, x, 240), fill=(x * 7) % 255, width=2)
        draw.ellipse((70, 70, 170, 170), fill=40)
        self.assertGreater(images.look_score(plain), images.look_score(busy))


if __name__ == "__main__":
    unittest.main()
