package com.cardgames.app.network

import org.json.JSONObject
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/**
 * Where the published browser version lives, and where browser players are sent when no copy is kept.
 * GitHub Pages matches the repository name exactly, capitals included, so the lowercase address fails.
 */
const val PUBLISHED_WEB_BUILD_URL = "https://senorsunday.github.io/Multiplayer-Card-Games/"

/** One file of the web build, as listed in the site's `offline-manifest.json`. */
data class OfflineWebBuildFile(val path: String, val size: Long, val sha256: String)

/** The parsed `offline-manifest.json` the `:web` build writes next to its files. */
data class OfflineWebBuildManifest(val version: String, val files: List<OfflineWebBuildFile>) {
    val totalBytes: Long get() = files.sumOf { it.size }

    companion object {
        const val FILE_NAME = "offline-manifest.json"
        const val MAX_FILES = 512
        const val MAX_FILE_BYTES = 48L * 1024 * 1024
        const val MAX_TOTAL_BYTES = 128L * 1024 * 1024
        private val SHA256_HEX = Regex("^[0-9a-f]{64}$")

        /**
         * Parses and checks a manifest. Every path must be a plain relative path inside the site
         * (no `..`, no absolute paths, no backslashes), so a tampered manifest can't write outside
         * the kept copy's folder.
         */
        fun parse(json: String): OfflineWebBuildManifest {
            val root = JSONObject(json)
            val version = root.optString("version", "").trim()
            require(version.isNotEmpty() && version.length <= 64) { "Manifest has no version" }
            val arr = root.optJSONArray("files") ?: throw IllegalArgumentException("Manifest has no files")
            require(arr.length() in 1..MAX_FILES) { "Manifest lists too many files" }
            val seen = HashSet<String>()
            val files = (0 until arr.length()).map { i ->
                val o = arr.getJSONObject(i)
                val path = o.getString("path")
                require(isSafeRelativePath(path)) { "Unsafe path in manifest: $path" }
                require(seen.add(path)) { "Duplicate path in manifest: $path" }
                val size = o.getLong("size")
                require(size in 0..MAX_FILE_BYTES) { "File too large in manifest: $path" }
                val sha = o.getString("sha256").lowercase()
                require(SHA256_HEX.matches(sha)) { "Bad checksum in manifest: $path" }
                OfflineWebBuildFile(path, size, sha)
            }
            require(files.any { it.path == "index.html" }) { "Manifest has no index.html" }
            val manifest = OfflineWebBuildManifest(version, files)
            require(manifest.totalBytes <= MAX_TOTAL_BYTES) { "Web build is too large to keep" }
            return manifest
        }

        fun isSafeRelativePath(path: String): Boolean {
            if (path.isEmpty() || path.length > 200) return false
            if (path.startsWith("/") || path.endsWith("/") || path.contains('\\') || path.contains("//")) return false
            if (path.any { !(it.isLetterOrDigit() && it.code < 128) && it !in "-_./" }) return false
            return path.split('/').none { it == "." || it == ".." || it.isEmpty() }
        }
    }
}

/** A file of the kept copy, ready to stream to a browser. */
class OfflineWebBuildResource(val file: File, val contentType: String) {
    val length: Long get() = file.length()
    fun open(): InputStream = FileInputStream(file)
}

/** What the Wi-Fi Browser Host serves under `/play/`: the kept copy if there is one, otherwise a redirect. */
interface WebBuildSource {
    /**
     * The kept file for [relativePath] in [generation] (the current copy when null), or null when no
     * such copy is kept or the file isn't in it.
     */
    fun resolve(relativePath: String, generation: String? = null): OfflineWebBuildResource?
    /**
     * Resolves and opens [relativePath] in one step, so a copy swapped or erased in between can't
     * turn a found file into a missing one. The caller closes the stream; the open handle keeps
     * streaming the file it opened even if the copy is replaced afterwards.
     */
    fun acquire(relativePath: String, generation: String? = null): java.io.FileInputStream? =
        resolve(relativePath, generation)?.let { r -> runCatching { r.open() as java.io.FileInputStream }.getOrNull() }
    /**
     * The kept copy's generation, or null when the source has none. The Host serves a page and its
     * scripts from one generation (`/play/g<generation>/…`), so a browser never mixes two releases.
     */
    fun currentGeneration(): String? = null
    /** True when a complete copy is kept on this device. */
    fun isKept(): Boolean
    /** The published site browser players are sent to when no copy is kept. */
    val publishedUrl: String get() = PUBLISHED_WEB_BUILD_URL
}

