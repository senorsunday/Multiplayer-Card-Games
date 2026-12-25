#!/usr/bin/env bash
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
GRADLE_LIB="${GRADLE_LIB:-$(ls -d "$HOME"/.gradle/wrapper/dists/gradle-*/*/gradle-*/lib 2>/dev/null | sort -V | tail -1 || true)}"
GRADLE_LIB="${GRADLE_LIB:-/usr/share/gradle/lib}"
OUT_DIR="$ROOT_DIR/out/core-offline-test"
rm -rf "$OUT_DIR"
mkdir -p "$OUT_DIR/main" "$OUT_DIR/test"

# :core needs the Kotlin 2.4 compiler that Gradle 9.8 ships with; Kotlin 2.0 can't compile it.
KOTLIN_STDLIB="$(ls "$GRADLE_LIB"/kotlin-stdlib-2*.jar 2>/dev/null | sort -V | tail -1 || true)"
# Newer Gradle versions no longer include JUnit, but any earlier build of the project has downloaded it.
find_jar() { find "$GRADLE_LIB" "$HOME/.gradle/caches/modules-2" -name "$1" 2>/dev/null | head -1 || true; }
JUNIT_JAR="$(find_jar junit-4.13.2.jar)"
HAMCREST_JAR="$(find_jar hamcrest-core-1.3.jar)"
if [[ -z "$KOTLIN_STDLIB" || -z "$JUNIT_JAR" || -z "$HAMCREST_JAR" ]]; then
    echo "Kotlin or JUnit is missing. Run ./gradlew :core:jvmTest once while online, or set GRADLE_LIB." >&2
    exit 1
fi
COMPILER_CP="$GRADLE_LIB/*"

echo "==> Compiling :core common + JVM Kotlin sources..."
# Arrays keep each path intact even when the checkout path contains spaces.
COMMON_FILES=()
while IFS= read -r f; do COMMON_FILES+=("$f"); done < <(find "$ROOT_DIR/core/src/commonMain/kotlin" -name '*.kt' | sort)
MAIN_FILES=("${COMMON_FILES[@]}")
while IFS= read -r f; do MAIN_FILES+=("$f"); done < <(find "$ROOT_DIR/core/src/jvmMain/kotlin" -name '*.kt' | sort)
COMMON_ARG="$(IFS=,; echo "${COMMON_FILES[*]}")"
java -cp "$COMPILER_CP" org.jetbrains.kotlin.cli.jvm.K2JVMCompiler \
    -no-stdlib \
    -jvm-target 17 \
    -Xmulti-platform \
    -Xexpect-actual-classes \
    "-Xcommon-sources=$COMMON_ARG" \
    -opt-in=kotlin.uuid.ExperimentalUuidApi,kotlin.io.encoding.ExperimentalEncodingApi,kotlin.ExperimentalMultiplatform \
    -classpath "$KOTLIN_STDLIB" \
    -d "$OUT_DIR/main" \
    "${MAIN_FILES[@]}"

echo "==> Compiling :core test Kotlin sources..."
TEST_FILES=()
while IFS= read -r f; do TEST_FILES+=("$f"); done < <(find "$ROOT_DIR/core/src/jvmTest/kotlin" -name '*.kt' | sort)
java -cp "$COMPILER_CP" org.jetbrains.kotlin.cli.jvm.K2JVMCompiler \
    -no-stdlib \
    -jvm-target 17 \
    -Xfriend-paths="$OUT_DIR/main" \
    -classpath "$KOTLIN_STDLIB:$JUNIT_JAR:$HAMCREST_JAR:$OUT_DIR/main" \
    -d "$OUT_DIR/test" \
    "${TEST_FILES[@]}"

echo "==> Running JUnit 4 suite..."
# Every *Test.kt file is a test class named after its path under src/jvmTest/kotlin.
TEST_CLASSES=()
while IFS= read -r f; do TEST_CLASSES+=("$f"); done < <(
    cd "$ROOT_DIR/core/src/jvmTest/kotlin" && find . -name '*Test.kt' | sed -e 's#^\./##' -e 's#\.kt$##' -e 's#/#.#g' | sort
)
java -cp "$KOTLIN_STDLIB:$JUNIT_JAR:$HAMCREST_JAR:$ROOT_DIR/core/src/commonMain/resources:$ROOT_DIR/core/src/jvmTest/resources:$OUT_DIR/main:$OUT_DIR/test" \
    org.junit.runner.JUnitCore \
    "${TEST_CLASSES[@]}"
