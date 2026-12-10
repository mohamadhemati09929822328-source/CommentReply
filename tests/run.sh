#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
out=$(mktemp -d)
trap 'rm -rf "$out"' EXIT
src=app/src/main/java/com/commentreply/app
javac --release 17 -encoding UTF-8 -d "$out" "$src/Core.java" "$src/Defaults.java" tests/CoreTest.java
java -cp "$out" com.commentreply.app.CoreTest
javac --release 17 -encoding UTF-8 -d "$out" tests/SyntaxTest.java
java -cp "$out" SyntaxTest "$src"
