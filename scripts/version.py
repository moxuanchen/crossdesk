#!/usr/bin/env python3
"""Inspect and update CrossDesk component versions (Windows desktop + Android)."""

import argparse
import difflib
import json
import os
from pathlib import Path
import re
import stat
import sys
import tempfile


ROOT = Path(__file__).resolve().parents[1]
SEMVER = re.compile(r"(0|[1-9][0-9]*)\.(0|[1-9][0-9]*)\.(0|[1-9][0-9]*)(?:-([0-9A-Za-z-]+(?:\.[0-9A-Za-z-]+)*))?")
COMPONENTS = ("desktop", "android")
MOBILE = ("android",)
CLIENTS = ("desktop", "android")
CLIENT_GROUPS = ("client", "mobile")
COMPONENT_CHOICES = (*CLIENT_GROUPS, *COMPONENTS)


def validate_version(value, prerelease=False):
    match = SEMVER.fullmatch(value)
    if not match or (match[4] and not prerelease):
        raise ValueError(f"Invalid version: {value!r}; use X.Y.Z" + (" or X.Y.Z-rc.N" if prerelease else ""))
    if match[4] and any(part.isdigit() and len(part) > 1 and part[0] == "0" for part in match[4].split(".")):
        raise ValueError(f"Invalid prerelease version: {value!r}; numeric identifiers cannot have leading zeros")
    return match


def client_release_versions(version):
    """Return the client manifest versions, excluding the artifact date."""
    base, *suffix = version.split("-")
    validate_version(base)
    if suffix and re.fullmatch(r"[0-9]{8}", suffix[-1]):
        suffix.pop()
    elif suffix and re.fullmatch(r"[0-9]{8}", suffix[0]):
        suffix.pop(0)
    if not suffix or suffix == ["0"]:
        return base, base
    if len(suffix) != 1 or not re.fullmatch(r"[1-9][0-9]*", suffix[0]):
        raise ValueError(f"Invalid client release: {version!r}. Use X.Y.Z or X.Y.Z-N")
    return base, f"{base}-{suffix[0]}"


class Field:
    def __init__(self, file, pattern, multiple=False):
        self.file, self.pattern, self.multiple = file, pattern, multiple

    def spans(self, text):
        matches = list(re.finditer(self.pattern, text, re.MULTILINE))
        if not matches or (not self.multiple and len(matches) != 1):
            raise ValueError(f"{self.file}: expected {'at least ' if self.multiple else ''}one version field, found {len(matches)}")
        return [(m.start("value"), m.end("value"), m["value"]) for m in matches]

    def values(self, snapshot):
        values = [value for _, _, value in self.spans(snapshot.read(self.file))]
        if any(not isinstance(value, str) for value in values):
            raise ValueError(f"{self.file}: expected a string version")
        return values

    def update(self, snapshot, value):
        text = snapshot.read(self.file)
        for start, end, _ in reversed(self.spans(text)):
            text = text[:start] + value + text[end:]
        snapshot.set(self.file, text)


def fields(component):
    if component == "desktop":
        return {"version": [Field("apps/desktop/xmake/options.lua", r'option\("CROSSDESK_VERSION"\)\s*set_default\("(?P<value>[^"\n]+)"\)')]}
    if component == "android":
        return {key: [Field("apps/android/gradle.properties", rf"^{prop}=(?P<value>[^\r\n]+)\r?$")]
                for key, prop in (("version", "crossdeskVersionName"), ("build", "crossdeskVersionCode"))}
    raise ValueError(f"Unknown component: {component}")


def validate_build(component, value):
    maximum = {"android": 2100000000}[component]
    if not re.fullmatch(r"[1-9][0-9]*", value) or int(value) > maximum:
        raise ValueError(f"{component}: build must be an integer from 1 to {maximum}")


