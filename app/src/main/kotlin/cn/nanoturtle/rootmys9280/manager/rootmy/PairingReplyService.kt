package cn.nanoturtle.rootmys9280.manager.rootmy

import android.app.Service
import android.content.Intent
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.util.Log

/**
 * Service that receives pairing codes from notification RemoteInput
 * (equivalent to Shizuku's AdbPairingService).
 *
 * Why use a Service instead of an Activity:
 * After confirming "Enter pairing code" in the notification, if the PendingIntent targets an
 * Activity, the system brings that Activity to the foreground. This returns the user to the app
 * and takes focus from the "Pair device with pairing code" screen in system settings. On Samsung
 * devices, that screen closes when it loses focus, stopping the pairing service and invalidating
 * the port.
 *
 * The Service handles the reply in the background without interrupting the pairing screen,
 * keeping the code valid while the user remains in system settings.
 *
 * Note: this Service is started with `PendingIntent.getForegroundService` (see AdbPairingFlow),
 * so it **must** call startForeground before onStartCommand returns. Otherwise, Android 12+
 * rejects it as a regular Service started from the background, and entering the pairing code
 * appears to do nothing.
 */
class PairingReplyService : Service() {

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        Log.i(TAG, "onStartCommand: action=${intent?.action}")
        AdbPairingFlow.diag("Received pairing-code notification callback (Service started) action=${intent?.action}")

        // The notification may launch this service after Android has reclaimed the app process.
        // Recreate the same persistent ADB key before forwarding the pairing intent.
        if (AdbWirelessController.getAdbKey() == null) {
            AdbWirelessController.init(java.io.File(filesDir, "adb"))
        }

        // Foreground-service requirement: call startForeground within 5 seconds or the system terminates the process.
        runCatching {
            startForeground(AdbPairingFlow.FOREGROUND_ID, AdbPairingFlow.foregroundNotification(this))
        }.onFailure { Log.w(TAG, "startForeground failed", it) }

        // Parse the RemoteInput result and perform pairing inside this private service.
        AdbPairingFlow.handleIntent(this, intent)

        // Pairing runs in an asynchronous coroutine (SPAKE2 + TLS handshake usually takes seconds).
        // Do not call stopSelf immediately: once the Service stops, the process is downgraded and
        // the coroutine may be killed, again making it look like nothing happened. Keep the
        // foreground service alive through the pairing window, then clean it up automatically.
        Handler(Looper.getMainLooper()).postDelayed({
            runCatching { stopForeground(STOP_FOREGROUND_DETACH) }
            stopSelf(startId)
        }, KEEP_ALIVE_MS)

        return START_NOT_STICKY
    }

    companion object {
        private const val TAG = "PairingReplyService"

        /** Foreground-service keep-alive duration, covering SPAKE2+TLS pairing and automatic connection. */
        private const val KEEP_ALIVE_MS = 60_000L
    }
}
