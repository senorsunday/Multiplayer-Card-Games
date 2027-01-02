package com.cardgames.app.network

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.IOException
import java.lang.reflect.Proxy
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.URL
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ExecutorService
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

class BrowserTableFailureTest {
    /** On Android an exception that leaves any thread closes the whole app, in the middle of everybody's game. */
    @Test
    fun aRequestTheTableCannotAnswerDoesNotCloseTheApp() {
        val worker = AtomicReference<Thread>()
        val bridge = Proxy.newProxyInstance(javaClass.classLoader, arrayOf(CardWebHostBridge::class.java)) { _, _, _ ->
            worker.set(Thread.currentThread())
            throw ConcurrentModificationException("the table changed meanwhile")
        } as CardWebHostBridge
        val crash = AtomicReference<Throwable?>()
        val before = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { _, error -> crash.set(error) }
        val server = LocalWebHostServer(indexHtmlProvider = { "page".toByteArray() }, bridge = bridge)
        try {
            val port = CompletableFuture<Int>()
            server.start(
                preferredPort = 0, bindAddress = InetAddress.getByName("127.0.0.1"),
                onStarted = { p, _ -> port.complete(p) }, onError = { port.completeExceptionally(IllegalStateException(it)) }
            )
            val base = "http://127.0.0.1:${port.get(5, TimeUnit.SECONDS)}"
            fun get(path: String) = (URL(base + path).openConnection() as HttpURLConnection).inputStream.bufferedReader().readText()
            assertThrows(IOException::class.java) { get("/api/state") }
            assertEquals("The next request is served as usual", "page", get("/"))
            // A thread ends only after its uncaught exception was handled, so this sees a crash whenever there is one.
            server.stop()
            server.stopWorkers()
            worker.get().join(5_000)
            assertFalse(worker.get().isAlive)
            assertNull(crash.get())
        } finally {
            server.stop()
            Thread.setDefaultUncaughtExceptionHandler(before)
        }
    }

    /** Lets the server's idle threads end now rather than after their keep-alive time. */
    private fun LocalWebHostServer.stopWorkers() =
        (LocalWebHostServer::class.java.getDeclaredField("executor").apply { isAccessible = true }.get(this) as ExecutorService).shutdown()
}
