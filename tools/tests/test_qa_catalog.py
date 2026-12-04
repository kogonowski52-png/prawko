import hashlib
import json
from pathlib import Path
import sys
import unittest

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))

from import_questions import THEORY_CATEGORIES
from prepare_play_catalog import VERSION, validate_qa


class QaCatalogTest(unittest.TestCase):
    def setUp(self):
        self.ten_categories = [category for category in THEORY_CATEGORIES if category != "T"]
        self.catalog = {
            "schemaVersion": 2,
            "datasetVersion": VERSION,
            "source": "VERIFIED_OFFICIAL",
            "sourceReference": "DEMO — syntetyczne dane testowe",
            "sourceSha256": "0" * 64,
            "enabledCategories": self.ten_categories,
            "questions": [{
                "id": "QA-FIXTURE-1", "prompt": "Syntetyczna treść używana wyłącznie w teście",
                "type": "BASIC", "points": 1, "correctAnswer": "YES",
                "optionA": None, "optionB": None, "optionC": None,
                "categories": self.ten_categories.copy(), "translations": [], "media": [],
            }],
        }

    def payload(self, **overrides):
        data = json.dumps({**self.catalog, **overrides}).encode("utf-8")
        return data, hashlib.sha256(data).hexdigest()

    def test_exactly_the_enabled_categories_are_accepted_without_forcing_b(self):
        self.assertEqual(10, len(self.ten_categories))
        for enabled in (self.ten_categories, ["C"]):
            with self.subTest(enabled=enabled):
                result = validate_qa(*self.payload(enabledCategories=enabled))
                self.assertEqual("VERIFIED_OFFICIAL", result["source"])
                self.assertEqual(enabled, result["enabledCategories"])

    def test_rejects_modified_file_even_when_it_would_parse(self):
        data, digest = self.payload()
        with self.assertRaisesRegex(ValueError, "SHA-256"):
            validate_qa(data + b"\n", digest)

    def test_rejects_wrong_source_schema_or_dataset_with_matching_digest(self):
        for overrides in ({"source": "DEMO"}, {"schemaVersion": 1}, {"datasetVersion": "different-media-version"}):
            with self.subTest(overrides=overrides), self.assertRaises(ValueError):
                validate_qa(*self.payload(**overrides))

    def test_each_enabled_category_must_be_supported_unique_and_have_questions(self):
        for enabled in ([], ["C", "C"], ["B+E"], ["T"]):
            with self.subTest(enabled=enabled), self.assertRaises(ValueError):
                validate_qa(*self.payload(enabledCategories=enabled))
