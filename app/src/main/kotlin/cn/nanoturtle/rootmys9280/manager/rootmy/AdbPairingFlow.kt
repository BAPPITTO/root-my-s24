package cn.nanoturtle.rootmys9280.manager.rootmy

import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.util.Log
import androidx.annotation.RequiresApi
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.RemoteInput
import cn.nanoturtle.rootmys9280.manager.R
import cn.nanoturtle.rootmys9280.manager.ui.MainActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Wireless-debugging notification pairing: show notification -> enter pairing code ->
 * pair automatically -> connect automatically.
 *
 * Interaction flow (same as Shizuku, but this parasitic architecture receives RemoteInput in
 * an Activity rather than a Service):
 * 1. User taps "Pair via notification" on the authorization card.
 * 2. Search mDNS for `_adb-tls-pairing._tcp` (the local pairing port) and show a "Searching" notification.
 * 3. Port found -> update the notification with a RemoteInput action (enter the 6-digit pairing code).
 * 4. User enters the code -> PendingIntent sends it to MainActivity -> this flow handles it and pairs.
 * 5. Pairing succeeds -> discover the connect port via mDNS and connect automatically (39xxx).
 * 6. Show a result notification (success/failure).
 *
 * All notifications use the same ID to avoid cluttering the notification shade.
 */
@SuppressLint("NewApi", "MissingPermission", "StaticFieldLeak")  // API 30, permissions, and static references are handled at entry (AdbMdns uses applicationContext).
object AdbPairingFlow {

