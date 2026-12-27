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

    fun storageSet(key: String, value: String) {
        storageTrySet(key, value)
    }

    /**
     * Stores [value]; false when the browser refuses (private mode, storage full or blocked). When it is
     * full, the oldest Deal replays make room.
     */
    fun storageTrySet(key: String, value: String): Boolean =
        jsStorageSet(key, value) || (PlayRecords.makeRoom(key.length + value.length) && jsStorageSet(key, value))

    fun storageRemove(key: String) {
        jsStorageRemove(key)
    }

    fun storageKeys(): List<String> = jsStorageKeys().split('\n').filter { it.isNotEmpty() }

    /** Removes [key]; false when the browser refuses. */
    fun storageTryRemove(key: String): Boolean = jsStorageRemove(key)

    /** The part of the address after `#`, without the `#`. */
    fun hash(): String = jsHash()

    fun clearHash() = jsClearHash()

    /** Base URL of the site (origin + path to index.html's folder), used to build share links. */
    fun siteBase(): String = jsSiteBase()

    fun language(): String = jsLanguage()

    /**
     * Copies [text], then reports whether it worked. Uses the Clipboard API where the page is a
     * secure context, and the older copy command otherwise (a Wi-Fi host serves plain HTTP).
     */
    fun copyToClipboard(text: String, done: (Boolean) -> Unit = {}) = jsCopy(text) { ok -> done(ok) }

    /**
     * True where the page has no Clipboard API because it came over plain HTTP. Compose hides Copy from
     * its menus there, so this also puts a stand-in in place that copies the older way.
     */
    fun installClipboardStandIn(): Boolean = jsInstallClipboardStandIn { text -> copyToClipboard(text) }

    /**
     * Keeps letters in the order they were typed. Call it once, before the first text field.
     *
     * Compose reads keys through a hidden page element, which holds the field's text, and handles them at the
     * next frame. When it writes an older text back meanwhile (Compose 1.13.0, and still in 1.14.0-alpha01), the
     * letter that waits is gone from the element. The next one is then put in front of it: "Teas Hold'emx". So
     * while a key waits, the element keeps what the browser typed into it.
     */
    fun keepTypedOrder() = jsKeepTypedOrder()

    /** How [shareOrCopy] ended. */
    enum class ShareResult { SHARED, COPIED, CANCELLED, FAILED }

    /**
     * Opens the share sheet, or copies [text] where there is none. [done] reports how it ended, once
     * the share sheet closes: cancelling Share is [ShareResult.CANCELLED] (nothing is copied), and a
     * share that fails falls back to copying.
     */
    fun shareOrCopy(title: String, text: String, done: (ShareResult) -> Unit) {
        jsShare(title, text) { outcome ->
            when (outcome) {
                SHARE_DONE -> done(ShareResult.SHARED)
                SHARE_CANCELLED -> done(ShareResult.CANCELLED)
                else -> copyToClipboard(text) { ok -> done(if (ok) ShareResult.COPIED else ShareResult.FAILED) }
            }
        }
    }

    private const val SHARE_DONE = 1
    private const val SHARE_CANCELLED = 2

    fun nowMs(): Long = jsNow().toLong()

    fun isWideScreen(): Boolean = jsInnerWidth() >= 840

    fun log(message: String) = jsLog(message)

    /** Adds a history entry, numbered [seq], so the browser's Back button returns to the current screen. */
    fun pushHistoryEntry(seq: Int) = jsPushHistory(seq)

    /** Renumbers the current history entry as [seq] without adding one. */
    fun replaceHistoryEntry(seq: Int) = jsReplaceHistory(seq)

    /** Moves through the browser's own history, so in-app Back keeps it in step. */
    fun moveInHistory(steps: Int) = jsHistoryGo(steps)

    /**
     * Keeps the table of [matchId] for this tab until [releaseTable] or until the page is gone, however it
     * went. [onResult] hears false when another tab has it. A browser without locks says true.
     */
    fun holdTable(matchId: String, onResult: (Boolean) -> Unit = {}) = jsHoldTable("mcg.table.$matchId") { onResult(it) }

    fun releaseTable(matchId: String) = jsReleaseTable("mcg.table.$matchId")

    fun setDocumentTitle(screenTitle: String?) {
        documentTitle = if (screenTitle == null) SITE_NAME else "$screenTitle · $SITE_NAME"
        showTitle()
    }

    /** Something the Player should see in the list of tabs or windows, ahead of the page's own title. */
    var titleNotice: String? = null
        set(value) {
            field = value
            showTitle()
        }

    private var documentTitle = SITE_NAME
    private fun showTitle() = jsSetTitle(titleNotice?.let { "$it · $documentTitle" } ?: documentTitle)

    /** True while none of the page can be seen, when browsers also stop drawing it. */
    fun isHidden(): Boolean = jsIsHidden()

    /**
     * True while the Player is at something else, even with the page in view. The desktop apps' page always
     * counts as visible, so there only the keyboard's focus tells.
     */
    fun isInBackground(): Boolean = jsIsHidden() || !jsHasFocus()

    /** Keeps `<html lang>` and `dir` in step with the chosen language, so screen readers pick the right voice. */
    fun setDocumentLanguage(tag: String, rtl: Boolean) = jsSetLang(tag, if (rtl) "rtl" else "ltr")

    fun prefersMoreContrast(): Boolean = jsMatches("(prefers-contrast: more)") || jsMatches("(forced-colors: active)")

    fun prefersReducedMotion(): Boolean = jsMatches("(prefers-reduced-motion: reduce)")

    fun openUrl(url: String) = jsOpen(url)

    /** Puts [fragment] after `#` in the address, so a reload comes back to it. */
    fun setHash(fragment: String) = jsSetHash(fragment)

    /** Keeps the screen on, where the browser can: a TV mustn't dim, and a sleeping phone drops its table. */
    fun keepAwake(on: Boolean) = jsKeepAwake(on)

    /** While [on], the browser asks before the page is closed or reloaded. The desktop app asks in its own window. */
    fun warnBeforeLeaving(on: Boolean) = jsWarnBeforeLeaving(on)

    fun canGoFullScreen(): Boolean = jsCanFullScreen()

    fun toggleFullScreen() = jsToggleFullScreen()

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
        // The gap's thickness is across the hinge: its width for a vertical hinge, its height for a
        // horizontal one. Touching flat segments have none, so they don't separate.
        val thickness = if (vertical) r - l else b - t
        val bounds = FoldBounds(l.toFloat().dp, t.toFloat().dp, r.toFloat().dp, b.toFloat().dp, isVertical = vertical, separating = folded || thickness > 0.5)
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