class Snapshot:
    def __init__(self, root=ROOT):
        self.root = Path(root)
        self.original = {}
        self.current = {}

    def read(self, file):
        if file not in self.original:
            text = (self.root / file).read_bytes().decode("utf-8")
            self.original[file] = self.current[file] = text
        return self.current[file]

    def set(self, file, value):
        self.read(file)
        self.current[file] = value

    def state(self, component, check=True):
        if component in CLIENT_GROUPS:
            clients = {platform: self.state(platform, check=check) for platform in CLIENTS}
            if len({data["version"] for data in clients.values()}) != 1:
                versions = ", ".join(f"{platform}={data['version']}" for platform, data in clients.items())
                raise ValueError(f"Client versions differ: {versions}; use set client X.Y.Z to synchronize them")
            return {"version": clients["desktop"]["version"],
                    **{f"{platform}_build": clients[platform]["build"] for platform in MOBILE}}
        result = {}
        for key, group in fields(component).items():
            values = [value for field in group for value in field.values(self)]
            if check and len(set(values)) != 1:
                raise ValueError(f"{component}.{key} is inconsistent: {', '.join(values)}; use set to synchronize it")
            value = values[0]
            if key == "build":
                validate_build(component, value)
            else:
                validate_version(value)
                if component == "desktop" and any(int(part) > 65535 for part in value.split(".")):
                    raise ValueError("Desktop version components must fit Windows version resources (0–65535)")
            result[key] = value
        return result

    def changes(self):
        return {file: text for file, text in self.current.items() if text != self.original[file]}

    def save(self, dry_run=False):
        changes = self.changes()
        for file, text in changes.items():
            if dry_run:
                print("".join(difflib.unified_diff(self.original[file].splitlines(keepends=True),
                      text.splitlines(keepends=True), fromfile=file, tofile=file)), end="")
        if dry_run or not changes:
            return
        for file in changes:
            if (self.root / file).read_bytes().decode("utf-8") != self.original[file]:
                raise ValueError(f"{file} changed while preparing the update; retry")
        written = []
        try:
            for file, text in changes.items():
                atomic_write(self.root / file, text)
                written.append(file)
        except OSError:
            for file in reversed(written):
                if (self.root / file).read_bytes().decode("utf-8") == changes[file]:
                    atomic_write(self.root / file, self.original[file])
            raise
        for file in changes:
            print(f"Updated {file}")


def atomic_write(file, text):
    temporary = None
    try:
        with tempfile.NamedTemporaryFile(dir=file.parent, prefix=f".{file.name}.", delete=False) as stream:
            temporary = Path(stream.name)
            stream.write(text.encode("utf-8"))
        os.chmod(temporary, stat.S_IMODE(file.stat().st_mode))
        os.replace(temporary, file)
    finally:
        if temporary is not None:
            temporary.unlink(missing_ok=True)


def check_release(snapshot, version):
    base, _ = client_release_versions(re.sub(r"^(?:android-|windows-)?v", "", version))
    client = snapshot.state("client")["version"]
    if client != base:
        raise ValueError(f"Release {version} does not match client={client}. "
                         f"Run python3 scripts/version.py set client {base} before tagging")


def update_component(snapshot, component, version, build=None):
    previous = snapshot.state(component, check=False)
    validate_version(version)
    if build is not None and component not in MOBILE:
        raise ValueError("--build is only available for android")
    values = {"version": version}
    if component in MOBILE:
        build = build if build is not None else str(int(previous["build"]) + (version != previous["version"]))
        validate_build(component, build)
        if int(build) < int(previous["build"]) or (version != previous["version"] and build == previous["build"]):
            raise ValueError(f"{component}: a changed app version requires a higher build number; build numbers cannot decrease")
        values["build"] = build
    for key, value in values.items():
        for field in fields(component)[key]:
            field.update(snapshot, value)
    snapshot.state(component)


def update(snapshot, component, version, build=None, android_build=None):
    client = component in CLIENT_GROUPS or component in CLIENTS
    if client:
        if build is not None and component not in MOBILE:
            raise ValueError("--build requires android; use --android-build with client")
        if component not in CLIENT_GROUPS and android_build is not None:
            raise ValueError("Use client with --android-build, or --build for android")
        builds = {"android": android_build}
        if component in MOBILE:
            builds[component] = build
        base, _ = client_release_versions(version)
        for platform in CLIENTS:
            update_component(snapshot, platform, base, builds.get(platform))
        snapshot.state("client")
    elif android_build is not None:
        raise ValueError("--android-build is only available for client")
    else:
        update_component(snapshot, component, version, build)


