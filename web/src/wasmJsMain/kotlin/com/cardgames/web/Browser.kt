package com.cardgames.web

import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.suspendCancellableCoroutine

/** Thin, typed wrappers over the few browser APIs the web build needs. */
object Browser {
    suspend fun fetchText(url: String): String? = suspendCancellableCoroutine { cont ->
        jsFetchText(url, { text -> cont.resume(text) }, { cont.resume(null) })
    }

    suspend fun fetchBytes(url: String): ByteArray? = suspendCancellableCoroutine { cont ->
        jsFetchBase64(url, { b64 -> cont.resume(decodeStandardBase64(b64)) }, { cont.resume(null) })
    }

    fun storageGet(key: String): String? = jsStorageGet(key)

    fun storageSet(key: String, value: String) = jsStorageSet(key, value)

    fun storageRemove(key: String) = jsStorageRemove(key)

    /** The part of the address after `#`, without the `#`. */
    fun hash(): String = jsHash()

    fun clearHash() = jsClearHash()

    /** Base URL of the site (origin + path to index.html's folder), used to build share links. */
    fun siteBase(): String = jsSiteBase()

    fun language(): String = jsLanguage()

    fun copyToClipboard(text: String) = jsCopy(text)

    /** Opens the system share sheet where the browser has one; returns false otherwise. */
    fun share(title: String, text: String): Boolean = jsShare(title, text)

    fun nowMs(): Long = jsNow().toLong()

    fun isWideScreen(): Boolean = jsInnerWidth() >= 840

    fun log(message: String) = jsLog(message)

    /** Adds a history entry so the browser's Back button returns to the current screen. */
    fun pushHistoryEntry() = jsPushHistory()

    fun replaceHistoryEntry() = jsReplaceHistory()

    fun setDocumentTitle(screenTitle: String?) = jsSetTitle(if (screenTitle == null) SITE_NAME else "$screenTitle · $SITE_NAME")

    /** Keeps `<html lang>` and `dir` in step with the chosen language, so screen readers pick the right voice. */
    fun setDocumentLanguage(tag: String, rtl: Boolean) = jsSetLang(tag, if (rtl) "rtl" else "ltr")

    fun prefersMoreContrast(): Boolean = jsMatches("(prefers-contrast: more)") || jsMatches("(forced-colors: active)")

    fun prefersReducedMotion(): Boolean = jsMatches("(prefers-reduced-motion: reduce)")

    fun openUrl(url: String) = jsOpen(url)

    private const val SITE_NAME = "Multiplayer Card Games"

    fun decodeStandardBase64(text: String): ByteArray = kotlin.io.encoding.Base64.Default.decode(text)

    fun encodeStandardBase64(bytes: ByteArray): String = kotlin.io.encoding.Base64.Default.encode(bytes)
}

@JsFun(
    """(url, ok, fail) => { fetch(url).then(r => r.ok ? r.text() : Promise.reject(r.status)).then(t => ok(t)).catch(() => fail()); }"""
)
private external fun jsFetchText(url: String, ok: (String) -> Unit, fail: () -> Unit)

@JsFun(
    """(url, ok, fail) => {
        fetch(url).then(r => r.ok ? r.arrayBuffer() : Promise.reject(r.status)).then(buf => {
            const bytes = new Uint8Array(buf); let s = '';
            for (let i = 0; i < bytes.length; i += 0x8000) s += String.fromCharCode.apply(null, bytes.subarray(i, i + 0x8000));
            ok(btoa(s));
        }).catch(() => fail());
    }"""
)
private external fun jsFetchBase64(url: String, ok: (String) -> Unit, fail: () -> Unit)

@JsFun("(k) => { try { return localStorage.getItem(k); } catch (e) { return null; } }")
private external fun jsStorageGet(key: String): String?

@JsFun("(k, v) => { try { localStorage.setItem(k, v); } catch (e) {} }")
private external fun jsStorageSet(key: String, value: String)

@JsFun("(k) => { try { localStorage.removeItem(k); } catch (e) {} }")
private external fun jsStorageRemove(key: String)

@JsFun("() => decodeURIComponent((location.hash || '').replace(/^#/, ''))")
private external fun jsHash(): String

@JsFun("() => { history.replaceState(null, '', location.pathname + location.search); }")
private external fun jsClearHash()

@JsFun("() => location.origin + location.pathname.replace(/[^/]*$/, '')")
private external fun jsSiteBase(): String

@JsFun("() => (navigator.language || 'en')")
private external fun jsLanguage(): String

@JsFun("(t) => { try { navigator.clipboard.writeText(t); } catch (e) {} }")
private external fun jsCopy(text: String)

@JsFun("(title, text) => { if (!navigator.share) return false; navigator.share({ title: title, text: text }).catch(() => {}); return true; }")
private external fun jsShare(title: String, text: String): Boolean

@JsFun("() => Date.now()")
private external fun jsNow(): Double

@JsFun("() => window.innerWidth")
private external fun jsInnerWidth(): Int

@JsFun("(m) => console.log('[mcg] ' + m)")
private external fun jsLog(message: String)

@JsFun("() => { history.pushState({ mcg: Date.now() }, ''); }")
private external fun jsPushHistory()

@JsFun("() => { history.replaceState({ mcg: Date.now() }, ''); }")
private external fun jsReplaceHistory()

@JsFun("(t) => { document.title = t; }")
private external fun jsSetTitle(title: String)

@JsFun("(tag, dir) => { document.documentElement.lang = tag; document.documentElement.dir = dir; }")
private external fun jsSetLang(tag: String, dir: String)

@JsFun("(q) => !!(window.matchMedia && window.matchMedia(q).matches)")
private external fun jsMatches(query: String): Boolean

@JsFun("(u) => { window.open(u, '_blank', 'noopener'); }")
private external fun jsOpen(url: String)
