import json
from pathlib import Path
import shutil
import sys
import tempfile
import unittest

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
from theory_course import DEFAULT_ASSETS, question_digest, verify_pack


class TheoryCourseTest(unittest.TestCase):
    def setUp(self):
        temp = tempfile.TemporaryDirectory()
        self.addCleanup(temp.cleanup)
        self.pack = Path(temp.name) / 'theory'
        shutil.copytree(DEFAULT_ASSETS / 'theory', self.pack)
        self.signs = DEFAULT_ASSETS / 'road-signs'
        self.question = dict(id='42', prompt='DEMO · Pytanie testowe', type='BASIC', points=2, correctAnswer='NO', categories=['B', 'C'])
        self.questions = {'42': self.question}
        self.edit('explanations.json', self.use_demo)
        self.edit('topics-questions.json', self.use_demo)

    def use_demo(self, data):
        data['entries'] = [dict(data['entries'][0], questionId='42', questionDigest=question_digest(self.question))]

    def edit(self, name, mutate):
        path = self.pack / name
        data = json.loads(path.read_text(encoding='utf-8'))
        mutate(data)
        path.write_text(json.dumps(data, ensure_ascii=False), encoding='utf-8')

    def test_counts_only_reviewed_explanations_per_category(self):
        result = verify_pack(self.pack, self.questions, self.signs)
        self.assertEqual((8, 8), (result['lessons_verified'], result['lessons_pending']))
        self.assertEqual(1, result['categories']['B']['explained'])
        self.assertEqual(1, result['categories']['C']['explained'])
        self.assertEqual(0, result['categories']['T']['explained'])
        self.edit('explanations.json', lambda data: data['entries'][0].update(status='REVIEW_REQUIRED'))
        self.assertEqual(0, verify_pack(self.pack, self.questions, self.signs)['explanations_verified'])

    def test_rejects_changed_question_and_mismatched_topic_category(self):
        record = dict(self.question, correctAnswer='YES')
        with self.assertRaisesRegex(ValueError, 'zmieniona treść'):
            verify_pack(self.pack, {'42': record}, self.signs)
        self.edit('topics-questions.json', lambda data: data['entries'][0].update(topics=['ciagniki']))
        with self.assertRaisesRegex(ValueError, 'Niezgodna kategoria'):
            verify_pack(self.pack, self.questions, self.signs)

    def test_rejects_unsafe_sources_and_unknown_graphics(self):
        self.edit('explanations.json', lambda data: data['entries'][0]['figure'].update(signId='UNKNOWN'))
        with self.assertRaisesRegex(ValueError, 'Nieznany znak'):
            verify_pack(self.pack, self.questions, self.signs)
        self.edit('lessons.json', lambda data: data['sources'][0].update(url='https://eli.gov.pl.example.test/eli/DU/2025/1/ogl'))
        with self.assertRaisesRegex(ValueError, 'Nieprawidłowy format'):
            verify_pack(self.pack, self.questions, self.signs)
