import pathlib
import subprocess
import sys
import tempfile
import unittest

sys.path.insert(0, str(pathlib.Path(__file__).resolve().parent))
import bridge_version as b  # noqa: E402


class BridgeVersionTest(unittest.TestCase):
    def setUp(self):
        self.dir = tempfile.TemporaryDirectory()
        self.root = pathlib.Path(self.dir.name)
        self.git('init', '-q')
        self.commit('bridge/sources.txt', '# a comment\nbridge/src/main\ncore/Wire.kt\n', 'start')
        self.told = b.following({}, '0.1.10', self.root)

    def tearDown(self):
        self.dir.cleanup()

    def git(self, *a):
        subprocess.run(['git', '-C', str(self.root), '-c', 'user.name=t', '-c', 'user.email=t@example.com', '-c', 'commit.gpgsign=false', *a], check=True, capture_output=True)

    def commit(self, path, text, message):
        f = self.root / path
        f.parent.mkdir(parents=True, exist_ok=True)
        f.write_text(text)
        self.git('add', '-A')
        self.git('commit', '-q', '-m', message)

    def next(self, version='0.1.20'):
        return b.following(self.told, version, self.root)['versionName']

    def test_the_first_is_told(self):
        self.assertEqual('0.1.10', self.told['versionName'])
        self.assertEqual(10, self.told['versionCode'])

    def test_a_new_app_alone_asks_nobody_to_update_the_bridge(self):
        self.commit('app/Main.kt', 'x', 'the app')
        self.commit('core/Preset.kt', 'x', 'presets')
        self.assertEqual(self.told, b.following(self.told, '0.1.20', self.root))

    def test_a_change_of_what_the_bridge_is_made_of_does(self):
        self.commit('core/Wire.kt', 'x', 'the wire')
        self.commit('app/Main.kt', 'x', 'the app')
        self.assertEqual('0.1.20', self.next())
        self.assertEqual(['the wire'], [s for _, s in b.reasons(self.told['commit'], self.root)])

    def test_a_commit_may_say_that_it_changes_nothing_or_that_it_does(self):
        self.commit('bridge/src/main/A.kt', '// x', 'a comment\n\nBridge-Update: none')
        self.assertEqual('0.1.10', self.next())
        self.commit('gradle/libs.toml', 'x', 'a library\n\nBridge-Update: yes')
        self.assertEqual('0.1.20', self.next())

    def test_a_file_that_names_no_commit_of_this_repository_starts_anew(self):
        for bad in ({}, {'commit': 'x'}, {'commit': '0' * 40, 'versionName': '0.1.1'}):
            self.assertEqual('0.1.20', b.following(bad, '0.1.20', self.root)['versionName'])

    def test_every_source_named_is_there(self):
        for path in b.sources():
            self.assertTrue((b.ROOT / path).exists(), path)


if __name__ == '__main__':
    unittest.main()
