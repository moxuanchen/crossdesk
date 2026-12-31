"""Regression coverage for independent and combined release metadata."""

import copy
import json
import os
from pathlib import Path
import subprocess
import sys
import tempfile
import unittest
from unittest import mock

import update_version_manifest as manifest


class ManifestTest(unittest.TestCase):
    def setUp(self):
        temporary = tempfile.TemporaryDirectory(prefix="crossdesk-manifest-")
        self.addCleanup(temporary.cleanup)
        self.root = Path(temporary.name)
        self.artifacts = self.root / "release"
        self.artifacts.mkdir()
        self.current = {
            "version": "1.6.0-20260930", "latest_version": "1.6.0-20260930",
            "releaseDate": "2026-09-30", "releaseNotes": "Desktop notes", "patch": 0,
            "downloads": {"windows-x64": {"url": "https://downloads.crossdesk.cn/existing.exe"}},
            "custom": {"keep": True},
        }

    def files(self, *names):
        for path in self.artifacts.iterdir():
            path.unlink()
        for name in names:
            (self.artifacts / name).write_bytes(b"release fixture")
        return manifest.artifact_downloads(self.artifacts)

    def merge(self, tag, downloads, current=None):
        return manifest.merge_release(current or self.current, tag, tag, "Release notes", downloads)

    def test_mobile_preserves_desktop_metadata_and_downloads(self):
        downloads = self.files("crossdesk-android-arm64-unsigned-v1.6.0-20261002.apk")
        original = copy.deepcopy(self.current)
        result = self.merge("android-v1.6.0-20261002", downloads)
        for key, value in original.items():
            if key != "downloads":
                self.assertEqual(result[key], value)
        self.assertEqual(result["downloads"]["windows-x64"], original["downloads"]["windows-x64"])
        self.assertEqual(result["downloads"]["android-arm64"]["url"],
                         "https://downloads.crossdesk.cn/crossdesk-android-arm64-unsigned-v1.6.0-20261002.apk")
        self.assertEqual(result["downloads"]["android-arm64"]["version"], "1.6.0-20261002")
        self.assertEqual(result["downloads"]["android-arm64"]["releaseDate"], "2026-10-02")
        self.assertNotIn("platforms", result)
        self.assertEqual(self.current, original)

    def test_sequential_platform_releases_retain_each_other(self):
        for order in (("ios", "android"), ("android", "ios")):
            result = copy.deepcopy(self.current)
            for platform in order:
                version, extension = ("0.0.2", "zip") if platform == "ios" else ("1.6.0", "apk")
                downloads = self.files(f"crossdesk-{platform}-arm64-unsigned-v{version}-20261002.{extension}")
                result = self.merge(f"{platform}-v{version}-20261002", downloads, result)
            self.assertNotIn("platforms", result)
            self.assertEqual(result["version"], self.current["version"])
            self.assertTrue({"windows-x64", "ios-arm64", "android-arm64"} <= result["downloads"].keys())
            self.assertEqual(result["downloads"]["ios-arm64"]["version"], "0.0.2-20261002")
            self.assertEqual(result["downloads"]["android-arm64"]["version"], "1.6.0-20261002")

    def test_combined_release_records_independent_mobile_versions(self):
        downloads = self.files("crossdesk-win-x64-v1.6.1-20261002.exe",
                               "crossdesk-win-x64-portable-v1.6.1-20261002.zip",
                               "crossdesk-ios-arm64-unsigned-v0.0.2-20261002.zip",
                               "crossdesk-android-arm64-unsigned-v1.6.0-20261002.apk")
        result = self.merge("v1.6.1-20261002", downloads)
        self.assertEqual(result["version"], "1.6.1-20261002")
        self.assertEqual(result["downloads"]["ios-arm64"]["version"], "0.0.2-20261002")
        self.assertEqual(result["downloads"]["android-arm64"]["version"], "1.6.0-20261002")
        self.assertNotIn("platforms", result)

    def test_obsolete_platforms_are_removed_on_any_release(self):
        for tag, artifact in (
            ("android-v1.6.0-20261002", "crossdesk-android-arm64-unsigned-v1.6.0-20261002.apk"),
            ("v1.6.1-20261002", "crossdesk-win-x64-v1.6.1-20261002.exe"),
        ):
            downloads = self.files(artifact)
            expected = self.merge(tag, downloads)
            for obsolete in ({"ios": {"version": "0.0.1"}}, []):
                current = {**copy.deepcopy(self.current), "platforms": obsolete}
                original = copy.deepcopy(current)
                self.assertEqual(self.merge(tag, downloads, current), expected)
                self.assertEqual(current, original)

    def test_mobile_tag_must_match_artifact_and_platform(self):
        downloads = self.files("crossdesk-android-arm64-unsigned-v1.6.0-20261002.apk")
        for tag in ("android-v1.7.0-20261002", "ios-v1.6.0-20261002"):
            with self.assertRaises(ValueError):
                self.merge(tag, downloads)

    def test_signed_android_release_updates_existing_unsigned_download(self):
        unsigned = self.files("crossdesk-android-arm64-unsigned-v1.6.0-20261002.apk")
        current = self.merge("android-v1.6.0-20261002", unsigned)
        signed = self.files("crossdesk-android-arm64-v1.6.0-20261002.apk")
        result = self.merge("android-v1.6.0-20261002", signed, current)
        self.assertEqual(result["downloads"]["android-arm64"]["url"],
                         "https://downloads.crossdesk.cn/crossdesk-android-arm64-v1.6.0-20261002.apk")
        self.assertEqual(result["version"], self.current["version"])
        self.assertEqual(result["downloads"]["windows-x64"], self.current["downloads"]["windows-x64"])
        self.assertNotIn("platforms", result)

    def test_signed_android_is_preferred_when_release_retains_unsigned_apk(self):
        downloads = self.files("crossdesk-android-arm64-unsigned-v1.6.0-20261002.apk",
                               "crossdesk-android-arm64-v1.6.0-20261002.apk")
        self.assertEqual(downloads["android-arm64"]["filename"],
                         "crossdesk-android-arm64-v1.6.0-20261002.apk")
        with self.assertRaises(ValueError):
            self.files("crossdesk-android-arm64-unsigned-v1.6.0-20261001.apk",
                       "crossdesk-android-arm64-v1.6.0-20261002.apk")

    def test_invalid_current_manifest_is_rejected(self):
        downloads = self.files("crossdesk-android-arm64-unsigned-v1.6.0-20261002.apk")
        for current in ([], {}, {"downloads": []}):
            with self.assertRaises(ValueError):
                manifest.merge_release(current, "android-v1.6.0-20261002", "Android", "", downloads)

    def test_missing_duplicate_and_invalid_artifacts_are_rejected(self):
        for names in ((), ("crossdesk-android-arm64-unsigned-v1.6.0-20260230.apk",),
                      ("crossdesk-android-arm64-unsigned-v1.6.0-20261001.apk",
                       "crossdesk-android-arm64-unsigned-v1.6.0-20261002.apk")):
            with self.assertRaises(ValueError):
                self.files(*names)

    def test_hotfix_version_and_date_formats(self):
        for value in ("v1.6.0-2-20261002", "v1.6.0-20261002-2"):
            info = manifest.version_info(value)
            self.assertEqual(info["patch"], 2)
            self.assertEqual(info["releaseDate"], "2026-10-02")

    def run_cli_with_legacy_encoding(self, *arguments):
        read_text, write_text = Path.read_text, Path.write_text

        # Substitute the locale before pathlib resolves it under Python's UTF-8 mode.
        def legacy_encoding(encoding):
            return "cp1252" if encoding in (None, "locale") else encoding

        def legacy_read(path, encoding=None, *args, **kwargs):
            return read_text(path, legacy_encoding(encoding), *args, **kwargs)

        def legacy_write(path, data, encoding=None, *args, **kwargs):
            return write_text(path, data, legacy_encoding(encoding), *args, **kwargs)

        with mock.patch.object(Path, "read_text", legacy_read), \
                mock.patch.object(Path, "write_text", legacy_write), \
                mock.patch.object(sys, "argv", [manifest.__file__, *map(str, arguments)]):
            manifest.main()

    def test_cli_reads_utf8_release_json_and_writes_utf8(self):
        self.files("crossdesk-win-x64-v1.6.1-20261002.exe")
        current = {**self.current, "releaseNotes": "已有说明"}
        release = {"tagName": "v1.6.1-20261002", "name": "桌面版", "body": "修复连接 🖥"}
        source, release_json, output = (self.root / name for name in
                                        ("current.json", "release.json", "version.json"))
        source.write_text(json.dumps(current, ensure_ascii=False), encoding="utf-8")
        release_json.write_text(json.dumps(release, ensure_ascii=False), encoding="utf-8")
        self.run_cli_with_legacy_encoding(
            "--current", source, "--output", output, "--artifacts", self.artifacts,
            "--release-json", release_json)
        result = json.loads(output.read_bytes().decode("utf-8"))
        self.assertEqual(result["releaseName"], release["name"])
        self.assertEqual(result["releaseNotes"], release["body"])

    def test_cli_reads_utf8_notes_and_writes_utf8(self):
        self.files("crossdesk-win-x64-v1.6.1-20261002.exe")
        source, notes, output = (self.root / name for name in
                                 ("current.json", "notes.md", "version.json"))
        source.write_text(json.dumps(self.current), encoding="utf-8")
        notes.write_text("修复连接 🖥\n", encoding="utf-8")
        self.run_cli_with_legacy_encoding(
            "--current", source, "--output", output, "--artifacts", self.artifacts,
            "--tag", "v1.6.1-20261002", "--name", "桌面版", "--notes", notes)
        result = json.loads(output.read_bytes().decode("utf-8"))
        self.assertEqual(result["releaseName"], "桌面版")
        self.assertEqual(result["releaseNotes"], "修复连接 🖥\n")

    def test_cli_keeps_utf8_when_an_older_release_is_skipped(self):
        self.files("crossdesk-win-x64-v1.6.1-20261002.exe")
        # The UTF-8 bytes of 复 include 0x8D, which CP1252 cannot decode.
        current = {**self.current, "version": "1.7.0-20261003",
                   "latest_version": "1.7.0-20261003", "releaseNotes": "已有修复说明 🖥"}
        source, notes, output = (self.root / name for name in
                                 ("current.json", "notes.md", "version.json"))
        original = json.dumps(current, ensure_ascii=False, indent=4) + "\n"
        source.write_text(original, encoding="utf-8")
        notes.write_text("Release notes", encoding="utf-8")
        self.run_cli_with_legacy_encoding(
            "--current", source, "--output", output, "--artifacts", self.artifacts,
            "--tag", "v1.6.1-20261002", "--name", "Desktop", "--notes", notes)
        self.assertEqual(output.read_bytes(), source.read_bytes())

    def test_cli_preserves_literal_notes_and_release_metadata(self):
        self.files("crossdesk-win-x64-v1.6.1-20261002.exe")
        notes = '中文 release notes\n"quoted" $(not-a-command) $HOME `literal`'
        release = {"tagName": "v1.6.1-20261002", "name": "Desktop release", "body": notes}
        (self.root / "current.json").write_text(json.dumps(self.current), encoding="utf-8")
        (self.root / "release.json").write_text(json.dumps(release), encoding="utf-8")
        output = self.root / "version.json"
        subprocess.run([sys.executable, "-I", "-B", str(Path(manifest.__file__)),
                        "--current", str(self.root / "current.json"), "--output", str(output),
                        "--artifacts", str(self.artifacts), "--release-json", str(self.root / "release.json")],
                       check=True, capture_output=True, text=True)
        result = json.loads(output.read_text(encoding="utf-8"))
        self.assertEqual(result["releaseNotes"], notes)
        self.assertEqual(result["releaseName"], "Desktop release")
        self.assertEqual(result["tagName"], "v1.6.1-20261002")
        self.assertNotIn("platforms", result)

    def test_require_signature_rejects_unsigned_signable_artifact(self):
        with mock.patch.dict(os.environ, {
                "CROSSDESK_UPDATE_PRIVATE_KEY": "",
                "CROSSDESK_UPDATE_PUBLIC_KEY": ""}):
            self.files("crossdesk-win-x64-v1.6.1-20261002.exe")
            source = self.root / "current.json"
            notes = self.root / "notes.md"
            output = self.root / "version.json"
            source.write_text(json.dumps(self.current), encoding="utf-8")
            notes.write_text("notes", encoding="utf-8")
            argv = [manifest.__file__, "--current", str(source), "--output", str(output),
                    "--artifacts", str(self.artifacts), "--tag", "v1.6.1-20261002",
                    "--name", "Desktop", "--notes", str(notes), "--require-signature"]
            with mock.patch.object(sys, "argv", argv):
                with self.assertRaises(ValueError):
                    manifest.main()

    def test_require_signature_accepts_unsigned_android_apk(self):
        with mock.patch.dict(os.environ, {
                "CROSSDESK_UPDATE_PRIVATE_KEY": "",
                "CROSSDESK_UPDATE_PUBLIC_KEY": ""}):
            self.files("crossdesk-android-arm64-unsigned-v1.6.0-20261002.apk")
            source = self.root / "current.json"
            notes = self.root / "notes.md"
            output = self.root / "version.json"
            source.write_text(json.dumps(self.current), encoding="utf-8")
            notes.write_text("notes", encoding="utf-8")
            argv = [manifest.__file__, "--current", str(source), "--output", str(output),
                    "--artifacts", str(self.artifacts), "--tag", "android-v1.6.0-20261002",
                    "--name", "Android", "--notes", str(notes), "--require-signature"]
            with mock.patch.object(sys, "argv", argv):
                manifest.main()
            self.assertIn("android-arm64", json.loads(output.read_text(encoding="utf-8"))["downloads"])

    def test_independent_windows_and_android_patch_releases_coexist(self):
        # Windows publishes windows-v1.7.11-3 independently.
        win_downloads = self.files("crossdesk-win-x64-v1.7.11-3-20261216.exe")
        win_base = "https://github.com/moxuanchen/crossdesk/releases/download/windows-v1.7.11-3/"
        win_downloads = manifest.artifact_downloads(self.artifacts, win_base)
        after_win = manifest.merge_release(
            {"downloads": {}},
            "v1.7.11-3-20261216",
            "CrossDesk Windows v1.7.11-3",
            "Windows notes",
            win_downloads,
            release_tag="windows-v1.7.11-3",
        )
        self.assertEqual(after_win["tagName"], "windows-v1.7.11-3")
        self.assertEqual(after_win["version"], "1.7.11-3-20261216")
        self.assertEqual(after_win["patch"], 3)
        self.assertEqual(
            after_win["downloads"]["windows-x64"]["url"],
            win_base + "crossdesk-win-x64-v1.7.11-3-20261216.exe",
        )

        # Android independently bumps to android-v1.7.11-4 without changing top-level Windows metadata.
        self.files("crossdesk-android-arm64-v1.7.11-4-20261216.apk")
        and_base = "https://github.com/moxuanchen/crossdesk/releases/download/android-v1.7.11-4/"
        and_downloads = manifest.artifact_downloads(self.artifacts, and_base)
        after_and = manifest.merge_release(
            after_win,
            "android-v1.7.11-4-20261216",
            "CrossDesk Android v1.7.11-4",
            "Android notes",
            and_downloads,
            release_tag="android-v1.7.11-4",
        )
        self.assertEqual(after_and["tagName"], "windows-v1.7.11-3")
        self.assertEqual(after_and["version"], "1.7.11-3-20261216")
        self.assertEqual(after_and["patch"], 3)
        self.assertEqual(after_and["downloads"]["windows-x64"], after_win["downloads"]["windows-x64"])
        self.assertEqual(after_and["downloads"]["android-arm64"]["version"], "1.7.11-4-20261216")
        self.assertEqual(
            after_and["downloads"]["android-arm64"]["url"],
            and_base + "crossdesk-android-arm64-v1.7.11-4-20261216.apk",
        )

        # Windows later independently bumps to windows-v1.7.11-5 via windows-v tag while keeping Android at 1.7.11-4.
        self.files("crossdesk-win-x64-v1.7.11-5-20261220.exe")
        win5_base = "https://github.com/moxuanchen/crossdesk/releases/download/windows-v1.7.11-5/"
        win5_downloads = manifest.artifact_downloads(self.artifacts, win5_base)
        after_win5 = manifest.merge_release(
            after_and,
            "windows-v1.7.11-5-20261220",
            "CrossDesk Windows v1.7.11-5",
            "Windows patch 5",
            win5_downloads,
            release_tag="windows-v1.7.11-5",
        )
        self.assertEqual(after_win5["tagName"], "windows-v1.7.11-5")
        self.assertEqual(after_win5["patch"], 5)
        self.assertEqual(after_win5["downloads"]["windows-x64"]["version"], "1.7.11-5-20261220")
        self.assertEqual(after_win5["downloads"]["android-arm64"], after_and["downloads"]["android-arm64"])


if __name__ == "__main__":
    unittest.main()
