from pathlib import Path
import tempfile
import unittest

from check_auth_results import REQUIRED, validate


class AuthResultsTests(unittest.TestCase):
    def fixture(self, directory, status=""):
        for name, minimum in REQUIRED.items():
            cases = (f"<testcase>{status}</testcase>" * minimum)
            (directory / f"TEST-com.imhear.backend.domain.member.{name}.xml").write_text(
                f"<testsuite>{cases}</testsuite>", encoding="utf-8"
            )

    def test_complete_execution(self):
        with tempfile.TemporaryDirectory() as raw:
            path = Path(raw)
            self.fixture(path)
            self.assertEqual(validate(path), REQUIRED)

    def test_disabled_failed_missing_and_empty_suites_are_rejected(self):
        for status in ("<skipped/>", "<failure/>", "<error/>"):
            with self.subTest(status=status), tempfile.TemporaryDirectory() as raw:
                path = Path(raw)
                self.fixture(path, status)
                with self.assertRaises(ValueError):
                    validate(path)
        with tempfile.TemporaryDirectory() as raw:
            path = Path(raw)
            with self.assertRaises(FileNotFoundError):
                validate(path)
            self.fixture(path)
            first = next(path.iterdir())
            first.write_text("<testsuite/>", encoding="utf-8")
            with self.assertRaises(ValueError):
                validate(path)


if __name__ == "__main__":
    unittest.main()
