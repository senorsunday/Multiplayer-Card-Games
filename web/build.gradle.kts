import org.jetbrains.kotlin.gradle.ExperimentalWasmDsl

plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.compose.multiplatform)
}

/**
 * Platform-free Compose screens shared verbatim with the Android app (docs/adr/0002).
 * They're copied from :app at build time so both builds compile the very same source files.
 */
val sharedAppUiFiles = listOf(
    "ui/ProceduralCardView.kt",
    "ui/SuitVectorIcons.kt",
    "ui/AppIcons.kt",
    "ui/AccessibleComponents.kt",
    "ui/AppLocalization.kt",
    "ui/QrCodeView.kt",
    "ui/AdaptiveTableScreen.kt",
    "ui/GameInfoAndGlossaryDialogs.kt",
    "ui/TableAudioSynthesizer.kt",
    "ui/BrowseCatalogScreen.kt",
    "ui/HomeComponents.kt",
    "ui/GlossaryScreens.kt",
    "ui/TutorialWalkthroughScreen.kt",
    "ui/DealReplayViewerDialog.kt",
    "ui/PlayHomeScreen.kt",
    "ui/theme/ThemeTokens.kt",
    "data/UiPreferenceTypes.kt",
    "network/ActiveRuleProposal.kt",
    "BrowseFilterState.kt",
)

val syncSharedAppUi by tasks.registering(Sync::class) {
    from(rootProject.file("app/src/main/kotlin/com/cardgames/app")) {
        sharedAppUiFiles.forEach { include(it) }
    }
    into(layout.buildDirectory.dir("generated/sharedAppUi/kotlin/com/cardgames/app"))
}

kotlin {
    @OptIn(ExperimentalWasmDsl::class)
    wasmJs {
        outputModuleName.set("cardgames")
        browser {
            commonWebpackConfig {
                outputFileName = "cardgames.js"
            }
        }
        binaries.executable()
    }

    compilerOptions {
        optIn.add("kotlin.js.ExperimentalWasmJsInterop")
        freeCompilerArgs.add("-Xexpect-actual-classes")
    }

    sourceSets {
        wasmJsMain {
            kotlin.srcDir(syncSharedAppUi.map { layout.buildDirectory.dir("generated/sharedAppUi/kotlin").get() })
            dependencies {
                implementation(project(":core"))
                implementation(libs.compose.mp.runtime)
                implementation(libs.compose.mp.foundation)
                implementation(libs.compose.mp.ui)
                implementation(libs.compose.mp.material3)
                implementation(libs.compose.mp.material.icons.core)
                implementation(libs.compose.mp.resources)
                implementation(libs.kotlinx.coroutines.core)
            }
        }
    }
}
