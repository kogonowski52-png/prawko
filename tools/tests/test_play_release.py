import hashlib
import json
import os
from pathlib import Path
import sys
import tempfile
import unittest
from unittest.mock import patch
from xml.etree import ElementTree as XML
from zipfile import ZipFile

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
import prepare_play_catalog as catalog
import verify_play_release as release
from build_media_packs import MAX_PACK_BYTES, write_pack


def index_bytes(count=60):
    return "".join(f"{number:064x}  {catalog.VERSION}-pack-{number:03d}.zip\r\n" for number in range(1, count + 1)).encode()


class PlayReleaseTest(unittest.TestCase):
    def test_only_the_expected_complete_media_index_is_accepted(self):
        data = bytes.fromhex("efbbbf") + index_bytes()
        self.assertEqual(hashlib.sha256(data).hexdigest(), catalog.validate_index(data))
        for invalid in (index_bytes(59), index_bytes(61), index_bytes() + index_bytes(1),
                        index_bytes().replace(b"-pack-001.zip", b"-pack-000.zip")):
            with self.subTest(length=len(invalid)), self.assertRaises(ValueError):
                catalog.validate_index(invalid)

    def test_local_pack_check_links_the_index_to_catalog_media(self):
        with tempfile.TemporaryDirectory() as temporary:
            directory = Path(temporary)
            data = b"synthetic JPG placeholder for the pack layout test"
            asset = "media/" + hashlib.sha256(data).hexdigest() + ".jpg"
            (directory / "media").mkdir()
            (directory / asset).write_bytes(data)
            name = catalog.VERSION + "-pack-001.zip"
            digest = write_pack(directory / name, directory, catalog.VERSION, "pack-001", [(asset, len(data))], MAX_PACK_BYTES)
            bundle = {"questions": [{"media": [{"assetPath": asset}]}]}
            self.assertEqual(1, catalog.verify_local_packs(directory, {name: digest}, bundle))
            with self.assertRaisesRegex(ValueError, "różni się od sumy"):
                catalog.verify_local_packs(directory, {name: "0" * 64}, bundle)
            with self.assertRaisesRegex(ValueError, "mapowanie"):
                catalog.verify_local_packs(directory, {name: digest}, {"questions": []})

    def test_source_data_is_compared_without_discarding_the_prepared_paths(self):
        with tempfile.TemporaryDirectory() as temporary, patch.object(catalog, "QUESTION_COUNT", 1), patch.object(catalog, "EXAM_QUOTAS", {}):
            directory = Path(temporary)
            workbook_sha = "a" * 64
            sample = {"id": "1", "prompt": "Przykładowa treść do testu importu", "type": "BASIC", "points": 1,
                      "categories": ["B"], "media": [{"role": "QUESTION", "originalName": "synthetic.jpg", "assetPath": None}]}
            linked = {**sample, "media": [{**sample["media"][0], "assetPath": "media/" + "b" * 64 + ".jpg"}]}
            payload = {"schemaVersion": 1, "datasetVersion": catalog.VERSION, "category": "B", "source": "DEMO",
                       "sourceReference": "DEMO · lokalna próbka testowa", "sourceSha256": workbook_sha, "questions": [linked]}
            source = directory / "questions.json"
            sums = directory / "SHA256SUMS"
            source.write_text(json.dumps(payload), encoding="utf-8")
            sums.write_bytes(index_bytes())
            with self.assertRaisesRegex(ValueError, "oznaczenie źródła"):
                catalog.validate_release(source.read_bytes(), hashlib.sha256(source.read_bytes()).hexdigest())

            def read_workbook(_path, category, report):
                self.assertEqual("B", category)
                report["sourceSha256"] = workbook_sha
                return [sample]

            with patch.object(catalog, "load_questions", side_effect=read_workbook):
                with patch("builtins.print"):
                    catalog.prepare(directory / "original.xlsx", source, sums, directory / "approved")
                output = (directory / "approved" / "questions.json").read_bytes()
                verified = catalog.validate_release(output, hashlib.sha256(output).hexdigest())
                self.assertEqual([linked], verified["questions"])
                self.assertEqual(payload, json.loads(source.read_text(encoding="utf-8")))
                bad = {**linked, "prompt": "Inna przykładowa treść testowa"}
                with self.assertRaisesRegex(ValueError, "różni się od XLSX"):
                    catalog.match_workbook({**payload, "questions": [bad]}, directory / "original.xlsx")
                with self.assertRaisesRegex(ValueError, "SHA-256 XLSX"):
                    catalog.match_workbook({**payload, "sourceSha256": "0" * 64}, directory / "original.xlsx")

    def test_preflight_fails_before_network_when_materials_or_key_are_missing(self):
        with (patch.dict(os.environ, {"GITHUB_ACTIONS": "true"}, clear=True),
              patch.object(release, "fetch") as fetch,
              patch("builtins.print") as output):
            with self.assertRaises(ValueError) as error:
                release.prepare(Path("unused"))
            self.assertIn("PRAWKO_PLAY_UPLOAD_SIGNING", str(error.exception))
            self.assertIn("PRAWKO_PLAY_CATALOG_URL", str(error.exception))
            self.assertIn("potwierdzenie praw", str(error.exception))
            fetch.assert_not_called()
            self.assertIn("PRAWKO_PLAY_UPLOAD_SIGNING", output.call_args.args[0])

    def test_app_manifest_checks_release_identity_policy_and_minimal_permissions(self):
        manifest = XML.fromstring('''
            <manifest xmlns:android="http://schemas.android.com/apk/res/android"
                package="pl.prawko.app" android:versionCode="10001" android:versionName="1.0.0">
                <uses-sdk android:targetSdkVersion="36" />
                <uses-permission android:name="android.permission.INTERNET" />
                <uses-permission android:name="android.permission.ACCESS_NETWORK_STATE" />
                <application android:label="Zdajko" android:usesCleartextTraffic="false" />
            </manifest>''')
        release.inspect_manifest(manifest, 10001, "1.0.0")
        for permission in ("android.permission.POST_NOTIFICATIONS", "android.permission.RECEIVE_BOOT_COMPLETED"):
            XML.SubElement(manifest, "uses-permission", {release.ANDROID + "name": permission})
        release.inspect_manifest(manifest, 10001, "1.0.0")
        with self.assertRaises(ValueError):
            release.inspect_manifest(manifest, 10002, "1.0.0")
        XML.SubElement(manifest, "uses-permission", {release.ANDROID + "name": "android.permission.RECORD_AUDIO"})
        with self.assertRaisesRegex(ValueError, "uprawnień"):
            release.inspect_manifest(manifest, 10001, "1.0.0")

    def test_premium_release_requires_official_billing_permission_and_library(self):
        manifest = XML.fromstring('''
            <manifest xmlns:android="http://schemas.android.com/apk/res/android"
                package="pl.prawko.app" android:versionCode="10009" android:versionName="1.3.0">
                <uses-sdk android:targetSdkVersion="36" />
                <uses-permission android:name="android.permission.INTERNET" />
                <uses-permission android:name="android.permission.ACCESS_NETWORK_STATE" />
                <application android:label="Zdajko" android:usesCleartextTraffic="false" />
            </manifest>''')
        with self.assertRaisesRegex(ValueError, "uprawnień"):
            release.inspect_manifest(manifest, 10009, "1.3.0")
        XML.SubElement(manifest, "uses-permission", {release.ANDROID + "name": release.BILLING_PERMISSION})
        with self.assertRaisesRegex(ValueError, "Billing Library"):
            release.inspect_manifest(manifest, 10009, "1.3.0")
        XML.SubElement(manifest.find("application"), "meta-data", {
            release.ANDROID + "name": "com.google.android.play.billingclient.version",
            release.ANDROID + "value": "9.1.0",
        })
        release.inspect_manifest(manifest, 10009, "1.3.0")

    def test_app_bundle_allows_the_font_license_and_rejects_an_extra_asset(self):
        with tempfile.TemporaryDirectory() as temporary:
            path = Path(temporary) / "fixture.aab"
            with ZipFile(path, "w") as archive:
                archive.writestr(release.CATALOG_ASSET, b"synthetic fixture")
                archive.writestr("base/assets/licenses/dm_sans_ofl.txt", b"test placeholder")
            dumps = {"manifest": "<manifest />", "config": '{"optimizations":{"uncompressNativeLibraries":{"alignment":"PAGE_ALIGNMENT_16K"}}}'}
            with (patch.object(release.subprocess, "run"),
                  patch.object(release.subprocess, "check_output", side_effect=lambda command, **_: dumps[command[4]]),
                  patch.object(release, "inspect_manifest"),
                  patch.object(release, "validate_release") as validate,
                  patch("builtins.print")):
                release.inspect_bundle(path, Path("bundletool.jar"), "0" * 64, 10001, "1.0.0")
                validate.assert_called_once_with(b"synthetic fixture", "0" * 64)
                with ZipFile(path, "a") as archive:
                    archive.writestr("base/assets/media/test.mp4", b"extra file")
                with self.assertRaisesRegex(ValueError, "jedyne pliki assets"):
                    release.inspect_bundle(path, Path("bundletool.jar"), "0" * 64, 10001, "1.0.0")


    def test_19_bundle_requires_exact_theory_assets_and_rejects_extras(self):
        with tempfile.TemporaryDirectory() as temporary:
            path = Path(temporary) / "fixture.aab"
            dumps = {"manifest": "<manifest />", "config": '{"optimizations":{"uncompressNativeLibraries":{"alignment":"PAGE_ALIGNMENT_16K"}}}'}
            def write_bundle(assets):
                with ZipFile(path, "w") as archive:
                    for name in assets:
                        archive.writestr(name, b"synthetic fixture")
            expected = release.BUNDLE_ASSETS | release.THEORY_ASSETS
            with (patch.object(release.subprocess, "run"),
                  patch.object(release.subprocess, "check_output", side_effect=lambda command, **_: dumps[command[4]]),
                  patch.object(release, "inspect_manifest"),
                  patch.object(release, "validate_release", return_value={"questions": []}),
                  patch.object(release, "validate_road_signs", return_value={"version": "test", "signs": 1, "graphics": 1}),
                  patch.object(release, "verify_theory_assets") as verify,
                  patch("builtins.print")):
                write_bundle(expected)
                release.inspect_bundle(path, Path("bundletool.jar"), "0" * 64, 10012, "1.9.0")
                verify.assert_called_once()
                for invalid in (expected - {release.THEORY_ROOT + "lessons.json"},
                                expected | {release.THEORY_ROOT + "unapproved.json"}):
                    write_bundle(invalid)
                    with self.assertRaisesRegex(ValueError, "jedyne pliki assets"):
                        release.inspect_bundle(path, Path("bundletool.jar"), "0" * 64, 10012, "1.9.0")

    def test_theory_bundle_rejects_modified_approved_file(self):
        with tempfile.TemporaryDirectory() as temporary:
            path = Path(temporary) / "fixture.aab"
            with ZipFile(path, "w") as archive:
                for name in release.THEORY_FILES:
                    data = (release.DEFAULT_ASSETS / "theory" / name).read_bytes()
                    archive.writestr(release.THEORY_ROOT + name,
                                     data + b" " if name == "lessons.json" else data)
            with ZipFile(path) as archive, self.assertRaisesRegex(ValueError, "różni się od zatwierdzonego"):
                release.verify_theory_assets(archive, {"questions": []})


if __name__ == "__main__":
    unittest.main()
