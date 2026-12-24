"""Validate a release tag against the checked-out Gradle project and release type."""

import argparse
import re
from pathlib import Path

# Minecraft versions may include a patch component (e.g. 26.4.1).
VERSION = re.compile(
    r"(?P<base>[0-9]+\.[0-9]+(?:\.[0-9]+)?-[0-9]+\.[0-9]+\.[0-9]+)"
    r"(?:-(?P<stage>alpha|beta|rc)\.[0-9]+)?"
)


def validate(tag: str, project_version: str, github_prerelease: bool) -> dict[str, str]:
    version = tag[2:] if tag.startswith("v.") else tag[1:] if tag.startswith("v") else tag
    match = VERSION.fullmatch(version)
    if not match:
        raise ValueError(
            f"Invalid PinnacleAFK release tag: {tag!r}. "
            "Expected e.g. 26.4.1-1.2.1 or 26.4.1-1.2.1-beta.1."
        )
    base = match.group("base")
    prerelease = match.group("stage") is not None
    if prerelease != github_prerelease:
        raise ValueError("The tag version and GitHub release type do not match.")
    if base != project_version:
        raise ValueError(
            f"Release tag base version {base!r} does not match "
            f"Gradle project version {project_version!r}."
        )
    return {
        "tag": tag,
        "version": version,
        "base_version": base,
        "prerelease": str(prerelease).lower(),
    }


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--tag", required=True)
    parser.add_argument("--project-version", required=True)
    parser.add_argument("--github-prerelease", required=True, choices=("true", "false"))
    parser.add_argument("--output", required=True, type=Path)
    args = parser.parse_args()
    try:
        fields = validate(args.tag, args.project_version, args.github_prerelease == "true")
    except ValueError as error:
        parser.error(str(error))
    with args.output.open("a", encoding="utf-8") as output:
        for key, value in fields.items():
            print(f"{key}={value}", file=output)
    print(f"Validated release {fields['version']} (prerelease={fields['prerelease']}).")


if __name__ == "__main__":
    main()
