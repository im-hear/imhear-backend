"""Select reviewed PR checks; unknown changes and unresolved Git diffs fail closed."""

import os
import subprocess
import sys
from pathlib import PurePosixPath

REPOSITORY = "backend"


def classify(path):
    # Git -z preserves newlines. Never interpret a path as a shell expression.
    parts = PurePosixPath(path).parts
    if (
        not path
        or any(part in {".", ".."} for part in parts)
        or "\\" in path
        or any(ord(c) < 32 for c in path)
    ):
        return "full"
    if path in {"README.md", "AGENTS.md", "SECURITY.md"} or (
        path.startswith("docs/") and path.endswith(".md")
    ):
        return "docs"
    # Security-related additions stay full even under an otherwise public read domain.
    if "/config/" in path or path.endswith(
        (
            "Configuration.java",
            "Config.java",
            "Settings.java",
            "DataSources.java",
            "Connections.java",
        )
    ):
        return "full"
    if any(
        word in path.lower()
        for word in (
            "security",
            "permission",
            "authorization",
            "authentication",
            "credential",
        )
    ):
        return "full"
    if path.startswith(
        (
            "src/main/java/com/imhear/backend/domain/documents/",
            "src/main/java/com/imhear/backend/domain/market/",
            "src/main/java/com/imhear/backend/market/",
            "src/test/java/com/imhear/backend/domain/documents/",
            "src/test/java/com/imhear/backend/domain/market/",
            "src/test/java/com/imhear/backend/market/",
        )
    ) and path.endswith(".java"):
        return "fast"
    if path in {
        "src/test/java/com/imhear/backend/MarketApiTests.java",
        "src/test/java/com/imhear/backend/MarketQuoteContractTests.java",
        "src/test/java/com/imhear/backend/RestSnapshotTests.java",
        "src/test/java/com/imhear/backend/KiwoomMarketTests.java",
        "src/test/java/com/imhear/backend/KiwoomRestTests.java",
    }:
        return "fast"
    return "full"


def select(paths):
    kinds = {classify(path) for path in paths}
    if not kinds or "full" in kinds:
        return "full"
    return "fast" if "fast" in kinds else "docs"


def git(*args):
    return subprocess.check_output(["git", *args])


def plan(event, base, head):
    if event != "pull_request" or not base or not head:
        return "full"
    try:
        parents = git("show", "-s", "--format=%P", "HEAD").decode().split()
        if parents != [base, head]:
            return "full"
        # Compare the tested merge to its base. The PR files API can truncate.
        # --no-renames retains both the removed and added paths of a rename.
        raw = git("diff", "--no-renames", "--name-only", "-z", "HEAD^1", "HEAD", "--")
        if not raw.endswith(b"\0"):
            return "full"
        return select(raw[:-1].decode().split("\0"))
    except (OSError, UnicodeError, subprocess.CalledProcessError):
        print("Cannot resolve changed files; running the full suite")
        return "full"


def check_results(mode, scope, quality, auth):
    if scope != "success" or mode not in {"docs", "fast", "full"}:
        return False
    expected_quality = (
        "skipped" if mode == "docs" and REPOSITORY == "backend" else "success"
    )
    expected_auth = "success" if mode == "full" else "skipped"
    return quality == expected_quality and auth == expected_auth


if __name__ == "__main__":
    if sys.argv[1:] == ["--check"]:
        if not check_results(
            *(
                os.getenv(key, "")
                for key in ("MODE", "SCOPE_RESULT", "QUALITY_RESULT", "AUTH_RESULT")
            )
        ):
            raise SystemExit(
                "Required CI checks failed, were cancelled, or unexpectedly skipped"
            )
        print("Every selected CI check passed")
    elif sys.argv[1:]:
        raise SystemExit("Unknown CI scope arguments")
    else:
        mode = plan(
            os.getenv("GITHUB_EVENT_NAME"), os.getenv("BASE_SHA"), os.getenv("HEAD_SHA")
        )
        print(f"CI scope: {mode}")
        with open(os.environ["GITHUB_OUTPUT"], "a", encoding="utf-8") as output:
            print(f"mode={mode}", file=output)
