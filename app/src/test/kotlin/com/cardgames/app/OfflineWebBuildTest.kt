package com.cardgames.app

import com.cardgames.app.network.CardWebActionResult
import com.cardgames.app.network.CardWebHostBridge
import com.cardgames.app.network.CardWebJoinResult
import com.cardgames.app.network.CardWebLobbySnapshot
import com.cardgames.app.network.LocalWebHostServer
import com.cardgames.app.network.OfflineWebBuildManifest
import com.cardgames.app.network.OfflineWebBuildStore
import com.cardgames.app.network.PUBLISHED_WEB_BUILD_URL
import com.cardgames.app.network.WebBuildSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.URL
import java.nio.file.Files
import java.security.MessageDigest
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

class OfflineWebBuildTest {

    private val source = "https://example.test/site/"

    private fun sha256(bytes: ByteArray) =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    /** A fake published site: file contents by path, plus a manifest that lists them. */
    private fun site(files: Map<String, ByteArray>, version: String = "v1", lie: Set<String> = emptySet()): Map<String, ByteArray> {
        val entries = files.entries.joinToString(",") { (path, bytes) ->
            val hash = if (path in lie) sha256("other".toByteArray()) else sha256(bytes)
            """{"path":"$path","size":${bytes.size},"sha256":"$hash"}"""
        }
        val manifest = """{"version":"$version","files":[$entries]}""".toByteArray()
        return files + (OfflineWebBuildManifest.FILE_NAME to manifest)
    }

    private fun storeFor(dir: java.io.File, siteFiles: () -> Map<String, ByteArray>) =
        OfflineWebBuildStore(dir, sourceUrl = source) { url ->
            val bytes = siteFiles()[url.removePrefix(source)] ?: throw IOException("404 $url")
            ByteArrayInputStream(bytes)
        }

    @Test
    fun manifestRejectsPathsThatEscapeTheSite() {
        for (bad in listOf("../x", "/etc/passwd", "a/../../b", "a\\b", "a//b", "./a", "a/", "", "dir/ü.js")) {
            assertFalse("'$bad' must be unsafe", OfflineWebBuildManifest.isSafeRelativePath(bad))
        }
        for (good in listOf("index.html", "join/index.html", "composeResources/app.generated.resources/font/x.ttf", "8f1c-a_b.wasm")) {
            assertTrue("'$good' must be safe", OfflineWebBuildManifest.isSafeRelativePath(good))
        }
        val hash = "0".repeat(64)
        try {
            OfflineWebBuildManifest.parse("""{"version":"v","files":[{"path":"index.html","size":1,"sha256":"$hash"},{"path":"../evil","size":1,"sha256":"$hash"}]}""")
            fail("a manifest with an escaping path must be rejected")
        } catch (_: IllegalArgumentException) {
        }
    }

    @Test
    fun downloadKeepsAVerifiedCopyAndAFailedUpdateLeavesItInPlace() {
        val dir = Files.createTempDirectory("mcg_offline_web").toFile()
        try {
            var files = site(mapOf("index.html" to "<html>v1</html>".toByteArray(), "app.wasm" to byteArrayOf(0, 97, 115, 109)))
            val store = storeFor(dir) { files }
            assertFalse(store.isKept())
            assertNull(store.resolve("index.html"))

            var lastProgress = 0L to 0L
            store.download(onProgress = { d, t -> lastProgress = d to t })
            assertTrue(store.isKept())
            assertEquals("v1", store.keptManifest()?.version)
            assertEquals(lastProgress.second, lastProgress.first)
            assertEquals("<html>v1</html>", store.resolve("")!!.file.readText())
            assertEquals("application/wasm", store.resolve("app.wasm")!!.contentType)
            assertNull(store.resolve("../ui_prefs.json"))
            assertNull(store.resolve("missing.js"))

            // A newer build whose file fails its checksum must not replace the working copy.
            files = site(mapOf("index.html" to "<html>v2</html>".toByteArray()), version = "v2", lie = setOf("index.html"))
            try {
                store.download()
                fail("a checksum mismatch must fail the download")
            } catch (_: IOException) {
            }
            assertEquals("v1", store.keptManifest()?.version)
            assertEquals("<html>v1</html>", store.resolve("index.html")!!.file.readText())

            store.delete()
            assertFalse(store.isKept())
        } finally {
            dir.deleteRecursively()
        }
    }

