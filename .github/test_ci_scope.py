import itertools
import subprocess
import tempfile
import unittest
from pathlib import Path
from unittest.mock import patch

from ci_scope import REPOSITORY, check_results, plan, select

FAST = "src/main/java/com/imhear/backend/domain/documents/service/DocumentService.java"
RISK = [
    "src/main/java/com/imhear/backend/domain/member/service/MemberService.java",
    "src/main/java/com/imhear/backend/global/config/SecurityConfiguration.java",
    "src/main/resources/db/member/V5__example.sql",
    "src/main/java/com/imhear/backend/domain/documents/config/PermissionRules.java",
    "src/main/resources/application.properties",
]


class ScopeTests(unittest.TestCase):
    def test_git_merge_diff_uses_both_sides_of_rename_and_deletion(self):
        for change, expected in (
            ("ordinary", "fast"),
            ("rename", "full"),
            ("delete", "full"),
        ):
            with self.subTest(change=change), tempfile.TemporaryDirectory() as raw:
                directory = Path(raw)

                def command(*args):
                    return subprocess.check_output(
                        [
                            "git",
                            "-c",
                            "user.name=CI fixture",
                            "-c",
                            "user.email=ci@example.test",
                            *args,
                        ],
                        cwd=directory,
                        stderr=subprocess.DEVNULL,
                    )

                command("init", "-q", "-b", "base")
                risk = directory / RISK[0]
                risk.parent.mkdir(parents=True)
                risk.write_text("original", encoding="utf-8")
                command("add", ".")
                command("commit", "-qm", "base")
                base = command("rev-parse", "HEAD").decode().strip()
                command("checkout", "-qb", "feature")
                if change == "ordinary":
                    ordinary = directory / FAST
                    ordinary.parent.mkdir(parents=True, exist_ok=True)
                    ordinary.write_text("public read change", encoding="utf-8")
                elif change == "rename":
                    target = directory / "docs/renamed.md"
                    target.parent.mkdir()
                    risk.rename(target)
                else:
                    risk.unlink()
                command("add", "-A")
                command("commit", "-qm", "feature")
                head = command("rev-parse", "HEAD").decode().strip()
                command("checkout", "-q", "base")
                command("merge", "--no-ff", "-qm", "tested merge", "feature")
                with patch("ci_scope.git", side_effect=command):
                    self.assertEqual(plan("pull_request", base, head), expected)

    def test_docs_fast_and_mixed_risk(self):
        docs = ["README.md", "docs/design/notes.md"]
        self.assertEqual(select(docs), "docs")
        self.assertEqual(select([*docs, FAST]), "fast")
        self.assertEqual(select([]), "full")
        for path in [
            *RISK,
            ".github/workflows/ci.yml",
            ".github/ci_scope.py",
            ".github/auth-peer-revision",
            "Dockerfile",
            "pom.xml",
            "package-lock.json",
            "docs/examples/quote-updated.json",
            "unknown",
            "src/a\ndocs/a.md",
            "docs/../src/a.md",
        ]:
            with self.subTest(path=path):
                self.assertEqual(select([*docs, FAST, path]), "full")

    def test_runtime_wiring_in_read_domains_requires_integration(self):
        for path in (
            "src/main/java/com/imhear/backend/domain/documents/config/DocumentConfiguration.java",
            "src/main/java/com/imhear/backend/domain/documents/config/DocumentDataSources.java",
            "src/main/java/com/imhear/backend/market/MarketSettings.java",
            "src/main/java/com/imhear/backend/market/PipelineConnections.java",
            "src/main/java/com/imhear/backend/market/events/QuoteConsumerConfiguration.java",
        ):
            with self.subTest(path=path):
                self.assertEqual(select([FAST, path]), "full")

    @patch("ci_scope.git")
    def test_real_merge_and_safe_fallback(self, mocked):
        self.assertEqual(plan("push", "a", "b"), "full")
        self.assertEqual(plan("workflow_dispatch", "a", "b"), "full")
        self.assertEqual(plan("pull_request", "", "b"), "full")
        mocked.assert_not_called()
        for diff, expected in [
            (b"docs/a b.md\0", "docs"),
            (FAST.encode() + b"\0", "fast"),
            (b"docs/a.md\0" * 350 + b"nginx.conf\0", "full"),
            (b"\xff\0", "full"),
            (b"", "full"),
        ]:
            mocked.side_effect = [b"a b", diff]
            self.assertEqual(plan("pull_request", "a", "b"), expected)
        mocked.side_effect = [b"a c"]
        self.assertEqual(plan("pull_request", "a", "b"), "full")
        mocked.side_effect = subprocess.CalledProcessError(1, "git")
        self.assertEqual(plan("pull_request", "a", "b"), "full")

    @patch("ci_scope.git")
    def test_rename_away_from_risk_and_delete_still_require_full(self, mocked):
        for paths in ([RISK[0], FAST], [RISK[0]]):
            mocked.side_effect = [b"a b", "\0".join(paths).encode() + b"\0"]
            self.assertEqual(plan("pull_request", "a", "b"), "full")

    def test_all_gate_result_combinations(self):
        # This table is the policy, independent of the implementation's conditions.
        allowed = {
            "frontend": {
                ("docs", "success", "success", "skipped"),
                ("fast", "success", "success", "skipped"),
                ("full", "success", "success", "success"),
            },
            "backend": {
                ("docs", "success", "skipped", "skipped"),
                ("fast", "success", "success", "skipped"),
                ("full", "success", "success", "success"),
            },
        }
        states = ("success", "failure", "cancelled", "skipped", "")
        for mode, scope, quality, auth in itertools.product(
            ("docs", "fast", "full", "", "unknown"), states, states, states
        ):
            expected = (mode, scope, quality, auth) in allowed[REPOSITORY]
            with self.subTest(mode=mode, scope=scope, quality=quality, auth=auth):
                self.assertEqual(check_results(mode, scope, quality, auth), expected)


if __name__ == "__main__":
    unittest.main()
