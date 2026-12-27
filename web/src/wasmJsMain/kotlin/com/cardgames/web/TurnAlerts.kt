package com.cardgames.web

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.cardgames.app.ui.AccessibleSwitchRow
import com.cardgames.app.ui.TableAudioCue
import com.cardgames.app.ui.TableFeedbackEffects
import com.cardgames.core.catalog.GameBuilder
import com.cardgames.core.catalog.GameplayLocalization
import com.cardgames.core.multiplayer.TurnWatch

/**
 * Tells a Player whose game is in the background that the table waits for them. The tab's title always
 * says so. Notifications come on top once the Player turns them on, because browsers ask for permission.
 *
 * Compose draws nothing while the page is hidden, so none of this can depend on a screen being recomposed.
 */
object TurnAlerts {
    /** Whether this browser can show notifications while the game is in the background. */
    enum class Support {
        /** Yes, and it may already. */
        ALLOWED,
        /** Yes, once the Player agrees. */
        ASKS,
        /** The Player or the browser refused, which only the browser's settings can change. */
        BLOCKED,
        /** Browsers on Android show them only for a game on the home screen. */
        NEEDS_HOME_SCREEN,
        /** iPhones and iPads stop the page as soon as the Player leaves it, so nothing could show one. */
        PAUSED_IN_BACKGROUND,
        NONE
    }

    var support by mutableStateOf(readSupport())
        private set

    /** What the Player chose; null until they have. */
    private var choice by mutableStateOf(WebPrefs.turnAlerts)

    val areOn: Boolean get() = choice == true && support == Support.ALLOWED

    private var table: TableSession? = null
    private val watch = TurnWatch()

    init {
        jsOnComingAndGoing { update() }
    }

    /** Watches [session], the table that has just opened. */
    fun follow(session: TableSession) {
        table = session
        update()
    }

    fun stopFollowing(session: TableSession) {
        if (table !== session) return
        table = null
        update()
    }

    fun onTableChanged(session: TableSession) {
        if (table === session) update()
    }

    private fun update() {
        val session = table
        val isTurn = session != null && session.hasTurnsToWaitFor && session.waitsForPlayer
        when (watch.update(isTurn, isAway = Browser.isInBackground())) {
            TurnWatch.Step.ALERT -> session?.let(::alert)
            TurnWatch.Step.WITHDRAW -> {
                Browser.titleNotice = null
                jsWithdrawAlert()
            }
            TurnWatch.Step.NOTHING -> Unit
        }
    }

    private fun alert(session: TableSession) {
        val lang = session.localeTag
        val title = GameplayLocalization.ui("yourTurnAlert", lang)
        Browser.titleNotice = title
        // The table plays its own chime unless the page is hidden, and one sound is enough.
        val isHidden = Browser.isHidden()
        if (areOn) {
            val game = GameBuilder.gameName(session.controller.preset, session.controller.ruleset, lang)
            jsShowAlert(title, GameplayLocalization.ui("yourTurnAlertFormat", lang, game), !isHidden || !WebPrefs.soundEnabled)
        } else if (isHidden) {
            TableFeedbackEffects.playCue(TableAudioCue.TURN_CHIME, WebPrefs.soundEnabled)
        }
    }

    /** Call it from a press: browsers ask for permission only then. */
    fun turnOn() {
        if (support != Support.ASKS) return choose(support == Support.ALLOWED)
        jsAskPermission {
            support = readSupport()
            // Closing the browser's question without an answer leaves the choice open.
            if (support != Support.ASKS) choose(support == Support.ALLOWED)
        }
    }

    fun turnOff() = choose(false)

    private fun choose(on: Boolean) {
        choice = on
        WebPrefs.turnAlerts = on
    }

    /** The Player may have changed the browser's settings meanwhile. */
    fun lookAgain() {
        support = readSupport()
    }

    /** Whether to offer alerts at [session]: once, where others play along and the browser can show them. */
    fun offersAt(session: TableSession): Boolean =
        choice == null && session.hasTurnsToWaitFor && (support == Support.ALLOWED || support == Support.ASKS)

    private fun readSupport(): Support = when (jsAlertSupport()) {
        "allowed" -> Support.ALLOWED
        "asks" -> Support.ASKS
        "blocked" -> Support.BLOCKED
        "home-screen" -> Support.NEEDS_HOME_SCREEN
        "paused" -> Support.PAUSED_IN_BACKGROUND
        else -> Support.NONE
    }
}