    private fun startServer(webBuildSource: WebBuildSource?): Pair<LocalWebHostServer, Int> {
        val server = LocalWebHostServer(
            indexHtmlProvider = { "<html>light</html>".toByteArray() },
            bridge = object : CardWebHostBridge {
                override fun currentStateVersion() = 1L
                override fun currentLobbySnapshot() = CardWebLobbySnapshot("Host", "Game", "p", "", emptyList())
                override fun currentTableSnapshotForSeat(seatIndex: Int) = null
                override fun joinBrowserPlayer(displayName: String, existingToken: String?) = CardWebJoinResult(false)
                override fun resolveSeatForToken(token: String): Pair<Int, String>? = null
                override fun submitBrowserPlayCards(token: String, cardIds: List<Int>) = CardWebActionResult(false)
                override fun submitBrowserAction(token: String, actionId: String) = CardWebActionResult(false)
            },
            webBuildSource = webBuildSource
        )
        val latch = CountDownLatch(1)
        val portRef = java.util.concurrent.atomic.AtomicInteger(-1)
        val startError = java.util.concurrent.atomic.AtomicReference<String?>(null)
        server.start(
            preferredPort = 0,
            bindAddress = InetAddress.getByName("127.0.0.1"),
            onStarted = { p, _ ->
                portRef.set(p)
                latch.countDown()
            },
            onError = { err ->
                startError.set(err)
                latch.countDown()
            }
        )
        // A failed or late start must not leave a loopback server behind.
        if (!latch.await(5, TimeUnit.SECONDS) || startError.get() != null || portRef.get() < 0) {
            server.stop()
            throw AssertionError("Web host did not start: ${startError.get() ?: "timed out"}")
        }
        return server to portRef.get()
    }

    private fun get(port: Int, path: String): HttpURLConnection =
        (URL("http://127.0.0.1:$port$path").openConnection() as HttpURLConnection).apply {
            instanceFollowRedirects = false
            connectTimeout = 3000
            readTimeout = 5000
        }

