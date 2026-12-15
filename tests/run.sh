#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
out=$(mktemp -d)
trap 'rm -rf "$out"' EXIT
src=app/src/main/java/com/gustava/lumen
javac -encoding UTF-8 --release 17 -d "$out" "$src/DriverProfile.java" "$src/Lamp.java" "$src/LuxnetDiscovery.java" "$src/LuxnetFrame.java" tests/CoreTest.java tests/ParseJava.java
java -cp "$out" CoreTest
java -cp "$out" ParseJava "$src"/*.java
