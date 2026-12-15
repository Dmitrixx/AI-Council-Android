#!/bin/sh
# Offline javac smoke runner. Skips Android-only types that need the SDK.
set -eu
ROOT=$(CDPATH= cd -- "$(dirname "$0")/../.." && pwd)
OUT=${TMPDIR:-/tmp}/aicouncil-smoke-$$
rm -rf "$OUT"
mkdir -p "$OUT"
LIST="$OUT/sources.txt"
# Agent mode classes need the real org.json / OkHttp / Android SDK; they are covered by
# JVM unit tests (app/src/test, ./gradlew testDebugUnitTest) and by the Gradle build.
find "$ROOT/app/src/main/java" "$ROOT/tools/desktop_smoke/src" -name '*.java' \
  ! -name 'MainActivity.java' \
  # Android-only provider adapter is compiled by Gradle with the Android SDK, not desktop javac. \
  ! -name 'ProviderConfigRepository.java' \
  ! -name 'ProviderSecretCodec.java' \
  ! -name 'CouncilCrypto.java' \
  ! -name 'CouncilShell.java' \
  ! -name 'ChipFlowLayout.java' \
  ! -name 'LocalDataStore.java' \
  ! -name 'LocalPayloadEntity.java' \
  ! -name 'LocalPayloadDao.java' \
  ! -name 'LocalCouncilDatabase.java' \
  ! -name 'ChatCompletionsClient.java' \
  ! -name 'Agent*.java' \
  ! -name 'McpClient.java' \
  ! -name 'BuiltinTools.java' \
  ! -name 'UrlTools.java' \
  ! -name 'Tool.java' \
  ! -name 'ToolRegistry.java' \
  > "$LIST"
javac --release 8 -encoding UTF-8 -d "$OUT" @"$LIST"

failed=0
ran=0
for src in $(find "$ROOT/tools/desktop_smoke/src" -name '*SmokeTest.java' | sort); do
  cls=$(printf '%s' "$src" | sed "s|$ROOT/tools/desktop_smoke/src/||; s|/|.|g; s|\\.java$||")
  ran=$((ran + 1))
  if ! java -cp "$OUT" "$cls"; then
    echo "FAILED $cls" >&2
    failed=$((failed + 1))
  fi
done
rm -rf "$OUT"
if [ "$failed" -ne 0 ]; then
  echo "desktop_smoke: $failed/$ran classes failed" >&2
  exit 1
fi
echo "desktop_smoke: $ran/$ran classes passed"
exit 0
