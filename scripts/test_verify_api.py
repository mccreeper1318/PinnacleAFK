import hashlib
import tempfile
import unittest
import warnings
import zipfile
from pathlib import Path

from verify_api import CLASSES, verify


class ArchiveTest(unittest.TestCase):
    def setUp(self):
        tmp = tempfile.TemporaryDirectory()
        self.addCleanup(tmp.cleanup)
        folder = Path(tmp.name)
        self.api = folder / "api.jar"
        self.plugin = folder / "plugin.jar"
        self.consumer = folder / "consumer.jar"
        self.pin = folder / "lock"
        for jar in (self.api, self.plugin, self.consumer):
            with zipfile.ZipFile(jar, "w") as archive:
                archive.writestr("META-INF/MANIFEST.MF", "")
                if jar != self.consumer:
                    for name in sorted(CLASSES):
                        archive.writestr(name, name)
                if jar != self.api:
                    archive.writestr("plugin.yml", "")
                if jar == self.consumer:
                    archive.writestr("fixture/AfkApiProbe.class", "")
        self.pin.write_text(hashlib.sha256(self.api.read_bytes()).hexdigest() + "  api.jar\n")

    def check(self):
        verify(self.api, self.plugin, self.consumer, self.pin)

    def test_valid_and_invalid_checksum(self):
        self.check()
        self.assertEqual(self.pin.read_bytes(), self.api.with_suffix(".jar.sha256").read_bytes())
        self.pin.write_text("incorrect")
        with self.assertRaisesRegex(ValueError, "lock mismatch"):
            self.check()

    def test_duplicate_runtime_class(self):
        with warnings.catch_warnings(), zipfile.ZipFile(self.plugin, "a") as archive:
            warnings.simplefilter("ignore", UserWarning)
            archive.writestr(min(CLASSES), "duplicate")
        with self.assertRaisesRegex(ValueError, "Duplicate"):
            self.check()

    def test_no_implementation_in_api(self):
        with zipfile.ZipFile(self.api, "a") as archive:
            archive.writestr("Internal.class", "")
        with self.assertRaisesRegex(ValueError, "Unexpected API"):
            self.check()

    def test_no_shaded_consumer(self):
        with zipfile.ZipFile(self.consumer, "a") as archive:
            archive.writestr(min(CLASSES), "")
        with self.assertRaisesRegex(ValueError, "Consumer"):
            self.check()
