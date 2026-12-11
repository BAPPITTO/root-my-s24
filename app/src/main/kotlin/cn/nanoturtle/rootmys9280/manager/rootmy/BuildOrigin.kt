package cn.nanoturtle.rootmys9280.manager.rootmy

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import java.security.MessageDigest

/**
 * Determine whether this APK is an **official build**.
 *
 * ## Why this is needed
 *
 * This repository is frequently forked for self-compilation and self-release. If those builds
 * do not change the upload endpoint, their runtime statistics (success rate, etc.) are sent to
 * the official server and mixed with genuine data. Previously, the server could not distinguish
 * them because uploads contained only the device model, system, and version, with no identity data.
 *
 * ## Why use the signature instead
 *
 * The criterion must be usable while remaining **impossible for clients to forge as official**:
 *
 * | Criterion | Can a fork forge it? |
 * |---|---|
 * | Package name | Yes (change applicationId) |
 * | Version / build hash | Yes (set it to anything) |
 * | Compile-time constant | Yes (change the source) |
 * | **APK signing certificate** | **No** (the official keystore is unavailable) |
 *
 * This reads the **SHA-256 of this APK's signing certificate** and compares it with the
 * official fingerprint embedded at compile time. The official keystore is not in the repository,
 * so a fork signed with its own key cannot match.
 *
 * Note: this is not a security boundary (the root tool itself elevates privileges). It exists
 * only to **keep the statistics clean** and prevent server-provided payload manifests from
 * conflicting with custom payloads in forks. Forging it offers no benefit.
 */
object BuildOrigin {

    private const val TAG = "BuildOrigin"

    /**
     * SHA-256 fingerprint of the official signing certificate (lowercase hexadecimal).
     *
     * Obtained from an APK signed with the official release keystore:
     *   CN=S9280Root, O=RootMyS9280, C=CN
     * Update this value whenever the signing key changes, or official packages will be
     * classified as third-party.
     */
    private const val OFFICIAL_CERT_SHA256 =
        "12daafaaa2beea11c6ec6c6353d4899331b0fbe15e17c20c887e0a4510ade9af"

    /** SHA-256 of the current APK's signing certificate; returns null if unavailable. */
    fun signatureSha256(context: Context): String? = runCatching {
        val pm = context.packageManager
        val info =
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                pm.getPackageInfo(context.packageName, PackageManager.GET_SIGNING_CERTIFICATES)
            } else {
                @Suppress("DEPRECATION")
                pm.getPackageInfo(context.packageName, PackageManager.GET_SIGNATURES)
            }

        val certs =
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                val si = info.signingInfo ?: return null
                if (si.hasMultipleSigners()) si.apkContentsSigners else si.signingCertificateHistory
            } else {
                @Suppress("DEPRECATION") info.signatures
            }

        val first = certs?.firstOrNull() ?: return null
        MessageDigest.getInstance("SHA-256")
            .digest(first.toByteArray())
            .joinToString("") { "%02x".format(it) }
    }.getOrElse {
        Log.w(TAG, "Failed to read signing certificate: ${it.message}")
        null
    }

    /**
     * Whether this is an official build.
     *
     * If the signature cannot be read (rare ROM/hardening environments), **classify as
     * third-party**: better to omit official data than mix in data from an unknown source.
     */
    fun isOfficial(context: Context): Boolean {
        val sig = signatureSha256(context) ?: return false
        val ok = sig.equals(OFFICIAL_CERT_SHA256, ignoreCase = true)
        if (!ok) {
            Log.i(TAG, "Non-official signature (${sig.take(16)}…): statistics will not be uploaded and the online payload manifest will not be used")
        }
        return ok
    }
}
