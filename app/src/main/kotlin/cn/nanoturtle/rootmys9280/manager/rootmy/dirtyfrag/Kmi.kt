package cn.nanoturtle.rootmys9280.manager.rootmy.dirtyfrag

/**
 * Kernel KMI (Kernel Module Interface) identification and exploit-engine routing.
 *
 * Why this layer is needed: **the same vulnerability can have very different reachability
 * across kernel branches**. Our test results (see FEASIBILITY_VERDICT.md in samsung_root_research):
 *
 * | Kernel branch | DirtyFrag (in-place decrypt to write page cache) | GhostLock (CVE-2026-43499) |
 * |---|---|---|
 * | 5.10 / 5.15 | ✅ Reachable (legacy `ip_append_page` attaches pages directly) | Requires per-device calibration |
 * | 6.1.75+ | ❌ Unreachable (`__ip_append_data` lacks `MSG_SPLICE_PAGES`) | ✅ Primary path |
 * | 6.5 / 6.6+ | ✅ Reachable (`splice_to_socket`) | — |
 *
 * Engine selection must therefore follow KMI, not the "device model" or "firmware prefix":
 * all S9280 variants fall in the 6.1 gap and can use only GhostLock, while W23 (5.10.236)
 * must use DirtyFrag despite belonging to the same Heart of the World series.
 *
 * The KMI string format matches Android GKI: `android{API}-{major}.{minor}`,
 * for example `android12-5.10` and `android14-6.1`.
 */
object Kmi {

    /** Supported engines. */
    enum class Engine {
        /** CVE-2026-43499 (forged rt_mutex waiter) + KernelSU late-load. */
        GHOSTLOCK,

        /** ESP-in-UDP in-place decryption to write page cache + permissive LKM + ksud late-load. */
        DIRTYFRAG,
    }

    /**
     * Parse the KMI from the kernel release string.
     *
     * Input examples:
     * - `5.10.236-android12-9-2755199-abW9023ZCSAIZF1` → `android12-5.10`
     * - `6.1.145-android14-11-3254743-abS9280ZCS6DZH3` → `android14-6.1`
     * - `6.12.76-android16-8-...`                      → `android16-6.12`
     *
     * Returns null on parse failure (higher layers should act conservatively rather than guess
     * when evidence is insufficient).
     */
    fun fromKernelRelease(release: String): String? {
        val text = release.trim()
        if (text.isEmpty()) return null

        // 1) Kernel major/minor version: take the first three consecutive numeric components,
        // using only the first two.
        val kernel = Regex("^(\\d+)\\.(\\d+)\\.(\\d+)").find(text) ?: return null
        val major = kernel.groupValues[1]
        val minor = kernel.groupValues[2]

        // 2) Android API version: prefer "androidNN" in the string (Samsung kernel strings always include it).
        val apiFromKernel = Regex("android(\\d+)").find(text)?.groupValues?.get(1)

        // 3) Fallback: use the SDK mapping for ro.build.version.release (a few kernel strings
        // omit androidNN).
        val api = apiFromKernel ?: return null

        return "android$api-$major.$minor"
    }

    /**
     * Whether the DirtyFrag primitive is reachable on this KMI.
     *
     * This is based on the kernel's UDP send-path implementation (see the reachability matrix
     * in FEASIBILITY_VERDICT.md), not an estimated probability; the criterion comes from
     * vmlinux disassembly and on-device probes.
     */
    fun dirtyFragReachable(kmi: String?): Boolean {
        if (kmi.isNullOrBlank()) return false
        // Legacy ip_append_page attaches pages directly, so the primitive works.
        if (kmi.startsWith("android12-5.10")) return true
        if (kmi.startsWith("android13-5.10")) return true
        if (kmi.startsWith("android13-5.15")) return true
        if (kmi.startsWith("android14-5.15")) return true
        // splice_to_socket from 6.5 onward is also reachable.
        if (kmi.startsWith("android15-6.6")) return true
        if (kmi.startsWith("android16-6.6")) return true
        if (kmi.startsWith("android16-6.12")) return true
        if (kmi.startsWith("android17-6.12")) return true
        // 6.1 branch (android14-6.1): a partial backport breaks MSG_SPLICE_PAGES, so pages
        // cannot enter the skb. Explicitly mark it unreachable to avoid a futile attempt that
        // could still pollute the page cache.
        return false
    }

    /**
     * Select an engine for this KMI.
     *
     * GhostLock remains available on every device as long as calibration matches, so switch
     * to it only when **DirtyFrag is reachable**; otherwise, fall back to GhostLock.
     */
    fun engineFor(kmi: String?): Engine =
        if (dirtyFragReachable(kmi)) Engine.DIRTYFRAG else Engine.GHOSTLOCK

    /** Asset name for DirtyFrag's permissive LKM (selected by KMI, following GhostSam naming). */
    fun dirtyFragLkmAsset(kmi: String): String = "dfr_lkm-$kmi.ko"
}