/**
 * Keeps an optional copy of the browser (Kotlin/Wasm) version on the device, so the Wi-Fi Browser Host
 * can serve it to guests without internet. Off by default: nothing is kept until the host opts in, and
 * guests are redirected to [PUBLISHED_WEB_BUILD_URL] instead.
 *
 * Downloads go to a staging folder, every file is checked against the manifest's SHA-256, and the
 * staging folder replaces the kept copy only once it is complete, so a failed or cancelled download
 * never leaves a half-written copy being served.
 *
 * Each kept copy is a numbered generation, and one pointer file names the current one. Activating a
 * new copy only rewrites the pointer, and the previous generation stays until the next download, so
 * a browser that loaded its entry page from it still gets that release's scripts.
 */
class OfflineWebBuildStore(
    baseDir: File,
    private val sourceUrl: String = PUBLISHED_WEB_BUILD_URL,
    private val fetch: (url: String) -> InputStream = ::defaultFetch
) : WebBuildSource {
    private val root = File(baseDir, "offline-web")
    private val gensDir = File(root, "gens")
    private val pointer = File(root, "current.txt")
    /**
     * The last generation number handed out. It lives beside the kept copy, not in it, so deleting
     * the copy doesn't restart the numbers: a page still open on an old `/play/g<n>/` never gets
     * another release's files under its number.
     */
    private val lastGeneration = File(baseDir, "offline-web-generation.txt")
    private val stagingDir = File(root, "staging")
    private val lock = Any()
    /** Taken by the final commit of a download and by [eraseNow], so neither sees the other half-done. */
    private val commitLock = Any()
    /** Bumped by [eraseNow]; a download that started before it must not keep its copy. */
    private val epoch = java.util.concurrent.atomic.AtomicLong(0L)

    override fun isKept(): Boolean = keptManifest() != null

    /** The current generation's number, or null when no copy is kept. */
    override fun currentGeneration(): String? {
        if (!pointer.isFile || pointer.length() > 32) return null
        return runCatching { pointer.readText().trim() }.getOrNull()?.takeIf { isGeneration(it) }
    }

    private fun dirFor(generation: String): File = File(gensDir, generation)

    /** The manifest of the kept copy ([generation], or the current one), or null when none is kept. */
    fun keptManifest(generation: String? = null): OfflineWebBuildManifest? {
        val gen = generation ?: currentGeneration() ?: return null
        if (!isGeneration(gen)) return null
        val f = File(dirFor(gen), OfflineWebBuildManifest.FILE_NAME)
        if (!f.isFile || f.length() > 1024 * 1024) return null
        return runCatching { OfflineWebBuildManifest.parse(f.readText()) }.getOrNull()
    }

    override fun resolve(relativePath: String, generation: String?): OfflineWebBuildResource? {
        val path = relativePath.ifEmpty { "index.html" }.let { if (it.endsWith("/")) it + "index.html" else it }
        if (!OfflineWebBuildManifest.isSafeRelativePath(path)) return null
        val gen = generation ?: currentGeneration() ?: return null
        if (keptManifest(gen) == null) return null
        val genDir = dirFor(gen)
        val file = File(genDir, path)
        // Belt and braces on top of the path check: never serve anything outside the kept copy.
        if (!file.canonicalPath.startsWith(genDir.canonicalPath + File.separator)) return null
        if (!file.isFile) return null
        return OfflineWebBuildResource(file, contentTypeFor(path))
    }

    // Publication (the pointer swap), erasing and deleting all hold commitLock, so a lookup taken under
    // it sees one whole copy. The lock is released before the caller streams the opened file.
    override fun acquire(relativePath: String, generation: String?): java.io.FileInputStream? = synchronized(commitLock) {
        resolve(relativePath, generation)?.let { r -> runCatching { r.open() as java.io.FileInputStream }.getOrNull() }
    }

    /**
     * Downloads the published web build and makes it the kept copy. [onProgress] gets the bytes
     * downloaded so far and the total. [isCancelled] is checked between chunks. Throws on any failure,
     * leaving the previous kept copy (if any) untouched.
     */
    fun download(
        onProgress: (downloaded: Long, total: Long) -> Unit = { _, _ -> },
        isCancelled: () -> Boolean = { false }
    ) {
        val startedAt = epoch.get()
        val cancelled = { isCancelled() || epoch.get() != startedAt }
        synchronized(lock) {
            stagingDir.deleteRecursively()
            if (!stagingDir.mkdirs()) throw IOException("Could not create a folder for the web version")
            try {
                val manifestBytes = fetch(sourceUrl + OfflineWebBuildManifest.FILE_NAME).use { readCapped(it, 1024 * 1024) }
                val manifest = OfflineWebBuildManifest.parse(String(manifestBytes, Charsets.UTF_8))
                val total = manifest.totalBytes
                var done = 0L
                onProgress(0L, total)
                for (entry in manifest.files) {
                    if (cancelled()) throw IOException("Download cancelled")
                    val target = File(stagingDir, entry.path)
                    target.parentFile?.mkdirs()
                    val digest = MessageDigest.getInstance("SHA-256")
                    var written = 0L
                    fetch(sourceUrl + entry.path).use { input ->
                        target.outputStream().use { out ->
                            val buf = ByteArray(64 * 1024)
                            while (true) {
                                if (cancelled()) throw IOException("Download cancelled")
                                val n = input.read(buf)
                                if (n < 0) break
                                written += n
                                if (written > entry.size) throw IOException("${entry.path} is larger than expected")
                                digest.update(buf, 0, n)
                                out.write(buf, 0, n)
                                onProgress(done + written, total)
                            }
                        }
                    }
                    if (written != entry.size) throw IOException("${entry.path} is incomplete")
                    val hex = digest.digest().joinToString("") { "%02x".format(it) }
                    if (hex != entry.sha256) throw IOException("${entry.path} failed its checksum")
                    done += entry.size
                }
                // The last check and the swap hold the commit lock, which eraseNow also takes, so an
                // erase either lands before the check (and stops this copy) or after the swap.
                synchronized(commitLock) {
                    if (cancelled()) throw IOException("Download cancelled")
                    // The manifest goes in last, so a copy only counts as kept once every file is in place.
                    File(stagingDir, OfflineWebBuildManifest.FILE_NAME).writeBytes(manifestBytes)
                    val previous = currentGeneration()
                    val existing = gensDir.listFiles().orEmpty().mapNotNull { it.name.toLongOrNull() }
                    val handedOut = runCatching { lastGeneration.readText().trim().toLong() }.getOrNull()
                    val next = ((existing + listOfNotNull(previous?.toLongOrNull(), handedOut)).maxOrNull() ?: 0L) + 1L
                    if (!isGeneration(next.toString())) throw IOException("Too many web versions kept")
                    // Record the number before using it, so no later copy can reuse it.
                    // Swapped in whole, like the pointer: an interrupted write keeps the old number.
                    val counterTmp = File(lastGeneration.parentFile, "offline-web-generation.tmp")
                    counterTmp.writeText(next.toString())
                    if (!counterTmp.renameTo(lastGeneration)) {
                        counterTmp.delete()
                        throw IOException("Could not record the web version's number")
                    }
                    val nextDir = dirFor(next.toString())
                    gensDir.mkdirs()
                    if (!stagingDir.renameTo(nextDir)) throw IOException("Could not keep the web version")
                    // Activation is the pointer's atomic replacement: until then the previous copy is current.
                    val tmp = File(root, "current.tmp")
                    try {
                        tmp.writeText(next.toString())
                        if (!tmp.renameTo(pointer)) throw IOException("Could not switch to the new web version")
                    } catch (e: IOException) {
                        tmp.delete()
                        nextDir.deleteRecursively()
                        throw e
                    }
                    // Keep the previous generation for browsers still loading it; older ones go.
                    gensDir.listFiles().orEmpty()
                        .filter { it.name != next.toString() && it.name != previous }
                        .forEach { it.deleteRecursively() }
                }
            } finally {
                stagingDir.deleteRecursively()
            }
        }
    }

    /**
     * Deletes the kept copy right away, without waiting for a download in progress: that download
     * is told to stop and can't keep what it fetched. Returns true only when nothing kept is left:
     * no current, previous or half-swapped copy.
     */
    fun eraseNow(): Boolean = synchronized(commitLock) {
        epoch.incrementAndGet()
        root.deleteRecursively()
        // A running download may still be writing its staging folder; it deletes that itself when it
        // stops. Everything else under the root must be gone.
        val left = root.listFiles()?.filter { it.name != stagingDir.name }.orEmpty()
        left.isEmpty() && !pointer.exists()
    }

    /**
     * Deletes the kept copy, so guests are redirected to the published site again. Returns false when
     * some of it is left; the pointer goes first, so a partly deleted copy is never served as kept.
     */
    fun delete(): Boolean = synchronized(lock) {
        synchronized(commitLock) {
            // The pointer goes first, so a partly deleted copy is never served as kept.
            if (pointer.exists() && !pointer.delete()) return@synchronized false
            root.deleteRecursively()
            !root.exists() || root.listFiles().isNullOrEmpty()
        }
    }

    companion object {
        /** A generation number as the pointer and `/play/g<n>/` paths spell it. */
        fun isGeneration(s: String): Boolean = s.length in 1..9 && s.all { it in '0'..'9' }

        fun contentTypeFor(path: String): String = when (path.substringAfterLast('.', "").lowercase()) {
            "html", "htm" -> "text/html; charset=utf-8"
            "js", "mjs" -> "text/javascript; charset=utf-8"
            "wasm" -> "application/wasm"
            "json" -> "application/json; charset=utf-8"
            "css" -> "text/css; charset=utf-8"
            "svg" -> "image/svg+xml"
            "png" -> "image/png"
            "ico" -> "image/x-icon"
            "ttf" -> "font/ttf"
            "otf" -> "font/otf"
            "woff" -> "font/woff"
            "woff2" -> "font/woff2"
            "txt", "md" -> "text/plain; charset=utf-8"
            else -> "application/octet-stream"
        }

        private fun readCapped(input: InputStream, max: Int): ByteArray {
            val out = java.io.ByteArrayOutputStream()
            val buf = ByteArray(16 * 1024)
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                if (out.size() + n > max) throw IOException("Manifest is too large")
                out.write(buf, 0, n)
            }
            return out.toByteArray()
        }

        private fun defaultFetch(url: String): InputStream {
            val conn = URL(url).openConnection() as HttpURLConnection
            conn.connectTimeout = 15_000
            conn.readTimeout = 30_000
            conn.instanceFollowRedirects = true
            conn.setRequestProperty("Cache-Control", "no-cache")
            val code = conn.responseCode
            if (code != 200) {
                conn.disconnect()
                throw IOException("Download failed (HTTP $code) for ${url.substringAfterLast('/')}")
            }
            return conn.inputStream
        }
    }
}

/** What the app shows about the kept copy of the browser version. */
data class OfflineWebBuildStatus(
    val kept: Boolean = false,
    val version: String = "",
    val keptBytes: Long = 0L,
    val downloading: Boolean = false,
    val downloadedBytes: Long = 0L,
    val totalBytes: Long = 0L,
    val error: String? = null
) {
    companion object {
        fun from(manifest: OfflineWebBuildManifest?): OfflineWebBuildStatus =
            if (manifest == null) OfflineWebBuildStatus()
            else OfflineWebBuildStatus(kept = true, version = manifest.version, keptBytes = manifest.totalBytes)
    }
}
