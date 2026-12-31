#!/usr/bin/env python3
"""python3 package_test.py: what package.py refuses and what flash.py checks, with no build and no board."""
import os
import struct
import tempfile
import unittest

import flash
import package
import provision

# made up, for these tests only
CODE = "ZZZZZ11111YYYYY22222XXXXX"


def table(nvs=(0x9000, 0x6000)):
    return struct.pack("<HBBII16sI", 0x50AA, 1, 2, nvs[0], nvs[1], b"nvs", 0) + b"\xff" * 32


def build(folder, app=b"program", nvs=(0x9000, 0x6000)):
    files = {"bootloader.bin": b"boot", "partition-table.bin": table(nvs), "hxpad_bridge.bin": app}
    paths = {}
    for name, data in files.items():
        paths[name] = os.path.join(folder, name)
        with open(paths[name], "wb") as f:
            f.write(data)
    return paths


class Package(unittest.TestCase):
    def test_the_public_code_of_the_self_test_and_the_alphabet_pass(self):
        self.assertEqual([], package.secrets_in(b"\0".join(package.PUBLIC)))

    def test_a_code_is_found_with_and_without_dashes(self):
        for planted in (CODE, provision.dashed(CODE)):
            self.assertTrue(package.secrets_in(b"\0" + planted.encode() + b"\0"), planted)

    def test_problems(self):
        with tempfile.TemporaryDirectory() as tmp:
            self.assertEqual([], package.problems(build(tmp), ""))
            self.assertTrue(package.problems(build(tmp, app=b"\0" + CODE.encode() + b"\0"), ""))
            self.assertTrue(package.problems(build(tmp), "CONFIG_HXB_DIAG=y\n"))
            self.assertTrue(package.problems(build(tmp, nvs=(0x10000, 0x6000)), ""))


class Flash(unittest.TestCase):
    def test_images_are_checked_against_their_sums(self):
        with tempfile.TemporaryDirectory() as tmp:
            build(tmp)
            package.sums(tmp, [name for _, name in flash.IMAGES])
            self.assertEqual([a for a, _ in flash.IMAGES], [a for a, _ in flash.check_images(tmp)])
            with open(os.path.join(tmp, "hxpad_bridge.bin"), "ab") as f:
                f.write(b"x")
            with self.assertRaises(SystemExit):
                flash.check_images(tmp)

    def test_the_network_name_comes_from_the_address(self):
        self.assertEqual("HXpad-Bridge-ab0f", flash.network_name("Chip is ESP32-S3\nMAC: 02:00:00:00:AB:0F\n"))
        self.assertIsNone(flash.network_name("no answer"))

    def test_both_generations_of_esptool(self):
        parts = [("0x0", "a.bin")]
        self.assertIn("write_flash", flash.write_command("p", 1, parts, False))
        new = flash.write_command("p", 1, parts, True)
        self.assertIn("write-flash", new)
        self.assertIn("--flash-size", new)


if __name__ == "__main__":
    unittest.main()