    @Test
    fun hostSendsGuestsToThePublishedSiteWhenNoCopyIsKept() {
        val dir = Files.createTempDirectory("mcg_offline_web").toFile()
        try {
            val store = storeFor(dir) { emptyMap() }
            val (server, port) = startServer(store)
            try {
                get(port, "/play/join/?c=ABC123").let {
                    assertEquals(302, it.responseCode)
                    assertEquals(PUBLISHED_WEB_BUILD_URL + "join/?c=ABC123", it.getHeaderField("Location"))
                }
                get(port, "/play/").let {
                    assertEquals(302, it.responseCode)
                    assertEquals(PUBLISHED_WEB_BUILD_URL, it.getHeaderField("Location"))
                }
                get(port, "/play").let {
                    assertEquals(301, it.responseCode)
                    assertEquals("/play/", it.getHeaderField("Location"))
                }
                assertEquals(404, get(port, "/play/%2e%2e/secret").responseCode)
                // The lightweight page at "/" is unchanged.
                assertEquals(200, get(port, "/").responseCode)
            } finally {
                server.stop()
            }
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun hostServesTheKeptCopyWithNoInternet() {
        val dir = Files.createTempDirectory("mcg_offline_web").toFile()
        try {
            val files = site(mapOf("index.html" to "<html>full</html>".toByteArray(), "cardgames.wasm" to ByteArray(200_000) { it.toByte() }))
            val store = storeFor(dir) { files }
            store.download()
            val (server, port) = startServer(store)
            try {
                // The entry page is pinned to the kept copy's generation; the query comes along.
                get(port, "/play/join/?c=ABC").let {
                    assertEquals(302, it.responseCode)
                    assertEquals("/play/g1/join/?c=ABC", it.getHeaderField("Location"))
                }
                get(port, "/play/g1/").let {
                    assertEquals(200, it.responseCode)
                    assertTrue(it.contentType.startsWith("text/html"))
                    assertEquals("<html>full</html>", it.inputStream.readBytes().decodeToString())
                }
                get(port, "/play/g1/cardgames.wasm").let {
                    assertEquals(200, it.responseCode)
                    assertEquals("application/wasm", it.contentType)
                    assertEquals(200_000, it.inputStream.readBytes().size)
                }
                assertEquals(404, get(port, "/play/g1/nope.js").responseCode)
                assertNotNull(store.keptManifest())
            } finally {
                server.stop()
            }
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun aPageLoadedBeforeAnUpdateKeepsGettingItsOwnReleasesScripts() {
        val dir = Files.createTempDirectory("mcg_offline_web_gen").toFile()
        try {
            var files = site(mapOf("index.html" to "<html>1</html>".toByteArray(), "cardgames.js" to "one".toByteArray()), version = "v1")
            val store = storeFor(dir) { files }
            store.download()
            val (server, port) = startServer(store)
            try {
                assertEquals("/play/g1/", get(port, "/play/").getHeaderField("Location"))
                // An update lands while a browser is between its entry page and its scripts.
                files = site(mapOf("index.html" to "<html>2</html>".toByteArray(), "cardgames.js" to "two".toByteArray()), version = "v2")
                store.download()
                assertEquals("the old page still gets its own script", "one", get(port, "/play/g1/cardgames.js").inputStream.readBytes().decodeToString())
                assertEquals("/play/g2/", get(port, "/play/").getHeaderField("Location"))
                assertEquals("two", get(port, "/play/g2/cardgames.js").inputStream.readBytes().decodeToString())
                // Two updates on, the first release is gone: its page starts again on the current one,
                // but its scripts are refused rather than mixed with another release's page.
                files = site(mapOf("index.html" to "<html>3</html>".toByteArray(), "cardgames.js" to "three".toByteArray()), version = "v3")
                store.download()
                get(port, "/play/g1/").let {
                    assertEquals(302, it.responseCode)
                    assertEquals("/play/", it.getHeaderField("Location"))
                }
                assertEquals(410, get(port, "/play/g1/cardgames.js").responseCode)
                assertEquals("two", get(port, "/play/g2/cardgames.js").inputStream.readBytes().decodeToString())
            } finally {
                server.stop()
            }
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun aDeletedCopysGenerationNumberIsNeverHandedOutAgain() {
        val dir = Files.createTempDirectory("mcg_offline_web_regen").toFile()
        try {
            var files = site(mapOf("index.html" to "<html>A</html>".toByteArray(), "cardgames.js" to "A".toByteArray()), version = "vA")
            val store = storeFor(dir) { files }
            store.download()
            assertEquals("1", store.currentGeneration())
            assertTrue(store.delete())
            files = site(mapOf("index.html" to "<html>B</html>".toByteArray(), "cardgames.js" to "B".toByteArray()), version = "vB")
            // A new store over the same folder, as after an app restart.
            val again = storeFor(dir) { files }
            again.download()
            assertEquals("2", again.currentGeneration())
            val (server, port) = startServer(again)
            try {
                assertEquals("a page of the deleted release doesn't get B's script", 410, get(port, "/play/g1/cardgames.js").responseCode)
                assertEquals("B", get(port, "/play/g2/cardgames.js").inputStream.readBytes().decodeToString())
            } finally {
                server.stop()
            }
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun eraseDuringADownloadLeavesNothingKept() {
        val dir = Files.createTempDirectory("mcg_offline_web_erase").toFile()
        val v1 = site(mapOf("index.html" to "<html>1</html>".toByteArray()), version = "v1")
        val v2 = site(mapOf("index.html" to "<html>2</html>".toByteArray(), "b.js" to "b".toByteArray()), version = "v2")
        var files = v1
        val fetching = CountDownLatch(1)
        val release = CountDownLatch(1)
        val store = OfflineWebBuildStore(dir, sourceUrl = source) { url ->
            val path = url.removePrefix(source)
            if (files === v2 && path == "b.js") {
                fetching.countDown()
                release.await(5, TimeUnit.SECONDS)
            }
            ByteArrayInputStream(files[path] ?: throw IOException("404 $url"))
        }
        try {
            store.download()
            assertNotNull(store.keptManifest())
            files = v2
            var failure: Throwable? = null
            val worker = Thread { try { store.download() } catch (e: Throwable) { failure = e } }
            worker.start()
            assertTrue(fetching.await(5, TimeUnit.SECONDS))
            // Erase lands while the update is mid-file: nothing kept is left, and the update can't keep its copy.
            assertTrue(store.eraseNow())
            assertNull(store.keptManifest())
            release.countDown()
            worker.join(5_000)
            assertTrue(failure is IOException)
            assertNull(store.keptManifest())
            // Only the generation counter stays, so a later copy never reuses a number.
            assertTrue(dir.listFiles().orEmpty().filter { it.name != "offline-web-generation.txt" }
                .all { it.isDirectory && it.listFiles().isNullOrEmpty() })
        } finally {
            release.countDown()
            dir.deleteRecursively()
        }
    }

    @Test
    fun onOffOnWhileTheFirstDownloadRunsEndsWithOneVisibleDownload() {
        val dir = Files.createTempDirectory("mcg_offline_web_vm").toFile()
        val files = site(mapOf("index.html" to "<html>v1</html>".toByteArray()))
        val firstEntered = CountDownLatch(1)
        val releaseFirst = CountDownLatch(1)
        var indexFetches = 0
        val store = OfflineWebBuildStore(dir, sourceUrl = source) { url ->
            val path = url.removePrefix(source)
            if (path == "index.html" && synchronized(this) { ++indexFetches } == 1) {
                firstEntered.countDown()
                releaseFirst.await(5, TimeUnit.SECONDS)
            }
            ByteArrayInputStream(files[path] ?: throw IOException("404 $url"))
        }
        val repo = com.cardgames.app.data.LocalPersistenceRepository(Files.createTempDirectory("mcg_vm").toFile())
        val vm = AppViewModel(repository = repo, offlineWebBuildStore = store)
        try {
            vm.setKeepOfflineWebBuild(true)
            assertTrue(firstEntered.await(5, TimeUnit.SECONDS))
            vm.setKeepOfflineWebBuild(false)
            vm.setKeepOfflineWebBuild(true)
            assertTrue("The second On shows its download", vm.uiState.value.offlineWebBuild.downloading)
            releaseFirst.countDown()
            val deadline = System.currentTimeMillis() + 10_000
            while (vm.uiState.value.offlineWebBuild.downloading && System.currentTimeMillis() < deadline) Thread.sleep(20)
            assertFalse(vm.uiState.value.offlineWebBuild.downloading)
            assertTrue("The last switch position (On) wins", store.isKept())
            assertTrue(vm.uiState.value.offlineWebBuild.kept)
            assertEquals("Only one more download ran", 2, indexFetches)
        } finally {
            releaseFirst.countDown()
            dir.deleteRecursively()
        }
    }
}
