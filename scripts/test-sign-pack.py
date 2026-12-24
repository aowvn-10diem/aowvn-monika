#!/usr/bin/env python3
"""Test sign-pack.py với khóa dùng một lần sinh trong test (không đụng khóa thật)."""
import hashlib
import importlib.util
import json
import os
import tempfile
import unittest
import zipfile
from pathlib import Path

from cryptography.hazmat.primitives import serialization
from cryptography.hazmat.primitives.asymmetric.ed25519 import Ed25519PrivateKey

_spec = importlib.util.spec_from_file_location("sign_pack", Path(__file__).with_name("sign-pack.py"))
sign_pack = importlib.util.module_from_spec(_spec)
_spec.loader.exec_module(sign_pack)


class SignPackTest(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.dir = Path(self.tmp.name)
        self.seed = os.urandom(32)

    def tearDown(self):
        self.tmp.cleanup()

    def pack(self, sha=None, extra=None):
        patch = b"PATCH-gia" * 100
        manifest = json.dumps({"patchFile": "patch.bps", "patchSha256": sha or hashlib.sha256(patch).hexdigest()}).encode()
        path = self.dir / "a.monikapatch"
        with zipfile.ZipFile(path, "w") as z:
            z.writestr("manifest.json", manifest)
            z.writestr("patch.bps", patch)
            if extra:
                z.writestr(extra, b"x")
        return path, manifest

    def test_signature_verifies_and_entries_unchanged(self):
        source, manifest = self.pack()
        out = self.dir / "b.monikapatch"
        sign_pack.sign(source, out, self.seed)
        with zipfile.ZipFile(out) as z:
            comment = z.comment.decode()
            self.assertEqual(sorted(z.namelist()), ["manifest.json", "patch.bps"])
            self.assertEqual(z.read("manifest.json"), manifest)
        self.assertTrue(comment.startswith(sign_pack.PREFIX))
        public = Ed25519PrivateKey.from_private_bytes(self.seed).public_key()
        public.verify(bytes.fromhex(comment[len(sign_pack.PREFIX):]), sign_pack.DOMAIN + manifest)
        self.assertEqual(len(public.public_bytes(serialization.Encoding.Raw, serialization.PublicFormat.Raw)), 32)

    def test_refuses_bad_packs(self):
        for kwargs in ({"sha": "0" * 64}, {"extra": "them.txt"}):
            source, _ = self.pack(**kwargs)
            with self.assertRaises(SystemExit):
                sign_pack.sign(source, self.dir / "c.monikapatch", self.seed)
        self.assertFalse((self.dir / "c.monikapatch").exists())

    def test_refuses_suspiciously_large_patch(self):
        with self.assertRaises(SystemExit):
            sign_pack.check_sizes({"sources": [{"size": 1024}]}, sign_pack.MAX_PLAIN_PATCH + 1)
        with self.assertRaises(SystemExit):
            sign_pack.check_sizes({"formatVersion": 2, "sources": [{"size": 64, "offset": 5, "length": 10}]}, 12)
        sign_pack.check_sizes({"formatVersion": 2, "sources": [{"size": 64, "offset": 0, "length": 12}]}, 12)

    def test_missing_key_fails(self):
        source, _ = self.pack()
        old = os.environ.pop(sign_pack.sign_config.ENV_KEY, None)
        try:
            with self.assertRaises(SystemExit):
                sign_pack.main([str(source), str(self.dir / "d.monikapatch")])
        finally:
            if old is not None:
                os.environ[sign_pack.sign_config.ENV_KEY] = old


if __name__ == "__main__":
    unittest.main()
