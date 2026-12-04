#!/usr/bin/env python3
"""Validate verified Zdajko sign assets or crop approved figures from a pinned official PDF."""

import argparse
from contextlib import ExitStack
from datetime import date
import hashlib
import json
import math
from pathlib import Path
import re
import shutil
import struct
import sys
import tempfile
import unicodedata
from urllib.parse import urlsplit
from zipfile import BadZipFile, ZipFile
import zlib


ASSET_ROOT = 'base/assets/road-signs/'
MAX_CATALOG = 4 * 1024 * 1024
MAX_GRAPHIC = 512 * 1024
MAX_TOTAL = 32 * 1024 * 1024
MAX_SIGNS = 2000
CODE = re.compile(r'(?:[A-Z]{1,3}-[0-9]{1,3}[a-z]?(?:-[a-z0-9]{1,20})?|SB|ST|STK)')
DIGEST = re.compile(r'[0-9a-f]{64}')
GROUPS = set('WARNING PROHIBITION MANDATORY INFORMATION DIRECTION SUPPLEMENTARY RAILWAY HORIZONTAL PLATES '
             'CYCLING_ADDITIONAL TRAM_ADDITIONAL MILITARY_ADDITIONAL LIGHTS'.split())
OFFICIAL = {'eli.gov.pl', 'api.sejm.gov.pl', 'isap.sejm.gov.pl', 'dziennikustaw.gov.pl', 'www.gov.pl'}
RIGHTS = {'PL_ART_4_OFFICIAL_SIGN', 'EXPLICIT_LICENSE'}
PNG = b'\x89PNG\r\n\x1a\n'


def unique_fields(pairs):
    result = {}
    for key, value in pairs:
        if key in result:
            raise ValueError(f'Powtórzone pole JSON: {key}.')
        result[key] = value
    return result


def text(obj, key, limit=1000):
    value = obj[key]
    if not isinstance(value, str) or not value.strip() or len(value) > limit or any(
        char != '\n' and unicodedata.category(char) in {'Cc', 'Cs'} for char in value
    ):
        raise ValueError(f'Brak lub błędna treść pola {key}.')
    return value


def normalized(value):
    value = unicodedata.normalize('NFD', value.lower().replace('ł', 'l'))
    return ' '.join(''.join(c if c.isalnum() else ' ' for c in value if not unicodedata.category(c).startswith('M')).split())


def url(value, official=False):
    parsed = urlsplit(value)
    if (parsed.scheme != 'https' or not parsed.hostname or parsed.username is not None or parsed.port not in (443, None)
            or any(c.isspace() for c in value) or official and parsed.hostname not in OFFICIAL):
        raise ValueError('Nieprawidłowy adres źródła HTTPS.')


def code_list(value, limit):
    if (not isinstance(value, list) or len(value) > limit or
            any(not isinstance(code, str) or not CODE.fullmatch(code) for code in value) or len(value) != len(set(value))):
        raise ValueError('Nieprawidłowe lub powtórzone kody znaków.')
    return value


def png_dimensions(data):
    if not PNG == data[:8] or len(data) > MAX_GRAPHIC:
        raise ValueError('Grafika musi być prawidłowym PNG do 512 KiB.')
    offset = len(PNG)
    width = height = 0
    has_pixels = False
    while offset + 12 <= len(data):
        size = int.from_bytes(data[offset:offset + 4], 'big')
        kind = data[offset + 4:offset + 8]
        content = data[offset + 8:offset + 8 + size]
        end = offset + size + 12
        if end > len(data) or zlib.crc32(kind + content) != int.from_bytes(data[end - 4:end], 'big'):
            raise ValueError('Uszkodzony blok grafiki PNG.')
        if offset == len(PNG):
            if kind != b'IHDR' or size != 13:
                raise ValueError('Brak prawidłowego nagłówka PNG.')
            width, height = struct.unpack('>II', content[:8])
            if not (1 <= width <= 900 and 1 <= height <= 900):
                raise ValueError('Grafika PNG przekracza dozwolone wymiary 900 × 900.')
        if kind in (b'acTL', b'fcTL', b'fdAT'):
            raise ValueError('Znak wymaga statycznego PNG.')
        has_pixels |= kind == b'IDAT' and size > 0
        if kind == b'IEND' and size == 0 and end == len(data) and has_pixels:
            return width, height
        offset = end
    raise ValueError('Niepełny plik PNG.')


