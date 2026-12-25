import org.jetbrains.kotlin.gradle.ExperimentalWasmDsl
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.kover)
}

kotlin {
    jvm {
        compilerOptions {
            jvmTarget.set(JvmTarget.JVM_17)
        }
    }

    // Browser build served from GitHub Pages by :web (see docs/adr/0002).
    @OptIn(ExperimentalWasmDsl::class)
    // The klib serves :web in the browser; Node.js runs commonTest against the wasm build.
    wasmJs {
        nodejs()
    }

    compilerOptions {
        optIn.add("kotlin.uuid.ExperimentalUuidApi")
        optIn.add("kotlin.io.encoding.ExperimentalEncodingApi")
        optIn.add("kotlin.time.ExperimentalTime")
        freeCompilerArgs.add("-Xexpect-actual-classes")
    }

    sourceSets {
        commonTest.dependencies {
            implementation(kotlin("test"))
        }
        jvmTest.dependencies {
            implementation(libs.junit)
        }
    }
}

tasks.withType<JavaCompile>().configureEach {
    sourceCompatibility = JavaVersion.VERSION_17.toString()
    targetCompatibility = JavaVersion.VERSION_17.toString()
}

// GameGuideDocsTest compares docs/games with the catalog; -PupdateGameGuides rewrites the guides.
tasks.withType<Test>().configureEach {
    inputs.files(fileTree(rootDir.resolve("docs/games"))).withPropertyName("gameGuides").withPathSensitivity(PathSensitivity.RELATIVE)
    if (providers.gradleProperty("updateGameGuides").isPresent) systemProperty("updateGameGuides", "true")
}
