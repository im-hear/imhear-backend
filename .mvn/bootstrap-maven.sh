#!/bin/sh
# Retry Wrapper installation only; compilation and tests run once in a separate step.
set -eu
cd -- "$(dirname -- "$0")/.."
for attempt in 1 2 3; do
  printf 'Maven Wrapper startup attempt %s/3\n' "$attempt"
  if MVNW_VERBOSE=true ./mvnw -B -ntp --version; then
    exit 0
  fi
  if [ "$attempt" -eq 3 ]; then
    printf 'Maven Wrapper startup failed after 3 attempts. See download details above.\n' >&2
    exit 1
  fi
  delay=$((attempt * 5))
  printf 'Retrying Maven Wrapper startup in %s seconds.\n' "$delay" >&2
  sleep "$delay"
done
