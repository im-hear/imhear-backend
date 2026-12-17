#!/bin/sh
set -eu
root=$(CDPATH='' cd -- "$(dirname -- "$0")/.." && pwd)
sandbox=$(mktemp -d)
trap 'rm -rf -- "$sandbox"' EXIT HUP INT TERM
mkdir -p "$sandbox/.mvn" "$sandbox/bin"
cp "$root/.mvn/bootstrap-maven.sh" "$sandbox/.mvn/"
cat > "$sandbox/mvnw" <<'WRAPPER'
#!/bin/sh
set -eu
[ "$*" = '-B -ntp --version' ] || exit 90
[ "${MVNW_VERBOSE:-}" = true ] || exit 91
count=0
[ ! -f "$TEST_STATE/calls" ] || count=$(cat "$TEST_STATE/calls")
count=$((count + 1))
printf '%s\n' "$count" > "$TEST_STATE/calls"
[ "$count" -gt "$TEST_FAILURES" ]
WRAPPER
cat > "$sandbox/bin/sleep" <<'SLEEP'
#!/bin/sh
printf '%s\n' "$1" >> "$TEST_STATE/delays"
SLEEP
chmod +x "$sandbox/mvnw" "$sandbox/bin/sleep"
export PATH="$sandbox/bin:$PATH"
for failures in 0 2 99; do
  export TEST_FAILURES="$failures" TEST_STATE="$sandbox/case-$failures"
  mkdir "$TEST_STATE"
  if (cd "$sandbox/bin"; sh "$sandbox/.mvn/bootstrap-maven.sh") > "$TEST_STATE/log" 2>&1; then
    status=0
  else
    status=$?
  fi
  expected=3
  [ "$failures" != 0 ] || expected=1
  [ "$(cat "$TEST_STATE/calls")" = "$expected" ]
  if [ "$failures" = 99 ]; then
    [ "$status" != 0 ]
  else
    [ "$status" = 0 ]
  fi
  if [ "$failures" = 0 ]; then
    [ ! -e "$TEST_STATE/delays" ]
  else
    [ "$(cat "$TEST_STATE/delays")" = "$(printf '5\n10')" ]
  fi
  printf 'PASS startup failures=%s: calls=%s, exit=%s; only --version retried\n' "$failures" "$expected" "$status"
done