// Startup waits on these fetches, so each has a deadline that also aborts a stalled body: on a
// timeout the app opens with its built-in fallbacks instead of staying on the loading screen.
@JsFun(
    """(url, ok, fail) => { fetch(url, { signal: AbortSignal.timeout ? AbortSignal.timeout(10000) : undefined }).then(r => r.ok ? r.text() : Promise.reject(r.status)).then(t => ok(t)).catch(() => fail()); }"""
)
private external fun jsFetchText(url: String, ok: (String) -> Unit, fail: () -> Unit)

@JsFun(
    """(url, ok, fail) => {
        fetch(url, { signal: AbortSignal.timeout ? AbortSignal.timeout(10000) : undefined }).then(r => r.ok ? r.arrayBuffer() : Promise.reject(r.status)).then(buf => {
            const bytes = new Uint8Array(buf); let s = '';
            for (let i = 0; i < bytes.length; i += 0x8000) s += String.fromCharCode.apply(null, bytes.subarray(i, i + 0x8000));
            ok(btoa(s));
        }).catch(() => fail());
    }"""
)
private external fun jsFetchBase64(url: String, ok: (String) -> Unit, fail: () -> Unit)

@JsFun("(k) => { try { return localStorage.getItem(k); } catch (e) { return null; } }")
private external fun jsStorageGet(key: String): String?

@JsFun("() => { try { return Object.keys(localStorage).join('\\n'); } catch (e) { return ''; } }")
private external fun jsStorageKeys(): String

