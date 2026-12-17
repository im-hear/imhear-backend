"""Fail closed when required real-store authentication tests were not executed."""

from pathlib import Path
import sys
import xml.etree.ElementTree as ET

REQUIRED = {
    "PasskeyIntegrationTests": 17,
    "MemberIntegrationTests": 18,
    "RefreshGrantStoreTests": 8,
}


def validate(directory: Path) -> dict[str, int]:
    result = {}
    for name, minimum in REQUIRED.items():
        path = directory / f"TEST-com.imhear.backend.domain.member.{name}.xml"
        suite = ET.parse(path).getroot()
        cases = suite.findall("testcase")
        if len(cases) < minimum or any(
            case.find(tag) is not None
            for case in cases
            for tag in ("skipped", "failure", "error")
        ):
            raise ValueError(f"Required authentication suite incomplete: {name}")
        result[name] = len(cases)
    return result


if __name__ == "__main__":
    try:
        print(validate(Path(sys.argv[1] if len(sys.argv) > 1 else "target/surefire-reports")))
    except (OSError, ET.ParseError, ValueError) as error:
        raise SystemExit(f"Authentication integration gate failed: {type(error).__name__}") from None
