#!/usr/bin/env bash
# Regenerate the two shipped-version fixtures using only synthetic records.
set -euo pipefail
root=$(git rev-parse --show-toplevel)
legacy=$(mktemp -d)
trap 'rm -rf "$legacy"' EXIT
git -C "$root" archive v0.2 | tar -x -C "$legacy"
testfile=core/data/src/test/kotlin/tech/levian/body/data/GymBackupTest.kt
git -C "$root" show "v0.2:$testfile" | sed '$d' > "$legacy/$testfile"
cat "$root/tools/fixtures/GenerateV02.kt.inc" >> "$legacy/$testfile"
echo '}' >> "$legacy/$testfile"
export V02_FIXTURES="$root/core/data/src/test/resources/fixtures"
cd "$legacy"
./gradlew :core:data:testDebugUnitTest --tests '*.GymBackupTest.generateShippedFixtures'
