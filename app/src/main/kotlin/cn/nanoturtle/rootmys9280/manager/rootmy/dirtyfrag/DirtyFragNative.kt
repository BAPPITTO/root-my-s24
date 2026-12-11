package cn.nanoturtle.rootmys9280.manager.rootmy.dirtyfrag

import android.util.Log

/**
 * Native facade for the DirtyFrag engine (netlink xfrm / splice / HMAC).
 *
 * Why this must be native: see `app/src/main/cpp/CMakeLists.txt`. IpSecManager manages
 * the SA SPI, `alg_trunc_len` (ICV length), and UDP encapsulation ports entirely within
 * the framework and exposes no way to read them back; `splice(2)`/`vmsplice(2)` have no
 * public Java API.
 *
 * The library is small (a few files, no third-party dependencies). AES-256 decryption and
 * HMAC-SHA256 are implemented here according to FIPS 197 / RFC 2104 and verified against
 * standard test vectors.
 */
object DirtyFragNative {

    private const val TAG = "DirtyFragNative"

    init {
        System.loadLibrary("dfr")
    }

    /** Set the key and ICV truncation length (bits). Returns 0 on success or -errno. */
    @JvmStatic
    external fun nativeInit(aesKey: ByteArray, authKey: ByteArray, truncBits: Int): Int

    /** Install an xfrm SA. Returns 0 on success or -errno. */
    @JvmStatic
    external fun nativeSaAdd(spi: Int, encapPort: Int): Int

    /** Delete an xfrm SA. */
    @JvmStatic
    external fun nativeSaDel(spi: Int): Int

    /** Open a receive socket bound to 127.0.0.1:port with UDP_ENCAP=ESPINUDP declared. */
    @JvmStatic
    external fun nativeOpenEncapSocket(port: Int): Int

    /** Open a regular UDP send socket bound to srcPort and connected to dstPort. */
    @JvmStatic
    external fun nativeOpenSenderSocket(srcPort: Int, dstPort: Int): Int

    /** Rewrite file page cache in 16-byte blocks (the primitive itself). */
    @JvmStatic
    external fun nativeWriteBlock16(
        udpFd: Int,
        path: String,
        offset: Long,
        spi: Int,
        seq: Int,
        desired: ByteArray,
        icvLen: Int,
    ): Int

    /** Close an fd. */
    @JvmStatic
    external fun nativeClose(fd: Int): Int

    /**
     * Actively probe whether a native call actually works and record the reason for failure.
     *
     * A successful loadLibrary **does not mean** the call will work: JNI resolves the
     * implementation by "class name + method name + signature", and if R8 rewrites any of
     * these names, the first call throws UnsatisfiedLinkError. Make an actual call here and
     * include the exception type to avoid the misleading diagnosis "library not loaded".
     */
    fun probe(): String? =
        try {
            nativeSaDel(0)
            null
        } catch (t: Throwable) {
            Log.w(TAG, "Native probe failed", t)
            "${t.javaClass.simpleName}: ${t.message}"
        }

    fun isAvailable(): Boolean = probe() == null

    /** Convert -errno to readable text. */
    fun describe(code: Int): String =
        if (code >= 0) "ok" else "-${-code} ${errnoName(-code)}"

    private fun errnoName(e: Int): String =
        when (e) {
            1 -> "EPERM"
            13 -> "EACCES"
            17 -> "EEXIST"
            22 -> "EINVAL"
            2 -> "ENOENT"
            3 -> "ESRCH"
            5 -> "EIO"
            90 -> "EMSGSIZE"
            105 -> "ENOBUFS"
            95 -> "EOPNOTSUPP"
            else -> "errno"
        }
}