def validate(raw, read_asset, image_names):
    if not 0 < len(raw) <= MAX_CATALOG:
        raise ValueError('Nieprawidłowy rozmiar katalogu znaków.')
    catalog = json.loads(raw.decode('utf-8'), object_pairs_hook=unique_fields)
    if type(catalog['schemaVersion']) is not int or catalog['schemaVersion'] != 1 or type(catalog['complete']) is not bool:
        raise ValueError('Nieobsługiwana wersja katalogu znaków.')
    if not re.fullmatch(r'[A-Za-z0-9][A-Za-z0-9._-]{0,47}', text(catalog, 'version', 48)):
        raise ValueError('Nieprawidłowa wersja treści katalogu.')
    day = text(catalog, 'reviewedOn', 10)
    if not re.fullmatch(r'\d{4}-\d{2}-\d{2}', day) or date.fromisoformat(day) > date.today():
        raise ValueError('Niepoprawna data weryfikacji katalogu.')
    signs = catalog['signs']
    if not isinstance(signs, list) or not 1 <= len(signs) <= MAX_SIGNS:
        raise ValueError('Katalog wymaga od 1 do 2000 sprawdzonych rekordów.')
    table, codes, expected_images = {}, set(), set()
    for sign in signs:
        identifier, code = text(sign, 'id', 32), text(sign, 'code', 32)
        if not CODE.fullmatch(identifier) or not CODE.fullmatch(code) or identifier in table or code in codes:
            raise ValueError(f'Błędny lub powtórzony kod: {code}.')
        if sign['verification'] != 'VERIFIED' or sign['group'] not in GROUPS or type(sign['relatedToCycling']) is not bool:
            raise ValueError(f'Brak potwierdzenia treści lub błędna grupa: {code}.')
        text(sign, 'name', 240)
        text(sign, 'summary', 1200)
        text(sign, 'meaning', 5000)
        if sign.get('conditions') is not None:
            text(sign, 'conditions', 5000)
        citation = sign['citation']
        text(citation, 'publication', 140)
        text(citation, 'reference', 300)
        url(text(citation, 'url'), official=True)
        graphic = sign['graphic']
        basis, digest = text(graphic, 'basis', 32), text(graphic, 'sha256', 64)
        path = text(graphic, 'path', 76)
        if basis not in RIGHTS or not DIGEST.fullmatch(digest) or path != f'images/{digest}.png':
            raise ValueError(f'Błędna ścieżka grafiki lub brak potwierdzenia praw: {code}.')
        text(graphic, 'rights')
        if graphic.get('visualDescription') is not None:
            text(graphic, 'visualDescription', 300)
        url(text(graphic, 'source'), official=basis == 'PL_ART_4_OFFICIAL_SIGN')
        expected_images.add(path)
        codes.add(code)
        table[identifier] = sign
        quiz = sign.get('exercises')
        if quiz is not None:
            text(quiz, 'answerLabel', 240)
            choices = code_list(quiz['distractors'], 12)
            if choices and len(choices) < 3:
                raise ValueError(f'Za mało odpowiedzi do wyboru: {code}.')
            statements = [quiz.get('trueClaim'), quiz.get('falseClaim')]
            if statements != [None, None]:
                if None in statements:
                    raise ValueError(f'Niepełna para twierdzeń: {code}.')
                claims = [normalized(text(claim, 'statement')) for claim in statements]
                if not all(claims) or claims[0] == claims[1]:
                    raise ValueError(f'Powtórzone twierdzenie: {code}.')
                for claim in statements:
                    text(claim, 'explanation', 1600)
    if catalog['complete']:
        inventory = catalog['inventory']
        url(text(inventory, 'source'), official=True)
        inventory_codes = code_list(inventory['codes'], MAX_SIGNS)
        inventory_bytes = ('\n'.join(inventory_codes) + '\n').encode('ascii')
        if set(inventory_codes) != codes or hashlib.sha256(inventory_bytes).hexdigest() != text(inventory, 'sha256', 64):
            raise ValueError('Oznaczenie kompletności wymaga zgodności pełnego wykazu ze sprawdzonym źródłem.')
    for identifier, sign in table.items():
        if sign.get('exercises') is None:
            continue
        choices = [identifier, *sign['exercises']['distractors']]
        if len(choices) != len(set(choices)) or any(key not in table or table[key].get('exercises') is None for key in choices):
            raise ValueError(f'Niepoprawne powiązanie odpowiedzi: {sign["code"]}.')
        labels = {normalized(table[key]['exercises']['answerLabel']) for key in choices}
        hashes = {table[key]['graphic']['sha256'] for key in choices}
        if len(labels) != len(choices) or '' in labels or len(hashes) != len(choices):
            raise ValueError(f'Niejednoznaczne odpowiedzi lub grafiki: {sign["code"]}.')
    if image_names != expected_images:
        raise ValueError(f'Brakuje {len(expected_images - image_names)} grafik. Nadmiarowe pliki: {len(image_names - expected_images)}.')
    total = 0
    for path in sorted(expected_images):
        data = read_asset(path)
        total += len(data)
        if total > MAX_TOTAL or hashlib.sha256(data).hexdigest() != Path(path).stem:
            raise ValueError(f'Błędna suma SHA-256 albo przekroczony limit grafik: {path}.')
        png_dimensions(data)
    return {'version': catalog['version'], 'signs': len(signs), 'graphics': len(expected_images),
            'groups': len({sign['group'] for sign in signs}), 'complete': catalog['complete']}


