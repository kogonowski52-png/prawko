import sys
from collections import Counter
from pathlib import Path
import unittest

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
from theory_course import question_digest
from theory_priority import priority_rows


class TheoryPriorityTest(unittest.TestCase):
    def test_selects_distinct_high_point_questions_without_exporting_text(self):
        topics = (('pierwszeństwo', 32), ('skrzyżowaniu', 27), ('sygnał', 32), ('hamowanie', 17))
        questions = {}
        for keyword, count in topics:
            for _ in range(count):
                identifier = str(len(questions) + 1)
                questions[identifier] = dict(
                    id=identifier, prompt=f'DEMO pytanie {identifier} · {keyword}', categories=['B', 'AM'],
                    points=3, correctAnswer='YES', type='BASIC', media=[],
                )
        questions['1']['media'] = [dict(role='QUESTION', originalName='DEMO.wmv', assetPath=None)]
        questions['2']['media'] = questions['1']['media']
        verified = [dict(questionId='3', questionDigest=question_digest(questions['3']), status='VERIFIED')]
        rows = priority_rows(questions, ['B', 'AM'], verified)
        self.assertEqual(100, len({row['numer'] for row in rows}))
        self.assertEqual(Counter({
            'Pierwszeństwo': 30, 'Skrzyżowania': 25, 'Znaki i sygnalizacja': 30, 'Pozostałe pytania 3-punktowe': 15,
        }), Counter(row['temat'] for row in rows))
        self.assertEqual({'B'}, {row['kategorie'] for row in rows})
        self.assertEqual(['3'], [row['numer'] for row in rows if row['status'] == 'VERIFIED'])
        self.assertFalse(any('DEMO pytanie' in str(row) for row in rows))
        self.assertEqual(rows, priority_rows(dict(reversed(list(questions.items()))), ['B'], verified))

    def test_catalog_with_insufficient_questions_cannot_make_a_full_review_queue(self):
        with self.assertRaisesRegex(ValueError, 'Za mało'):
            priority_rows({}, ['B'], [])
