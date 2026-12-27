import pathlib
import re
import subprocess
import sys
import tempfile
import unittest

sys.path.insert(0, str(pathlib.Path(__file__).resolve().parent))
import desktop_release as d  # noqa: E402


class DesktopReleaseTest(unittest.TestCase):
    def setUp(self):
        self.dir = tempfile.TemporaryDirectory()
        self.root = pathlib.Path(self.dir.name)
        self.git('init', '-q')
        self.commit('one\n\nRelease-Note: Old · Antigo')
        self.first, _ = d.following({}, 10, self.root)

    def tearDown(self):
        self.dir.cleanup()

    def git(self, *a):
        subprocess.run(['git', '-C', str(self.root), '-c', 'user.name=t', '-c', 'user.email=t@example.com', '-c', 'commit.gpgsign=false', *a], check=True, capture_output=True)

    def commit(self, message):
        self.git('commit', '-q', '--allow-empty', '-m', message)

    def test_the_first_has_no_notes_and_names_its_commit(self):
        self.assertEqual((10, '0.1.10', []), (self.first['versionCode'], self.first['versionName'], self.first['notes']))
        self.assertRegex(self.first['commit'], r'^[0-9a-f]{40}$')

    def test_the_next_tells_what_came_since_on_top_of_the_ones_before(self):
        self.commit('two\n\nRelease-Note: New · Novo')
        second, notes = d.following(self.first, 20, self.root)
        self.assertEqual([('New', 'Novo')], notes)
        self.commit('three\n\nRelease-Note: Newer · Mais novo')
        third, _ = d.following(second, 30, self.root)
        self.assertEqual([['Newer'], ['New']], [v['en'] for v in third['notes']])
        self.assertNotEqual(second['commit'], third['commit'])

    def test_nothing_is_published_without_something_newer_to_tell(self):
        with self.assertRaisesRegex(ValueError, 'not newer'):
            d.following(self.first, 10, self.root)
        self.commit('internal\n\nRelease-Note: none')
        with self.assertRaisesRegex(ValueError, 'no release notes'):
            d.following(self.first, 20, self.root)

    def test_a_published_file_that_cannot_be_followed_stops_it(self):
        for bad in ({'versionCode': 1}, {'versionCode': 1, 'commit': 'x'}, {'versionCode': 1, 'commit': '0' * 40}):
            with self.assertRaises(ValueError):
                d.following(bad, 20, self.root)

    def test_the_text_of_the_release(self):
        content = {'versionName': '0.1.20', 'commit': 'abc'}
        self.assertEqual('0.1.20 abc', d.body('@VERSION@ @COMMIT@', content, []))
        self.assertEqual('- New.\n- Novo.\n\nx', d.body('x', content, [('New', 'Novo')]))

    def test_both_packages_take_the_same_libusb(self):
        def pinned(name):
            text = (d.ROOT / '.github/workflows' / name).read_text(encoding='utf-8')
            return [re.search(rf'^  {key}: (\S+)', text, re.M).group(1) for key in ('LIBUSB_VERSION', 'LIBUSB_SRC_SHA256')]
        self.assertEqual(pinned('bridge-packages.yml'), pinned('desktop-packages.yml'))
        win = lambda name: re.search(r'^  LIBUSB_WIN_SHA256: (\S+)', (d.ROOT / '.github/workflows' / name).read_text(encoding='utf-8'), re.M).group(1)
        self.assertEqual(win('bridge-packages.yml'), win('desktop-packages.yml'))


if __name__ == '__main__':
    unittest.main()