def parser():
    result = argparse.ArgumentParser(
        description=__doc__,
        epilog="For independent custom release patches, edit .github/custom-versions.json instead of base versions.")
    sub = result.add_subparsers(dest="command", required=True)
    show = sub.add_parser("show", help="Show current versions")
    show.add_argument("component", nargs="?", choices=COMPONENT_CHOICES)
    show.add_argument("--json", action="store_true", help="Print machine-readable values")
    show.add_argument("--field", choices=("version", "build", "android_build"), help="Print one field of one component")
    check = sub.add_parser("check", help="Validate version formats and synchronized fields")
    check.add_argument("component", nargs="?", choices=COMPONENT_CHOICES)
    tag = re.fullmatch(r"refs/tags/((?:android-|windows-)?v.+)", os.environ.get("GITHUB_REF", ""))
    check.add_argument("--release", default=tag[1] if tag else None,
                       help="Check client versions against a release tag")
    for name, description in (("set", "Set an exact version"), ("bump", "Increment a version or Android build number")):
        command = sub.add_parser(name, help=description)
        command.add_argument("component", choices=COMPONENT_CHOICES)
        if name == "set":
            command.add_argument("version")
        else:
            command.add_argument("part", choices=("major", "minor", "patch", "build"))
        command.add_argument("--build", help="Explicit Android build number; app version changes otherwise increment it")
        command.add_argument("--android-build", help="Android build number when setting/bumping client")
        command.add_argument("--dry-run", action="store_true", help="Preview the diff without writing files")
    return result


def main(argv=None, root=ROOT):
    args = parser().parse_args(argv)
    snapshot = Snapshot(root)
    if args.command in ("show", "check"):
        selected = (args.component,) if args.component else COMPONENTS
        values, errors = {}, []
        for component in selected:
            try:
                values[component] = snapshot.state(component)
            except (ValueError, OSError) as error:
                errors.append(f"{component}: {error}")
        if any(component in CLIENTS for component in selected) and not errors:
            try:
                snapshot.state("client")
            except (ValueError, OSError) as error:
                errors.append(str(error))
        if errors:
            raise ValueError("\n".join(errors))
        if args.command == "check":
            if args.release is not None:
                check_release(snapshot, args.release)
            print(f"Version checks passed: {', '.join(selected)}")
        elif args.field:
            if not args.component or args.json or args.field not in values[args.component]:
                raise ValueError("--field requires one component with that field and cannot be combined with --json")
            print(values[args.component][args.field])
        elif args.json:
            print(json.dumps(values[args.component] if args.component else values, indent=2))
        else:
            for component, data in values.items():
                print(f"{component:8} " + "  ".join(f"{key}={value}" for key, value in data.items()))
        return
    version, build = getattr(args, "version", None), args.build
    if args.command == "bump":
        if args.component in CLIENTS:
            snapshot.state("client")
        current = snapshot.state(args.component)
        version = current["version"]
        if args.part == "build":
            if args.component not in MOBILE or build is not None or args.android_build is not None:
                raise ValueError("bump build requires android and cannot be combined with explicit build numbers")
            build = str(int(current["build"]) + 1)
        else:
            match = validate_version(version)
            numbers = [int(match[index]) for index in range(1, 4)]
            index = ("major", "minor", "patch").index(args.part)
            numbers[index] += 1
            numbers[index + 1:] = [0] * (2 - index)
            version = ".".join(map(str, numbers))
    build_only = args.command == "bump" and args.part == "build"
    if build_only:
        update_component(snapshot, args.component, version, build)
    else:
        update(snapshot, args.component, version, build, args.android_build)
    snapshot.save(args.dry_run)
    reported = "client" if (args.component in CLIENTS or args.component in CLIENT_GROUPS) and not build_only else args.component
    print(f"{'Preview' if args.dry_run else 'Current'} {reported}: " + json.dumps(snapshot.state(reported)))


if __name__ == "__main__":
    try:
        main()
    except (ValueError, OSError) as error:
        print(f"version: {error}", file=sys.stderr)
        sys.exit(1)
