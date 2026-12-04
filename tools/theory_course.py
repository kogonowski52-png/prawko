#!/usr/bin/env python3
"""Validate an editorial theory pack against the private official question catalog."""

import argparse
from collections import Counter
from datetime import date
import hashlib
import json
from pathlib import Path
import re
import sys

CATEGORIES = 'AM A1 A2 A B1 B C1 C D1 D T'.split()
STATUSES = {'VERIFIED', 'REVIEW_REQUIRED'}
SLUG = r'[a-z][a-z0-9-]{0,59}'
DIGEST = r'[0-9a-f]{64}'
DEFAULT_ASSETS = Path(__file__).resolve().parents[1] / 'app/src/main/assets'


def require(condition, message):
    if not condition:
        raise ValueError(message)


def read_json(path):
    def unique(pairs):
        value = dict(pairs)
        require(len(value) == len(pairs), f'{path.name}: zduplikowany klucz JSON')
        return value

    require(path.stat().st_size <= 16 * 1024 * 1024, f'{path.name}: plik przekracza limit rozmiaru')
    return json.loads(path.read_text(encoding='utf-8'), object_pairs_hook=unique)


def text(value, maximum, pattern=None):
    require(isinstance(value, str) and value.strip() and len(value) <= maximum
            and all(ord(c) >= 32 and not 127 <= ord(c) <= 159 for c in value), f'Nieprawidłowy tekst (limit {maximum})')
    require(pattern is None or re.fullmatch(pattern, value), f'Nieprawidłowy format: {value}')
    return value


def array(value, maximum):
    require(isinstance(value, list) and len(value) <= maximum, 'Nieprawidłowa długość listy')
    return value


def number(value, lower, upper):
    require(type(value) is int and lower <= value <= upper, 'Nieprawidłowa liczba')
    return value


def question_digest(question):
    names = [entry['originalName'] for entry in question.get('media', []) if entry['role'] == 'QUESTION']
    require(len(names) <= 1, 'Pytanie ma kilka głównych plików multimedialnych')
    fields = [question['id'], question['prompt'], question['type'], str(question['points']), question['correctAnswer']]
    fields.extend(question.get(f'option{choice}') or '' for choice in 'ABC')
    fields.append(names[0] if names else '')
    digest = hashlib.sha256()
    for field in fields:
        value = field.encode('utf-8')
        digest.update(f'{len(value)}:'.encode('ascii') + value)
    return digest.hexdigest()


def official_questions(path):
    catalog = read_json(path)
    require(catalog['source'] == 'VERIFIED_OFFICIAL', 'Użyj zweryfikowanego katalogu pytań')
    entries = catalog['questions']
    indexed = {text(item['id'], 12, r'[1-9][0-9]{0,11}'): item for item in entries}
    require(len(indexed) == len(entries), 'Katalog zawiera powtórzone identyfikatory pytań')
    return indexed


