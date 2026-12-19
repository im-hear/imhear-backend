"""Run the SSM document's actual Bash with isolated fake EC2 commands."""

import os
from pathlib import Path
import subprocess
import tempfile
import textwrap
import unittest

STACK = Path(__file__).with_name("stack.yaml").read_text()
SCRIPT = textwrap.dedent(STACK.split("runCommand:\n                - |\n")[1].split("\nOutputs:")[0])
SHA = "a" * 40
OLD = "b" * 64
BACKUP = "rollback-" + OLD

FAKES = """
mountpoint() { [[ $scenario != unmounted ]]; }
flock() { [[ $scenario != locked ]]; }
chown() { :; }
timeout() {
  if [[ $2 == docker && $3 == compose ]]; then
    [[ $1 == 260 ]] || return 1
  fi
  shift
  "$@"
}
curl() {
  local active
  active=$(cat active)
  if [[ $scenario == unhealthy || ( $active != old && $scenario == broken ) ||
      ( $active == "$sha" && $scenario == down ) ]]; then
    echo '{"status":"DOWN"}'
  else
    echo '{"status":"UP"}'
  fi
}
docker() {
  echo "$*" >> calls
  case "$1" in
    compose)
      [[ "$2 $3" == "--profile backend" ]] || return 1
      case "$4" in
        config) return 0 ;;
        ps) echo backend-id ;;
        up)
          [[ "$*" == *"--no-deps --pull never --wait --wait-timeout 240 backend" ]] || return 1
          echo "$BACKEND_TAG" > active
          echo "$BACKEND_TAG" >> deployments
          [[ $scenario != timeout || "$BACKEND_TAG" != "$sha" ]] ;;
        *) return 1 ;;
      esac ;;
    inspect) echo '[{"Image":"sha256:OLD_ID"}]' ;;
    image)
      if [[ $scenario == duplicate ]]; then
        echo '[{"Id":"sha256:OLD_ID"}]'
      else
        echo '[{"Id":"sha256:NEW_ID"}]'
      fi ;;
    pull) [[ $scenario != denied ]] ;;
    tag) [[ $2 == sha256:OLD_ID && $3 == */imhear-backend:rollback-OLD_ID ]] ;;
    *) return 1 ;;
  esac
}
""".replace("OLD_ID", OLD).replace("NEW_ID", "c" * 64)


class Deployment(unittest.TestCase):
    def run_case(self, scenario, code, deployments, tag, commit=SHA):
        with tempfile.TemporaryDirectory() as folder:
            root = Path(folder)
            (root / "active").write_text("old")
            (root / "calls").touch()
            (root / "deployments").touch()
            (root / "state").mkdir()
            (root / "state/sequence").write_text("3" if scenario == "stale" else "1")
            (root / ".env").write_text("OTHER=unchanged\nBACKEND_TAG=old\n")
            script = (SCRIPT.replace("{{ Commit }}", commit).replace("{{ Sequence }}", "2")
                      .replace("/var/lib/imhear-backend", "./state")
                      .replace("/opt/imhear/infra", ".")
                      .replace("export HOME=/root", FAKES))
            result = subprocess.run(["sh"], input=script, cwd=root, text=True,
                                    capture_output=True, env={"scenario": scenario, "PATH": os.environ["PATH"]})
            self.assertEqual(result.returncode, code, result.stdout + result.stderr)
            self.assertEqual((root / "deployments").read_text().splitlines(), deployments)
            self.assertEqual((root / ".env").read_text().split(), ["OTHER=unchanged", "BACKEND_TAG=" + tag])
            if deployments:
                self.assertIn("pull ghcr.io/im-hear/imhear-backend:" + SHA, (root / "calls").read_text())
                self.assertEqual((root / "state/previous").read_text().strip(),
                                 "ghcr.io/im-hear/imhear-backend:" + BACKUP)
            return result.stdout

    def test_healthy(self):
        self.run_case("ok", 0, [SHA], SHA)

    def test_same_image_does_not_restart(self):
        self.run_case("duplicate", 0, [], SHA)

    def test_stale_and_preflight_failures_leave_backend_untouched(self):
        for case in ("stale", "unmounted", "locked", "unhealthy", "denied"):
            with self.subTest(case=case):
                self.run_case(case, 1, [], "old")

    def test_reject_invalid_tag(self):
        self.run_case("ok", 1, [], "old", "latest")

    def test_rollback_still_fails_release(self):
        for case in ("timeout", "down"):
            with self.subTest(case=case):
                self.assertIn("Rollback healthy", self.run_case(case, 1, [SHA, BACKUP], BACKUP))

    def test_rollback_failure(self):
        self.assertIn("CRITICAL", self.run_case("broken", 2, [SHA, BACKUP], "old"))
