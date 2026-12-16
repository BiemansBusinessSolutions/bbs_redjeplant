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


if __name__ == "__main__":
    unittest.main()