    init {
        // Same as Shizuku: lift hidden API restrictions.
        // Conscrypt.exportKeyingMaterial is a blocked-level hidden API; without the exemption,
        // reflection is rejected (NoSuchMethodException) and SPAKE2 pairing cannot complete.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            try {
                org.lsposed.hiddenapibypass.HiddenApiBypass.setHiddenApiExemptions("")
            } catch (e: Throwable) {
                Log.w(TAG, "setHiddenApiExemptions failed", e)
            }
        }
    }

    private const val TAG = "AdbPairingFlow"
    private const val NOTIFICATION_ID = 2
    private const val CHANNEL_ID = "adb_pairing"
    private const val REPLY_REQUEST = 102
    private const val STOP_REQUEST = 103
    private const val SEARCH_TIMEOUT_MS = 15_000L

    /** Overall timeout for one SPAKE2 pairing attempt, covering TLS handshake + key exchange + PeerInfo exchange. */
    private const val PAIR_TIMEOUT_MS = 20_000L
    private const val KEY_REMOTE_INPUT = "pairing_code"
    private const val EXTRA_PORT = "adb_pair_port"
    private const val ACTION_PAIR_REPLY = "cn.nanoturtle.ADB_PAIR_REPLY"
    private const val ACTION_STOP_SEARCH = "cn.nanoturtle.ADB_PAIR_STOP"

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /**
     * Diagnostic log sink injected by RootViewModel to write key pairing-flow events to the
     * app's run log. Previously these were available only in logcat (invisible to users), so
     * issues such as "nothing happens after entering the pairing code" left no trace in uploaded
     * logs. The caller is responsible for switching to the main thread.
     */
    @Volatile
    private var logger: ((String) -> Unit)? = null

    fun setLogger(sink: (String) -> Unit) {
        logger = sink
    }

    internal fun diag(msg: String) {
        Log.i(TAG, msg)
        runCatching { logger?.invoke(msg) }
    }

    private var mdnsPair: AdbMdns? = null
    private var mdnsConnect: AdbMdns? = null
    private var pairPort = -1
    private var searching = false
    private var paired = false

    // ---- Public API ----

    /**
     * Start notification pairing: create the notification channel -> discover the pairing port
     * via mDNS -> show a notification. Triggered by the "Pair via notification" button on AuthCard.
     * Wireless-debugging mDNS is an Android 11+ (API 30) feature; older systems fall back to
     * manual pairing.
     * @return null if started; otherwise, the reason for failure (e.g. notification permission is disabled)
     */
    fun startSearch(context: Context): String? {
        if (searching) return null
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return "Android 11+ required"
        // Android 13+: notify() silently drops notifications without POST_NOTIFICATIONS,
        // so explicitly check and direct the user to enable it in system settings.
        if (Build.VERSION.SDK_INT >= 33 && !NotificationManagerCompat.from(context).areNotificationsEnabled()) {
            return context.getString(R.string.notification_adb_pairing_no_permission)
        }
        beginSearch(context)
        return null
    }

    /** Start mDNS discovery (permissions already checked). Also used to restart after pairing
     * fails because the port is no longer valid. */
    private fun beginSearch(context: Context) {
        searching = true
        paired = false
        pairPort = -1

        createChannel(context)
        notifySearching(context)
        diag("Starting mDNS discovery for pairing port (${AdbMdns.TLS_PAIRING})")

        mdnsPair = AdbMdns(context, AdbMdns.TLS_PAIRING) { _, port ->
            if (port <= 0) return@AdbMdns
            pairPort = port
            diag("mDNS found pairing port $port -> showing pairing-code notification")
            notifyInputCode(context, port)
        }.also {
            it.setOnError { msg ->
                diag("mDNS discovery failed: $msg")
                notifySearchError(context, msg)
            }
            it.setOnDiag { msg -> diag(msg) }
        }
        mdnsPair?.start()

        // Fallback: update the notification if no service is found for a while
        // (wireless debugging may be off or devices may be on different networks).
        scope.launch {
            delay(SEARCH_TIMEOUT_MS)
            if (searching && pairPort <= 0) {
                diag("mDNS discovery timed out (no pairing service found in ${SEARCH_TIMEOUT_MS / 1000}s)")
                notifySearchTimeout(context)
            }
        }
    }

    /** Whether notification pairing is available (Android 11+). */
    fun isAvailable(): Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R

    /** Stop discovery and remove the notification. */
    fun stopSearch(context: Context) {
        searching = false
        mdnsPair?.stop()
        mdnsConnect?.stop()
        mdnsPair = null
        mdnsConnect = null
        pairPort = -1
        NotificationManagerCompat.from(context).cancel(NOTIFICATION_ID)
    }

    /**
     * Called by MainActivity when it receives RemoteInput results.
     * After the user enters a pairing code in the notification, the system sends the result to
     * MainActivity through a PendingIntent; MainActivity reads it and forwards it here.
     */
    fun onPairCodeReceived(context: Context, code: String, port: Int) {
        val normalizedCode = code.filter { it in '0'..'9' }
        if (normalizedCode.length != 6) {
            diag("Pairing cancelled: code must be 6 digits (received ${code.length} characters)")
            notifyResult(context, false, "pairing code must be 6 digits")
            return
        }
        // Note: searching / pairPort are object members. If Android reclaims and restarts the
        // app process, both states reset. If EXTRA_PORT is also missing, the old code returned
        // silently, so users saw no response after entering a pairing code. Log every cancellation
        // path here, and continue whenever either valid port is available (do not depend on searching).
        val actualPort = if (port > 0) port else pairPort
        diag("Received pairing code: codeLen=${code.length} suppliedPort=$port fallbackPort=$pairPort searching=$searching actualPort=$actualPort")
        if (actualPort <= 0) {
            diag("Pairing cancelled: no available port (mDNS found none and intent supplied no port)")
            return
        }
        if (code.isBlank()) {
            diag("Pairing cancelled: pairing code is empty")
            return
        }

        notifyWorking(context)
        searching = false
        mdnsPair?.stop()

        scope.launch {
            val key = AdbWirelessController.getAdbKey()
                ?: run {
                    AdbWirelessController.init(java.io.File(context.filesDir, "adb"))
                    AdbWirelessController.getAdbKey()
                }
            if (key == null) {
                diag("Pairing failed: ADB key is not initialized")
                notifyResult(context, false, "key not initialized")
                return@launch
            }
            diag("Starting SPAKE2 pairing: 127.0.0.1:$actualPort")
            val success = try {
                // Add an overall timeout so a silent stall in any SPAKE2/TLS step results in
                // failure feedback instead of leaving the user with no response. The client
                // also has internal connect/I/O timeouts.
                kotlinx.coroutines.withTimeout(PAIR_TIMEOUT_MS) {
                    // Pair over loopback: in this local-device scenario, adbd's pairing service
                    // binds to 127.0.0.1 and does not listen on the LAN IP advertised via mDNS
                    // (which would return ECONNREFUSED). This matches
                    // Shizuku AdbPairingService.onInput's `host = "127.0.0.1"`.
                    // The client tries 127.0.0.1 / ::1 / mDNS host in sequence.
                    AdbPairingClient("127.0.0.1", actualPort, normalizedCode, key).use { client ->
                        client.start()
                    }
                }
            } catch (t: java.net.ConnectException) {
                // Port is invalid: the pairing window expired or the user reopened "Pair device
                // with pairing code", changing the port. Restart discovery for the new port
                // instead of leaving the user stuck with a misleading "incorrect pairing code".
                diag("Pairing port is no longer valid (ECONNREFUSED); restarting discovery automatically")
                Log.w(TAG, "pair port expired (ECONNREFUSED), restarting search", t)
                notifyPairingExpired(context)
                beginSearch(context)
                return@launch
            } catch (t: kotlinx.coroutines.TimeoutCancellationException) {
                diag("Pairing timed out (SPAKE2 handshake did not complete within ${PAIR_TIMEOUT_MS / 1000}s)")
                notifyResult(context, false, "pair timeout")
                return@launch
            } catch (t: Throwable) {
                diag("Pairing error: ${t.javaClass.simpleName}: ${t.message}")
                Log.w(TAG, "pair failed", t)
                false
            }
            if (success) {
                paired = true
                diag("Pairing succeeded -> discovering connect port")
                notifyResult(context, true, null)
                // Pairing succeeded -> discover the connect port and connect automatically.
                findAndConnect(context)
            } else {
                diag("Pairing failed: incorrect pairing code or protocol mismatch")
                notifyResult(context, false, "pairing code is wrong")
            }
        }
    }

    /** Automatically discover the connect port after successful pairing. */
    private fun findAndConnect(context: Context) {
        mdnsConnect = AdbMdns(context, AdbMdns.TLS_CONNECT) { _, port ->
            if (port <= 0) return@AdbMdns
            mdnsConnect?.stop()
            mdnsConnect = null
            scope.launch {
                // Connect over loopback as well (adbd listens on the local 39xxx connection port).
                AdbWirelessController.connect("127.0.0.1", port)
                notifyResult(context, AdbWirelessController.isConnected(), null)
            }
        }
        mdnsConnect?.start()
    }

    // ---- Notifications ----

    private fun createChannel(context: Context) {
        val channel = NotificationChannel(
            CHANNEL_ID,
            context.getString(R.string.notification_channel_adb_pairing),
            NotificationManager.IMPORTANCE_HIGH,
        ).apply {
            setSound(null, null)
            setShowBadge(false)
        }
        context.getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
    }

    /**
     * Foreground-service notification: after PairingReplyService is started through
     * [PendingIntent.getForegroundService], it must call startForeground within 5 seconds or the
     * system raises an ANR/crash. Reuse the pairing notification ID so the user sees the same
     * notification rather than an additional one.
     */
    fun foregroundNotification(context: Context): android.app.Notification {
        createChannel(context)
        return NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_menu_edit)
            .setContentTitle(context.getString(R.string.notification_adb_pairing_working_title))
            .setContentText(context.getString(R.string.notification_adb_pairing_working_text))
            .setOngoing(true)
            .build()
    }

    /** Foreground-service notification ID (shared with pairing to avoid a second notification). */
    const val FOREGROUND_ID = NOTIFICATION_ID

    private fun notifySearching(context: Context) {
        try {
            val stopIntent = Intent(context, MainActivity::class.java)
                .setAction(ACTION_STOP_SEARCH)
            val stopPi = PendingIntent.getActivity(
                context, STOP_REQUEST, stopIntent,
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S)
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
                else PendingIntent.FLAG_UPDATE_CURRENT
            )
            val notification = NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(android.R.drawable.ic_menu_edit)
                .setContentTitle(context.getString(R.string.notification_adb_pairing_searching_title))
                .setContentText(context.getString(R.string.notification_adb_pairing_searching_text))
                .addAction(android.R.drawable.ic_menu_close_clear_cancel,
                    context.getString(R.string.notification_adb_pairing_stop), stopPi)
                .setOngoing(true)
                .build()
            NotificationManagerCompat.from(context).notify(NOTIFICATION_ID, notification)
        } catch (e: Throwable) {
            Log.w(TAG, "notifySearching failed", e)
        }
    }

    /** Notify the user if the pairing port expires or changes after reopening the pairing-code
     * screen, then restart discovery automatically. */
    private fun notifyPairingExpired(context: Context) {
        try {
            val notification = NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(android.R.drawable.ic_menu_edit)
                .setContentTitle(context.getString(R.string.notification_adb_pairing_expired_title))
                .setContentText(context.getString(R.string.notification_adb_pairing_expired_text))
                .setOngoing(true)
                .build()
            NotificationManagerCompat.from(context).notify(NOTIFICATION_ID, notification)
        } catch (e: Throwable) {
            Log.w(TAG, "notifyPairingExpired failed", e)
        }
    }

    private fun notifySearchError(context: Context, msg: String) {
        try {
            val notification = NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(android.R.drawable.ic_menu_edit)
                .setContentTitle(context.getString(R.string.notification_adb_pairing_search_error_title))
                .setContentText("$msg")
                .setAutoCancel(true)
                .build()
            NotificationManagerCompat.from(context).notify(NOTIFICATION_ID, notification)
        } catch (e: Throwable) {
            Log.w(TAG, "notifySearchError failed", e)
        }
    }

    private fun notifySearchTimeout(context: Context) {
        try {
            val notification = NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(android.R.drawable.ic_menu_edit)
                .setContentTitle(context.getString(R.string.notification_adb_pairing_not_found_title))
                .setContentText(context.getString(R.string.notification_adb_pairing_not_found_text))
                .setAutoCancel(true)
                .build()
            NotificationManagerCompat.from(context).notify(NOTIFICATION_ID, notification)
        } catch (e: Throwable) {
            Log.w(TAG, "notifySearchTimeout failed", e)
        }
    }

    private fun notifyInputCode(context: Context, port: Int) {
        try {
            val remoteInput = RemoteInput.Builder(KEY_REMOTE_INPUT)
                .setLabel(context.getString(R.string.notification_adb_pairing_input_hint))
                .build()
            // Receive through a Service (not an Activity): confirmation must not interrupt the
            // pairing-code screen in system settings, or on Samsung devices it loses focus,
            // closes, and stops the pairing service.
            //
            // Use getForegroundService (as in Shizuku's AdbPairingService):
            // On Android 12+, a PendingIntent starting a **regular** Service while the app is in
            // the background is rejected (BackgroundServiceStartNotAllowedException). The user
            // sees no response after entering the code because the Service never starts.
            // A foreground service avoids this restriction, but must call startForeground within 5s.
            val replyIntent = Intent(context, PairingReplyService::class.java)
                .setAction(ACTION_PAIR_REPLY)
                .putExtra(EXTRA_PORT, port)
            val piFlags =
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S)
                    PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
                else PendingIntent.FLAG_UPDATE_CURRENT
            val replyPi =
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    PendingIntent.getForegroundService(context, REPLY_REQUEST, replyIntent, piFlags)
                } else {
                    PendingIntent.getService(context, REPLY_REQUEST, replyIntent, piFlags)
                }
            val replyAction = NotificationCompat.Action.Builder(
                android.R.drawable.ic_menu_edit,
                context.getString(R.string.notification_adb_pairing_input_action),
                replyPi
            ).addRemoteInput(remoteInput).build()

            val notification = NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(android.R.drawable.ic_menu_edit)
                .setContentTitle(context.getString(R.string.notification_adb_pairing_service_found_title))
                .setContentText(context.getString(R.string.notification_adb_pairing_service_found_text))
                .addAction(replyAction)
                .setOngoing(true)
                .build()
            NotificationManagerCompat.from(context).notify(NOTIFICATION_ID, notification)
        } catch (e: Throwable) {
            Log.w(TAG, "notifyInputCode failed", e)
        }
    }

    private fun notifyWorking(context: Context) {
        try {
            val notification = NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(android.R.drawable.ic_menu_edit)
                .setContentTitle(context.getString(R.string.notification_adb_pairing_working_title))
                .setContentText(context.getString(R.string.notification_adb_pairing_working_text))
                .setOngoing(true)
                .build()
            NotificationManagerCompat.from(context).notify(NOTIFICATION_ID, notification)
        } catch (e: Throwable) {
            Log.w(TAG, "notifyWorking failed", e)
        }
    }

    private fun notifyResult(context: Context, success: Boolean, errorText: String?) {
        try {
            val title = if (success) {
                context.getString(R.string.notification_adb_pairing_success_title)
            } else {
                context.getString(R.string.notification_adb_pairing_failed_title)
            }
            val text = when {
                success -> {
                    val connected = AdbWirelessController.isConnected()
                    if (connected) {
                        context.getString(R.string.notification_adb_pairing_success_connected_text)
                    } else {
                        context.getString(R.string.notification_adb_pairing_success_text)
                    }
                }
                errorText?.contains("pairing code", ignoreCase = true) == true ->
                    context.getString(R.string.notification_adb_pairing_code_wrong)
                else -> errorText
            }
            val notification = NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(android.R.drawable.ic_menu_edit)
                .setContentTitle(title)
                .setContentText(text)
                .setOngoing(!success)
                .setAutoCancel(success)
                .build()
            NotificationManagerCompat.from(context).notify(NOTIFICATION_ID, notification)
            if (success) {
                // Clean up after use.
                stopSearch(context)
            }
        } catch (e: Throwable) {
            Log.w(TAG, "notifyResult failed", e)
        }
    }

    // ---- External queries ----

    fun isSearching(): Boolean = searching
    fun isPaired(): Boolean = paired
    fun getActionPairReply(): String = ACTION_PAIR_REPLY
    fun getActionStopSearch(): String = ACTION_STOP_SEARCH
    fun getExtraPort(): String = EXTRA_PORT
    fun getRemoteInputKey(): String = KEY_REMOTE_INPUT

    /** Handle an Intent passed by MainActivity; called from MainActivity's onCreate/onNewIntent. */
    fun handleIntent(context: Context, intent: Intent?) {
        if (intent == null) return
        when (intent.action) {
            ACTION_PAIR_REPLY -> {
                val results = RemoteInput.getResultsFromIntent(intent)
                val code = results?.getCharSequence(KEY_REMOTE_INPUT)?.toString()
                if (!code.isNullOrBlank()) {
                    val port = intent.getIntExtra(EXTRA_PORT, -1)
                    onPairCodeReceived(context, code, port)
                }
            }
            ACTION_STOP_SEARCH -> stopSearch(context)
        }
    }
}