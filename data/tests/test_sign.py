import os
import shutil
import subprocess
import tempfile
import unittest
from pathlib import Path

from data.pipeline.build import build
from data.tests.test_build import GB, WD, plants

PIPELINE = Path(__file__).resolve().parents[1] / "pipeline"
BASH = shutil.which("bash")


def has_mldsa() -> bool:
    r = subprocess.run(["openssl", "list", "-signature-algorithms"], capture_output=True, text=True)
    return r.returncode == 0 and "ML-DSA-65" in r.stdout


AVAILABLE = bool(BASH and shutil.which("openssl") and has_mldsa())
if os.environ.get("REQUIRE_MLDSA") == "1" and not AVAILABLE:
    raise RuntimeError("REQUIRE_MLDSA=1 but bash or OpenSSL >= 3.5 with ML-DSA-65 is missing")


@unittest.skipUnless(AVAILABLE, "needs bash and OpenSSL >= 3.5")
class SignTest(unittest.TestCase):
    def setUp(self):
        self.dir = Path(tempfile.mkdtemp())
        build(plants(), WD, GB, self.dir / "out", "2026.12.15")
        key = subprocess.run(["openssl", "genpkey", "-algorithm", "ML-DSA-65"], capture_output=True, check=True).stdout
        (self.dir / "pub.pem").write_bytes(subprocess.run(
            ["openssl", "pkey", "-pubout"], input=key, capture_output=True, check=True).stdout)
        self.env = dict(os.environ, PLANT_DB_SIGNING_KEY=key.decode())

    def sh(self, script, *args, env=None):
        return subprocess.run([BASH, str(PIPELINE / script), *map(str, args)], env=env or os.environ,
                              capture_output=True, text=True)

    def test_sign_then_verify(self):
        self.assertEqual(0, self.sh("sign.sh", self.dir / "out", env=self.env).returncode)
        r = self.sh("verify.sh", self.dir / "out", self.dir / "pub.pem")
        self.assertEqual(0, r.returncode, r.stderr)

    def test_tampered_db_fails(self):
        self.sh("sign.sh", self.dir / "out", env=self.env)
        with open(self.dir / "out/plant.db", "ab") as f:
            f.write(b"\0")
        self.assertNotEqual(0, self.sh("verify.sh", self.dir / "out", self.dir / "pub.pem").returncode)

    def test_tampered_manifest_fails(self):
        self.sh("sign.sh", self.dir / "out", env=self.env)
        m = self.dir / "out/manifest.json"
        m.write_text(m.read_text().replace('"2026.12.15"', '"2026.12.16"'))
        self.assertNotEqual(0, self.sh("verify.sh", self.dir / "out", self.dir / "pub.pem").returncode)

    def test_sign_without_key_fails(self):
        env = {k: v for k, v in os.environ.items() if k != "PLANT_DB_SIGNING_KEY"}
        self.assertNotEqual(0, self.sh("sign.sh", self.dir / "out", env=env).returncode)
        self.assertFalse((self.dir / "out/manifest.sig").exists())



@unittest.skipUnless(AVAILABLE, "needs bash and OpenSSL >= 3.5")
class SignedPhotosTest(unittest.TestCase):
    """verify.sh also checks images.json against the signed manifest, and every file in plant-images.tar."""
    FILES = {"inat-11-d.webp": b"detail-bytes", "inat-11-t.webp": b"thumb-bytes"}

    def setUp(self):
        import hashlib, json, tarfile
        from data.pipeline.images import Chosen
        from data.tests.test_images import CACHE
        SignTest.setUp(self)
        out = self.dir / "out"
        index = {"files": {n: {"size": len(b), "sha384": hashlib.sha384(b).hexdigest()} for n, b in self.FILES.items()}}
        (out / "images.json").write_text(json.dumps(index), encoding="utf-8")
        build(plants(), WD, GB, out, "2026.12.15", {}, [Chosen("Monstera deliciosa", "inaturalist", 11, 1024, 768, "auto")],
              CACHE, out / "images.json")
        self.write_tar(self.FILES)
        self.assertEqual(0, self.sh("sign.sh", out, env=self.env).returncode)

    def write_tar(self, files):
        import io, tarfile
        with tarfile.open(self.dir / "out/plant-images.tar", "w", format=tarfile.USTAR_FORMAT) as tar:
            for name, data in files.items():
                info = tarfile.TarInfo(name)
                info.size = len(data)
                tar.addfile(info, io.BytesIO(data))

    sh = SignTest.sh

    def verify(self):
        return self.sh("verify.sh", self.dir / "out", self.dir / "pub.pem")

    def test_signed_photos_verify(self):
        r = self.verify()
        self.assertEqual(0, r.returncode, r.stderr)

    def test_changed_photo_fails(self):
        self.write_tar(dict(self.FILES, **{"inat-11-t.webp": b"other-bytes"}))
        self.assertNotEqual(0, self.verify().returncode)

    def test_extra_or_missing_file_fails(self):
        self.write_tar(dict(self.FILES, **{"evil.php": b"<?php"}))
        self.assertNotEqual(0, self.verify().returncode)
        self.write_tar({"inat-11-d.webp": self.FILES["inat-11-d.webp"]})
        self.assertNotEqual(0, self.verify().returncode)

    def test_changed_index_fails(self):
        (self.dir / "out/images.json").write_text("{}", encoding="utf-8")
        self.assertNotEqual(0, self.verify().returncode)


if __name__ == "__main__":
    unittest.main()
