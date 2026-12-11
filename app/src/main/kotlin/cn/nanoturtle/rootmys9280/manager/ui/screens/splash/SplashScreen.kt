package cn.nanoturtle.rootmys9280.manager.ui.screens.splash

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import android.app.Application
import android.os.Build
import android.os.SystemClock
import java.io.File
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import cn.nanoturtle.rootmys9280.manager.R
import cn.nanoturtle.rootmys9280.manager.di.ServiceLocator
import kotlinx.coroutines.flow.first
import cn.nanoturtle.rootmys9280.manager.logI
import cn.nanoturtle.rootmys9280.manager.logW

/** Logo fade/scale duration. The logo must be fully drawn when the gate opens, or a partial
 * image briefly flashes. */
private const val ART_MS = 320L

/** Minimum display time; timed **in parallel** with the daemon handshake rather than added sequentially. */
private const val MIN_SPLASH_MS = 320L

/**
 * Maximum wait for the daemon binder in parasitic mode (injected into com.android.shell).
 *
 * A daemon does connect in that mode, so waiting briefly is worthwhile; still reduced from the
 * original 2500ms to 1200ms.
 */
private const val DAEMON_TIMEOUT_MS = 1_200L

/**
 * Wait window for an independent process (launched from the app icon; the unlock-free flow uses
 * Shizuku/wireless debugging).
 *
 * Testing shows this launch mode **never receives a daemon binder**, yet the gate waited the
 * full timeout every time. The device log `splash: handoff after 1202ms` confirms it hit the
 * 1200ms limit; this was the main cause of slow app startup. The binder is a StateFlow, so the
 * top bar updates itself if it arrives later. Keep only a brief window here, enough for KernelSU
 * to install its hook.
 */
private const val BINDER_WINDOW_MS = 400L

/**
 * Whether the app is currently running as a parasitic process (injected into com.android.shell)
 * rather than an independent process.
 *
 * The expected handshake differs completely between the two modes, so they cannot use the same wait window.
 */
private fun isParasiticProcess(): Boolean = runCatching {
    val pkg = ServiceLocator.context.packageName
    val name =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            Application.getProcessName()
        } else {
            File("/proc/self/cmdline").readText().trim('\u0000', ' ', '\n')
        }
    name != pkg
}.getOrDefault(false)

/** Crossfade duration when the gate opens. */
private const val CROSSFADE_MS = 220

/**
 * The Winged Victory, fading and scaling in — Vector, from *Victoria*.
 *
 * Handoff condition = **both** "logo shown fully at least once" and "binder ready (or timeout reached)".
 *
 * Time both **in parallel**: previously, the app delayed 800ms after the handshake, adding a
 * fixed 800ms to every launch. Combined with a 2.5s timeout, the worst case took 3.3s to show
 * the UI (the reported "slow splash" issue). With the logo duration reduced to [ART_MS], it is
 * fully drawn when the gate opens.
 *
 * A late binder does not cause inconsistent state: the top bar subscribes to StateFlow and
 * updates when the binder arrives.
 */
@Composable
fun SplashGate(content: @Composable () -> Unit) {
    var ready by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        val startAt = SystemClock.elapsedRealtime()
        coroutineScope {
            // Show the logo fully at least once.
            launch { delay(MIN_SPLASH_MS) }
            // Wait for the binder in parallel with the logo; open the gate if it does not arrive.
            // Select the timeout by process mode: a daemon connects in parasitic mode, but is
            // unlikely in an independent process, so a short window is enough.
            val window = if (isParasiticProcess()) DAEMON_TIMEOUT_MS else BINDER_WINDOW_MS
            launch {
                val bound = withTimeoutOrNull(window) { ServiceLocator.service.first { it != null } }
                if (bound == null) {
                    logI("splash: no daemon binder within ${window}ms, continuing unactivated")
                }
            }
        }
        ready = true
        logI("splash: handoff after ${SystemClock.elapsedRealtime() - startAt}ms")
    }

    Crossfade(targetState = ready, animationSpec = tween(CROSSFADE_MS), label = "splashHandoff") { done ->
        if (done) content() else WingedVictory()
    }
}

/** The splash artwork, also summoned by the header's easter egg. */
@Composable
fun WingedVictory() {
    var started by remember { mutableStateOf(false) }
    val alpha by
        animateFloatAsState(
            targetValue = if (started) 1f else 0f,
            animationSpec = tween(durationMillis = ART_MS.toInt()),
            label = "splashAlpha",
        )
    val scale by
        animateFloatAsState(
            targetValue = if (started) 1f else 0.8f,
            animationSpec = tween(durationMillis = ART_MS.toInt()),
            label = "splashScale",
        )

    val appName = stringResource(R.string.app_name)

    LaunchedEffect(Unit) { started = true }

    Box(
        modifier =
            Modifier.fillMaxSize()
                .background(MaterialTheme.colorScheme.background)
                .semantics { contentDescription = appName },
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            painter = painterResource(id = R.drawable.ic_launcher_foreground),
            contentDescription = null,
            tint = Color.Unspecified,
            // The drawable is a 512px square whose subject runs in the safe middle, so it is given
            // 92% of both dimensions and fitted inside — which keeps its proportions in portrait
            // and landscape without stretching or clipping.
            modifier = Modifier.fillMaxSize(0.92f).scale(scale).alpha(alpha),
        )
    }
}
