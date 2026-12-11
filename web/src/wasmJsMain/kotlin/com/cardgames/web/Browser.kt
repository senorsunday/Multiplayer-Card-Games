package com.cardgames.web

import androidx.compose.ui.unit.dp
import com.cardgames.app.ui.FoldBounds
import com.cardgames.app.ui.FoldInfo
import com.cardgames.app.ui.FoldPosture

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

    /** Adds a history entry, numbered [seq], so the browser's Back button returns to the current screen. */
    fun pushHistoryEntry(seq: Int) = jsPushHistory(seq)

    /** Renumbers the current history entry as [seq] without adding one. */
    fun replaceHistoryEntry(seq: Int) = jsReplaceHistory(seq)

    /** The browser's own Back, so in-app Back keeps the browser's history in step. */
    fun historyBack() = jsHistoryBack()

    fun setDocumentTitle(screenTitle: String?) = jsSetTitle(if (screenTitle == null) SITE_NAME else "$screenTitle · $SITE_NAME")

    /** Keeps `<html lang>` and `dir` in step with the chosen language, so screen readers pick the right voice. */
    fun setDocumentLanguage(tag: String, rtl: Boolean) = jsSetLang(tag, if (rtl) "rtl" else "ltr")

    fun prefersMoreContrast(): Boolean = jsMatches("(prefers-contrast: more)") || jsMatches("(forced-colors: active)")

    fun prefersReducedMotion(): Boolean = jsMatches("(prefers-reduced-motion: reduce)")

    fun openUrl(url: String) = jsOpen(url)

    /**
     * The fold of a dual-screen or foldable device, from the Viewport Segments and Device Posture APIs
     * where the browser has them (Chromium-based browsers on foldables). Other browsers report no fold.
     */
    fun foldInfo(): FoldInfo {
        val raw = jsFoldSegments() ?: return FoldInfo.NONE
        val n = raw.split(',').mapNotNull { it.toDoubleOrNull() }
        if (n.size != 9) return FoldInfo.NONE
        val (l, t, r, b) = n
        val vertical = n[4] > 0.5
        val folded = n[8] > 0.5
        val bounds = FoldBounds(l.toFloat().dp, t.toFloat().dp, r.toFloat().dp, b.toFloat().dp, isVertical = vertical, separating = folded || r - l > 0.5 || b - t > 0.5)
        val posture = when {
            !folded -> FoldPosture.FLAT
            vertical -> FoldPosture.BOOK
            else -> FoldPosture.TABLETOP
        }
        return FoldInfo(posture, bounds)
    }

    /** Calls [onChange] when the window is resized or the device is folded or unfolded. */
    fun onLayoutChange(onChange: () -> Unit) = jsOnLayoutChange(onChange)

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

// A malformed escape such as "#turn=%" would throw URIError; treat it as no fragment instead.
@JsFun("() => { try { return decodeURIComponent((location.hash || '').replace(/^#/, '')); } catch (e) { return ''; } }")
private external fun jsHash(): String

@JsFun("() => { history.replaceState(history.state, '', location.pathname + location.search); }")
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

@JsFun("(seq) => { history.pushState({ mcg: seq }, ''); }")
private external fun jsPushHistory(seq: Int)

@JsFun("(seq) => { history.replaceState({ mcg: seq }, ''); }")
private external fun jsReplaceHistory(seq: Int)

@JsFun("() => { history.back(); }")
private external fun jsHistoryBack()

@JsFun("(t) => { document.title = t; }")
private external fun jsSetTitle(title: String)

@JsFun("(tag, dir) => { document.documentElement.lang = tag; document.documentElement.dir = dir; }")
private external fun jsSetLang(tag: String, dir: String)

@JsFun("(q) => !!(window.matchMedia && window.matchMedia(q).matches)")
private external fun jsMatches(query: String): Boolean

@JsFun("(u) => { window.open(u, '_blank', 'noopener'); }")
private external fun jsOpen(url: String)

// "left,top,right,bottom,isVertical,0,0,0,folded" of the gap between two viewport segments, in CSS px.
@JsFun("""() => {
    try {
        const segs = window.viewport && window.viewport.segments;
        if (!segs || segs.length !== 2) return null;
        const [a, b] = segs;
        const sideBySide = Math.abs(a.top - b.top) < 1;
        const folded = !!(navigator.devicePosture && navigator.devicePosture.type === 'folded');
        const r = sideBySide ? [a.right, a.top, b.left, a.bottom, 1] : [a.left, a.bottom, a.right, b.top, 0];
        return r.concat([0, 0, 0, folded ? 1 : 0]).join(',');
    } catch (e) { return null; }
}""")
private external fun jsFoldSegments(): String?

@JsFun("""(cb) => {
    window.addEventListener('resize', () => cb());
    if (navigator.devicePosture) navigator.devicePosture.addEventListener('change', () => cb());
}""")
private external fun jsOnLayoutChange(cb: () -> Unit)
