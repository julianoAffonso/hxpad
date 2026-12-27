#!/usr/bin/env python3
"""privacy-check.sh stops what it is there to stop: in a short text and a long one, staged, in a message and anywhere in a range."""
import subprocess
import tempfile
import unittest
from pathlib import Path

CHECK = Path(__file__).resolve().parent / "privacy-check.sh"
BAD = "/Us" + "ers/somebody/work"      # in two parts, so that this file passes the check itself
LONG = "a line like any other\n" * 40000


class PrivacyCheck(unittest.TestCase):
    def setUp(self):
        self.folder = tempfile.TemporaryDirectory()
        self.dir = Path(self.folder.name)
        self.git("init", "-q", "-b", "main")
        self.commit("start", "nothing\n")

    def tearDown(self):
        self.folder.cleanup()

    def git(self, *args):
        subprocess.run(["git", "-c", "user.name=t", "-c", "user.email=t@example.com", "-c", "core.hooksPath=/dev/null", *args],
                       cwd=self.dir, check=True, capture_output=True)

    def commit(self, message, text):
        (self.dir / "f.txt").write_text(text)
        self.git("add", "-A")
        self.git("commit", "-q", "--allow-empty", "-m", message)

    def check(self, *args):
        r = subprocess.run(["bash", str(CHECK), *args], cwd=self.dir, capture_output=True, text=True)
        self.assertNotIn("somebody", r.stdout + r.stderr)      # what matched is never printed
        return r.returncode

    def test_staged(self):
        for text, code in (("fine\n", 0), (BAD + "\n", 1), (BAD + "\n" + LONG, 1), (LONG + BAD + "\n", 1), (LONG, 0)):
            (self.dir / "f.txt").write_text(text)
            self.git("add", "-A")
            self.assertEqual(code, self.check("staged"), text[:30])

    def test_range(self):
        self.commit("fine", "fine\n")
        self.assertEqual(0, self.check("range", "HEAD~1..HEAD"))
        self.commit("long", BAD + "\n" + LONG)
        self.assertEqual(1, self.check("range", "HEAD~1..HEAD"))
        # taken away by a later commit, it is in the history all the same
        self.commit("away", "fine again\n")
        self.assertEqual(0, self.check("range", "HEAD~1..HEAD"))
        self.assertEqual(1, self.check("range", "HEAD~2..HEAD"))

    def test_messages(self):
        self.commit("see " + BAD + "/x", "other\n")
        self.assertEqual(1, self.check("range", "HEAD~1..HEAD"))
        (self.dir / "m.txt").write_text("fine")
        self.assertEqual(0, self.check("message", "m.txt"))
        (self.dir / "m.txt").write_text(BAD + "/x")
        self.assertEqual(1, self.check("message", "m.txt"))

    def test_a_range_git_does_not_know_is_not_clean(self):
        self.assertNotEqual(0, self.check("range", "nowhere..HEAD"))


if __name__ == "__main__":
    unittest.main()
