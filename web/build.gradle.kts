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

/**
 * Files the page fetches at run time, copied from where the Android build keeps them so both
 * builds ship the very same catalog text, fonts and license texts.
 */
val syncWebStaticAssets by tasks.registering(Sync::class) {
    into(layout.buildDirectory.dir("generated/webStatic"))
    from(rootProject.file("core/src/commonMain/resources/catalog")) { into("catalog") }
    from(rootProject.file("app/src/main/res/font")) {
        include("*.ttf")
        into("fonts")
    }
    from(rootProject.file("app/src/main/assets/licenses")) {
        include("APACHE-2.0.txt", "OFL-1.1.txt")
        into("licenses")
    }
    from(file("licenses")) { into("licenses") }
    from(rootProject.file("LICENSE")) {
        rename { "LICENSE.txt" }
        into("licenses")
    }
    from(rootProject.file("NOTICE")) {
        rename { "NOTICE.txt" }
        into("licenses")
    }
    from(rootProject.file("THIRD_PARTY_LICENSES.md")) { into("licenses") }
    // The privacy policy keeps its address at the site root.
    from(rootProject.file("docs/pages/privacy-policy.html"))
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
            resources.srcDir(syncWebStaticAssets)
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