/** Offers alerts above a table with others, until the Player has said yes or no. */
@Composable
fun TurnAlertOffer(session: TableSession, lang: String) {
    if (!TurnAlerts.offersAt(session)) return
    Surface(color = MaterialTheme.colorScheme.secondaryContainer, modifier = Modifier.fillMaxWidth()) {
        FlowRow(Modifier.padding(horizontal = 12.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                GameplayLocalization.ui("turnAlertOffer", lang),
                color = MaterialTheme.colorScheme.onSecondaryContainer,
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.align(Alignment.CenterVertically)
            )
            Button(onClick = { TurnAlerts.turnOn() }, modifier = Modifier.heightIn(min = 48.dp)) {
                Text(GameplayLocalization.ui("turnOnAlerts", lang))
            }
            TextButton(onClick = { TurnAlerts.turnOff() }, modifier = Modifier.heightIn(min = 48.dp)) {
                Text(GameplayLocalization.ui("noThanks", lang))
            }
        }
    }
}

/** The switch in Settings, which also says why alerts can't come. */
@Composable
fun TurnAlertSetting(lang: String) {
    DisposableEffect(Unit) {
        TurnAlerts.lookAgain()
        onDispose {}
    }
    AccessibleSwitchRow(
        title = GameplayLocalization.settings("turnAlerts", lang),
        subtitle = GameplayLocalization.settings("turnAlertsSub", lang),
        status = when (TurnAlerts.support) {
            TurnAlerts.Support.BLOCKED -> GameplayLocalization.web("turnAlertsBlocked", lang)
            TurnAlerts.Support.NEEDS_HOME_SCREEN -> GameplayLocalization.web("turnAlertsNeedHomeScreen", lang)
            TurnAlerts.Support.PAUSED_IN_BACKGROUND -> GameplayLocalization.web("turnAlertsPausedOnIphone", lang)
            TurnAlerts.Support.NONE -> GameplayLocalization.web("turnAlertsNoSupport", lang)
            TurnAlerts.Support.ALLOWED, TurnAlerts.Support.ASKS -> null
        },
        checked = TurnAlerts.areOn,
        onCheckedChange = { on -> if (on) TurnAlerts.turnOn() else TurnAlerts.turnOff() }
    )
}

@JsFun("""() => {
    const agent = navigator.userAgent;
    if (/iP(hone|ad|od)/.test(agent) || (navigator.platform === 'MacIntel' && navigator.maxTouchPoints > 1)) return 'paused';
    if (!window.Notification || !window.isSecureContext) return 'none';
    if (Notification.permission === 'denied') return 'blocked';
    // Pages on Android can't show one themselves, only the worker that keeps the game on a home screen.
    if (/Android/.test(agent) && !(navigator.serviceWorker && navigator.serviceWorker.controller)) return 'home-screen';
    return Notification.permission === 'granted' ? 'allowed' : 'asks';
}""")
private external fun jsAlertSupport(): String

@JsFun("""(done) => {
    if (!window.Notification || Notification.permission !== 'default') { done(); return; }
    Notification.requestPermission().then(() => done(), () => done());
}""")
private external fun jsAskPermission(done: () -> Unit)

@JsFun("""(changed) => {
    window.addEventListener('focus', () => changed());
    window.addEventListener('blur', () => changed());
    document.addEventListener('visibilitychange', () => changed());
}""")
private external fun jsOnComingAndGoing(changed: () -> Unit)

// A game on a home screen or installed on a computer has a worker (sw.js), which shows the alert and
// brings the game back when it's pressed. Everywhere else the page does both itself.
@JsFun("""(title, body, silent) => {
    const options = { body, silent, tag: 'mcg-your-turn', renotify: true, icon: 'icons/icon-192.png', data: location.href };
    if (window.mcgDesktop) window.mcgDesktop.wantAttention(true);
    const fromPage = () => {
        try {
            const shown = new Notification(title, options);
            shown.onclick = () => {
                window.focus();
                if (window.mcgDesktop) window.mcgDesktop.comeForward();
                shown.close();
            };
            window.mcgTurnAlert = shown;
        } catch (e) { /* the title still says it */ }
    };
    const workers = navigator.serviceWorker;
    if (!workers || !workers.controller) { fromPage(); return; }
    workers.ready.then((registration) => registration.showNotification(title, options)).catch(fromPage);
}""")
private external fun jsShowAlert(title: String, body: String, silent: Boolean)

@JsFun("""() => {
    if (window.mcgDesktop) window.mcgDesktop.wantAttention(false);
    if (window.mcgTurnAlert) { window.mcgTurnAlert.close(); window.mcgTurnAlert = null; }
    const workers = navigator.serviceWorker;
    if (!workers || !workers.controller) return;
    workers.ready.then((registration) => registration.getNotifications({ tag: 'mcg-your-turn' }))
        .then((shown) => shown.forEach((alert) => alert.close())).catch(() => {});
}""")
private external fun jsWithdrawAlert()
