#!/usr/bin/env python3
"""Check and optionally update Flowlynx dependencies across Mozilla, Google, Maven Central, and Gradle."""

from __future__ import annotations

import argparse
import http.client
import json
import os
import re
import sys
import time
import urllib.error
import urllib.request
import xml.etree.ElementTree as ET
from dataclasses import dataclass
from pathlib import Path

MOZILLA_MAVEN = "https://maven.mozilla.org/maven2"
GOOGLE_MAVEN = "https://dl.google.com/dl/android/maven2"
MAVEN_CENTRAL = "https://repo1.maven.org/maven2"
GRADLE_CURRENT_URL = "https://services.gradle.org/versions/current"

PRERELEASE_RE = re.compile(r"(?:alpha|beta|rc|dev|snapshot|preview|canary|-m\d+)", re.IGNORECASE)
VERSION_TOKEN_RE = re.compile(r"(\d+|[a-zA-Z]+)")


@dataclass(frozen=True)
class ArtifactTarget:
    key: str
    repo: str
    group: str
    artifact: str
    category: str
    use_release_tag: bool = False


TARGETS: list[ArtifactTarget] = [
    ArtifactTarget("geckoview", MOZILLA_MAVEN, "org.mozilla.geckoview", "geckoview", "gecko", use_release_tag=True),
    ArtifactTarget("agp", GOOGLE_MAVEN, "com.android.application", "com.android.application.gradle.plugin", "toolchain"),
    ArtifactTarget("kotlin", MAVEN_CENTRAL, "org.jetbrains.kotlin.plugin.compose", "org.jetbrains.kotlin.plugin.compose.gradle.plugin", "toolchain"),
    ArtifactTarget("ksp", MAVEN_CENTRAL, "com.google.devtools.ksp", "com.google.devtools.ksp.gradle.plugin", "toolchain"),
    ArtifactTarget("composeBom", GOOGLE_MAVEN, "androidx.compose", "compose-bom", "androidx"),
    ArtifactTarget("coreKtx", GOOGLE_MAVEN, "androidx.core", "core-ktx", "androidx"),
    ArtifactTarget("lifecycleRuntimeKtx", GOOGLE_MAVEN, "androidx.lifecycle", "lifecycle-runtime-ktx", "androidx"),
    ArtifactTarget("activityCompose", GOOGLE_MAVEN, "androidx.activity", "activity-compose", "androidx"),
    ArtifactTarget("constraintlayout", GOOGLE_MAVEN, "androidx.constraintlayout", "constraintlayout", "androidx"),
    ArtifactTarget("appcompat", GOOGLE_MAVEN, "androidx.appcompat", "appcompat", "androidx"),
    ArtifactTarget("window", GOOGLE_MAVEN, "androidx.window", "window", "androidx"),
    ArtifactTarget("room", GOOGLE_MAVEN, "androidx.room", "room-runtime", "androidx"),
    ArtifactTarget("datastorePreferences", GOOGLE_MAVEN, "androidx.datastore", "datastore-preferences", "androidx"),
    ArtifactTarget("material", GOOGLE_MAVEN, "com.google.android.material", "material", "ui"),
    ArtifactTarget("coroutines", MAVEN_CENTRAL, "org.jetbrains.kotlinx", "kotlinx-coroutines-android", "kotlin"),
    ArtifactTarget("junit", MAVEN_CENTRAL, "junit", "junit", "test"),
    ArtifactTarget("junitVersion", GOOGLE_MAVEN, "androidx.test.ext", "junit", "test"),
    ArtifactTarget("espressoCore", GOOGLE_MAVEN, "androidx.test.espresso", "espresso-core", "test"),
    ArtifactTarget("asm", MAVEN_CENTRAL, "org.ow2.asm", "asm", "buildSrc"),
]


TRANSIENT_HTTP_CODES = {408, 425, 429, 500, 502, 503, 504}


