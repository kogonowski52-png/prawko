from copy import deepcopy
from hashlib import sha256
import io
import json
from pathlib import Path
import struct
import sys
import tempfile
import unittest
from zipfile import ZipFile
import zlib

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
from road_signs_catalog import ASSET_ROOT, PNG, png_dimensions, stage_from_pdfs, validate, validate_bundle


def png(index):
    def chunk(name, data):
        return struct.pack('>I', len(data)) + name + data + struct.pack('>I', zlib.crc32(name + data))
    return PNG + chunk(b'IHDR', struct.pack('>IIBBBBB', 1, 1, 8, 2, 0, 0, 0)) + chunk(
        b'IDAT', zlib.compress(bytes((0, index, 41, 96)))) + chunk(b'IEND', b'')


class RoadSignsCatalogTest(unittest.TestCase):
    def setUp(self):
        self.images = {}
        root = 'https://eli.gov.pl/eli/DU/2026/133/ogl'
        codes = [f'ZZ-{index}' for index in range(991, 995)]
        signs = []
        for index, code in enumerate(codes):
            body = png(index)
            digest = sha256(body).hexdigest()
            path = f'images/{digest}.png'
            self.images[path] = body
            signs.append({'id': code, 'code': code, 'verification': 'VERIFIED', 'group': 'WARNING', 'name': f'DEMO {index}',
                          'summary': 'DEMO kwadrat', 'meaning': 'DEMO materiał do testów', 'relatedToCycling': False,
                          'citation': {'publication': 'DEMO fixtura', 'reference': 'Test', 'url': root},
                          'graphic': {'path': path, 'sha256': digest, 'source': root, 'basis': 'PL_ART_4_OFFICIAL_SIGN', 'rights': 'DEMO fixtura'},
                          'exercises': {'answerLabel': f'DEMO plansza {index}', 'distractors': [other for other in codes if other != code]}})
        self.catalog = {'schemaVersion': 1, 'version': 'unit-test', 'reviewedOn': '2026-01-01', 'complete': False, 'signs': signs}

    def check(self, catalog=None):
        return validate(json.dumps(self.catalog if catalog is None else catalog).encode(), self.images.__getitem__, set(self.images))

    def test_confirms_sizes_references_and_known_archive_assets(self):
        self.assertEqual({'version': 'unit-test', 'signs': 4, 'graphics': 4, 'groups': 1, 'complete': False}, self.check())
        archive_bytes = io.BytesIO()
        with ZipFile(archive_bytes, 'w') as archive:
            for path, body in self.images.items():
                archive.writestr(ASSET_ROOT + path, body)
            archive.writestr(ASSET_ROOT + 'catalog.json', json.dumps(self.catalog))
        with ZipFile(archive_bytes) as archive:
            self.assertEqual(self.check(), validate_bundle(archive))

    def test_rejects_bad_verification_duplicates_ambiguity_and_bad_source(self):
        for mutate in (
            lambda c: c['signs'][0].update(verification='DRAFT'),
            lambda c: c['signs'][0].update(code=c['signs'][1]['code']),
            lambda c: c['signs'][0]['citation'].update(url='https://example.test'),
            lambda c: c['signs'][0]['graphic'].update(basis='UNKNOWN'),
            lambda c: c['signs'][0]['exercises'].update(distractors=['ZZ-888', 'ZZ-992', 'ZZ-993']),
            lambda c: c['signs'][0]['exercises'].update(answerLabel=c['signs'][1]['exercises']['answerLabel']),
            lambda c: c['signs'][0].update(summary=' '),
        ):
            payload = deepcopy(self.catalog)
            mutate(payload)
            with self.assertRaises(ValueError):
                self.check(payload)

    def test_requires_inventory_and_all_graphics_for_a_complete_catalog(self):
        payload = deepcopy(self.catalog)
        payload.update(complete=True, inventory={'source': self.catalog['signs'][0]['citation']['url'], 'sha256': '1' * 64, 'codes': ['ZZ-991']})
        with self.assertRaisesRegex(ValueError, 'kompletności'):
            self.check(payload)
        payload['inventory']['codes'] = [sign['code'] for sign in payload['signs']]
        self.assertTrue(self.check(payload)['complete'])
        path, data = self.images.popitem()
        with self.assertRaisesRegex(ValueError, 'Brakuje 1'):
            self.check(payload)
        self.images[path] = data[:-1] + bytes((255,))
        with self.assertRaisesRegex(ValueError, 'SHA-256'):
            self.check(payload)

    def test_pinned_pdf_batch_renders_all_assets_without_resizing_their_aspect(self):
        try:
            import pymupdf
        except ImportError:
            self.skipTest('PyMuPDF jest opcjonalną zależnością narzędzia konwersji.')
        with tempfile.TemporaryDirectory() as temporary:
            folder = Path(temporary)
            pdf = folder / 'fixture.pdf'
            with pymupdf.open() as document:
                page = document.new_page(width=400, height=400)
                for index in range(4):
                    x = 25 + index * 75
                    page.draw_rect((x, 20, x + 50, 50), fill=(0.2 * index, 0.3, 0.6))
                document.save(pdf)
            for index, sign in enumerate(self.catalog['signs']):
                x = 20 + index * 75
                sign['pdfCrop'] = {'pdf': 'fixture', 'page': 1, 'bounds': [x, 15, x + 60, 55]}
            source = self.catalog['signs'][0]['graphic']['source']
            batch = {'catalog': self.catalog, 'pdfs': {'fixture': {'file': pdf.name, 'sha256': sha256(pdf.read_bytes()).hexdigest(), 'source': source}}}
            reviewed = folder / 'reviewed.json'
            reviewed.write_text(json.dumps(batch))
            output = folder / 'road-signs'
            self.assertEqual(4, stage_from_pdfs(reviewed, folder, output)['graphics'])
            self.assertTrue(all(png_dimensions(asset.read_bytes()) == (180, 120) for asset in (output / 'images').iterdir()))
            batch['pdfs']['fixture']['sha256'] = '0' * 64
            reviewed.write_text(json.dumps(batch))
            with self.assertRaisesRegex(ValueError, 'PDF zmienił się'):
                stage_from_pdfs(reviewed, folder, folder / 'bad')
            self.assertFalse((folder / 'bad').exists())
