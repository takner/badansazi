"""Local integration test. Uses only an ephemeral signing identity outside the checkout."""
import hashlib
import json
import os
from pathlib import Path
import secrets
import subprocess
import tempfile
import unittest


class ReleaseTest(unittest.TestCase):
    def test_signed_artifact_and_monotonic_version(self):
        script = Path(__file__).with_name("build-release")
        with tempfile.TemporaryDirectory() as work:
            folder = Path(work)
            password = secrets.token_hex(32)
            props = folder / "keystore.properties"
            env = dict(os.environ, BADANSAZI_KEYSTORE_PROPERTIES=str(props))
            subprocess.run([
                Path(env["JAVA_HOME"]) / "bin/keytool", "-genkeypair", "-alias", "fixture",
                "-keyalg", "RSA", "-keysize", "2048", "-dname", "CN=Local fixture",
                "-validity", "1", "-keystore", folder / "fixture.p12",
                "-storepass:env", "FIXTURE_PASSWORD", "-keypass:env", "FIXTURE_PASSWORD",
            ], env=dict(env, FIXTURE_PASSWORD=password), capture_output=True, check=True)
            props.write_text(f"storeFile=fixture.p12\nstorePassword={password}\nkeyAlias=fixture\nkeyPassword={password}\n")
            args = [script, "--notes-fa", "آزمون انتشار محلی", "--previous-version-code"]
            subprocess.run([*args, "0", "--out", folder / "site"], env=env, check=True)
            manifest = json.loads((folder / "site/version.json").read_text())
            apk = folder / "site" / f"body-{manifest['versionCode']}.apk"
            self.assertEqual(manifest["apkUrl"], "https://body.levian.tech/" + apk.name)
            self.assertEqual(manifest["sha256"], hashlib.sha256(apk.read_bytes()).hexdigest())
            self.assertEqual(manifest["sizeBytes"], apk.stat().st_size)
            result = subprocess.run([*args, str(manifest["versionCode"]), "--out", folder / "replay"],
                                    env=env, capture_output=True, text=True)
            self.assertNotEqual(0, result.returncode)
            self.assertIn("must exceed", result.stderr)
            self.assertFalse((folder / "replay").exists())


if __name__ == "__main__":
    unittest.main()