@JsFun("(k, v) => { try { localStorage.setItem(k, v); return true; } catch (e) { return false; } }")
private external fun jsStorageSet(key: String, value: String): Boolean

@JsFun("(k) => { try { localStorage.removeItem(k); return true; } catch (e) { return false; } }")
private external fun jsStorageRemove(key: String): Boolean

// A malformed escape such as "#turn=%" would throw URIError; treat it as no fragment instead.
@JsFun("() => { try { return decodeURIComponent((location.hash || '').replace(/^#/, '')); } catch (e) { return ''; } }")
private external fun jsHash(): String

@JsFun("() => { history.replaceState(history.state, '', location.pathname + location.search); }")
private external fun jsClearHash()

@JsFun("() => location.origin + location.pathname.replace(/[^/]*$/, '')")
private external fun jsSiteBase(): String

@JsFun("() => (navigator.language || 'en')")
private external fun jsLanguage(): String

@JsFun(
    """(t, done) => {
        const fallback = () => {
            try {
                // Copying this way moves the focus, so give it back to the field or text that had it.
                let had = document.activeElement;
                while (had && had.shadowRoot && had.shadowRoot.activeElement) had = had.shadowRoot.activeElement;
                const area = document.createElement('textarea');
                area.value = t; area.setAttribute('readonly', ''); area.style.position = 'fixed'; area.style.opacity = '0';
                document.body.appendChild(area); area.select();
                const ok = document.execCommand('copy');
                document.body.removeChild(area);
                if (had && had.focus) had.focus({ preventScroll: true });
                done(!!ok);
            } catch (e) { done(false); }
        };
        try {
            if (window.isSecureContext && navigator.clipboard && navigator.clipboard.writeText) {
                navigator.clipboard.writeText(t).then(() => done(true), fallback);
            } else fallback();
        } catch (e) { fallback(); }
    }"""
)
private external fun jsCopy(text: String, done: (Boolean) -> Unit)

@JsFun("""(copy) => {
    if (navigator.clipboard) return false;
    try {
        Object.defineProperty(navigator, 'clipboard', { configurable: true, value: { writeText: (t) => { copy(t); return Promise.resolve(); } } });
        return true;
    } catch (e) { return false; }
}""")
private external fun jsInstallClipboardStandIn(copy: (String) -> Unit): Boolean

@JsFun("""() => {
    // The keys that wait for the next frame, for each of Compose's elements.
    const waiting = new WeakMap();
    const text = Object.getOwnPropertyDescriptor(Node.prototype, 'textContent');
    const guard = (event) => {
        const field = event.composedPath()[0];
        if (!field.classList || !field.classList.contains('compose-backing-field') || waiting.has(field)) return;
        waiting.set(field, 0);
        // Compose listened first, so at the next frame it handles the key before this stops waiting.
        const wait = () => {
            waiting.set(field, waiting.get(field) + 1);
            requestAnimationFrame(() => waiting.set(field, waiting.get(field) - 1));
        };
        field.addEventListener('keydown', wait);
        field.addEventListener('beforeinput', wait);
        Object.defineProperty(field, 'textContent', {
            configurable: true,
            get() { return text.get.call(field); },
            set(value) { if (!waiting.get(field)) text.set.call(field, value); }
        });
    };
    window.addEventListener('keydown', guard, true);
    window.addEventListener('beforeinput', guard, true);
    // The caret belongs to the text, so it stays too. A place that the text doesn't have is an error, after
    // which Compose reads no more keys: the text may just have become shorter, or only a line break is left.
    const select = Selection.prototype.setBaseAndExtent;
    Selection.prototype.setBaseAndExtent = function (anchor, start, focus, end) {
        const field = [anchor, anchor && anchor.parentNode].find((node) => waiting.has(node));
        if (!field) return select.call(this, anchor, start, focus, end);
        if (waiting.get(field)) return;
        const typed = [...field.childNodes].find((node) => node.nodeType === Node.TEXT_NODE);
        const last = typed ? typed.length : 0;
        select.call(this, typed || field, Math.min(start, last), typed || field, Math.min(end, last));
    };
}""")
private external fun jsKeepTypedOrder()