def validate_folder(root):
    def bounded(path, limit):
        with path.open('rb') as stream:
            return stream.read(limit + 1)

    images = {path.relative_to(root).as_posix() for path in (root / 'images').rglob('*') if path.is_file()}
    return validate(bounded(root / 'catalog.json', MAX_CATALOG), lambda path: bounded(root / path, MAX_GRAPHIC), images)


def validate_bundle(archive):
    names = [name.removeprefix(ASSET_ROOT) for name in archive.namelist() if name.startswith(ASSET_ROOT) and not name.endswith('/')]
    if not names:
        return None
    if len(names) != len(set(names)) or 'catalog.json' not in names:
        raise ValueError('Katalog znaków w AAB ma brakujące lub zduplikowane pliki.')

    def asset(path, limit):
        with archive.open(ASSET_ROOT + path) as stream:
            return stream.read(limit + 1)

    return validate(asset('catalog.json', MAX_CATALOG), lambda path: asset(path, MAX_GRAPHIC), set(names) - {'catalog.json'})


def open_pdf(pdf, pdf_sha256):
    try:
        import pymupdf
    except ImportError as error:
        raise ValueError('Zainstaluj PyMuPDF do przetwarzania urzędowych PDF-ów.') from error
    with pdf.open('rb') as stream:
        if hashlib.file_digest(stream, 'sha256').hexdigest() != pdf_sha256:
            raise ValueError('PDF zmienił się od chwili zweryfikowania wzoru.')
    return pymupdf.open(pdf)


def render_region(document, page, bounds, output):
    import pymupdf

    if type(page) is not int or not 1 <= page <= len(document):
        raise ValueError('Numer strony PDF jest poza zakresem.')
    if len(bounds) != 4 or not all(type(value) in (float, int) and math.isfinite(value) for value in bounds):
        raise ValueError('Nieprawidłowe współrzędne grafiki.')
    sheet = document[page - 1]
    region = pymupdf.Rect(bounds)
    if region.is_empty or not sheet.rect.contains(region):
        raise ValueError('Zaznacz prostokąt wokół całego urzędowego wzoru w granicach strony.')
    scale = min(3, 780 / max(region.width, region.height))
    data = sheet.get_pixmap(matrix=pymupdf.Matrix(scale, scale), clip=region, colorspace=pymupdf.csRGB, annots=False).tobytes('png')
    png_dimensions(data)
    output.mkdir(parents=True, exist_ok=True)
    path = output / f'{hashlib.sha256(data).hexdigest()}.png'
    if not path.exists():
        with path.open('xb') as asset:
            asset.write(data)
    return path


