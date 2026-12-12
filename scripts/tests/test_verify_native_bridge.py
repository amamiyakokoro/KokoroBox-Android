import argparse
import importlib.util
import json
from pathlib import Path
import subprocess
import tempfile
import unittest
from unittest.mock import patch


SPEC = importlib.util.spec_from_file_location(
    "verify_native_bridge", Path(__file__).parents[1] / "verify-native-bridge.py",
)
verify = importlib.util.module_from_spec(SPEC)
SPEC.loader.exec_module(verify)


class NativeBridgeTests(unittest.TestCase):
    def setUp(self):
        temp = tempfile.TemporaryDirectory()
        self.addCleanup(temp.cleanup)
        self.root = Path(temp.name)
        self.checkout = self.root / "lib/mihomo/mihomo"
        (self.checkout / ".git").mkdir(parents=True)
        self.library = self.root / "libclash.so"
        self.library.write_bytes(b"\0startTunWithError\0")
        self.source_sha = "a" * 40
        self.tags = f"foss,with_gvisor,cmfa,kokorobox_mihomo_{self.source_sha}"
        self.dependency = {
            "Path": "github.com/metacubex/mihomo",
            "Version": "v1.19.35",
            "Replace": {"Path": "./lib/mihomo/mihomo", "Version": "(devel)"},
        }

    def verify_mihomo(self, revision="v1.19.35", head=None):
        (self.root / "kernel.properties").write_text(
            f"external.mihomo.branch={revision}\nexternal.mihomo.dir=lib/mihomo/mihomo\n"
        )
        ref = "refs/heads/Alpha" if revision == "Alpha" else "refs/tags/v1.19.35"
        info = {"Deps": [self.dependency], "Settings": [{"Key": "-tags", "Value": self.tags}]}
        results = [
            subprocess.CompletedProcess("git", 0, f"{head or self.source_sha}\n{self.source_sha}\n"),
            subprocess.CompletedProcess("go", 0, json.dumps(info)),
        ]
        failures = []
        with patch.object(verify.subprocess, "run", side_effect=results) as run:
            verify.verify_mihomo(self.root, [self.library], failures)
        self.assertEqual(run.call_args_list[0].args[0], [
            "git", "-C", str(self.checkout.resolve()), "rev-parse", "HEAD", f"{ref}^{{commit}}",
        ])
        self.assertEqual(run.call_args_list[1].args[0], [
            "go", "version", "-m", "-json", str(self.library),
        ])
        return failures

    def test_matching_release_and_alpha_workspace_builds_pass(self):
        self.assertEqual(self.verify_mihomo(), [])
        self.assertEqual(self.verify_mihomo(revision="Alpha"), [])

    def test_old_binary_fails_even_when_checkout_matches(self):
        self.dependency["Version"] = "v1.19.34"
        failures = self.verify_mihomo()
        self.assertIn("v1.19.34, expected v1.19.35", failures[0])

    def test_wrong_checkout_fails_even_when_module_version_matches(self):
        failures = self.verify_mihomo(head="b" * 40)
        self.assertIn("does not match refs/tags/v1.19.35", failures[0])

    def test_missing_or_stale_source_commit_fails_despite_matching_go_mod(self):
        for tags in ("cmfa", "cmfa,kokorobox_mihomo_" + "b" * 40):
            with self.subTest(tags=tags):
                self.tags = tags
                self.assertIn("does not match Mihomo source commit", self.verify_mihomo()[0])

    def test_go_library_must_export_startup_function(self):
        self.library.write_bytes(b"\0startTun\0_cgoexp_abc_startTunWithError\0")
        self.assertEqual(self.verify_mihomo(), ["libclash.so does not export startTunWithError"])

    def test_wrong_workspace_replacement_fails(self):
        self.dependency["Replace"]["Path"] = "./old/mihomo"
        self.assertIn("not built with the Mihomo checkout", self.verify_mihomo()[0])

    def test_absent_module_fails(self):
        self.dependency["Path"] = "github.com/metacubex/other"
        self.assertIn("no readable Mihomo", self.verify_mihomo()[0])

    def test_old_bridge_without_error_reporting_fails_despite_matching_namespace(self):
        bridge = self.root / "libbridge.so"
        cpp = self.root / "main.cpp"
        rust = self.root / "lib.rs"
        cpp.write_bytes(b'"test/TunInterface" Java_test_Bridge_nativeStartTunWithError')
        rust.write_bytes(b"Java_test_Bridge_nativeCompilePreview Java_test_Bridge_nativeCompileToFile")
        bridge.write_bytes(b"test/TunInterface\0Java_test_Bridge_nativeStartTun\0")
        args = argparse.Namespace(
            root=self.root, bridge_class_name="test/Bridge", callback_class_name="test/TunInterface",
            cpp_source=cpp, rust_source=rust, bridge_libraries=[bridge], override_libraries=[],
        )
        failures = []
        verify.verify_bridge(args, failures)
        self.assertEqual(failures, ["libbridge.so does not export Java_test_Bridge_nativeStartTunWithError"])
        bridge.write_bytes(b"test/TunInterface\0Java_test_Bridge_nativeStartTunWithError\0")
        failures.clear()
        verify.verify_bridge(args, failures)
        self.assertEqual(failures, [])


if __name__ == "__main__":
    unittest.main()