def verify_pack(directory, questions, signs, pdf_dir=None):
    manifest = read_json(directory / 'lessons.json')
    version = text(manifest['version'], 60, SLUG)
    require(manifest['schemaVersion'] == 1, 'Nieobsługiwany format katalogu teorii')
    sources = {}
    pdfs_verified = set()
    for source in array(manifest['sources'], 80):
        key = text(source['id'], 60, SLUG)
        require(key not in sources, f'Powtórzone źródło: {key}')
        text(source['title'], 220)
        text(source['url'], 160, r'https://eli\.gov\.pl/eli/DU/[0-9]{4}/[1-9][0-9]*/ogl')
        documents = array(source['pdfs'], 30)
        require(documents, f'Źródło {key} wymaga wykazu sprawdzonych dokumentów')
        verified_files = set()
        for document in documents:
            name = text(document['file'], 80, r'[A-Za-z0-9_.-]+\.pdf')
            require(name not in verified_files, f'Powtórzony dokument: {name}')
            verified_files.add(name)
            digest = text(document['sha256'], 64, DIGEST)
            if pdf_dir is not None:
                require(hashlib.sha256((pdf_dir / name).read_bytes()).hexdigest() == digest, f'Zmieniony dokument: {name}')
                pdfs_verified.add(name)
        sources[key] = source

    graphics = {item['id']: item['graphic'] for item in read_json(signs / 'catalog.json')['signs']}
    seen_signs = set()

    def verify_figure(item):
        figure = item.get('figure')
        if figure is None:
            return
        sign_id = text(figure['signId'], 36, r'[A-Za-z0-9-]+')
        text(figure['caption'], 180)
        if sign_id in seen_signs:
            return
        require(sign_id in graphics, f'Nieznany znak na ilustracji: {sign_id}')
        graphic = graphics[sign_id]
        relative = text(graphic['path'], 90, r'images/[0-9a-f]{64}\.png')
        payload = (signs / relative).read_bytes()
        require(payload.startswith(b'\x89PNG\r\n\x1a\n') and hashlib.sha256(payload).hexdigest() == graphic['sha256'],
                f'Uszkodzona ilustracja: {sign_id}')
        seen_signs.add(sign_id)

    def verify_citation(item):
        citation = item['citation']
        require(citation['source'] in sources, 'Odnośnik do nieznanego źródła')
        text(citation['provision'], 120, r'(§ |art\. |Załącznik).+')
        checked = date.fromisoformat(text(citation['checkedOn'], 10, r'[0-9]{4}-[0-9]{2}-[0-9]{2}'))
        require(checked <= date.today(), 'Data weryfikacji jest w przyszłości')

    topics = {}
    lesson_ids = set()
    expected_files = set()
    statuses = Counter()
    for topic in array(manifest['topics'], 40):
        key = text(topic['id'], 60, SLUG)
        require(key not in topics, f'Powtórzony dział: {key}')
        text(topic['title'], 100)
        text(topic['description'], 240)
        categories = array(topic['categories'], len(CATEGORIES))
        require(categories and set(categories) <= set(CATEGORIES) and len(categories) == len(set(categories)), f'Nieprawidłowe kategorie: {key}')
        topics[key] = set(categories)
        for summary in array(topic['lessons'], 40):
            lesson_id = text(summary['id'], 60, SLUG)
            require(lesson_id not in lesson_ids, f'Powtórzona lekcja: {lesson_id}')
            lesson_ids.add(lesson_id)
            text(summary['title'], 100)
            text(summary['intro'], 320)
            revision = number(summary['revision'], 1, 10000)
            status = summary['status']
            require(status in STATUSES, 'Nieznany status lekcji')
            statuses[status] += 1
            if status != 'VERIFIED':
                continue
            expected_files.add(f'{lesson_id}.json')
            lesson = read_json(directory / 'lessons' / f'{lesson_id}.json')
            require(lesson['id'] == lesson_id and number(lesson['revision'], 1, 10000) == revision, 'Rozbieżny identyfikator lub wersja lekcji')
            verify_citation(lesson)
            sections = array(lesson['sections'], 12)
            require({item['kind'] for item in sections} == {'CONCEPT', 'RULE', 'SITUATION'}, f'Lekcja bez wszystkich typów sekcji: {lesson_id}')
            for section in sections:
                text(section['title'], 90)
                text(section['body'], 650)
                verify_figure(section)
            quiz = array(lesson['quiz'], 8)
            require(len(quiz) >= 2, 'Sprawdzian wymaga co najmniej dwóch pytań')
            for check in quiz:
                text(check['prompt'], 220)
                text(check['feedback'], 320)
                options = [text(option, 150) for option in array(check['options'], 4)]
                require(len(options) >= 2 and len(set(options)) == len(options), 'Nieprawidłowe odpowiedzi sprawdzianu')
                number(check['answer'], 0, len(options) - 1)
                number(check['section'], 0, len(sections) - 1)
    require(topics, 'Brak działów w katalogu')
    require({path.name for path in (directory / 'lessons').glob('*.json')} == expected_files,
            'Katalog lekcji zawiera plik bez zatwierdzonego wpisu lub brakuje zatwierdzonej lekcji')

    verified = {'explanations': set(), 'topics-questions': set()}
    for name in verified:
        root = read_json(directory / f'{name}.json')
        require(root['schemaVersion'] == 1 and root['version'] == version, f'Rozbieżna wersja: {name}')
        seen = set()
        for entry in array(root['entries'], 10000):
            question_id = text(entry['questionId'], 12, r'[1-9][0-9]{0,11}')
            require(question_id not in seen and question_id in questions, f'{name}: nieznane lub powtórzone pytanie {question_id}')
            seen.add(question_id)
            question = questions[question_id]
            require(entry['questionDigest'] == question_digest(question), f'{name}: zmieniona treść pytania {question_id}')
            status = entry['status']
            require(status in STATUSES, f'{name}: nieznany status')
            verify_citation(entry)
            if name == 'explanations':
                text(entry['body'], 650)
                text(entry['rule'], 250)
                verify_figure(entry)
            else:
                assigned = array(entry['topics'], 40)
                require(assigned and set(assigned) <= topics.keys() and len(assigned) == len(set(assigned)), 'Nieznany lub powtórzony dział pytania')
                require(all(topics[t] & set(question['categories']) for t in assigned), f'Niezgodna kategoria pytania: {question_id}')
            if status == 'VERIFIED':
                verified[name].add(question_id)

    category_counts = {}
    for category in CATEGORIES:
        ids = {qid for qid, question in questions.items() if category in question['categories']}
        explanations = len(ids & verified['explanations'])
        category_counts[category] = dict(questions=len(ids), explained=explanations,
                                         percent=round(100 * explanations / len(ids), 2) if ids else 0)
    return dict(version=version, lessons_verified=statuses['VERIFIED'], lessons_pending=statuses['REVIEW_REQUIRED'],
                explanations_verified=len(verified['explanations']), mapped_questions=len(verified['topics-questions']),
                illustrations=len(seen_signs), pdfs_verified=len(pdfs_verified), categories=category_counts)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    actions = parser.add_subparsers(dest='action', required=True)
    validate = actions.add_parser('validate')
    validate.add_argument('--directory', type=Path, default=DEFAULT_ASSETS / 'theory')
    validate.add_argument('--signs-dir', type=Path, default=DEFAULT_ASSETS / 'road-signs')
    validate.add_argument('--pdf-dir', type=Path)
    validate.add_argument('--report', type=Path)
    fingerprint = actions.add_parser('fingerprint')
    fingerprint.add_argument('--id', required=True)
    for action in (validate, fingerprint):
        action.add_argument('--questions', type=Path, required=True)
    args = parser.parse_args()
    try:
        questions = official_questions(args.questions)
        if args.action == 'fingerprint':
            print(question_digest(questions[args.id]))
        else:
            result = verify_pack(args.directory, questions, args.signs_dir, args.pdf_dir)
            payload = json.dumps(result, indent=2, ensure_ascii=False) + '\n'
            if args.report:
                args.report.write_text(payload, encoding='utf-8')
            print(payload, end='')
        return 0
    except (OSError, ValueError, KeyError, TypeError) as error:
        print(f'Błąd katalogu teorii: {error}', file=sys.stderr)
        return 2


if __name__ == '__main__':
    sys.exit(main())