def stage_from_pdfs(reviewed, pdf_directory, output):
    if output.exists():
        raise ValueError('Wskaż nowy folder wyjściowy dla katalogu znaków.')
    with reviewed.open('rb') as stream:
        raw = stream.read(MAX_CATALOG + 1)
    if not 0 < len(raw) <= MAX_CATALOG:
        raise ValueError('Nieprawidłowy rozmiar danych do przygotowania.')
    batch = json.loads(raw, object_pairs_hook=unique_fields)
    catalog, source_files = batch['catalog'], batch['pdfs']
    if not isinstance(catalog['signs'], list) or not 1 <= len(catalog['signs']) <= MAX_SIGNS:
        raise ValueError('Nieprawidłowa liczba wpisów do przygotowania.')
    output.parent.mkdir(parents=True, exist_ok=True)
    temporary = Path(tempfile.mkdtemp(prefix='.road-signs-', dir=output.parent))
    try:
        with ExitStack() as stack:
            documents = {}
            for sign in catalog['signs']:
                region = sign.pop('pdfCrop')
                key = text(region, 'pdf', 40)
                metadata = source_files[key]
                source = text(metadata, 'source')
                url(source, official=True)
                matching_sources = (source, f'{source}#page={region["page"]}')
                if sign['graphic']['source'] not in matching_sources or sign['graphic']['basis'] != 'PL_ART_4_OFFICIAL_SIGN':
                    raise ValueError(f'Sprawdź źródło i podstawę użycia grafiki {sign["code"]}.')
                if key not in documents:
                    file = text(metadata, 'file', 160)
                    digest = text(metadata, 'sha256', 64)
                    if not re.fullmatch(r'[A-Za-z0-9._-]+\.pdf', file) or not DIGEST.fullmatch(digest):
                        raise ValueError('Wpis PDF wymaga nazwy lokalnego pliku i jego SHA-256.')
                    documents[key] = stack.enter_context(open_pdf(pdf_directory / file, digest))
                path = render_region(documents[key], region['page'], region['bounds'], temporary / 'images')
                sign['graphic'].update(path=f'images/{path.name}', sha256=path.stem)
        (temporary / 'catalog.json').write_text(json.dumps(catalog, indent=2, ensure_ascii=False) + '\n', encoding='utf-8')
        report = validate_folder(temporary)
        temporary.replace(output)
        return report
    finally:
        if temporary.exists():
            shutil.rmtree(temporary)


def main(argv=None):
    parser = argparse.ArgumentParser(description=__doc__)
    commands = parser.add_subparsers(dest='command', required=True)
    verification = commands.add_parser('validate')
    target = verification.add_mutually_exclusive_group(required=True)
    target.add_argument('--directory', type=Path)
    target.add_argument('--bundle', type=Path)
    render = commands.add_parser('crop-pdf')
    render.add_argument('--pdf', required=True, type=Path)
    render.add_argument('--pdf-sha256', required=True)
    render.add_argument('--page', required=True, type=int)
    render.add_argument('--bounds', nargs=4, type=float, required=True)
    render.add_argument('--output', required=True, type=Path)
    prepare = commands.add_parser('stage-pdfs')
    prepare.add_argument('--reviewed', required=True, type=Path)
    prepare.add_argument('--pdf-directory', required=True, type=Path)
    prepare.add_argument('--output', required=True, type=Path)
    args = parser.parse_args(argv)
    try:
        if args.command == 'crop-pdf':
            with open_pdf(args.pdf, args.pdf_sha256.lower()) as document:
                print(render_region(document, args.page, args.bounds, args.output))
        elif args.command == 'stage-pdfs':
            print(json.dumps(stage_from_pdfs(args.reviewed, args.pdf_directory, args.output), ensure_ascii=False))
        elif args.bundle:
            with ZipFile(args.bundle) as archive:
                print(json.dumps(validate_bundle(archive), ensure_ascii=False))
        else:
            print(json.dumps(validate_folder(args.directory), ensure_ascii=False))
    except (OSError, KeyError, ValueError, TypeError, AttributeError, BadZipFile) as error:
        print(f'Błąd katalogu znaków. {error}', file=sys.stderr)
        return 2
    return 0


if __name__ == '__main__':
    sys.exit(main())
