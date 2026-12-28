import pathlib
import plistlib
import sys
import tempfile
import unittest
from unittest import mock

ROOT = pathlib.Path(__file__).resolve().parent.parent
sys.path.insert(0, str(ROOT / 'desktop/package'))
import mac_identity as m  # noqa: E402

OURS = (ROOT / 'desktop/package/entitlements.plist').read_bytes()


def answer(code, out=b'', err=b''):
    return mock.patch.object(m.subprocess, 'run', return_value=mock.Mock(returncode=code, stdout=out, stderr=err))


class MacIdentityTest(unittest.TestCase):
    app = pathlib.Path('HXpad.app')

    def test_our_rights_have_the_microphone_and_what_java_needs(self):
        self.assertTrue(m.may_listen(OURS))
        self.assertEqual({k for k in plistlib.loads(OURS) if k.startswith('com.apple.security.cs.')},
                         {'com.apple.security.cs.' + k for k in ('allow-jit', 'allow-unsigned-executable-memory', 'disable-library-validation')})
        self.assertTrue(all(v is True for v in plistlib.loads(OURS).values()))

    def test_the_build_signs_the_app_and_its_runtime_with_them(self):
        build = (ROOT / 'desktop/build.gradle.kts').read_text()
        self.assertIn('"package/entitlements.plist").let { entitlementsFile.set(it); runtimeEntitlementsFile.set(it) }', build)

    def test_a_signed_app_without_the_microphone_is_refused(self):
        without = plistlib.dumps({'com.apple.security.cs.allow-jit': True})
        for told in (without, b''):
            with answer(0, told), self.assertRaises(SystemExit) as said:
                m.check_rights(self.app)
            self.assertIn(m.LISTEN, str(said.exception))

    def test_one_with_it_or_with_no_signature_passes(self):
        with answer(0, OURS):
            m.check_rights(self.app)
        with answer(1, err=b'HXpad.app: code object is not signed at all'):
            m.check_rights(self.app)

    def test_another_failure_of_codesign_is_told(self):
        with answer(1, err=b'no such file'), self.assertRaises(SystemExit):
            m.check_rights(self.app)

    def test_the_check_of_a_package_looks_at_the_rights(self):
        with tempfile.TemporaryDirectory() as d:
            app = pathlib.Path(d) / 'HXpad.app'
            (app / 'Contents/MacOS').mkdir(parents=True)
            (app / 'Contents/Info.plist').write_bytes(plistlib.dumps({'CFBundleExecutable': 'HXpad', 'CFBundleIdentifier': 'a.b'}))
            cpu = 0x0100000C
            head = m.struct.pack('<IiiII', m.MAGIC_64, cpu, 0, 0, 1).ljust(32, b'\0')
            (app / 'Contents/MacOS/HXpad').write_bytes(head + m.struct.pack('<II', m.LC_UUID, 24) + m.own('a.b', cpu).bytes)
            with answer(0, OURS):
                m.main(['--check', str(app)])
            with answer(0, plistlib.dumps({})), self.assertRaises(SystemExit):
                m.main(['--check', str(app)])


if __name__ == '__main__':
    unittest.main()
