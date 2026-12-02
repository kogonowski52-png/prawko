import hashlib
import json
from pathlib import Path
import tempfile
import unittest
from unittest.mock import patch
from zipfile import ZipFile, ZipInfo

from build_media_packs import MAX_FILE_BYTES, write_pack
from prepare_play_catalog import VERSION
from prepare_web_media import extract_pack, stage


class PrepareWebMediaTest(unittest.TestCase):
    def setUp(self):
        temporary = tempfile.TemporaryDirectory()
        self.addCleanup(temporary.cleanup)
        self.root = Path(temporary.name)
        self.source = self.root / "source"
        (self.source / "media").mkdir(parents=True)
        self.image = b"DEMO photo"
        self.path = "media/" + hashlib.sha256(self.image).hexdigest() + ".jpg"
        (self.source / self.path).write_bytes(self.image)
        self.pack = self.root / f"{VERSION}-pack-001.zip"
        self.output = self.root / "publish"

    def test_extracts_only_mapped_assets_and_stages_apache_rules(self):
        digest = write_pack(self.pack, self.source, VERSION, "pack-001", [(self.path, len(self.image))], 128 * 1024 * 1024)
        sums = self.root / "SHA256SUMS"
        index = f"{digest}  {self.pack.name}\n".encode()
        sums.write_bytes(index)
        with patch("prepare_play_catalog.PACK_COUNT", 1), patch("prepare_web_media.ASSET_COUNT", 1), patch("builtins.print"):
            stage({"questions": [{"media": [{"assetPath": self.path}]}]}, sums, hashlib.sha256(index).hexdigest(), self.output)
        self.assertEqual(self.image, (self.output / self.path).read_bytes())
        self.assertIn("immutable", (self.output / "media" / ".htaccess").read_text())
        self.assertTrue(self.pack.is_file())

    def test_refuses_bad_archive_hash_wrong_asset_hash_and_path_traversal(self):
        for name, body, expected_digest, message in (
            (self.path, self.image, "0" * 64, "różni się od spisu"),
            (self.path, self.image[::-1], None, "SHA-256 lub rozmiar"),
            ("../DEMO.jpg", self.image, None, "ścieżka"),
        ):
            with self.subTest(message=message):
                self.make_pack(name, len(body), body)
                digest = expected_digest or hashlib.sha256(self.pack.read_bytes()).hexdigest()
                (self.output / "media").mkdir(parents=True, exist_ok=True)
                with self.assertRaisesRegex(ValueError, message):
                    extract_pack(self.pack, digest, {self.path, name}, self.output, set())
                self.assertFalse((self.root / "DEMO.jpg").exists())
                staged = self.output / self.path
                if staged.is_file():
                    staged.unlink()

    def test_refuses_symlinks_and_manifest_sizes_over_limit(self):
        for size, symlink, message in (
            (len(self.image), True, "dowiązanie"),
            (MAX_FILE_BYTES + 1, False, "rozmiar w manifeście"),
        ):
            self.make_pack(self.path, size, self.image, symlink=symlink)
            digest = hashlib.sha256(self.pack.read_bytes()).hexdigest()
            with self.subTest(message=message), self.assertRaisesRegex(ValueError, message):
                extract_pack(self.pack, digest, {self.path}, self.output, set())

    def test_failed_stage_never_publishes_any_files(self):
        self.make_pack(self.path, len(self.image), self.image[::-1])
        index = f"{hashlib.sha256(self.pack.read_bytes()).hexdigest()}  {self.pack.name}\n".encode()
        sums = self.root / "SHA256SUMS"
        sums.write_bytes(index)
        with patch("prepare_play_catalog.PACK_COUNT", 1), patch("prepare_web_media.ASSET_COUNT", 1):
            with self.assertRaises(ValueError):
                stage({"questions": [{"media": [{"assetPath": self.path}]}]}, sums, hashlib.sha256(index).hexdigest(), self.output)
        self.assertFalse(self.output.exists())
        self.assertEqual([], list(self.root.glob(".zdajko-www-*")))

    def make_pack(self, name, declared_size, body, *, symlink=False):
        manifest = {
            "schemaVersion": 1, "datasetVersion": VERSION, "packId": "pack-001",
            "files": [{"path": name, "sizeBytes": declared_size}],
        }
        entry = ZipInfo(name)
        if symlink:
            entry.create_system = 3
            entry.external_attr = 0o120777 << 16
        with ZipFile(self.pack, "w") as archive:
            archive.writestr("manifest.json", json.dumps(manifest))
            archive.writestr(entry, body)


if __name__ == "__main__":
    unittest.main()
