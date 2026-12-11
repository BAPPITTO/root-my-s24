package moe.shizuku.manager.adb

import android.util.Log

/**
 * JNI wrapper for the SPAKE2 pairing context.
 *
 * Note: the package and class name must remain `moe.shizuku.manager.adb.PairingContext`.
 * JNI_OnLoad in libadb.so uses RegisterNatives to bind to this class; changing the package
 * causes FindClass to fail during System.loadLibrary("adb").
 *
 * Protocol implementation is from Shizuku (Apache-2.0); this file is a compatibility port.
 */
internal class PairingContext private constructor(private val nativePtr: Long) {

    val msg: ByteArray

    init {
        msg = nativeMsg(nativePtr)
    }

    fun initCipher(theirMsg: ByteArray) = nativeInitCipher(nativePtr, theirMsg)

    fun encrypt(`in`: ByteArray) = nativeEncrypt(nativePtr, `in`)

    fun decrypt(`in`: ByteArray) = nativeDecrypt(nativePtr, `in`)

    fun destroy() = nativeDestroy(nativePtr)

    private external fun nativeMsg(nativePtr: Long): ByteArray

    private external fun nativeInitCipher(nativePtr: Long, theirMsg: ByteArray): Boolean

    private external fun nativeEncrypt(nativePtr: Long, inbuf: ByteArray): ByteArray?

    private external fun nativeDecrypt(nativePtr: Long, inbuf: ByteArray): ByteArray?

    private external fun nativeDestroy(nativePtr: Long)

    companion object {

        fun create(password: ByteArray): PairingContext? {
            val nativePtr = nativeConstructor(true, password)
            return if (nativePtr != 0L) PairingContext(nativePtr) else null
        }

        @JvmStatic
        private external fun nativeConstructor(isClient: Boolean, password: ByteArray): Long
    }
}

/** Load libadb.so (includes SPAKE2 pairing implementation). arm64-v8a only. */
fun loadAdbLibrary(): Boolean = try {
    System.loadLibrary("adb")
    Log.d("AdbPairClient", "libadb.so loaded")
    true
} catch (t: Throwable) {
    Log.e("AdbPairClient", "Failed to load libadb.so", t)
    false
}