// 1 shared, 2 cancelled by the user, 0 no share sheet or it failed.
@JsFun("""(title, text, done) => {
    if (!navigator.share) { done(0); return; }
    try {
        navigator.share({ title: title, text: text }).then(
            () => done(1),
            (e) => done(e && e.name === 'AbortError' ? 2 : 0)
        );
    } catch (e) { done(0); }
}""")
private external fun jsShare(title: String, text: String, done: (Int) -> Unit)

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

@JsFun("(steps) => { history.go(steps); }")
private external fun jsHistoryGo(steps: Int)

/** The browser drops a page's locks when the page goes, so a crashed tab doesn't keep its table. */
@JsFun("""(name, done) => {
  const held = window.mcgTables = window.mcgTables || new Map();
  if (!navigator.locks || held.has(name)) { done(true); return; }
  let answered = false;
  const answer = (ours) => { if (!answered) { answered = true; done(ours); } };
  navigator.locks.request(name, { ifAvailable: true }, (lock) => {
    const kept = lock && new Promise((free) => held.set(name, free));
    answer(!!lock);
    return kept;
  }).catch(() => answer(true));
}""")
private external fun jsHoldTable(name: String, done: (Boolean) -> Unit)

@JsFun("""(name) => {
  const free = window.mcgTables && window.mcgTables.get(name);
  if (free) { window.mcgTables.delete(name); free(); }
}""")
private external fun jsReleaseTable(name: String)

@JsFun("() => document.visibilityState === 'hidden'")
private external fun jsIsHidden(): Boolean

@JsFun("() => document.hasFocus()")
private external fun jsHasFocus(): Boolean

@JsFun("(t) => { document.title = t; }")
private external fun jsSetTitle(title: String)

@JsFun("(tag, dir) => { document.documentElement.lang = tag; document.documentElement.dir = dir; }")
private external fun jsSetLang(tag: String, dir: String)

@JsFun("(q) => !!(window.matchMedia && window.matchMedia(q).matches)")
private external fun jsMatches(query: String): Boolean

@JsFun("(u) => { window.open(u, '_blank', 'noopener'); }")
private external fun jsOpen(url: String)

@JsFun("(f) => { history.replaceState(history.state, '', location.pathname + location.search + '#' + f); }")
private external fun jsSetHash(fragment: String)

// Only listening while there's a table keeps the browser's fast Back and Forward for every other page.
@JsFun("""(on) => {
    if (!window.mcgBeforeUnload) window.mcgBeforeUnload = (e) => { e.preventDefault(); e.returnValue = true; };
    if (on) window.addEventListener('beforeunload', window.mcgBeforeUnload);
    else window.removeEventListener('beforeunload', window.mcgBeforeUnload);
}""")
private external fun jsWarnBeforeLeaving(on: Boolean)

// The browser drops the lock whenever the page is hidden, so ask again each time it returns.
@JsFun("""(on) => {
    if (!navigator.wakeLock) return;
    const s = window.mcgAwake = window.mcgAwake || { on: false, lock: null };
    const ask = () => {
        if (!s.on || document.visibilityState !== 'visible') return;
        navigator.wakeLock.request('screen').then(l => {
            if (!s.on) { l.release(); return; }
            if (s.lock && s.lock !== l) s.lock.release();
            s.lock = l;
        }).catch(() => {});
    };
    if (!s.listening) { s.listening = true; document.addEventListener('visibilitychange', ask); }
    if (on === s.on) return;
    s.on = on;
    if (on) ask(); else if (s.lock) { s.lock.release(); s.lock = null; }
}""")
private external fun jsKeepAwake(on: Boolean)

@JsFun("() => !!document.fullscreenEnabled")
private external fun jsCanFullScreen(): Boolean

@JsFun("""() => {
    if (document.fullscreenElement) document.exitFullscreen().catch(() => {});
    else document.documentElement.requestFullscreen().catch(() => {});
}""")
private external fun jsToggleFullScreen()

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
