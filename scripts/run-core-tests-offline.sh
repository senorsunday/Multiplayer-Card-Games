#!/usr/bin/env bash
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
GRADLE_LIB="/usr/share/gradle/lib"
OUT_DIR="$ROOT_DIR/out/core-offline-test"
rm -rf "$OUT_DIR"
mkdir -p "$OUT_DIR/main" "$OUT_DIR/test"

KOTLIN_STDLIB="$GRADLE_LIB/kotlin-stdlib-1.9.22.jar"
JUNIT_JAR="$GRADLE_LIB/junit-4.13.2.jar"
HAMCREST_JAR="$GRADLE_LIB/hamcrest-core-1.3.jar"
COMPILER_CP="$GRADLE_LIB/*"

echo "==> Compiling :core main Kotlin sources..."
MAIN_FILES=$(find "$ROOT_DIR/core/src/main/kotlin" -name '*.kt' | sort)
java -cp "$COMPILER_CP" org.jetbrains.kotlin.cli.jvm.K2JVMCompiler \
    -no-stdlib \
    -jvm-target 17 \
    -classpath "$KOTLIN_STDLIB" \
    -d "$OUT_DIR/main" \
    $MAIN_FILES

echo "==> Compiling :core test Kotlin sources..."
TEST_FILES=$(find "$ROOT_DIR/core/src/test/kotlin" -name '*.kt' | sort)
java -cp "$COMPILER_CP" org.jetbrains.kotlin.cli.jvm.K2JVMCompiler \
    -no-stdlib \
    -jvm-target 17 \
    -Xfriend-paths="$OUT_DIR/main" \
    -classpath "$KOTLIN_STDLIB:$JUNIT_JAR:$HAMCREST_JAR:$OUT_DIR/main" \
    -d "$OUT_DIR/test" \
    $TEST_FILES

echo "==> Running JUnit 4 suite..."
java -cp "$KOTLIN_STDLIB:$JUNIT_JAR:$HAMCREST_JAR:$ROOT_DIR/core/src/main/resources:$OUT_DIR/main:$OUT_DIR/test" \
    org.junit.runner.JUnitCore \
    com.cardgames.core.TwoTierProtocolSeamTest \
    com.cardgames.core.FamilyEngineAndCatalogSeamTest \
    com.cardgames.core.AllTenFamiliesSeamTest \
    com.cardgames.core.LocalStoreAndStatsTest \
    com.cardgames.core.TableMatchControllerSeamTest \
    com.cardgames.core.TutorialWalkthroughSeamTest
