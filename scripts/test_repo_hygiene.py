#!/usr/bin/env python3
"""Repository hygiene & architectural boundary regression tests."""
from pathlib import Path
import re
import subprocess
import sys
import unittest
import yaml

ROOT = Path(__file__).resolve().parents[1]


class RepoHygieneTest(unittest.TestCase):
    def test_removed_dead_files_do_not_return(self):
        forbidden = [
            "apps/desktop/src/version_checker/linux_update_download.h",
            "apps/desktop/src/version_checker/linux_update_download.cpp",
            "apps/desktop/src/gui/runtime/announcement_inbox.h",
            "apps/desktop/src/gui/runtime/announcement_inbox.cpp",
            "apps/desktop/src/gui/features/gallery/preview_bandwidth.h",
            "apps/android/app/src/main/java/cn/crossdesk/mobile/settings/AnnouncementInbox.java",
            "apps/android/test/android/java/cn/crossdesk/mobile/RemoteVersionCheckTest.java",
            "libs/controller/include/mobile_game_input.h",
            "libs/controller/include/mobile_game_layout.h",
            "libs/controller/src/mobile_game_layout.cpp",
            "libs/controller/src/controller_session.cpp",
        ]
        for rel in forbidden:
            self.assertFalse((ROOT / rel).exists(), f"Dead file reappeared: {rel}")

    def test_removed_slint_dead_components_stay_removed(self):
        main_slint = (ROOT / "apps/desktop/src/gui/ui/main_window.slint").read_text(encoding="utf-8")
        self.assertNotIn("component RecentActionButton", main_slint)

    def test_no_unused_cpp_httplib_or_non_windows_defines(self):
        options = (ROOT / "apps/desktop/xmake/options.lua").read_text(encoding="utf-8")
        targets = (ROOT / "apps/desktop/xmake/targets.lua").read_text(encoding="utf-8")
        about = (ROOT / "apps/desktop/xmake/rules/about_resources.lua").read_text(encoding="utf-8")
        for name, text in [("options.lua", options), ("targets.lua", targets), ("about_resources.lua", about)]:
            self.assertNotIn("cpp-httplib", text, f"Unused cpp-httplib found in {name}")
        self.assertNotIn("USE_WAYLAND=0", options)
        self.assertNotIn("USE_DRM=0", options)

    def test_custom_repository_url_in_about_resources(self):
        about = (ROOT / "apps/desktop/xmake/rules/about_resources.lua").read_text(encoding="utf-8")
        self.assertIn("https://github.com/moxuanchen/crossdesk", about)
        self.assertNotIn("https://github.com/kunkundi/crossdesk", about)

    def test_fa_solid_font_single_tu_rule(self):
        includes = []
        for path in (ROOT / "apps/desktop/src").rglob("*"):
            if path.suffix not in {".h", ".hpp", ".cpp"}:
                continue
            if path.name == "fa_solid_900.h":
                continue
            if "fa_solid_900.h" in path.read_text(encoding="utf-8", errors="ignore"):
                includes.append(path.relative_to(ROOT).as_posix())
        self.assertEqual(includes, ["apps/desktop/src/gui/application/gui_application.cpp"])

    def test_wire_boundary_and_private_platform_includes(self):
        forbidden = [
            "apps/desktop", "../desktop", "platform/common",
            "<windows.h>", "<Windows.h>", "<AppKit/", "<Cocoa/",
            "<CoreGraphics/", "<X11/", "<wayland-", "<linux/", "<d3d",
        ]
        for path in (ROOT / "libs/wire").rglob("*"):
            if path.suffix not in {".h", ".hpp", ".c", ".cc", ".cpp", ".lua"}:
                continue
            text = path.read_text(encoding="utf-8", errors="ignore")
            for token in forbidden:
                self.assertNotIn(token, text, f"{path} crosses wire boundary with {token}")

        targets = (ROOT / "apps/desktop/xmake/targets.lua").read_text(encoding="utf-8")
        for match in re.finditer(r"add_includedirs\([^)]*\)", targets, re.DOTALL):
            call = match.group(0)
            compact = "".join(call.split())
            if "apps/desktop/src/platform/" in call:
                self.assertNotIn("public=true", compact, f"Public platform include: {call}")

    def test_slint_spinners_set_indeterminate(self):
        for rel in [
            "apps/desktop/src/gui/ui/main_window.slint",
            "apps/desktop/src/gui/ui/file_browser.slint",
        ]:
            text = (ROOT / rel).read_text(encoding="utf-8")
            for match in re.finditer(r"\bSpinner\s*\{([^}]*)\}", text, re.DOTALL):
                self.assertIn(
                    "indeterminate:",
                    match.group(1),
                    f"Spinner missing indeterminate in {rel}: {match.group(0)}",
                )

    def test_privacy_md_format(self):
        raw = (ROOT / "PRIVACY.md").read_bytes()
        self.assertNotIn(b"\r\n", raw, "PRIVACY.md must use LF line endings")
        text = raw.decode("utf-8")
        self.assertIn("## 中文", text)
        self.assertIn("## English", text)

    def test_workflows_valid_yaml(self):
        workflows = list((ROOT / ".github/workflows").glob("*.yml"))
        self.assertTrue(workflows)
        for path in workflows:
            doc = yaml.safe_load(path.read_text(encoding="utf-8"))
            self.assertIsInstance(doc, dict, f"Invalid workflow YAML: {path.name}")

    def test_release_cpp_tests_avoid_cassert(self):
        checked = [
            "apps/desktop/tests/config_center_defaults_test.cpp",
            "apps/desktop/tests/lan_auth_and_password_test.cpp",
            "apps/desktop/tests/update_core_verification_test.cpp",
            "apps/android/test/native/controller_protocol_test.cpp",
            "apps/android/test/native/video_pipeline_test.cpp",
        ]
        for rel in checked:
            text = (ROOT / rel).read_text(encoding="utf-8")
            self.assertNotIn("<cassert>", text, f"Forbidden <cassert> in {rel}")
            self.assertIsNone(
                re.search(r"\bassert\s*\(", text),
                f"Forbidden bare assert() in {rel}",
            )

    def test_localization_resources_in_sync(self):
        proc = subprocess.run(
            [sys.executable, str(ROOT / "localization/generate.py"), "--check"],
            capture_output=True, text=True,
        )
        self.assertEqual(proc.returncode, 0, proc.stdout + proc.stderr)


if __name__ == "__main__":
    unittest.main()
