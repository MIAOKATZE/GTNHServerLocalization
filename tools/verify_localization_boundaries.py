#!/usr/bin/env python3
"""Executable architecture and hygiene verifier for GTNHServerLocalization."""
from __future__ import annotations

import argparse
from dataclasses import dataclass
from pathlib import Path
import re
import subprocess
import sys

REQUIRED_FILES = (
    "LICENSE.txt",
    "src/main/java/ru/glitchless/serverlocalization/mixin/S02PacketChatMixin.java",
)


@dataclass(frozen=True)
class LocFinding:
    rule: str
    path: str
    message: str


def verify_localization_repo(repo: Path) -> list[LocFinding]:
    repo = repo.resolve()
    findings: list[LocFinding] = []

    props_file = repo / "gradle.properties"
    if not props_file.is_file():
        findings.append(LocFinding("gradle.missing_properties", "gradle.properties", "Missing gradle.properties"))
    else:
        props = props_file.read_text(encoding="utf-8", errors="replace")
        if not re.search(r"^\s*RELEASE_VERSION\s*=\s*\S+", props, re.MULTILINE):
            findings.append(LocFinding("gradle.missing_release_version", "gradle.properties", "RELEASE_VERSION missing"))
        if not re.search(r"^\s*modId\s*=\s*serverlocalization\b", props, re.MULTILINE):
            findings.append(LocFinding("gradle.wrong_mod_id", "gradle.properties", "modId must be serverlocalization"))

    mod_rel = "src/main/java/ru/glitchless/serverlocalization/ServerLocalization.java"
    mod_file = repo / mod_rel
    if not mod_file.is_file():
        findings.append(LocFinding("mod.missing_main_class", mod_rel, "Missing ServerLocalization.java"))
    else:
        src = mod_file.read_text(encoding="utf-8", errors="replace")
        if not re.search(r'dependencies\s*=\s*"[^"]*before:gregtech[^"]*"', src):
            findings.append(
                LocFinding("mod.missing_before_gregtech", mod_rel, "@Mod must declare before:gregtech")
            )
        if not re.search(r'acceptableRemoteVersions\s*=\s*"\*"', src):
            findings.append(
                LocFinding(
                    "mod.missing_server_only_remote",
                    mod_rel,
                    '@Mod must keep acceptableRemoteVersions = "*" so vanilla/unmodded clients can join',
                )
            )
        if not re.search(r"VERSION\s*=\s*Tags\.VERSION\s*;", src):
            findings.append(
                LocFinding("mod.version_not_from_tags", mod_rel, "ServerLocalization.VERSION must defer to Tags.VERSION")
            )

    for rel in REQUIRED_FILES:
        if not (repo / rel).is_file():
            findings.append(LocFinding("repo.missing_required_file", rel, f"Required file missing: {rel}"))

    return findings


def _find_codegt_tools(repo: Path) -> Path | None:
    for parent in repo.parents:
        if (parent / "tools" / "mod_lint.py").is_file():
            return parent / "tools"
    return None


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description="Verify GTNHServerLocalization boundaries")
    parser.add_argument("--repo", default=str(Path(__file__).resolve().parents[1]))
    parser.add_argument("--with-mod-lint", action="store_true")
    args = parser.parse_args(argv)

    repo = Path(args.repo).resolve()
    findings = verify_localization_repo(repo)
    if findings:
        for f in findings:
            print(f"[ERROR] {f.rule} {f.path}: {f.message}", file=sys.stderr)
        return 1

    if args.with_mod_lint:
        tools_dir = _find_codegt_tools(repo)
        if tools_dir is None:
            print("[ERROR] --with-mod-lint requested, but sibling CodeGT tools/mod_lint.py was not found", file=sys.stderr)
            return 2
        rc = subprocess.run(
            [sys.executable, "-B", "-X", "utf8", str(tools_dir / "mod_lint.py"), "--repo", str(repo)]
        ).returncode
        if rc != 0:
            return rc

    print("LOCALIZATION_BOUNDARIES_OK")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