def fetch_text(url: str, timeout: int = 20, max_attempts: int = 3, backoff_seconds: float = 1.5) -> str:
    last_error: Exception | None = None
    for attempt in range(1, max(1, max_attempts) + 1):
        req = urllib.request.Request(url, headers={"User-Agent": "flowlynx-dependency-robot/1.1"})
        try:
            with urllib.request.urlopen(req, timeout=timeout) as resp:
                return resp.read().decode("utf-8")
        except urllib.error.HTTPError as exc:
            last_error = exc
            if exc.code not in TRANSIENT_HTTP_CODES or attempt >= max_attempts:
                raise
        except (urllib.error.URLError, TimeoutError, OSError, http.client.HTTPException) as exc:
            last_error = exc
            if attempt >= max_attempts:
                raise
        time.sleep(backoff_seconds * attempt)
    assert last_error is not None
    raise last_error


def version_sort_key(version: str) -> tuple[tuple[int, int | str], ...]:
    parts: list[tuple[int, int | str]] = []
    for token in VERSION_TOKEN_RE.findall(version):
        if token.isdigit():
            parts.append((1, int(token)))
        else:
            parts.append((0, token.lower()))
    return tuple(parts)


def latest_maven_version(target: ArtifactTarget) -> str:
    group_path = target.group.replace(".", "/")
    url = f"{target.repo}/{group_path}/{target.artifact}/maven-metadata.xml"
    root = ET.fromstring(fetch_text(url))
    if target.use_release_tag:
        release = root.findtext("./versioning/release")
        if release and not PRERELEASE_RE.search(release):
            return release.strip()
    versions = [
        el.text.strip()
        for el in root.findall("./versioning/versions/version")
        if el.text and not PRERELEASE_RE.search(el.text)
    ]
    if not versions:
        raise RuntimeError(f"No stable versions found at {url}")
    return max(versions, key=version_sort_key)


def latest_gradle_release() -> tuple[str, str]:
    payload = json.loads(fetch_text(GRADLE_CURRENT_URL))
    version = payload["version"]
    checksum_url = payload.get("checksumUrl") or f"https://services.gradle.org/distributions/gradle-{version}-bin.zip.sha256"
    sha256 = fetch_text(checksum_url).strip().split()[0]
    return version, sha256


def parse_toml_versions(toml_text: str) -> dict[str, str]:
    in_versions = False
    found: dict[str, str] = {}
    for line in toml_text.splitlines():
        stripped = line.strip()
        if stripped.startswith("["):
            in_versions = stripped == "[versions]"
            continue
        if not in_versions or not stripped or stripped.startswith("#"):
            continue
        match = re.match(r'^([A-Za-z0-9_-]+)\s*=\s*"([^"]+)"', stripped)
        if match:
            found[match.group(1)] = match.group(2)
    return found


def replace_toml_version(toml_text: str, key: str, new_version: str) -> str:
    pattern = re.compile(rf'^({re.escape(key)}\s*=\s*)"[^"]+"', re.MULTILINE)
    updated, count = pattern.subn(rf'\1"{new_version}"', toml_text, count=1)
    if count != 1:
        raise RuntimeError(f"Could not update key '{key}' in libs.versions.toml")
    return updated


def parse_gradle_wrapper(props_text: str) -> str | None:
    match = re.search(r"gradle-([0-9.]+)-(?:bin|all)\.zip", props_text)
    return match.group(1) if match else None


def update_gradle_wrapper(props_text: str, new_version: str, sha256: str) -> str:
    updated = re.sub(
        r"gradle-[0-9.]+-bin\.zip",
        f"gradle-{new_version}-bin.zip",
        props_text,
    )
    if "distributionSha256Sum=" in updated:
        updated = re.sub(r"distributionSha256Sum=[0-9a-fA-F]+", f"distributionSha256Sum={sha256}", updated)
    else:
        updated = updated.rstrip() + f"\ndistributionSha256Sum={sha256}\n"
    return updated


