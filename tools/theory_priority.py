#!/usr/bin/env python3
"""Generate a review queue without publishing the text of the official questions."""

import argparse
import csv
from pathlib import Path
import re
import sys

from theory_course import DEFAULT_ASSETS, official_questions, question_digest, read_json, require


MAIN_CATEGORIES = ('A', 'B', 'C', 'D', 'T')
PRIORITIES = (
    ('Pierwszeństwo', re.compile(r'pierwszeństw|ustąp|ustęp', re.I), 30),
    ('Skrzyżowania', re.compile(r'skrzyżowa|rond[oaue]|okrężn', re.I), 25),
    ('Znaki i sygnalizacja', re.compile(r'\bznak\w*\b|sygnał|sygnalizacj', re.I), 30),
    ('Pozostałe pytania 3-punktowe', None, 15),
)
FIELDS = ('priorytet', 'numer', 'sha256', 'kategorie', 'punkty', 'temat', 'medium', 'status', 'co_sprawdzic')


def primary_media(question):
    return next((entry for entry in question.get('media', []) if entry['role'] == 'QUESTION'), None)


def priority_rows(questions, active_categories, explanations):
    categories = [category for category in MAIN_CATEGORIES if category in active_categories]
    candidates = sorted(
        (question for question in questions.values() if set(categories).intersection(question['categories'])),
        key=lambda question: (-question['points'], primary_media(question) is not None, int(question['id'])),
    )
    verified = {(entry['questionId'], entry['questionDigest']) for entry in explanations if entry['status'] == 'VERIFIED'}
    selected_ids, selected_media = set(), set()
    rows = []
    for topic, match, quota in PRIORITIES:
        target = len(rows) + quota
        for question in candidates:
            identifier = question['id']
            if identifier in selected_ids:
                continue
            if not (match.search(question['prompt']) if match else question['points'] == 3):
                continue
            media = primary_media(question)
            # The first hundred should cover different situations instead of near-duplicates from the same material.
            media_key = (media.get('assetPath') or media['originalName']).casefold() if media else None
            if media_key and media_key in selected_media:
                continue
            digest = question_digest(question)
            is_verified = (identifier, digest) in verified
            if media:
                kind = 'film' if Path(media['originalName']).suffix.lower() in ('.wmv', '.mp4') else 'zdjęcie'
                review = 'Porównać właściwy kadr lub nagranie z przepisem i poprawną odpowiedzią.'
                if not media.get('assetPath'):
                    review = 'Odnaleźć główne medium i sprawdzić je wraz z podstawą prawną.'
            else:
                kind = 'bez głównego medium'
                review = 'Sprawdzić podstawę prawną i poprawną odpowiedź.'
            rows.append(dict(
                priorytet=len(rows) + 1, numer=identifier, sha256=digest, punkty=question['points'], temat=topic,
                kategorie='/'.join(category for category in categories if category in question['categories']),
                medium=kind, status='VERIFIED' if is_verified else 'REVIEW_REQUIRED',
                co_sprawdzic='Wyjaśnienie w pakiecie teorii.' if is_verified else review,
            ))
            selected_ids.add(identifier)
            if media_key:
                selected_media.add(media_key)
            if len(rows) == target:
                break
        require(len(rows) == target, f'Za mało odrębnych pytań dla działu {topic}.')
    return rows


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--questions', type=Path, required=True)
    parser.add_argument('--explanations', type=Path, default=DEFAULT_ASSETS / 'theory' / 'explanations.json')
    parser.add_argument('--report', type=Path, required=True)
    args = parser.parse_args()
    try:
        catalog = read_json(args.questions)
        questions = official_questions(args.questions)
        active = catalog['enabledCategories'] if catalog['schemaVersion'] == 2 else [catalog['category']]
        rows = priority_rows(questions, active, read_json(args.explanations)['entries'])
        with args.report.open('w', encoding='utf-8-sig', newline='') as stream:
            writer = csv.DictWriter(stream, fieldnames=FIELDS, delimiter=';', lineterminator='\n')
            writer.writeheader()
            writer.writerows(rows)
        pending = sum(row['status'] == 'REVIEW_REQUIRED' for row in rows)
        print(f'{len(rows)} pytań priorytetowych, w tym {pending} do recenzji.')
        return 0
    except (OSError, ValueError, KeyError, TypeError) as error:
        print(f'Nie przygotowano kolejki recenzji. {error}', file=sys.stderr)
        return 2


if __name__ == '__main__':
    sys.exit(main())
