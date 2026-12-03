import hashlib
import json
from pathlib import Path
import sys
import tempfile
import unittest
from unittest.mock import patch

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))

from import_questions import THEORY_CATEGORIES
from prepare_all_categories import activate, publish
from prepare_play_catalog import EXAM_QUOTAS, VERSION
from prepare_web_media import audit_assets


class AllCategoriesTest(unittest.TestCase):
    def setUp(self):
        temporary = tempfile.TemporaryDirectory()
        self.addCleanup(temporary.cleanup)
        self.root = Path(temporary.name)
        self.image = b"DEMO image"
        self.image_path = f"media/{hashlib.sha256(self.image).hexdigest()}.jpg"
        self.video_path = f"media/{'2' * 64}.mp4"
        self.manifest = self.root / "upload-manifest.json"
        self.manifest.write_text(json.dumps([self.image_path, self.video_path]), encoding="utf-8")
        self.catalog = self.root / "questions.json"
        self.output = self.root / "approved" / "questions.json"

    def fixture_catalog(self, *, asset):
        group = []
        for (kind, points), quota in EXAM_QUOTAS.items():
            for _ in range(quota):
                specialist = kind == "SPECIALIST"
                group.append({
                    # The release parser rejects DEMO-labelled content. Only this in-memory fixture
                    # exercises the gates behind the verified-source flag.
                    "id": str(len(group) + 1), "prompt": "Syntetyczna treść testu jednostkowego",
                    "categories": list(THEORY_CATEGORIES), "type": kind, "points": points,
                    "correctAnswer": "A" if specialist else "YES",
                    "optionA": "A" if specialist else None, "optionB": "B" if specialist else None,
                    "optionC": "C" if specialist else None, "translations": [], "media": [],
                })
        group.append({**group[0], "id": "33", "categories": ["B"]})
        group[0]["categories"] = [category for category in THEORY_CATEGORIES if category != "B"]
        group[0]["media"] = [{"role": "QUESTION", "originalName": "test.jpg", "assetPath": asset}]
        group[1]["media"] = [{"role": "QUESTION", "originalName": "test.wmv", "assetPath": self.video_path}]
        self.catalog.write_text(json.dumps({
            "schemaVersion": 2, "datasetVersion": VERSION, "enabledCategories": ["B"],
            "source": "VERIFIED_OFFICIAL", "sourceReference": "Syntetyczna fixtura testowa",
            "sourceSha256": "0" * 64, "questions": group,
        }), encoding="utf-8")

    def test_incomplete_mapping_blocks_activation_before_network(self):
        self.fixture_catalog(asset=None)
        with patch("prepare_play_catalog.QUESTION_COUNT", 32), patch("prepare_all_categories.audit_assets") as audit:
            with self.assertRaisesRegex(ValueError, "A: brakuje 1"):
                activate(self.root, ["A"], self.output)
        audit.assert_not_called()
        self.assertFalse(self.output.exists())

    def test_shared_assets_are_checked_once_and_failed_hosting_blocks_release(self):
        self.fixture_catalog(asset=self.image_path)
        paths = {self.image_path, self.video_path}
        with patch("prepare_play_catalog.QUESTION_COUNT", 32), patch("prepare_all_categories.audit_assets") as audit:
            audit.return_value = [{"path": self.video_path, "error": "HTTP 404"}]
            with self.assertRaisesRegex(ValueError, "Nie potwierdzono 1"):
                activate(self.root, ["A", "C"], self.output)
            audit.assert_called_once_with(paths, full_mp4=paths)
            self.assertFalse(self.output.exists())
            self.assertEqual(2, json.loads((self.root / "hosting-report.json").read_text())["requested"])
            audit.return_value = []
            with patch("builtins.print"):
                activate(self.root, ["A", "C"], self.output)
        self.assertEqual(["A", "B", "C"], json.loads(self.output.read_text())["enabledCategories"])

    def test_hosting_checks_use_the_content_type_range_and_new_video_hash(self):
        with patch("prepare_web_media.probe_asset") as probe, patch("prepare_web_media.verify_full_asset") as verify:
            self.assertEqual([], audit_assets({self.image_path, self.video_path}, {self.video_path}))
        probe.assert_any_call(self.image_path, "image/jpeg", range_request=False, quiet=True)
        probe.assert_any_call(self.video_path, "video/mp4", range_request=True, quiet=True)
        verify.assert_called_once_with(self.video_path)

    def test_upload_verifies_hash_before_sftp_and_uses_a_temporary_remote_name(self):
        self.manifest.write_text(json.dumps([self.image_path]), encoding="utf-8")
        image = self.root / self.image_path
        image.parent.mkdir()
        image.write_bytes(b"corrupt")
        with patch("prepare_all_categories.subprocess.run") as shell:
            with self.assertRaisesRegex(ValueError, "nie zgadza się"):
                publish(self.root, "zdajko@example.test", "public_html")
            shell.assert_not_called()
            image.write_bytes(self.image)
            publish(self.root, "zdajko@example.test", "public_html")
        arguments, options = shell.call_args
        self.assertIn("StrictHostKeyChecking=yes", arguments[0])
        self.assertIn(f"cd public_html/prawko-media/{VERSION}/media", options["input"])
        self.assertIn(f"put {self.image_path} .{image.name}.upload-", options["input"])
        self.assertIn(f" {image.name}\n", options["input"])
