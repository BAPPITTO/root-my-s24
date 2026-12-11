package cn.nanoturtle.rootmys9280.manager.rootmy

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

class PairingStopReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action == AdbPairingFlow.getActionStopSearch()) {
            AdbPairingFlow.stopSearch(context)
        }
    }
}
