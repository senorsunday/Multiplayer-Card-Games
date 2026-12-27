import org.jetbrains.kotlin.gradle.ExperimentalWasmDsl
import java.security.MessageDigest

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
    "ui/FormControls.kt",
    "ui/LobbyComponents.kt",
    "ui/SettingsComponents.kt",
    "ui/AdaptiveLayout.kt",
    "ui/AppLocalization.kt",
    "ui/ConnectionLabels.kt",
    "ui/QrCodeView.kt",
    "ui/AdaptiveTableScreen.kt",
    "ui/CalloutBubbles.kt",
    "ui/GameInfoAndGlossaryDialogs.kt",
    "ui/GameBuilderScreen.kt",
    "ui/TableAudioSynthesizer.kt",
    "ui/BrowseCatalogScreen.kt",
    "ui/HomeComponents.kt",
    "ui/GameBalanceChart.kt",
    "ui/GlossaryScreens.kt",
    "ui/ScreenOverlays.kt",
    "ui/TutorialWalkthroughScreen.kt",
    "ui/DealReplayViewerDialog.kt",
    "ui/PlayRecordCard.kt",
    "ui/PlayHomeScreen.kt",
    "ui/TvScreens.kt",
    "ui/TvTable.kt",
    "ui/theme/ThemeTokens.kt",
    "data/UiPreferenceTypes.kt",
    "network/ActiveRuleProposal.kt",
    "BrowseFilterState.kt",
)

val syncSharedAppUi = tasks.register<Sync>("syncSharedAppUi") {
    from(rootProject.file("app/src/main/kotlin/com/cardgames/app")) {
        sharedAppUiFiles.forEach { include(it) }
    }
    into(layout.buildDirectory.dir("generated/sharedAppUi/kotlin/com/cardgames/app"))
}

/**
 * Files the page fetches at run time, copied from where the Android build keeps them so both
 * builds ship the very same catalog text, fonts and license texts.
 */
val syncWebStaticAssets = tasks.register<Sync>("syncWebStaticAssets") {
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

/**
 * Lists every file of the site with its size and SHA-256 in `offline-manifest.json`, so the Android
 * app can download a checked copy and serve it to browser guests with no internet. Source maps are
 * left out because the Pages workflow deletes them before publishing.
 *
 * The same list goes into `sw.js`, which keeps a checked copy for a game on the home screen
 * (docs/adr/0005), so that script changes with every release, and that is what starts an update.
 */
val writeOfflineManifest = tasks.register("writeOfflineManifest") {
    val distDir = layout.buildDirectory.dir("dist/wasmJs/productionExecutable")
    doLast {
        val root = distDir.get().asFile
        val manifestName = "offline-manifest.json"
        fun sha256(bytes: ByteArray): String =
            MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
        val worker = root.resolve("sw.js")
        val release = root.walkTopDown()
            .filter { it.isFile && it.name != manifestName && it != worker && !it.name.endsWith(".map") }
            .map { it.relativeTo(root).invariantSeparatorsPath to sha256(it.readBytes()) }
            .sortedBy { it.first }
            .toList()
        val releaseLine = Regex("^const RELEASE = .*$", RegexOption.MULTILINE)
        val script = worker.readText()
        check(releaseLine.findAll(script).count() == 1) { "sw.js has no line for this release's files" }
        val unstamped = releaseLine.replace(script, "")
        val releaseVersion = sha256((release.joinToString("\n") { "${it.first} ${it.second}" } + unstamped).toByteArray()).take(16)
        val files = release.joinToString(",") { (path, hash) -> "\"$path\":\"$hash\"" }
        worker.writeText(releaseLine.replace(script) { "const RELEASE = {\"version\":\"$releaseVersion\",\"files\":{$files}};" })

        val entries = root.walkTopDown()
            .filter { it.isFile && it.name != manifestName && !it.name.endsWith(".map") }
            .map { it.relativeTo(root).invariantSeparatorsPath to it.readBytes() }
            .sortedBy { it.first }
            .toList()
        // The Android app refuses any other path (OfflineWebBuildManifest.isSafeRelativePath), so fail here first.
        val safePath = Regex("^[A-Za-z0-9._-]+(/[A-Za-z0-9._-]+)*$")
        entries.forEach { (path, _) ->
            check(safePath.matches(path) && path.split('/').none { it == "." || it == ".." } && path.length <= 200) {
                "$path can't be kept by the Android app; rename it to letters, digits, '.', '_', '-' and '/'"
            }
        }
        val lines = entries.map { (path, bytes) ->
            """    {"path": "$path", "size": ${bytes.size}, "sha256": "${sha256(bytes)}"}"""
        }
        // The version is a hash of the listing, so it changes exactly when any published file does.
        val version = sha256(lines.joinToString("\n").toByteArray()).take(16)
        root.resolve(manifestName).writeText(
            "{\n  \"version\": \"$version\",\n  \"files\": [\n" + lines.joinToString(",\n") + "\n  ]\n}\n"
        )
    }
}

tasks.named("wasmJsBrowserDistribution") { finalizedBy(writeOfflineManifest) }