def main() -> int:
    parser = argparse.ArgumentParser(description="Check and update Flowlynx dependencies.")
    parser.add_argument("--scope", choices=("gecko", "all"), default="all", help="Which dependency set to inspect.")
    parser.add_argument("--apply", action="store_true", help="Write discovered updates into version files.")
    parser.add_argument("--markdown-out", type=Path, help="Optional file path to write a Markdown update report.")
    parser.add_argument("--project-root", type=Path, default=Path(__file__).resolve().parent.parent)
    args = parser.parse_args()

    toml_path = args.project_root / "gradle" / "libs.versions.toml"
    wrapper_path = args.project_root / "gradle" / "wrapper" / "gradle-wrapper.properties"

    toml_text = toml_path.read_text(encoding="utf-8")
    current_versions = parse_toml_versions(toml_text)

    selected = [t for t in TARGETS if args.scope == "all" or t.category == "gecko"]
    updates: list[tuple[str, str, str, str]] = []
    errors: list[str] = []
    config_errors: list[str] = []
    successful_lookups = 0

    for target in selected:
        current = current_versions.get(target.key)
        if not current:
            msg = f"Missing version key `{target.key}` in gradle/libs.versions.toml"
            errors.append(msg)
            config_errors.append(msg)
            continue
        try:
            latest = latest_maven_version(target)
            successful_lookups += 1
        except (urllib.error.URLError, TimeoutError, OSError, http.client.HTTPException, ET.ParseError, RuntimeError) as exc:
            errors.append(f"Failed to check `{target.key}` ({target.group}:{target.artifact}): {exc}")
            continue
        if version_sort_key(latest) > version_sort_key(current):
            updates.append((target.key, f"{target.group}:{target.artifact}", current, latest))
            if args.apply:
                toml_text = replace_toml_version(toml_text, target.key, latest)

    wrapper_text = wrapper_path.read_text(encoding="utf-8")
    if args.scope == "all":
        current_gradle = parse_gradle_wrapper(wrapper_text)
        if current_gradle:
            try:
                latest_gradle, latest_sha = latest_gradle_release()
                successful_lookups += 1
                if version_sort_key(latest_gradle) > version_sort_key(current_gradle):
                    updates.append(("gradleWrapper", "gradle-wrapper", current_gradle, latest_gradle))
                    if args.apply:
                        wrapper_text = update_gradle_wrapper(wrapper_text, latest_gradle, latest_sha)
            except (urllib.error.URLError, TimeoutError, OSError, http.client.HTTPException, KeyError, json.JSONDecodeError) as exc:
                errors.append(f"Failed to check Gradle Wrapper: {exc}")

    if args.apply and updates:
        toml_path.write_text(toml_text, encoding="utf-8")
        wrapper_path.write_text(wrapper_text, encoding="utf-8")

    lines: list[str] = []
    if updates:
        lines.append("| Key | Artifact | Current | Latest |")
        lines.append("| --- | --- | --- | --- |")
        for key, artifact, old, new in updates:
            lines.append(f"| `{key}` | `{artifact}` | `{old}` | `{new}` |")
    else:
        lines.append(f"All checked dependencies (`scope={args.scope}`) are up to date.")

    if errors:
        lines.append("")
        lines.append("### Lookup warnings")
        for err in errors:
            lines.append(f"- {err}")

    report = "\n".join(lines) + "\n"
    print(report, end="")
    if args.markdown_out:
        args.markdown_out.parent.mkdir(parents=True, exist_ok=True)
        args.markdown_out.write_text(report, encoding="utf-8")

    step_summary = os.environ.get("GITHUB_STEP_SUMMARY")
    if step_summary:
        try:
            with Path(step_summary).open("a", encoding="utf-8") as fh:
                fh.write(f"## Dependency Update Robot (`scope={args.scope}`)\n\n")
                fh.write(report)
                fh.write("\n")
        except OSError:
            pass

    # Fail loudly on missing local version keys or a total network outage (0 successful lookups).
    # Single transient upstream registry blips after retries surface in the report & job summary
    # without paging the maintainer with false-alarm workflow failures.
    if config_errors or (errors and successful_lookups == 0):
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main())
