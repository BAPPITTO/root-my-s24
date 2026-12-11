package cn.nanoturtle.rootmys9280.manager.rootmy

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.os.Build
import android.util.Log
import androidx.annotation.RequiresApi
import java.io.IOException
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.ServerSocket

/**
 * Discover wireless debugging services over mDNS (adb TLS pair and connect ports).
 *
 * Ported from Shizuku's (Apache-2.0) AdbMdns:
 * - Search `_adb-tls-pairing._tcp` -> pairing port (37xxx)
 * - Search `_adb-tls-connect._tcp` -> connection port (39xxx)
 * - Filter local services (host address belongs to a local network interface and the port is
 *   occupied by adbd, so it cannot be bound)
 *
 * NsdManager requires no declared Service component and is called directly through the system
 * service, making it suitable for the parasitic architecture (only MainActivity actually exists).
 *
 * @param serviceType For example, AdbMdns.TLS_PAIRING or AdbMdns.TLS_CONNECT
 * @param onServiceDiscovered Callback when a local service is resolved (host, port); port<=0
 * indicates that the service was lost
 */
@RequiresApi(Build.VERSION_CODES.R)
class AdbMdns(
    context: Context,
    private val serviceType: String,
    private val onServiceDiscovered: (host: String, port: Int) -> Unit,
) {
    /** Get the application context: AdbPairingFlow is a static singleton and must not retain an Activity. */
    private val context: Context = context.applicationContext

    private val nsdManager: NsdManager = context.getSystemService(NsdManager::class.java)
    private val discoveryListener = AdbDiscoveryListener()
    private var registered = false
    private var discoveredPort = -1

    /** Service names currently being resolved (deduplicated to avoid concurrent resolve contention
     * and missing callbacks during repeated found events). */
    private var resolvingService: String? = null

    /** Resolve generation: incremented for each new resolve; invalidates old timeout tasks and
     * prevents cascading retries. */
    private var resolveGeneration = 0

    /** Handler for resolve timeout retries (resolve callbacks may be silently lost, so retry on timeout). */
    private val mainHandler = android.os.Handler(android.os.Looper.getMainLooper())

    fun start() {
        if (registered) return
        try {
            nsdManager.discoverServices(serviceType, NsdManager.PROTOCOL_DNS_SD, discoveryListener)
            registered = true
        } catch (e: Exception) {
            Log.w(TAG, "discoverServices failed: $e")
            onDiscoveryError("discoverServices: ${e.message}")
        }
    }

    /** Exposes discovery errors to AdbPairingFlow (e.g. NsdManager unavailable). */
    private var onError: ((String) -> Unit)? = null

    fun setOnError(callback: (String) -> Unit) {
        onError = callback
    }

    /**
     * Diagnostic-log callback injected by AdbPairingFlow, adding discovery/resolve/filtering
     * decisions to the app's run log. Previously these were written only to logcat and were
     * absent from uploaded logs, making issues such as "pairing service found but skipped"
     * impossible to diagnose.
     */
    private var onDiag: ((String) -> Unit)? = null

    fun setOnDiag(callback: (String) -> Unit) {
        onDiag = callback
    }

    private fun diag(msg: String) {
        Log.i(TAG, msg)
        runCatching { onDiag?.invoke(msg) }
    }

    private fun onDiscoveryError(message: String) {
        onError?.invoke(message)
    }

    fun stop() {
        if (!registered) return
        registered = false
        discoveredPort = -1
        resolvingService = null
        resolveGeneration++
        mainHandler.removeCallbacksAndMessages(null)
        try {
            nsdManager.stopServiceDiscovery(discoveryListener)
        } catch (e: Exception) {
            // ignore
        }
    }

    private fun onServiceFound(info: NsdServiceInfo) {
        // Deduplicate: resolve each service only once. adbd may broadcast a pairing service
        // repeatedly, and NsdManager may call onServiceFound repeatedly for the same service
        // (dozens of times in a millisecond in testing). Each resolveService call occupies a
        // system resolve slot; contention can cause every callback to be lost.
        val name = info.serviceName
        if (resolvingService == name) {
            Log.v(TAG, "skip duplicate: $name")
            return
        }
        resolvingService = name
        Log.i(TAG, "resolving: $name")
        diag("mDNS service found: $name (resolving)")
        resolveWithRetry(info, retries = 0)
    }

    /** Retry automatically if resolve fails (NsdManager resolve fails occasionally; retrying usually works). */
    private fun resolveWithRetry(info: NsdServiceInfo, retries: Int) {
        if (!registered) return
        if (retries > MAX_RESOLVE_RETRIES) {
            Log.w(TAG, "resolve gave up: ${info.serviceName}")
            diag("Resolve abandoned (still failing after $retries retries): ${info.serviceName}")
            resolvingService = null
            return
        }
        val generation = ++resolveGeneration
        // Timeout fallback: a resolve callback may be silently lost (neither onResolveFailed nor
        // onServiceResolved). Retry after the timeout, only if the generation is unchanged
        // (no newer resolve has started).
        mainHandler.postDelayed({
            if (registered && resolvingService == info.serviceName && discoveredPort <= 0
                && generation == resolveGeneration) {
                Log.w(TAG, "resolve timeout, retry: ${info.serviceName} ($retries)")
                resolveWithRetry(info, retries + 1)
            }
        }, RESOLVE_TIMEOUT_MS)

        nsdManager.resolveService(info, object : NsdManager.ResolveListener {
            override fun onResolveFailed(info: NsdServiceInfo, errorCode: Int) {
                Log.w(TAG, "resolve failed: ${info.serviceName}, code=$errorCode (retry $retries)")
                if (!registered || generation != resolveGeneration) return
                // Delay the retry to avoid immediate re-entry on the callback thread.
                mainHandler.postDelayed({
                    if (registered && generation == resolveGeneration) {
                        resolveWithRetry(info, retries + 1)
                    }
                }, RESOLVE_RETRY_DELAY_MS)
            }

            override fun onServiceResolved(info: NsdServiceInfo) {
                if (registered && generation == resolveGeneration) {
                    this@AdbMdns.onServiceResolved(info)
                } else {
                    Log.v(TAG, "ignore stale resolve: ${info.serviceName}")
                }
            }
        })
    }

    private fun onServiceLost(info: NsdServiceInfo) {
        Log.v(TAG, "service lost: ${info.serviceName}")
        discoveredPort = -1
        if (resolvingService == info.serviceName) {
            resolvingService = null
            resolveGeneration++
        }
        onServiceDiscovered("", -1)
    }

    private fun onServiceResolved(resolved: NsdServiceInfo) {
        if (!registered) return
        val host = resolved.host?.hostAddress
        if (host == null) {
            // On some Samsung devices resolved.host may be null; fall back to 127.0.0.1.
            Log.w(TAG, "resolved.host is null, falling back to 127.0.0.1")
            discoveredPort = resolved.port
            resolvingService = null
            onServiceDiscovered("127.0.0.1", resolved.port)
            return
        }

        // The local-host check is for logging/reference only, not a hard filter:
        // in the parasitic architecture, the host may lack INTERNET permission, causing
        // getNetworkInterfaces() to return only loopback addresses and the device's LAN IP
        // to be misclassified as "non-local". The _adb-tls-* service types are unique enough
        // (only devices with wireless-debugging pairing enabled broadcast them), so connecting
        // to another device is highly unlikely.
        val isLocal = runCatching {
            NetworkInterface.getNetworkInterfaces()?.asSequence()
                ?.any { netIf ->
                    netIf.inetAddresses?.asSequence()
                        ?.any { host == it.hostAddress }
                        ?: false
                } ?: false
        }.getOrDefault(false)

        // Probe whether the port is occupied (diagnostic only; **do not discard the service**).
        //
        // Historical lesson 893c275: overly strict filtering once prevented the second notification
        // (enter pairing code) from appearing, leaving users stuck at "Searching" with no recovery.
        // Accepting a stale service has a much lower cost: after the user enters a code, it returns
        // ECONNREFUSED, and onPairCodeReceived reports the issue and restarts discovery automatically.
        // Prefer the recoverable failure, so record the result here but do not return.
        val isPortBusy = try {
            ServerSocket().use { sock ->
                sock.bind(InetSocketAddress("127.0.0.1", resolved.port), 1)
                false
            }
        } catch (_: IOException) {
            true
        }
        if (!isPortBusy) {
            diag("Note: 127.0.0.1:${resolved.port} is available to bind (adbd is not listening on this interface or this is a timing race); continuing and letting the pairing flow decide")
        }

        diag("mDNS resolved: ${resolved.serviceName} host=$host port=${resolved.port} local=$isLocal portOccupied=$isPortBusy")
        discoveredPort = resolved.port
        resolvingService = null
        onServiceDiscovered(host, resolved.port)
    }

    private inner class AdbDiscoveryListener : NsdManager.DiscoveryListener {
        override fun onDiscoveryStarted(serviceType: String) {
            Log.i(TAG, "discovery started: $serviceType")
        }

        override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) {
            Log.w(TAG, "start discovery failed: $serviceType, code=$errorCode")
            onDiscoveryError("discovery failed: $errorCode")
        }

        override fun onDiscoveryStopped(serviceType: String) {
            Log.i(TAG, "discovery stopped: $serviceType")
        }

        override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) {
            Log.w(TAG, "stop discovery failed: $serviceType, code=$errorCode")
        }

        override fun onServiceFound(info: NsdServiceInfo) {
            Log.i(TAG, "service found: ${info.serviceName} type=${info.serviceType}")
            this@AdbMdns.onServiceFound(info)
        }

        override fun onServiceLost(info: NsdServiceInfo) {
            this@AdbMdns.onServiceLost(info)
        }
    }

    companion object {
        const val TLS_CONNECT = "_adb-tls-connect._tcp"
        const val TLS_PAIRING = "_adb-tls-pairing._tcp"
        private const val TAG = "AdbMdns"
        private const val MAX_RESOLVE_RETRIES = 5
        private const val RESOLVE_RETRY_DELAY_MS = 800L
        private const val RESOLVE_TIMEOUT_MS = 1500L
    }
}