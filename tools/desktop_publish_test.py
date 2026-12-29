import json
import pathlib
import re
import subprocess
import sys
import tempfile
import unittest

sys.path.insert(0, str(pathlib.Path(__file__).resolve().parent))
import desktop_publish as d  # noqa: E402


class Kept(d.Release):
    """A release kept here, with a run whose jobs end as [ends] says, one state a look."""

    def __init__(self, folder, ends):
        self.folder, self.ends, self.has, self.log, self.unproven = pathlib.Path(folder), list(ends), {}, [], set()
        self.version = 0

    def names(self):
        return list(self.has)

    def read(self, name):
        return self.has.get(name)

    def upload(self, *paths):
        for p in paths:
            self.has[p.name] = p.read_text(encoding='utf-8')
            self.log.append(p.name)

    def describe(self, title, text, commit):
        self.title, self.text, self.commit = title, text, commit

    def jobs(self, run):
        return self.ends.pop(0) if len(self.ends) > 1 else self.ends[0]

    def fetch(self, run, system):
        if system in self.unproven:
            raise subprocess.CalledProcessError(1, ['gh', 'attestation'], stderr='no proof')
        to = self.folder / system
        to.mkdir(exist_ok=True)
        for name in d.files(system):
            (to / name).write_text(f'{name} of {self.version}', encoding='utf-8')
        return [to / name for name in d.files(system)]


ENDS = {job: 'success' for job, _, _ in d.SYSTEMS.values()}
NO_MAC = {**ENDS, 'macOS arm64': 'cancelled'}


class DesktopPublishTest(unittest.TestCase):
    def setUp(self):
        self.dir = tempfile.TemporaryDirectory()
        self.root = pathlib.Path(self.dir.name) / 'code'
        self.root.mkdir()
        self.git('init', '-q')
        self.commit('one\n\nRelease-Note: Old · Antigo')
        first, _ = d.desktop_release.following({}, 10, self.root)
        self.release = Kept(self.dir.name, [ENDS])
        # as the release was before each system had a file of its own
        self.release.has = {d.ALL: json.dumps(first), d.SUMS: ''.join(f"{'0' * 64}  {n}\n" for s in d.SYSTEMS for n in d.files(s))}
        self.commit('two\n\nRelease-Note: New · Novo')

    def tearDown(self):
        self.dir.cleanup()

    def git(self, *a):
        subprocess.run(['git', '-C', str(self.root), '-c', 'user.name=t', '-c', 'user.email=t@example.com', '-c', 'commit.gpgsign=false', *a], check=True, capture_output=True)

    def commit(self, message):
        self.git('commit', '-q', '--allow-empty', '-m', message)

    def run_(self, code, *ends):
        self.release.ends, self.release.log, self.release.version = list(ends), [], code
        self.waits = 0

        def wait(_):
            self.waits += 1
        return d.follow(self.release, 1, code, '@VERSION@', wait, 20, self.root, lambda *a, **k: None)

    def code(self, name):
        return json.loads(self.release.has[name])['versionCode']

    def sums_hold(self):
        for line in self.release.has[d.SUMS].splitlines():
            value, name = line.split()
            if name in self.release.has:
                self.assertEqual(d.hashlib.sha256(self.release.has[name].encode()).hexdigest(), value, name)

    def test_all_five(self):
        self.assertEqual({}, self.run_(20, ENDS))
        self.assertEqual({20}, {self.code(d.own(s)) for s in d.SYSTEMS} | {self.code(d.ALL)})
        self.assertEqual('HXpad for computers 0.1.20', self.release.title)
        self.assertEqual('- New.\n- Novo.\n\n0.1.20', self.release.text)
        self.assertEqual(9, len(self.release.has[d.SUMS].splitlines()))
        self.sums_hold()

    def test_one_with_no_machine_holds_nobody_and_comes_later(self):
        self.assertEqual({'mac-arm64': 'cancelled'}, self.run_(20, NO_MAC))
        self.assertEqual(20, self.code(d.own('windows-x64')))
        self.assertNotIn(d.own('mac-arm64'), self.release.has)
        self.assertEqual(10, self.code(d.ALL), 'older programs are told of what every system has')
        self.assertIn('- Mac, Apple silicon: 0.1.10', self.release.text)
        self.assertNotIn('Windows', self.release.text)
        self.assertIn('0' * 64 + '  hxpad-desktop-mac-arm64.zip', self.release.has[d.SUMS])
        self.sums_hold()
        # the failed job run again
        self.assertEqual({}, self.run_(20, ENDS))
        self.assertEqual(20, self.code(d.ALL))
        self.assertEqual({'hxpad-desktop-mac-arm64.zip', 'hxpad-desktop-mac-arm64.tar.gz', d.SUMS, d.own('mac-arm64'), d.ALL}, set(self.release.log), 'only what was missing')
        self.assertNotIn('on its way', self.release.text)

    def test_each_goes_as_soon_as_it_ends_and_its_version_after_its_files(self):
        self.run_(20, {}, {'Windows x64': 'success', 'macOS arm64': None}, {**ENDS, 'macOS x64': None}, ENDS)
        log = self.release.log
        self.assertEqual(['hxpad-desktop-windows-x64.zip', d.SUMS, d.own('windows-x64')], log[:3])
        self.assertEqual(d.ALL, log[-1])
        self.assertEqual(1, log.count(d.ALL))
        for s in d.SYSTEMS:
            self.assertLess(max(log.index(f) for f in d.files(s)), log.index(d.own(s)))
        self.assertEqual(3, self.waits)

    def test_a_system_two_versions_behind_is_told_of_both(self):
        self.run_(20, NO_MAC)
        self.commit('three\n\nRelease-Note: Newer · Mais novo')
        self.run_(30, NO_MAC)
        self.assertEqual(10, self.code(d.ALL))
        self.commit('four\n\nRelease-Note: Last · Último')
        self.run_(40, ENDS)
        mac = json.loads(self.release.has[d.own('mac-arm64')])
        self.assertEqual([['New', 'Newer', 'Last']], [v['en'] for v in mac['notes'][:1]])
        self.assertEqual(40, self.code(d.ALL))

    def test_an_old_run_repeated_takes_nothing_back(self):
        self.run_(20, NO_MAC)
        self.commit('three\n\nRelease-Note: Newer · Mais novo')
        self.run_(30, ENDS)
        self.run_(20, ENDS)
        self.assertEqual({30}, {self.code(d.own(s)) for s in d.SYSTEMS})
        self.assertFalse([n for n in self.release.log if n.startswith('hxpad-desktop')])

    def test_one_with_nothing_new_to_tell_holds_back_none_of_the_others(self):
        self.run_(20, NO_MAC)
        self.commit('internal\n\nRelease-Note: none')
        self.run_(30, ENDS)
        self.assertEqual((30, 20), (self.code(d.own('mac-arm64')), self.code(d.own('linux-x64'))))

    def test_without_the_proof_or_a_note_nothing_of_it_is_there(self):
        self.release.unproven = {'windows-x64'}
        with self.assertRaises(subprocess.CalledProcessError):
            self.run_(20, {'Windows x64': 'success'})
        self.assertEqual([], self.release.log)
        self.release.unproven = set()
        self.run_(20, ENDS)
        self.commit('internal\n\nRelease-Note: none')
        with self.assertRaisesRegex(ValueError, 'no release notes'):
            self.run_(30, ENDS)
        self.assertEqual([], self.release.log)

    def test_the_workflow_has_these_jobs_and_files(self):
        text = (d.desktop_release.ROOT / '.github/workflows/desktop-packages.yml').read_text(encoding='utf-8')
        names = {'Windows x64'} if 'name: Windows x64' in text else set()
        for title, block in re.findall(r'name: (macOS|Linux) \$\{\{ matrix\.arch \}\}(.*?)\n    steps:', text, re.S):
            names |= {f'{title} {arch}' for arch in re.findall(r'arch: (\w+),', block)}
        self.assertEqual({job for job, _, _ in d.SYSTEMS.values()}, names)
        for system in ('mac', 'linux'):
            self.assertIn(f'name: hxpad-desktop-{system}-${{{{ matrix.arch }}}}', text)
        self.assertEqual(3, len(re.findall(r'uses: actions/attest@', text.split('\n  publish:')[0])), 'each system proves its own')


if __name__ == '__main__':
    unittest.main()
