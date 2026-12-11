package cn.nanoturtle.rootmys9280.manager.rootmy

import rikka.shizuku.Shizuku
import android.app.Application
import cn.nanoturtle.rootmys9280.manager.BuildConfig
import cn.nanoturtle.rootmys9280.manager.logI
import cn.nanoturtle.rootmys9280.manager.rootmy.dirtyfrag.DfDeviceCheck
import cn.nanoturtle.rootmys9280.manager.rootmy.dirtyfrag.DirtyFragEngine
import cn.nanoturtle.rootmys9280.manager.rootmy.dirtyfrag.Kmi
import android.content.ContentValues
import android.os.Build
import android.os.Environment
import android.os.SystemClock
import android.provider.MediaStore
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import cn.nanoturtle.rootmys9280.manager.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import android.util.Log
import java.io.File
import java.io.FileOutputStream
import java.io.OutputStreamWriter

/**
 * Root-flow ViewModel:
 * 1. Check/request Shizuku permission.
 * 2. Push the payload from assets to /data/local/tmp.
 * 3. Trigger CVE-2026-43499 with LD_PRELOAD.
 * 4. Wait for the root marker.
 * 5. KernelSU late-load
 *
 * Target: SM-S24 series (S9210/S9260/S9280) + mainland China Z Fold6.
 *  - Mainland China: DZF2 (covers DZE2–DZG1, payload cve-2026-43499) /
 *    BYH7 (One UI 7, payload cve-2026-43499-byh7).
 *  - Mainland China Z Fold6: same GKI build ID as S24; verified to use the DZF2 payload
 *    (cve-2026-43499).
 *  - Hong Kong/Taiwan: same-build payloads are shared—DZE2 (range DZE2–DZG1, payload
 *    cve-2026-43499-dze2) / CZA1 (One UI 8.0).
 *  - US S24+ (S926U1) DZE2: string-section offsets differ from Hong Kong, so it has a
 *    separate payload, cve-2026-43499-dze2-xaa (issue #10).
 *  - DZG1 is disabled: its payload caused silent crashes early in on-device testing and shares
 *    a build ID with DZF2, so use the DZF2 payload instead.
 */
    /**
     * Extract the build ID from the kernel release:
     * `6.1.162-android14-11-34343818-abS928BXXU6EZJB` -> `34343818`.
     * Returns null if unavailable (the caller decides whether to allow or block).
     */
    private fun kernelBuildNumberOf(kernelRelease: String): String? =
        Regex("-([0-9]{5,})-ab").find(kernelRelease)?.groupValues?.get(1)

class RootViewModel(app: Application) : AndroidViewModel(app) {
    private val app: Application = app

    /**
     * Crash-recovery log: the exploit may trigger a kernel panic/reboot (One UI 7 testing once
     * showed "the phone rebooted immediately after gaining root"), losing in-memory logs.
     * Append each log line to this file in real time (fsync to disk), then restore it after the
     * app restarts so export/diagnosis does not lose logs.
     */
    private val persistFile: File by lazy { File(app.filesDir, "rootflow.log") }

    /** Device/firmware identifier (e.g. SM-S9280 or S9280ZCS6DZF2) for export filenames;
     * persisted so it remains available after a crash. */
    private var deviceBuildTag: String
        get() = app.getSharedPreferences(PREFS_SETTINGS, android.content.Context.MODE_PRIVATE)
            .getString(KEY_DEVICE_BUILD_TAG, null) ?: "unknown"
        set(value) {
            app.getSharedPreferences(PREFS_SETTINGS, android.content.Context.MODE_PRIVATE)
                .edit().putString(KEY_DEVICE_BUILD_TAG, value).apply()
        }

    /** Root engine: choose between GhostLock (43499) and SamTimer (98260). */
    enum class Engine { GHOSTLOCK_43499, SAMTIMER_98260 }

    /** Target system version (determines which exploit payload to use). Grouped by region:
     * mainland China / Hong Kong-Taiwan / Korea. */
    enum class FirmwareVersion(
        val assetName: String,
        /** System version (e.g. One UI 8.5). */
        val label: String,
        /** Supported device model (e.g. SM-S9280 mainland China variant). */
        val device: String,
        /** Supported system range (e.g. DZE2–DZG1). */
        val range: String,
        val region: Region,
        /** KernelSU driver asset name (selected by kernel family). */
        val ksud: String,
        /** Whether verified on-device (false = shown only when "Untested payloads" is enabled in Settings). */
        val tested: Boolean = true,
        val enabled: Boolean = true,
        /** Root engine to use; defaults to GhostLock (43499), while SamTimer uses the 98260 UMH pipe chain. */
        val engine: Engine = Engine.GHOSTLOCK_43499,
        /**
         * **Kernel build ID** supported by this payload (e.g. `34343818`, the `-<build>-ab...`
         * component in `uname -r`).
         *
         * The shared 98260 payload is calibrated by kernel build only: EZIF / EZJ1 / EZJB /
         * EZJD and other userspace updates share the same kernel. Use the kernel build ID to
         * determine coverage instead of adding an entry for every update.
         * If null, fall back to comparing firmware build IDs (GhostLock payloads remain calibrated
         * individually by firmware build).
         */
        val kernelBuildNumber: String? = null,
    ) {
        // -- Mainland China (stable in on-device testing) --
        // Tested coverage extends to DZH3: cloud logs show the payload succeeded on mainland
        // China S9280/S9210 DZH3 (#44, #71). The previous DZE2–DZG1 range incorrectly flagged
        // these builds as mismatched.
        DZF2("cve-2026-43499", "One UI 8.5", "S24 series · Mainland China", "DZE2–DZH3", Region.CHINA, "ksud-selected"),
        BYH7("cve-2026-43499-byh7", "One UI 7", "SM-S9210 Mainland China", "BYH7", Region.CHINA, "ksud-selected"),
        // -- Mainland China Z Fold6 -- shares the S24 GKI build ID and is verified to use DZF2 successfully.
        ZFOLD6("cve-2026-43499", "One UI 8.5", "SM-F9580 Mainland China Z Fold6", "Z Fold6 (shared DZF2 payload)", Region.CHINA, "ksud-selected"),
        // -- Mainland China S25 series -- Android 15 / kernel 6.6.98 (different kernel family from S24's 6.1.145).
        //    CZG1 payload calibrated separately (struct page slab_cache offset 0x08; KSU uses android15-6.6).
        CZG1("cve-2026-43499-czg1", "One UI 8.5", "SM-S9310/S9360/S9380 Mainland China S25", "CZG1 (kernel 6.6)", Region.CHINA, "ksud-android15-6.6"),
        // -- Mainland China S24 Ultra One UI 8.0 (kernel 6.1.128, build ID 2755301) --
        // Same kernel version as Hong Kong CZA1 but a different build ID; code-section symbols
        // match, while data-section offsets are +0x10000.
        CZA1_CHC("cve-2026-43499-cza1-chc", "One UI 8.0", "S24 series · Mainland China", "CHC CZA1", Region.CHINA, "ksud-selected"),
        // This previously contained a duplicate "DZH3 · KSU 3.3.0" entry that used the same
        // payload as DZF2 with only a different ksud. KSU driver versions now have a separate
        // option card on the device page (the server can change its recommendation remotely);
        // duplicate cards for the same firmware caused confusion, so the entry was removed.
        // CHC CZB2: separately calibrated payload (kernel 6.1.128, build ID 2755301) + ksud 32525.
        CZB2_CHC("cve-2026-43499-czb2", "One UI 8.0", "S24 series · Mainland China", "CHC CZB2", Region.CHINA, "ksud-czb2-32525", tested = false),
        // -- Hong Kong/Taiwan (stable in on-device testing) -- These regions share payloads for
        // matching build IDs; Taiwan devices use the Hong Kong entry.
        // (Hong Kong DZE2 kmalloc_caches=0x176c6f8 differs from mainland China 0x176cbb8;
        // do not use the DZF2 payload.)
        CZA1("cve-2026-43499-cza1", "One UI 8.0", "S24 series · International (Hong Kong/Taiwan)", "CZA1", Region.HONGKONG_TAIWAN, "ksud-selected"),
        DZE2("cve-2026-43499-dze2", "One UI 8.5", "S24 series · International (Hong Kong/Taiwan)", "DZE2–DZG1", Region.HONGKONG_TAIWAN, "ksud-selected"),
        // Taiwan S24+ (SM-S9260, e2q) DZG1: verified with the Hong Kong DZE2 payload
        // (single-device report, issue #3).
        S9260TW_DZE2("cve-2026-43499-dze2", "One UI 8.5", "S24 series · Taiwan S24+", "DZE2–DZG1", Region.HONGKONG_TAIWAN, "ksud-selected"),
        // US S24+ (SM-S926U1, e2q) DZE2: same build ID 33419968 as Hong Kong, but different
        // .rodata string-section offsets (nfnetlink_log 0x16a61b8 vs 0x16a61e6 in Hong Kong).
        // The p0 fingerprint was regenerated for the US kernel (one qword differs among 32);
        // see calibration report docs/dze2-xaa-target-complete.md.
        //
        // ⚠ Not released in v3.5.1: this payload has not been tested on an S926U1 device (only
        // calibrated and statically audited). Uncomment it after on-device feedback; the asset
        // is staged in app/unreleased-payloads/ (see its README).
        // S926U1DZE2("cve-2026-43499-dze2-xaa", "One UI 8.5", "SM-S926U1 US S24+", "DZE2", Region.HONGKONG_TAIWAN, "ksud-selected", tested = false),

        // -- The following payloads were ported from RootMyGalaxy (runtime KASLR calibration,
        // not tested by this app) --
        // Enable "Show untested payloads" in Settings to display them in the firmware selector.
        // Kernel family -> ksud: 5.15=android13-5.15, 6.1=ksud-selected, 6.6=android15-6.6,
        // 6.12=android16-6.12.
        // -- S23 series (Android 13/14, kernel 5.15) --
        S9110FZE3("cve-2026-43499-S9110ZCS8FZE3", "One UI 7", "SM-S9110 Mainland China S23", "FZE3", Region.CHINA, "ksud-android13-5.15", tested = false),
        S9110FZG1("cve-2026-43499-S9110ZCS8FZG1", "One UI 7", "SM-S9110 Mainland China S23", "FZG1", Region.CHINA, "ksud-android13-5.15", tested = false),
        S9160FZE3("cve-2026-43499-S9160ZCS8FZE3", "One UI 7", "SM-S9160 Mainland China S23+", "FZE3", Region.CHINA, "ksud-android13-5.15", tested = false),
        S9160FZG1("cve-2026-43499-S9160ZCS8FZG1", "One UI 7", "SM-S9160 Mainland China S23+", "FZG1", Region.CHINA, "ksud-android13-5.15", tested = false),
        S9160HFZE3("cve-2026-43499-S9160ZHS8FZE3", "One UI 7", "SM-S9160 Hong Kong S23+", "FZE3", Region.HONGKONG_TAIWAN, "ksud-android13-5.15", tested = false),
        S9180FZE3("cve-2026-43499-S9180ZCS8FZE3", "One UI 7", "SM-S9180 Mainland China S23 Ultra", "FZE3", Region.CHINA, "ksud-android13-5.15", tested = false),
        S9180FZG1("cve-2026-43499-S9180ZCS8FZG1", "One UI 7", "SM-S9180 Mainland China S23 Ultra", "FZG1", Region.CHINA, "ksud-android13-5.15", tested = false),
        // -- S24 series (Android 14, kernel 6.1) --
        S9210DZE2("cve-2026-43499-S9210ZCS6DZE2", "One UI 8.5", "S24 series · Mainland China", "DZE2", Region.CHINA, "ksud-selected", tested = false),
        S9210DZF2("cve-2026-43499-S9210ZCS6DZF2", "One UI 8.5", "S24 series · Mainland China", "DZF2", Region.CHINA, "ksud-selected", tested = false),
        S9210DZG1("cve-2026-43499-S9210ZCS6DZG1", "One UI 8.5", "S24 series · Mainland China", "DZG1", Region.CHINA, "ksud-selected", tested = false),
        S9210DZI1("cve-2026-43499-S9210ZCS6DZI1", "One UI 8.5", "S24 series · Mainland China", "DZI1", Region.CHINA, "ksud-selected", tested = true),
        S9210HDZG1("cve-2026-43499-S9210ZHS6DZG1", "One UI 8.5", "S24 series · International", "DZG1", Region.HONGKONG_TAIWAN, "ksud-selected", tested = false),
        S9260DZE2("cve-2026-43499-S9260ZCS6DZE2", "One UI 8.5", "S24 series · Mainland China", "DZE2", Region.CHINA, "ksud-selected", tested = false),
        S9260DZF2("cve-2026-43499-S9260ZCS6DZF2", "One UI 8.5", "S24 series · Mainland China", "DZF2", Region.CHINA, "ksud-selected", tested = false),
        S9260DZG1("cve-2026-43499-S9260ZCS6DZG1", "One UI 8.5", "S24 series · Mainland China", "DZG1", Region.CHINA, "ksud-selected", tested = false),
        S9280DZE2("cve-2026-43499-S9280ZCS6DZE2", "One UI 8.5", "S24 series · Mainland China", "DZE2", Region.CHINA, "ksud-selected", tested = false),
        S9280DZF2("cve-2026-43499-S9280ZCS6DZF2", "One UI 8.5", "S24 series · Mainland China", "DZF2", Region.CHINA, "ksud-selected", tested = false),
        S9280DZG1("cve-2026-43499-S9280ZCS6DZG1", "One UI 8.5", "S24 series · Mainland China", "DZG1", Region.CHINA, "ksud-selected", tested = false),
        S9280HDZG1("cve-2026-43499-S9280ZHS6DZG1", "One UI 8.5", "S24 series · International", "DZG1", Region.HONGKONG_TAIWAN, "ksud-selected", tested = false),
        // S9210 Hong Kong One UI 8.0 (Android 16 / kernel 6.1.128 / build ID 31999054),
        // adapted for issue #20. Same kernel build ID as e3q CZA1, but e1q is Exynos 2400 and
        // e3q is Snapdragon 8 Gen 3; 25 of 90 identically named offsets differ, so these payloads
        // are **not interchangeable** and require separate calibration.
        S9210CZD2("cve-2026-43499-S9210ZHS5CZD2", "One UI 8.0", "SM-S9210 Hong Kong Galaxy S24", "CZD2", Region.HONGKONG_TAIWAN, "ksud-selected", tested = false),
        // SM-S9260 Hong Kong S24+ One UI 8.0 (Android 16 / kernel 6.1.128 / **build ID 31999054**),
        // adapted for issue #6. All 100,754 kernel symbols match S9210 Hong Kong CZD2 (using CZD2
        // as the template); the only image difference is a .rodata string offset
        // (nfnetlink_log 0x0161b7e3 -> 0x0161b835, remeasured against this device's Image);
        // remove_waiter is byte-for-byte identical. Note: Hong Kong CZA1 with the same build ID
        // has **different addresses**; using CZA1 previously stalled at P0 leakage in all 180
        // attempts. First release uses a gamma one-to-one validation; PI window is 125 ms
        // (300 ms caused a panic on EZIF testing).
        S9260CZC1("cve-2026-43499-S9260ZHS5CZC1", "One UI 8.0", "SM-S9260 Hong Kong Galaxy S24+", "CZC1", Region.HONGKONG_TAIWAN, "ksud-selected", tested = false),
        // -- S25 series (Android 15, kernel 6.6) --
        S9310CZG1("cve-2026-43499-S9310ZCSCCZG1", "One UI 8.5", "SM-S9310 Mainland China S25", "CZG1", Region.CHINA, "ksud-android15-6.6", tested = false),
        S9360CZG1("cve-2026-43499-S9360ZCSCCZG1", "One UI 8.5", "SM-S9360 Mainland China S25+", "CZG1", Region.CHINA, "ksud-android15-6.6", tested = false),
        S9370CZG1("cve-2026-43499-S9370ZCS9CZG1", "One UI 8.5", "SM-S9370 Mainland China S25 series", "CZG1", Region.CHINA, "ksud-android15-6.6", tested = false),
        S9370CZF1("cve-2026-43499-S9370ZCU8CZF1", "One UI 8.5", "SM-S9370 Mainland China S25 series", "CZF1", Region.CHINA, "ksud-android15-6.6", tested = false),
        S9370HCZG1("cve-2026-43499-S9370ZHS9CZG1", "One UI 8.5", "SM-S9370 Hong Kong S25 series", "CZG1", Region.HONGKONG_TAIWAN, "ksud-android15-6.6", tested = false),
        S9380BZA1("cve-2026-43499-S9380ZCS8BZA1", "One UI 8.5", "SM-S9380 Mainland China S25 Ultra", "BZA1", Region.CHINA, "ksud-android15-6.6", tested = false),
        S9380BZC1("cve-2026-43499-S9380ZCS9BZC1", "One UI 8.5", "SM-S9380 Mainland China S25 Ultra", "BZC1", Region.CHINA, "ksud-android15-6.6", tested = false),
        S9380CZG1("cve-2026-43499-S9380ZCSCCZG1", "One UI 8.5", "SM-S9380 Mainland China S25 Ultra", "CZG1", Region.CHINA, "ksud-android15-6.6", tested = false),
        S9380CZF1("cve-2026-43499-S9380ZCUBCZF1", "One UI 8.5", "SM-S9380 Mainland China S25 Ultra", "CZF1", Region.CHINA, "ksud-android15-6.6", tested = false),
        // -- S26 series (Android 16, kernel 6.12) --
        S9420AZG1("cve-2026-43499-S9420ZCS4AZG1", "One UI 9", "SM-S9420 Mainland China S26", "AZG1", Region.CHINA, "ksud-android16-6.12", tested = false),
        S9470AZG1("cve-2026-43499-S9470ZCS4AZG1", "One UI 9", "SM-S9470 Mainland China S26+", "AZG1", Region.CHINA, "ksud-android16-6.12", tested = false),
        S9480AZG1("cve-2026-43499-S9480ZCS4AZG1", "One UI 9", "SM-S9480 Mainland China S26 Ultra", "AZG1", Region.CHINA, "ksud-android16-6.12", tested = false),
        // -- Foldables --
        F7310GZF1("cve-2026-43499-F7310TBS9GZF1", "One UI 7", "SM-F7310 Mainland China Z Flip5", "GZF1", Region.CHINA, "ksud-android13-5.15", tested = false),
        F7410DZF2("cve-2026-43499-F7410ZCS4DZF2", "One UI 8.5", "SM-F7410 Mainland China Z Flip6", "DZF2 (same as S24 firmware)", Region.CHINA, "ksud-selected", tested = false),
        F7410DZG3("cve-2026-43499-F7410ZCS4DZG3", "One UI 8.5", "SM-F7410 Mainland China Z Flip6", "DZG3", Region.CHINA, "ksud-selected", tested = false),
        // -- Korean variant (separately calibrated b6q payload + dedicated 32601 driver) --
        // On-device feedback confirmed success on 2026-10-18, beta.191 (issue #16); marked tested
        // starting with v3.5.1.
        F741NDZE1("cve-2026-43499-F741NKSS4DZE1", "One UI 8.5", "SM-F741N Korea Z Flip6", "DZE1", Region.KOREA, "ksud-f741n-32601", tested = true),
        // -- European variant (separately calibrated e3q payload + dedicated 32601 driver) --
        // SM-S928B (EZIF) One UI 9.0 / kernel 6.1.162 (build ID 34343818): upgraded from 6.1.145.
        // Migrated 25 symbols using Hong Kong DZE2 as a template and regenerated the P0 fingerprint.
        // On-device testing succeeded on 2026-10-23; marked tested starting with this release.
        S928BEZIF("cve-2026-43499-S928BXXU6EZIF", "One UI 9.0", "SM-S928B European S24 Ultra", "EZIF", Region.HONGKONG_TAIWAN, "ksud-ezif-32601", tested = true),
        // SM-S9280 (Hong Kong TGY S24 Ultra) One UI 9.0 / kernel 6.1.162 (build ID 34343818):
        // same kernel build as S928B EZIF, but the P0 fingerprint was regenerated for this device's
        // Image (6 of 256 qwords differ from S928B) and all symbol offsets were recalculated (23
        // entries match S928B). The target device S9280ZHU6EZIF was confirmed to run the same
        // kernel, and KASLR/tracefs were verified. The root chain (fops) still needs on-device
        // confirmation, so it remains marked untested.
        // Calibration source: Root-My-Galaxy-Payloads src/targets/e3q-S9280ZHU6EZIF (2026-10-25).
        // SM-S721B（Galaxy S24 FE，r12s / Exynos 2400e）One UI 9.0 / kernel 6.1.162-android14-11：
        // The release string has no -<build>-ab<suffix> suffix, so it is not the same kernel as
        // S24. The 98260 payload was recalibrated for this kernel
        // (app/src/main/cpp/targets/S721BXXUEEZIF/offsets.h) and awaits device testing (issue #49).
        S721BEZIF(
            "cve-2026-43499",
            "One UI 9.0",
            "SM-S721B European S24 FE",
            "EZIF",
            Region.HONGKONG_TAIWAN,
            "ksud-32525",
            tested = false,
            engine = Engine.SAMTIMER_98260,
        ),

        S9280EZIF(
              "cve-2026-43499-S9280ZHU6EZIF",
              "One UI 9.0",
              "SM-S9280 Hong Kong S24 Ultra",
              "EZIF",
              Region.HONGKONG_TAIWAN,
              // Default 3.2.5: tested on EZIF. Some 3.3.0 KDP ksud variants either return
              // late-load rc=0 without loading the module or panic on EZIF, so they are not the
              // default for now.
              "ksud-32525",
              tested = true,
              engine = Engine.SAMTIMER_98260,
              kernelBuildNumber = "34343818",
          ),
        // SM-S921E (international S24, e1q / Exynos 2400) One UI 9.0 / kernel 6.1.162
        // (build ID 34343818): same kernel build as EZIF. Issue #33 testing (v3.6.0 build 263)
        // confirmed the 98260 UAF engine + 3.2.5 driver works directly (engine=SAMTIMER_98260,
        // ksud-32525 in logs); KNOX remains intact.
        // SM-S9280 mainland China DZJ3 (One UI 8.5 / kernel 6.1.145 / build ID 3254743),
        // community 98260 target: PR #44 / issue #40.
        S9280DZJ3(
            "cve-2026-43499",
            "One UI 8.5",
            "SM-S9280 Mainland China",
            "DZJ3",
            Region.CHINA,
            "ksud-32525",
            tested = false,
            engine = Engine.SAMTIMER_98260,
        ),
        S921EDZIF(
            "cve-2026-43499-S9280ZHU6EZIF",
            "One UI 9.0",
            "SM-S921E International S24",
            "DZIF",
            Region.HONGKONG_TAIWAN,
            "ksud-32525",
            tested = true,
            engine = Engine.SAMTIMER_98260,
            kernelBuildNumber = "34343818",
        ),

        // -- EZJ1 (One UI 9.0 / kernel 6.1.162 / build ID 34343818) --
        // Same kernel as EZIF, with a different build string; 43499 is fixed, so use the 98260
        // engine. Cloud logs (last 45 days): 22 independent installs on S928BXXS6EZJ1 and four
        // on S9280ZHS6EZJ1 succeeded with 98260. Keep a separate entry to prevent EZJ1 users from
        // selecting the GHOSTLOCK EZIF entry (3.6% success rate).
        S928BEZJ1(
            "cve-2026-43499",
            "One UI 9.0",
            "SM-S928B European S24 Ultra",
            "EZJ1",
            Region.HONGKONG_TAIWAN,
            "ksud-32525",
            tested = true,
            engine = Engine.SAMTIMER_98260,
            kernelBuildNumber = "34343818",
        ),
        S9280EZJ1(
            "cve-2026-43499",
            "One UI 9.0",
            "SM-S9280 Hong Kong S24 Ultra",
            "EZJ1",
            Region.HONGKONG_TAIWAN,
            "ksud-32525",
            tested = true,
            engine = Engine.SAMTIMER_98260,
            kernelBuildNumber = "34343818",
        ),
        // EZJB (second update in 2026-10): the kernel string remains
        // 6.1.162-android14-11-34343818-abS928BXXU6EZJB, the **same kernel** as EZIF/EZJ1 with
        // only a userspace update (battery-drain fix), so 98260 still works. Cloud logs already
        // show two independent installs succeeding on EZJB; the matching kernel build means the
        // EZJ1 result applies.
        S928BEZJB(
            "cve-2026-43499",
            "One UI 9.0",
            "SM-S928B European S24 Ultra",
            "EZJB",
            Region.HONGKONG_TAIWAN,
            "ksud-32525",
            tested = true,
            engine = Engine.SAMTIMER_98260,
            kernelBuildNumber = "34343818",
        ),
        // -- Foldables / W-series devices / Korean variants share recent payloads (per logs) --
        // F9560ZCS4DZH5: 14 independent installs succeeded with DZF2 (plus two manual successes in issue #36).
        F9560DZH5("cve-2026-43499", "One UI 8.5", "SM-F9560 Hong Kong Z Fold6", "DZH5", Region.HONGKONG_TAIWAN, "ksud-selected", tested = true),
        // F956NKSU4EZIH (Korean Fold6): six independent installs succeeded with the S928B EZIF payload.
        F956NEZIH("cve-2026-43499-S928BXXU6EZIF", "One UI 9.0", "SM-F956N Korea Z Fold6", "EZIH", Region.KOREA, "ksud-ezif-32601", tested = true),
        // W9025ZCS4DZH5 (W25, mainland China): three independent installs succeeded with DZF2.
        W9025DZH5("cve-2026-43499", "One UI 8.5", "W9025 Mainland China W-series W25", "DZH5", Region.CHINA, "ksud-selected", tested = true),
        // SM-S928B (EUR) One UI 8.0 / kernel 6.1.128 (build ID 31999054): same build ID as Hong
        // Kong CZA1 but a **different device model** (European S928B vs Hong Kong S9280).
        // .rodata differs by 8 bytes (nfnetlink_log 0x0160b70d vs 0x0160b705 in Hong Kong), so it
        // was calibrated separately; do not interchange it with Hong Kong CZA1. Uses the common
        // 6.1 driver (ksud-selected, replaced at runtime according to kernel vermagic), with no
        // dedicated driver build.
        S928BCZA1("cve-2026-43499-S928BXXS4CZA1", "One UI 8.0", "SM-S928B European S24 Ultra", "CZA1 (European variant)", Region.HONGKONG_TAIWAN, "ksud-selected", tested = false),
        // SM-S928B (EUR) One UI 7.0 / kernel 6.1.99 (build ID 30958380): separately calibrated.
        S928BBYD9("cve-2026-43499-S928BXXU4BYD9", "One UI 7.0", "SM-S928B European S24 Ultra", "BYD9 (European variant)", Region.HONGKONG_TAIWAN, "ksud-selected", tested = false),
        // SM-S928B (EUR) One UI 6.1 / kernel 6.1.75 (build ID 29543898): separately calibrated.
        // 6.1.75 is the earliest 6.1 generation supported by this app. If device testing fails,
        // first suspect upstream changes to CALL_USERMODEHELPER/pipe behavior (this kernel
        // predates several GKI patches), not incorrect offsets.
        S928BAXK5("cve-2026-43499-S928BXXU4AXK5", "One UI 6.1", "SM-S928B European S24 Ultra", "AXK5 (European variant)", Region.HONGKONG_TAIWAN, "ksud-selected", tested = false),
        F7660BZG3("cve-2026-43499-F7660ZCSBBZG3", "One UI 8.5", "SM-F7660 Mainland China Z Flip7", "BZG3", Region.CHINA, "ksud-android15-6.6", tested = false),
        F9460GZF1("cve-2026-43499-F9460ZCS9GZF1", "One UI 7", "SM-F9460 Mainland China Z Fold5", "GZF1", Region.CHINA, "ksud-android13-5.15", tested = false),
        F9560DZG3("cve-2026-43499-F9560ZCS4DZG3", "One UI 8.5", "SM-F9560 Mainland China Z Fold6", "DZG3", Region.CHINA, "ksud-selected", tested = false),
        F956UDZG3("cve-2026-43499-F956USQS4DZG3", "One UI 8.5", "SM-F956U US Z Fold6", "DZG3", Region.HONGKONG_TAIWAN, "ksud-selected", tested = false),
        F9660BZG3("cve-2026-43499-F9660ZCSBBZG3", "One UI 8.5", "SM-F9660 Mainland China Z Fold7", "BZG3", Region.CHINA, "ksud-android15-6.6", tested = false),
        F9660BZDP("cve-2026-43499-F9660ZCU9BZDP", "One UI 8.5", "SM-F9660 Mainland China Z Fold7", "BZDP", Region.CHINA, "ksud-android15-6.6", tested = false),
        F966BBZG3("cve-2026-43499-F966BXXSBBZG3", "One UI 8.5", "SM-F966B European Z Fold7", "BZG3", Region.HONGKONG_TAIWAN, "ksud-android15-6.6"),
        // -- W-series devices --
        // W23 (SM-W9023N, mainland China Fold4 W-series): cape/SM8450, Android 12, kernel 5.10.236.
        // A completely different platform and kernel generation from S24, so calibrated
        // separately; KSU uses the android12-5.10 line.
        W9023AIZF1("cve-2026-43499-W9023ZCSAIZF1", "Android 12", "W9023N Mainland China W-series W23", "AIZF1", Region.CHINA, "ksud-android12-5.10", tested = false),
        W9025DZF2("cve-2026-43499-W9025ZCS4DZF2", "One UI 8.5", "W9025 Mainland China W-series W25", "DZF2", Region.CHINA, "ksud-selected", tested = false),
        W9025DZG3("cve-2026-43499-W9025ZCS4DZG3", "One UI 8.5", "W9025 Mainland China W-series W25", "DZG3", Region.CHINA, "ksud-selected", tested = true),
        W9026BZG3("cve-2026-43499-W9026ZCS8BZG3", "One UI 8.5", "W9026 Mainland China W-series W26", "BZG3", Region.CHINA, "ksud-android15-6.6", tested = false),
        W9026BZF1("cve-2026-43499-W9026ZCU7BZF1", "One UI 8.5", "W9026 Mainland China W-series W26", "BZF1", Region.CHINA, "ksud-android15-6.6", tested = false),
        ;

        /**
         * Firmware build IDs covered by this entry (4 characters, e.g. DZE2 / DZG1 / CZA1).
         *
         * Payloads are calibrated to a **kernel build**: all S24 models (S9210/S9260/S9280,
         * including Hong Kong, Taiwan, European, and US variants) can share one when their build
         * IDs match. International variants can share payloads with each other, but not across
         * different build IDs.
         * Extract the build ID from the asset's PDA or supported range to determine before
         * starting whether the selected payload covers the current firmware, avoiding hundreds of
         * attempts with a payload for another build.
         *
         * The regex requires non-alphanumeric characters before and after the build ID, so text
         * such as OLD6 in "Z Fold6" is not mistaken for one.
         */
        private val coveredBuildCodes: List<String>
            get() {
                val source = (assetName + " " + range).uppercase()
                return Regex("(?<![A-Z0-9])[A-Z]{3}\\d(?![0-9A-Z])")
                    .findAll(source)
                    .map { it.value }
                    .toList()
            }

        /**
         * Whether the current firmware build ID falls within this entry's coverage.
         *
         * Returns true if the build ID cannot be parsed (avoid disturbing users when evidence is
         * insufficient, even if that means allowing a possible mismatch).
         * Compare the two range endpoints lexicographically: DZE2 < DZF1 < DZF2 < DZG1.
         */
        fun coversBuild(deviceBuildTag: String, deviceKernelRelease: String = ""): Boolean {
            // Payloads such as 98260 are calibrated by kernel build: check only the kernel build
            // ID, not the firmware string.
            // EZIF/EZJ1/EZJB/EZJD... share one kernel, so userspace updates do not need new entries.
            kernelBuildNumber?.let { want ->
                val have = kernelBuildNumberOf(deviceKernelRelease)
                if (have != null) return have == want
                // Fall back to the firmware build ID if the kernel release is unavailable.
            }
            val dev = deviceBuildTag.takeLast(4).uppercase()
            if (dev.length < 4 || !dev.matches(Regex("[A-Z]{3}\\d"))) return true
            val codes = coveredBuildCodes
            return when (codes.size) {
                0 -> true
                1 -> codes[0] == dev
                else -> dev in minOf(codes.first(), codes.last())..maxOf(codes.first(), codes.last())
            }
        }

        /** Build description covered by this entry, shown in mismatch warnings. */
        val coveredLabel: String
            get() = kernelBuildNumber?.let { "kernel $it" }
                ?: coveredBuildCodes.joinToString(" / ").ifEmpty { range }

        /** Device family for filtering the firmware selector: detected from the model string. */
        val series: Series
            get() =
                when {
                    "Z Flip" in device || "Z Fold" in device || device.startsWith("SM-F") -> Series.FOLD
                    "W-series" in device || device.startsWith("W9") -> Series.W
                    "S91" in device -> Series.S23
                    "S92" in device -> Series.S24
                    "S93" in device -> Series.S25
                    "S94" in device -> Series.S26
                    else -> Series.S24
                }
    }

    /** Region groups: Mainland China / Hong Kong-Taiwan / Korea (payloads shared for matching build IDs). */
    
    enum class Region(val label: String) {
        CHINA("Mainland China"),
        HONGKONG_TAIWAN("Hong Kong/Taiwan"),
        KOREA("Korea"),
    }

    /** Device families for filtering the firmware selector. */
    enum class Series(val label: String) {
        S23("S23"),
        S24("S24"),
        S25("S25"),
        S26("S26"),
        FOLD("Foldables"),
        W("W-series"),
        ;

        companion object {
            /** Infer the family from Build.MODEL / build tags (used to warn about installing the wrong family-specific package). */
            fun fromModel(model: String): Series? {
                val m = model.uppercase()
                return when {
                    m.startsWith("SM-F") -> FOLD
                    m.startsWith("SM-W9") -> W
                    m.contains("S91") -> S23
                    m.contains("S92") -> S24
                    m.contains("S93") -> S25
                    m.contains("S94") -> S26
                    else -> null
                }
            }
        }
    }

    /**
     * Device families covered by this package; `null` means a universal package (`all` flavor,
     * with no family restriction).
     *
     * After splitting by family, each APK contains only that family's payloads and KSU drivers
     * (see `tools/split_assets.py`), so the firmware list must be limited to that family; otherwise
     * users could select a payload that is not in the package.
     */
    val packagedSeries: Series? =
        when (BuildConfig.SERIES) {
            "S23" -> Series.S23
            "S24" -> Series.S24
            "S25" -> Series.S25
            "S26" -> Series.S26
            "FOLD" -> Series.FOLD
            "W" -> Series.W
            else -> null
        }

    /**
     * Firmware entries actually packaged in this build (written to BuildConfig by
     * tools/split_assets.py). An empty set means the list is missing (old build/script not run);
     * in that case, do not filter and fall back to all entries.
     */
    private val packagedEntryNames: Set<String> =
        BuildConfig.PACKAGED_ENTRIES.takeIf { it.isNotBlank() }?.split(',')?.toSet().orEmpty()

    /**
     * Firmware entries selectable in this package.
     *
     * Use [packagedEntryNames] as the source of truth (every listed entry has a payload in the
     * package): official family packages list only **on-device tested** entries for that family;
     * `all` / `exp` list every entry.
     */
    val availableFirmwareVersions: List<FirmwareVersion>
        get() = if (packagedEntryNames.isEmpty()) {
            FirmwareVersion.entries
        } else {
            FirmwareVersion.entries.filter { it.name in packagedEntryNames }
        }


    /** Authorization method: Shizuku (requires the Shizuku app) or Wireless debugging (direct connection on Android 11+). */
    enum class AuthMethod { SHIZUKU, ADB_WIRELESS }

    /** One log line (stage = owning stage, 0 = outside a stage; summary = whether this is a summary heading). */
    data class LogLine(val stage: Int, val text: String, val summary: Boolean = false)

    data class UiState(
        /** Complete log, one line per entry, accumulated across stages rather than overwritten by new output. */
        val logLines: List<LogLine> = emptyList(),
        /** Current execution stage (1..5; 0 = not started). */
        val currentStage: Int = 0,
        val busy: Boolean = false,
        val rooted: Boolean = false,
        /** Whether the KSU driver is loaded (checked by refreshKsuStatus; accurate after reboot; zombie entries do not count). */
        val ksuLoaded: Boolean = false,
        /** Whether the driver was loaded in late-load/jailbreak mode (the late_load field from ksud debug info). */
        val ksuLateLoad: Boolean = false,
        /** kernelsu remains in /proc/modules but the driver is unavailable (a zombie entry left by failed late-load/insmod). */
        val ksuZombie: Boolean = false,
        /** KSU status details (shown when the status badge is tapped; populated by refreshKsuStatus). */
        val ksuDetail: String = "",
        /** KNOX status text (populated by refreshKnox). */
        val knoxState: String = "",
    )

    private val _state = MutableStateFlow(UiState())
    val state: StateFlow<UiState> = _state

    /** One-shot event emitted when a donation milestone is reached (includes the current success count). */
    private val _donationEvent = MutableSharedFlow<Int>(extraBufferCapacity = 1)
    val donationEvent: SharedFlow<Int> = _donationEvent

    private val donationManager = DonationManager(app)

    /** Accumulated raw output from the exploit process, retained across polls to calculate deltas. */
    private val captured = StringBuilder()

    /** Starting index of this run in logLines (-1 means it has not started; report the full log in that case). */
    private var runStartIndex = -1

    /**
     * Run ID in the form `<first 8 chars of device ID>-<start time in milliseconds>`.
     *
     * Write one line to the log for each run (`RUN-ID: ...`). The server uses it for exact
     * deduplication: automatic and manual re-uploads of the same run have the same ID, so no
     * heuristic such as "remove digits and hash" is needed (which could theoretically collide).
     * The prefix identifies the device for troubleshooting; the millisecond suffix distinguishes
     * multiple runs on the same device.
     */
    private var currentRunId = ""
    /** Partial line without a trailing newline; continued on the next append. */
    private var pendingPartial = ""
    /** Current stage, driven by the [n/5] heading line. */
    private var currentStage = 0

    private val payloadName: String get() = firmwareVersion.assetName
    /** Root daemon asset; BakaSU mode uses the variant adapted with KSU_NO_DAEMON / package name. */
    private val rootHelperName: String
        get() = if (bakasuKernelEnabled) "cve-2026-43499-root-bakasu" else "cve-2026-43499-root"
    /** KernelSU kernel driver selected by the chosen firmware's kernel family (5.15/6.1/6.6/6.12 each has an asset). */
    private val ksudName: String
        get() = if (bakasuKernelEnabled) "ksud-bakasu-dzh3" else ksuAssetFor(firmwareVersion)
    private val PREFS_SETTINGS = "settings"
    private val PREFS_FIRMWARE = "firmware_version"
    private val KEY_AUTH_METHOD = "auth_method"

    /** Experimental feature: Wireless debugging authorization (off by default; controls appear on the home screen when enabled in Settings). */
    private val KEY_ADB_WIRELESS_ENABLED = "adb_wireless_enabled"

    /** Untested payloads ported from RootMyGalaxy: off by default; enable manually in Settings. */
    private val KEY_UNTESTED_PAYLOADS_ENABLED = "untested_payloads_enabled"

    /**
     * DirtyFrag engine (alpha experiment), off by default.
     *
     * Complements rather than replaces the existing GhostLock chain: DirtyFrag is a
     * deterministic vulnerability, needs no Shizuku/ADB pairing, and supports automatic
     * recovery on boot, but loads a permissive LKM and pollutes the page cache. When enabled,
     * run device self-checks and report the results first; refuse to proceed if checks fail.
     */
    private val KEY_DF_ENGINE_ENABLED = "df_engine_enabled"

    /** Experimental BakaSU kernel (adapted for Samsung KDP/RKP/DEFEX), off by default. */
    private val KEY_BAKASU_KERNEL = "bakasu_kernel"

    /**
     * Disable installed KernelSU modules before late-load. Off by default.
     *
     * Ported from fawyrad/Root-My-Galaxy's "Disable KSU Modules": conflicting modules (e.g.
     * Mountify, bromitewebview) may immediately run post-fs-data/uninstall scripts after the
     * late-load driver starts, rebooting the device before temporary root is obtained. When
     * enabled, move /data/adb/modules and /data/adb/modules_update aside first so ksud sees an
     * empty module tree.
     */
    private val KEY_DISABLE_KSU_MODULES = "disable_ksu_modules"

    /** Environment hiding: disable su_compat after completion (hide /system/bin/su); the driver default returns after reboot. */
    private val KEY_HIDE_SU_COMPAT = "hide_su_compat"

    /** Current shell executor (Shizuku or Wireless debugging ADB); all commands run through it. */
    var shellExecutor: ShellExecutor = ShizukuController
        private set

    private val _dfEngineEnabled = MutableStateFlow(false)
    /** DirtyFrag engine toggle state flow (observed by the UI; use dfEngineEnabled to read its current value). */
    val dfEngineEnabledFlow: StateFlow<Boolean> = _dfEngineEnabled

    private val _bakasuKernelEnabled = MutableStateFlow(false)
    /** BakaSU experimental kernel toggle state flow (observed by the UI; use bakasuKernelEnabled to read its current value). */
    val bakasuKernelEnabledFlow: StateFlow<Boolean> = _bakasuKernelEnabled

    private val _adbWirelessEnabled = MutableStateFlow(false)
    /** Whether Wireless debugging authorization is enabled (Settings toggle; the home screen observes this to decide whether to show its controls). */
    val adbWirelessEnabled: StateFlow<Boolean> = _adbWirelessEnabled

    private val _untestedPayloadsEnabled = MutableStateFlow(false)
    /** Whether untested payloads are enabled (Settings toggle; the firmware selector uses this to show untested entries). */
    val untestedPayloadsEnabled: StateFlow<Boolean> = _untestedPayloadsEnabled

    /**
     * Confirmation prompt shown when the selected payload does not match the current firmware
     * build (non-null means the dialog should be shown).
     *
     * Payloads are calibrated for a kernel build; using one across build IDs fails at the first
     * exploit-chain step. Ask before starting rather than making users wait for a guaranteed
     * failure, but still allow them to continue (they may know what they are doing, or the build
     * ID may not be parseable).
     */
    private val _buildMismatch = MutableStateFlow<String?>(null)
    val buildMismatch: StateFlow<String?> = _buildMismatch

    /** Shizuku was lost during rooting (e.g. reclaimed by the system after the screen turned off). */
    private val _shizukuLost = MutableStateFlow(false)
    val shizukuLost: StateFlow<Boolean> = _shizukuLost

    /** The user saw the build-mismatch warning and cancelled this launch. */
    fun dismissBuildMismatch() {
        _buildMismatch.value = null
    }

    /** The user chose "Continue anyway"; record the choice and start normally. */
    fun confirmStartAnyway() {
        _buildMismatch.value = null
        startInternal(force = true)
    }

    fun dismissShizukuLost() {
        _shizukuLost.value = false
    }

    /**
     * The user chose a direct Wireless debugging connection: enable the experimental option and
     * switch authorization methods. This app maintains its own ADB connection, independent of
     * whether the Shizuku process is alive.
     */
    fun switchToAdbWireless() {
        _shizukuLost.value = false
        setAdbWirelessEnabled(true)
        setAuthMethod(AuthMethod.ADB_WIRELESS)
    }

    init {
        // Wireless debugging authorization: inject the RSA key storage directory (app-private)
        // and restore the previous connection state.
        AdbWirelessController.init(File(app.filesDir, "adb"))
        // Diagnostic-log sink for pairing. Pairing runs in a service/background thread, so switch
        // to the main thread before writing StateFlow to preserve appendLog's single-thread rule.
        val mainHandler = android.os.Handler(android.os.Looper.getMainLooper())
        AdbPairingFlow.setLogger { line ->
            mainHandler.post { appendLog("◆ " + line) }
        }
        // Restore the previously selected authorization method (Shizuku or Wireless debugging).
        val prefs = app.getSharedPreferences(PREFS_SETTINGS, android.content.Context.MODE_PRIVATE)
        val saved = prefs.getString(KEY_AUTH_METHOD, AuthMethod.SHIZUKU.name)
        val adbEnabled = prefs.getBoolean(KEY_ADB_WIRELESS_ENABLED, false)
        _adbWirelessEnabled.value = adbEnabled
        _untestedPayloadsEnabled.value = prefs.getBoolean(KEY_UNTESTED_PAYLOADS_ENABLED, untestedPayloadsDefault)
        _dfEngineEnabled.value = prefs.getBoolean(KEY_DF_ENGINE_ENABLED, false)
        _bakasuKernelEnabled.value = prefs.getBoolean(KEY_BAKASU_KERNEL, false)
        if (adbEnabled && saved == AuthMethod.ADB_WIRELESS.name) {
            shellExecutor = AdbWirelessController
        } else if (!adbEnabled && saved == AuthMethod.ADB_WIRELESS.name) {
            // Wireless debugging is disabled but was selected previously: force a fallback to
            // Shizuku so the flow does not reference a disabled backend.
            prefs.edit().putString(KEY_AUTH_METHOD, AuthMethod.SHIZUKU.name).apply()
        }
        restorePersistedLog()
        // Payload online status: publish the local cache first, then refresh it in the background
        // after its TTL expires. A failure only means no online result; the device page continues
        // to use built-in defaults.
        viewModelScope.launch(Dispatchers.IO) {
            PayloadStatus.load(app)
            // One diagnostic log line showing which KSU versions are available for this entry
            // and which one was selected. This is enough to diagnose an empty version selector.
            logI(
                "ksu: ${firmwareVersion.name} versions=${ksuVersionsFor(firmwareVersion)}" +
                    " → ${ksuVersionEffective(firmwareVersion)} (${ksuAssetFor(firmwareVersion)})"
            )
        }
    }

    /** Settings toggle for Wireless debugging authorization. When disabled, fall back to Shizuku and disconnect if Wireless debugging is active. */
    fun setAdbWirelessEnabled(enabled: Boolean) {
        val prefs = app.getSharedPreferences(PREFS_SETTINGS, android.content.Context.MODE_PRIVATE)
        prefs.edit().putBoolean(KEY_ADB_WIRELESS_ENABLED, enabled).apply()
        _adbWirelessEnabled.value = enabled
        if (!enabled && authMethod == AuthMethod.ADB_WIRELESS) {
            setAuthMethod(AuthMethod.SHIZUKU)
            AdbWirelessController.disconnect()
        }
    }

    /** Settings toggle for untested payloads. When disabled, fall back to DZF2 if an untested entry is selected. */
    /**
     * Toggle SELinux enforce mode and return (exitCode, output) for the UI message.
     *
     * Order:
     *  1. Call su directly inside the app process (KernelSU / Magisk; see RootShell); this app
     *     must already have root permission.
     *  2. On failure, fall back to the 43499 helper through ShellExecutor (Shizuku / ADB, uid 2000).
     *
     * The fallback fails in two cases: the 43499 root daemon has exited, or after KSU late-load
     * the helper invokes KSU su while the ksud daemon is not running ("su: connect daemon").
     * The latter caused the Settings toggle to appear unresponsive.
     */
    suspend fun setSelinuxPermissive(permissive: Boolean): Pair<Int, String> {
        val helper = stagingBase() + "/" + rootHelperName
        val direct = withContext(Dispatchers.IO) { RootShell.setSelinux(permissive, helper) }
        if (direct.first == 0) return direct
        return runCatching {
            val value = if (permissive) 0 else 1
            shellExecutor.shell(
                helper + " -c 'echo " + value + " > /sys/fs/selinux/enforce; getenforce' 2>&1")
        }.getOrElse { t: Throwable -> -1 to (t.message ?: t.toString()) }
    }

    fun setUntestedPayloadsEnabled(enabled: Boolean) {
        val prefs = app.getSharedPreferences(PREFS_SETTINGS, android.content.Context.MODE_PRIVATE)
        prefs.edit().putBoolean(KEY_UNTESTED_PAYLOADS_ENABLED, enabled).apply()
        _untestedPayloadsEnabled.value = enabled
        if (!enabled && !isTested(firmwareVersion)) {
            firmwareVersion = FirmwareVersion.DZF2
        }
    }

    /** Current authorization method (persisted and observable by Compose). */
    val authMethod: AuthMethod
        get() = app.getSharedPreferences(PREFS_SETTINGS, android.content.Context.MODE_PRIVATE)
            .getString(KEY_AUTH_METHOD, AuthMethod.SHIZUKU.name)
            .let { runCatching { AuthMethod.valueOf(it ?: AuthMethod.SHIZUKU.name) }.getOrDefault(AuthMethod.SHIZUKU) }

    /** Change the authorization method (takes effect immediately and is used on the next run). */
    fun setAuthMethod(method: AuthMethod) {
        app.getSharedPreferences(PREFS_SETTINGS, android.content.Context.MODE_PRIVATE)
            .edit().putString(KEY_AUTH_METHOD, method.name).apply()
        shellExecutor = when (method) {
            AuthMethod.SHIZUKU -> ShizukuController
            AuthMethod.ADB_WIRELESS -> AdbWirelessController
        }
    }

    /** Debug option: automatically save logs to disk. */
    private val KEY_AUTO_SAVE_LOG = "auto_save_log"

    /** Debug option: upload the complete raw log (do not truncate intermediate late-load output). */
    private val KEY_RAW_LOG = "raw_log"

    /** Device/firmware identifier (used in export filenames). */
    private val KEY_DEVICE_BUILD_TAG = "device_build_tag"

    /** Comma-separated list of feedback lookup tokens, used by "My Feedback" to fetch developer replies. */
    private val KEY_FEEDBACK_TOKENS = "feedback_tokens"

    /** Target firmware version (persisted; changes take effect immediately and trigger Compose recomposition). */
    var firmwareVersion: FirmwareVersion
        get() = _firmwareVersion.value
        set(value) {
            if (_firmwareVersion.value == value) return
            _firmwareVersion.value = value
            app.getSharedPreferences(PREFS_SETTINGS, android.content.Context.MODE_PRIVATE)
                .edit().putString(PREFS_FIRMWARE, value.name).apply()
        }

    /** Firmware-version state observable by Compose (regular SharedPreferences property access does not trigger recomposition). */
    private val _firmwareVersion: MutableStateFlow<FirmwareVersion> = MutableStateFlow(
        run {
            val prefs = app.getSharedPreferences(PREFS_SETTINGS, android.content.Context.MODE_PRIVATE)
            val name = prefs.getString(PREFS_FIRMWARE, FirmwareVersion.DZF2.name)
            val restored = FirmwareVersion.entries.firstOrNull { it.name == name } ?: FirmwareVersion.DZF2
            // The server cache may already mark this entry as tested; initialization can only read
            // the local cache and must not access the network.
            val cachedTested = PayloadStatus.cached(app).entries[restored.name]?.tested
            // If untested payloads are disabled but the previous selection was untested, fall
            // back to the tested DZF2 entry.
            if (!prefs.getBoolean(KEY_UNTESTED_PAYLOADS_ENABLED, untestedPayloadsDefault) &&
                cachedTested != true &&
                !restored.tested
            ) {
                prefs.edit().putString(PREFS_FIRMWARE, FirmwareVersion.DZF2.name).apply()
                FirmwareVersion.DZF2
            } else {
                restored
            }
        },
    )

    /** Version state flow collected by the standalone selector (process-wide singleton ViewModel, synchronized across Activities). */
    val firmwareVersionState: StateFlow<FirmwareVersion> = _firmwareVersion

    /**
     * Automatically detect the best matching firmware entry from the current device's build
     * string and kernel build ID.
     *
     * Sort priority: 98260 engine > tested > currently selected. All checks use the entry's own
     * `coversBuild(buildString, kernelRelease)`, so userspace updates (EZJB/EZJD...) match
     * automatically. Returns null when there is no candidate (the page shows "No match; select
     * manually").
     */
    fun detectRecommendedTarget(): FirmwareVersion? {
        val kernel = System.getProperty("os.version").orEmpty()
        val candidates = availableFirmwareVersions.filter { v ->
            v.coversBuild(effectiveBuildTag, kernel) && (v.tested || untestedPayloadsEnabled.value)
        }
        if (candidates.isEmpty()) return null
        return candidates.sortedWith(
            compareByDescending<FirmwareVersion> { it.engine == Engine.SAMTIMER_98260 }
                .thenByDescending { it.tested }
                .thenByDescending { it.name == firmwareVersion.name }
        ).first()
    }

    // -- Online payload status and KSU version selection ----------------
    //
    // "Tested" status and the KSU drivers available for each firmware are served by payloads.php
    // (see [PayloadStatus]). Testing results and KSU version lists are operational data; server
    // JSON changes take effect immediately without a new app release.
    // If unavailable, fall back to the APK's built-in tested flag and entry's default ksud:
    // online status enhances the experience but is not a dependency.

    private val KEY_KSU_VERSION = "ksu_version"

    /** Root-engine preference; null follows the firmware entry's default (SamTimer for EZIF, GhostLock otherwise). */
    private val KEY_ENGINE = "engine_pref"

    /**
     * Global KSU-version preference (`3.2.5` / `3.3.0`); null follows the entry default.
     *
     * Keep this as **one global toggle** rather than choosing an asset per entry. Per-entry chips
     * were embedded in device cards that return immediately when tapped, making them hard to
     * press (the parent click intercepted events) and unclear whether the choice took effect.
     * The version list is still filtered by entry; firmware without a matching kernel module
     * will not offer that version.
     */
    private val _ksuVersion: MutableStateFlow<String?> = MutableStateFlow(
        app.getSharedPreferences(PREFS_SETTINGS, android.content.Context.MODE_PRIVATE)
            .getString(KEY_KSU_VERSION, null)
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
    )
    val ksuVersionState: StateFlow<String?> = _ksuVersion

    /** Root-engine preference (null follows the firmware default); Compose observes it to trigger recomposition. */
    private val _enginePref: MutableStateFlow<Engine?> = MutableStateFlow(
        app.getSharedPreferences(PREFS_SETTINGS, android.content.Context.MODE_PRIVATE)
            .getString(KEY_ENGINE, null)
            ?.let { name -> Engine.entries.firstOrNull { it.name == name } }
    )
    val engineState: StateFlow<Engine?> = _enginePref

    /** Engines available for this firmware entry: 98260 profiles such as EZIF can choose between two; others only offer GhostLock. */
    fun engineOptionsFor(v: FirmwareVersion): List<Engine> =
        if (v.engine == Engine.SAMTIMER_98260) {
            listOf(Engine.GHOSTLOCK_43499, Engine.SAMTIMER_98260)
        } else {
            listOf(Engine.GHOSTLOCK_43499)
        }

    /** Effective engine: use the preference if available, otherwise fall back to the firmware entry's default. */
    fun engineEffective(v: FirmwareVersion, pref: Engine? = _enginePref.value): Engine {
        val options = engineOptionsFor(v)
        return pref?.takeIf { it in options } ?: if (v.engine in options) v.engine else options.first()
    }

    /** Payload label shown on the home screen/logs: show the SamTimer engine name instead of the 43499 payload name. */
    fun payloadLabelFor(v: FirmwareVersion): String =
        if (engineEffective(v) == Engine.SAMTIMER_98260) "98260 UAF" else v.assetName

    fun setEngine(engine: Engine?) {
        _enginePref.value = engine
        logI("engine: preference → ${engine?.name ?: "Default"}")
        app.getSharedPreferences(PREFS_SETTINGS, android.content.Context.MODE_PRIVATE)
            .edit()
            .apply {
                if (engine == null) remove(KEY_ENGINE) else putString(KEY_ENGINE, engine.name)
            }
            .apply()
    }

    /** Payload status from the server; an empty map on fetch failure (built-in defaults are used). */
    val payloadStatus: StateFlow<PayloadStatus.Snapshot> = PayloadStatus.snapshot

    fun payloadEntry(v: FirmwareVersion): PayloadStatus.Entry? = payloadStatus.value.entries[v.name]

    /** Tested status: **server result takes priority**, followed by the APK's built-in value. */
    fun isTested(v: FirmwareVersion): Boolean = payloadEntry(v)?.tested ?: v.tested

    /**
     * Payload testing status (three states).
     *
     * Unlike [isTested], this handles missing entries in the server list explicitly:
     * [isTested] falls back to the app's built-in `v.tested`, so it can **never show "unknown."**
     * Fork maintainers often add their own payloads, which are unknown to the official list;
     * neither the official list nor the built-in value is suitable for them.
     *
     *   * Entry exists in the list -> use the server result.
     *   * Non-official build -> UNKNOWN (we cannot assess custom payloads).
     *   * Official build with no entry -> fall back to the built-in value (preserve existing
     *     behavior; most of the 45 built-in entries are not listed, and marking all unknown would
     *     harm regular users).
     */
    enum class PayloadTestState { TESTED, UNTESTED, UNKNOWN }

    /**
     * Whether this APK is an official build (result cached for the process lifetime).
     *
     * Each firmware-list row checks tested status, and [BuildOrigin.isOfficial] reads the signing
     * certificate through PackageManager each time. There is no need to repeat this calculation;
     * the signature does not change.
     */
    private val officialBuild: Boolean by lazy { BuildOrigin.isOfficial(app) }

    fun testStateOf(v: FirmwareVersion): PayloadTestState {
        payloadEntry(v)?.tested?.let {
            return if (it) PayloadTestState.TESTED else PayloadTestState.UNTESTED
        }
        return if (officialBuild) {
            if (v.tested) PayloadTestState.TESTED else PayloadTestState.UNTESTED
        } else {
            PayloadTestState.UNKNOWN
        }
    }

    /** Whether this device build includes a per-target ksud (e.g. `ksud-331-kdp`). */
    fun hasTargetKsud(base: String): Boolean {
        // Check the per-target override first (vermagic-specific), then shared assets (one per KMI).
        val tag = effectiveBuildTag
        val candidates = buildList {
            if (tag.isNotEmpty()) add("samtimer/targets/$tag/$base")
            add("samtimer/$base")
        }
        return candidates.any { path ->
            runCatching {
                app.assets.open(path).close()
                true
            }.getOrDefault(false)
        }
    }

    /**
     * KSU versions available for this entry and compatible with the device; server list first,
     * with built-in defaults as a fallback.
     *
     * Keep the fallback blank when its version is unknown (the 6.6/5.15/6.12 builds have
     * unverified version constants), so it is not misrepresented as 3.2.5/3.3.0 in the selector.
     */
    fun ksuOptions(v: FirmwareVersion): List<PayloadStatus.KsuOption> {
        val online = payloadEntry(v)?.ksu.orEmpty().filter { it.appliesTo(deviceBuildTag) }
        val fallback =
            PayloadStatus.KsuOption(
                asset = v.ksud,
                label = defaultKsuLabel(v.ksud),
                state = "stable",
                version = defaultKsuVersion(v.ksud),
            )
        val base = (online + fallback).distinctBy { it.version.ifBlank { it.asset } }
        // The SamTimer engine also includes KDP versions 3.2.5 / 3.3.0 / 3.3.1; these remain
        // selectable even if absent from the server list.
        // 3.3.1 is shown only when the target build (or shared asset) actually includes its ksud.
        if (v.engine == Engine.SAMTIMER_98260) {
            val extras = buildList {
                add(
                    PayloadStatus.KsuOption(
                        asset = "ksud-32601",
                        label = "3.3.0",
                        state = "experimental",
                        version = "3.3.0",
                    ),
                )
                add(
                    PayloadStatus.KsuOption(
                        asset = "ksud-32525",
                        label = "3.2.5",
                        state = "stable",
                        version = "3.2.5",
                    ),
                )
                if (hasTargetKsud("ksud-331-kdp")) {
                    add(
                        PayloadStatus.KsuOption(
                            asset = "ksud-331-kdp",
                            label = "3.3.1 KDP",
                            state = "experimental",
                            version = "3.3.1",
                        ),
                    )
                }
            }
            return (base + extras)
                .distinctBy { it.version.ifBlank { it.asset }}
                .sortedBy { it.version }
        }
        return base
    }

    /** Version numbers selectable for this entry (used by the top selector). */
    fun ksuVersionsFor(v: FirmwareVersion): List<String> =
        ksuOptions(v).map { it.version }.filter { it.isNotEmpty() }.distinct()

    /**
     * Effective version: use the preference if available, otherwise the entry default.
     *
     * [pref] is passed by the caller as **the state it has subscribed to** (in Compose, the result
     * of `collectAsState`). Reading `_ksuVersion.value` directly in Compose does **not trigger
     * recomposition**; on-device, this looked like "tapping 3.3.0 did nothing until another option
     * was tapped."
     */
    fun ksuVersionEffective(v: FirmwareVersion, pref: String? = _ksuVersion.value): String {
        if (pref != null && ksuOptions(v).any { it.version == pref }) return pref
        return ksuOptions(v).firstOrNull()?.version.orEmpty()
    }

    /** The preference exists but is unsupported by this firmware; show a message at the top to explain why it did not take effect. */
    fun ksuPreferenceUnavailable(v: FirmwareVersion, pref: String? = _ksuVersion.value): Boolean {
        if (pref == null) return false
        return ksuOptions(v).none { it.version == pref }
    }

    /** KSU asset actually in use. */
    fun ksuAssetFor(v: FirmwareVersion): String {
        val version = ksuVersionEffective(v)
        return ksuOptions(v).firstOrNull { it.version == version }?.asset ?: v.ksud
    }

    fun ksuLabelFor(v: FirmwareVersion): String {
        val version = ksuVersionEffective(v)
        val option = ksuOptions(v).firstOrNull { it.version == version }
        return option?.label?.takeIf { it.isNotBlank() } ?: defaultKsuLabel(ksuAssetFor(v))
    }

    fun setKsuVersion(version: String?) {
        _ksuVersion.value = version?.trim()?.takeIf { it.isNotEmpty() }
        // This log line directly confirms whether a tap took effect (useful when the UI does not refresh).
        logI("ksu: preference → ${_ksuVersion.value ?: "Default"}")
        app.getSharedPreferences(PREFS_SETTINGS, android.content.Context.MODE_PRIVATE)
            .edit()
            .apply {
                val v = _ksuVersion.value
                if (v == null) remove(KEY_KSU_VERSION) else putString(KEY_KSU_VERSION, v)
            }
            .apply()
    }

    /**
     * Built-in asset name -> display name (fallback when the server does not provide a list).
     *
     * Return only the version number, without repeating the "KSU" prefix: the call site already
     * uses `KSU: %1$s`; returning "KSU 3.2.5" would render as "KSU: KSU 3.2.5" (seen in a device dump).
     */
    private fun defaultKsuLabel(asset: String): String = when {
        asset.contains("331") -> "3.3.1"
        asset.endsWith("-32601") -> "3.3.0"
        isKsu325(asset) -> "3.2.5"
        else -> asset.removePrefix("ksud-")
    }

    /**
     * Built-in asset name -> version number (determines whether it appears in the version selector).
     *
     * Assign a version only to assets whose **binary version constants were verified**:
     * ksud-selected and ksud-czb2-32525 embed `32525 + 3.2.5`; ksud-dzh3-32601 embeds
     * `32601 + 3.3.0`. Leave the rest blank so they do not appear in the selector.
     */
    private fun defaultKsuVersion(asset: String): String = when {
        asset.contains("331") -> "3.3.1"
        asset.endsWith("-32601") -> "3.3.0"
        isKsu325(asset) -> "3.2.5"
        else -> ""
    }

    /**
     * Whether this driver belongs to the KSU 3.2.5 family.
     *
     * Determine this from the **version constants in the binary** (`build.rs` embeds
     * versionCode/versionName), not the filename:
     *   ksud-selected        → 32525 + 3.2.5
     *   ksud-czb2-32525      → 32525 + 3.2.5
     *   ksud-android13-5.15  → 32525 + 3.2.5
     *   ksud-android15-6.6   -> 30001 + 3.2.5 (version from a depth-1 shallow clone; name is correct)
     *   ksud-android16-6.12  -> 32527 (= two commits after 3.2.5; version-name string not embedded)
     */
    private fun isKsu325(asset: String): Boolean = when {
        asset.endsWith("-32601") -> false
        asset == "ksud-selected" -> true
        asset.contains("czb2-32525") -> true
        asset.contains("android13-5.15") -> true
        asset.contains("android15-6.6") -> true
        asset.contains("android16-6.12") -> true
        else -> false
    }

    /** Explicitly refresh payload status (called when entering or pulling down on the firmware selector). */
    fun refreshPayloadStatus(force: Boolean = true) {
        viewModelScope.launch(Dispatchers.IO) { PayloadStatus.load(app, force) }
    }

    /** Upload prompt shown after a run in "Ask every time" mode (true = show the dialog). */
    private val _uploadPrompt = MutableStateFlow(false)
    val uploadPrompt: StateFlow<Boolean> = _uploadPrompt

    /** Dismiss the prompt after the user handles it (uploads or skips). */
    fun dismissUploadPrompt() {
        _uploadPrompt.value = false
    }

    /**
     * Payload staging directory (a new subdirectory for this run).
     *
     * Why not use `/data/local/tmp` directly: after a successful root run, payload files left
     * there may be rewritten on the root side as `root:root 0644`. On some devices, the sticky
     * bit and file label also change, so shell cannot overwrite or unlink them. Each later run
     * then gets stuck at `[2/5] Push payload` with:
     *   `sh: can't create /data/local/tmp/cve-2026-43499: Permission denied`
     * 50 of 809 online runs failed here, and the same install kept failing without recovering
     * (investigated 2026-09-27). Creating a new subdirectory owned by shell avoids these leftovers.
     *
     * Probe order: per-run subdirectory -> top-level directory -> top-level fallback (so writeFile
     * can return a diagnostic error from the actual failure).
     */
    /** Files staged in this run (asset name, device path, expected byte count), reused by two checks. */
    private var stagedFiles: List<Triple<String, String, Long>> = emptyList()

    /** Hex representation of `\x7fELF` from `od -An -tx1`; see [ensureStaged]. */
    private val ELF_MAGIC = "7f454c46"

    /** Actual size of a file on the device; returns null if unavailable. */
    private fun remoteSizeOf(path: String): Long? =
        shellExecutor.shell("wc -c < '$path' 2>/dev/null").second.trim().toLongOrNull()

    /** First four bytes of a device file (hex output from `od`); returns null if unavailable. */
    private fun remoteMagicOf(path: String): String? =
        shellExecutor.shell("head -c 4 '$path' 2>/dev/null | od -An -tx1 2>/dev/null | tr -d ' \\n'")
            .second.trim().lowercase().takeIf { it.length == 8 }

    /**
     * Verify that the payload / root helper / ksud on the device has the **correct size** and is
     * **actually an ELF**; automatically push it again once if not.
     *
     * Previously only the size was checked, and one failure type was not exposed until LD_PRELOAD:
     *     CANNOT LINK EXECUTABLE "/system/bin/sh":
     *     ".../cve-2026-43499-xxx" has bad ELF magic: 00000000
     * The device copy had the **correct byte count but contained only zeros** (all 124 online runs
     * on S9260ZHU6EZIF in 2026-10 hit this). Checking only `wc -c` would mark it as successfully
     * pushed, so also verify the file header; if it still fails, report both size and header.
     */
    private fun ensureStaged(files: List<Triple<String, String, Long>>) {
        repeat(2) { attempt ->
            val bad = files.filter { (_, path, want) ->
                remoteSizeOf(path) != want || remoteMagicOf(path) != ELF_MAGIC
            }
            if (bad.isEmpty()) return
            if (attempt == 0) {
                appendLog(
                    "⚠ Payload verification failed on device (size or header); pushing once more: " +
                        bad.joinToString(",") { it.second.substringAfterLast('/') }
                )
                bad.forEach { (name, path, _) -> copyToTmp(name, path, "755") }
            } else {
                val detail = bad.joinToString("; ") { (_, path, want) ->
                    "${path.substringAfterLast('/')}=size ${remoteSizeOf(path) ?: -1}/$want" +
                        " magic ${remoteMagicOf(path) ?: "?"}"
                }
                appendLog("✗ Payload staging verification failed: $detail")
                throw IllegalStateException("payload staging verification failed: $detail")
            }
        }
    }

    private var stagingBaseCache: String? = null

    private fun stagingBase(): String = stagingBaseCache ?: run {
        val scoped = "/data/local/tmp/rootmys24-" + System.currentTimeMillis().toString(36)
        val resolved = if (writableDir("mkdir -p '$scoped'", scoped)) {
            scoped
        } else {
            "/data/local/tmp"
        }
        stagingBaseCache = resolved
        resolved
    }

    /** Perform a create-write-delete round trip in dir; it is writable only if every step succeeds. */
    private fun writableDir(prepare: String, dir: String): Boolean = try {
        val probe = "$dir/.rms24-write-probe"
        val (code, out) = shellExecutor.shell(
            "$prepare 2>&1; rm -f '$probe' 2>/dev/null; " +
                "echo x > '$probe' && rm -f '$probe' && echo RMS24_WRITABLE"
        )
        code == 0 && out.contains("RMS24_WRITABLE")
    } catch (_: Throwable) {
        false
    }

    private val tmpPayload: String get() = "${stagingBase()}/$payloadName"
    private val tmpRootHelper: String get() = "${stagingBase()}/$rootHelperName"
    private val tmpKsud: String get() = "${stagingBase()}/$ksudName"

    fun start() = startInternal(force = false)

    /**
     * Start the root flow.
     *
     * @param force true if the user chose to continue in the payload/firmware mismatch prompt.
     */
    private fun startInternal(force: Boolean) {
        if (_state.value.busy) return
        // Payloads are calibrated by kernel build; warn about mismatches before running many
        // attempts with a payload for another build.
        if (!force && !firmwareVersion.coversBuild(deviceBuildTag, System.getProperty("os.version").orEmpty())) {
            _buildMismatch.value =
                app.getString(
                    R.string.rootflow_build_mismatch_body,
                    firmwareVersion.coveredLabel,
                    deviceBuildTag,
                )
            return
        }
        // New run: reset the incremental buffer but keep log history (it can be cleared manually).
        captured.clear()
        pendingPartial = ""
        currentStage = 0
        // Record this run's start in the log buffer. Logs accumulate for the session, but reports
        // must include only this run; otherwise multiple runs are mixed and outcomes become
        // guesswork (once, a clearly successful log was reported as a failure).
        runStartIndex = _state.value.logLines.size
        // Write the run ID at the beginning for exact server-side deduplication (see currentRunId).
        currentRunId = newRunId()
        // Generate and expose the log ID **when the run starts**, so users can copy it for
        // feedback mid-run instead of waiting for completion (the same ID is saved at the end).
        _lastLogCode.value = RunLogStore.codeOf(currentRunId)
        appendLog("◆ Log ID: " + (_lastLogCode.value ?: "?"))
        appendLog("RUN-ID: $currentRunId")
        // Record this run's payload and KSU driver version so the server can break down success
        // rates by KSU version.
        appendLog(
            "Engine: ${engineEffective(firmwareVersion).name} · Payload: ${payloadLabelFor(firmwareVersion)} · KSU: " +
                if (bakasuKernelEnabled) "BakaSU 35171 (Samsung-adapted) (ksud-bakasu-dzh3)"
                else "${ksuLabelFor(firmwareVersion)} (${ksuAssetFor(firmwareVersion)})"
        )
        _state.value = _state.value.copy(busy = true, rooted = false, currentStage = 0)
        viewModelScope.launch {
            acquireRunWakeLock()
            try {
                runRootFlow()
            } catch (t: Throwable) {
                appendLog("✗ " + app.getString(R.string.log_failed, friendlyError(t)))
            } finally {
                releaseRunWakeLock()
                // Wake the screen if it was turned off automatically during the run. The shell
                // channel may disconnect; guard this call because an exception in finally would
                // replace the earlier catch and crash the app.
                if (autoScreenOff) {
                    runCatching {
                        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                            shellExecutor.shell("input keyevent 26")
                        }
                    }
                    appendLog("◆ " + app.getString(R.string.log_woken))
                }
                _state.value = _state.value.copy(busy = false)

                // Check Shizuku immediately after the run. Turning off the screen during a run
                // (needed to reduce kernel races) can let Doze reclaim Shizuku when launched by
                // ADB; the fragile state after GhostLock may also cause it to be reclaimed.
                // Previously this was not noticed until the next run. Warn immediately and show
                // the existing "Switch to direct Wireless debugging" dialog.
                if (authMethod == AuthMethod.SHIZUKU) {
                    runCatching {
                        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                            if (!ShizukuController.isRunning()) {
                                appendLog(
                                    "⚠ Shizuku was reclaimed by the system (expected after screen-off during the run / the fragile post-run state). " +
                                        "Restart Shizuku before the next run, or switch to \"Direct Wireless debugging\" in the home-screen authorization card; " +
                                        "that channel does not depend on Shizuku and survives screen-off."
                                )
                                _shizukuLost.value = true
                            }
                        }
                    }
                }
                // Handle logs after each run: upload immediately in Always mode, show a prompt in
                // Ask-every-time mode, and do nothing in Never mode. Upload failures do not affect
                // the run result or interrupt the UI.
                when (OnboardingPrefs.logSharing(app)) {
                    LogSharing.ALWAYS -> appendLog("◆ " + uploadLog(SOURCE_AUTO))
                    LogSharing.MANUAL -> {
                        if (LogUploader.isConfigured(app)) _uploadPrompt.value = true
                    }
                    LogSharing.NEVER -> Unit
                }
                // Save a local archive for every run and assign a short log ID (users only need to
                // include this ID when sending feedback).
                runCatching {
                    val outcome =
                        when {
                            _state.value.rooted -> "success"
                            currentStage < 3 -> "not-started@stage$currentStage"
                            else -> "failed@stage$currentStage"
                        }
                    val code = RunLogStore.codeOf(currentRunId)
                    appendLog("◆ Local log ID: $code (copy it from the Run Logs page and include it in feedback)")
                    RunLogStore.save(app, currentRunId, buildLogText(onlyCurrentRun = true), outcome)
                    _lastLogCode.value = code
                }
            }
        }
    }

    /** Local log ID for the most recent run (users can copy it for feedback). */
    private val _lastLogCode = MutableStateFlow<String?>(null)
    val lastLogCode: StateFlow<String?> = _lastLogCode.asStateFlow()

    /** Settings toggle for "Turn screen off during run" (Shizuku runs; reads preferences live). */
    fun setAutoScreenOff(enabled: Boolean) {
        app.getSharedPreferences(PREFS_SETTINGS, android.content.Context.MODE_PRIVATE)
            .edit().putBoolean("auto_screen_off", enabled).apply()
    }

    val autoScreenOff: Boolean
        get() = app.getSharedPreferences(PREFS_SETTINGS, android.content.Context.MODE_PRIVATE)
            .getBoolean("auto_screen_off", true)

    /**
     * Partial wakelock held during a run.
     *
     * Why: the screen turns off during a run to reduce kernel races, and a failed run can last up
     * to 15 minutes with the screen off (30 attempts x 45-120 second timeouts). During this time,
     * Doze may reclaim background processes such as **Shizuku started by ADB**—the cause of
     * reports that "Shizuku disappears after one run." A partial wakelock keeps the display off
     * (which helps avoid races) without letting the system enter Doze.
     */
    private var runWakeLock: android.os.PowerManager.WakeLock? = null

    private fun acquireRunWakeLock() {
        runCatching {
            val pm = app.getSystemService(android.content.Context.POWER_SERVICE)
                as android.os.PowerManager
            runWakeLock = pm.newWakeLock(
                android.os.PowerManager.PARTIAL_WAKE_LOCK, "RootMyS24:run"
            ).apply {
                setReferenceCounted(false)
                acquire(20 * 60_000L) // 20-minute limit, aligned with the app's 15-minute run timeout.
            }
        }
    }

    private fun releaseRunWakeLock() {
        runCatching { runWakeLock?.let { if (it.isHeld) it.release() } }
        runWakeLock = null
    }

    /** Settings toggle for the "DirtyFrag engine (alpha)"; reads preferences live. */
    fun setDfEngineEnabled(enabled: Boolean) {
        app.getSharedPreferences(PREFS_SETTINGS, android.content.Context.MODE_PRIVATE)
            .edit().putBoolean(KEY_DF_ENGINE_ENABLED, enabled).apply()
        _dfEngineEnabled.value = enabled
    }

    val dfEngineEnabled: Boolean
        get() = app.getSharedPreferences(PREFS_SETTINGS, android.content.Context.MODE_PRIVATE)
            .getBoolean(KEY_DF_ENGINE_ENABLED, false)

    /** Settings toggle for the "BakaSU kernel (experimental)"; reads preferences live. */
    fun setBakasuKernelEnabled(enabled: Boolean) {
        app.getSharedPreferences(PREFS_SETTINGS, android.content.Context.MODE_PRIVATE)
            .edit().putBoolean(KEY_BAKASU_KERNEL, enabled).apply()
        _bakasuKernelEnabled.value = enabled
    }

    val bakasuKernelEnabled: Boolean
        get() = app.getSharedPreferences(PREFS_SETTINGS, android.content.Context.MODE_PRIVATE)
            .getBoolean(KEY_BAKASU_KERNEL, false)

    /** Settings toggle: disable su compatibility after late-load (hide /system/bin/su); reads preferences live. */
    val hideSuCompat: Boolean
        get() = app.getSharedPreferences(PREFS_SETTINGS, android.content.Context.MODE_PRIVATE)
            .getBoolean(KEY_HIDE_SU_COMPAT, false)

    fun setHideSuCompat(hide: Boolean) {
        app.getSharedPreferences(PREFS_SETTINGS, android.content.Context.MODE_PRIVATE)
            .edit().putBoolean(KEY_HIDE_SU_COMPAT, hide).apply()
        logI("hide-su-compat: preference → $hide")
    }

    /** Settings toggle: mark installed KernelSU modules disabled before late-load; reads preferences live. */
    val disableKsuModules: Boolean
        get() = app.getSharedPreferences(PREFS_SETTINGS, android.content.Context.MODE_PRIVATE)
            .getBoolean(KEY_DISABLE_KSU_MODULES, false)

    fun setDisableKsuModules(enabled: Boolean) {
        app.getSharedPreferences(PREFS_SETTINGS, android.content.Context.MODE_PRIVATE)
            .edit().putBoolean(KEY_DISABLE_KSU_MODULES, enabled).apply()
    }

    /** Debug option: automatically save logs to disk (restore after crash/reboot); enabled by default. */
    fun setAutoSaveLog(enabled: Boolean) {
        app.getSharedPreferences(PREFS_SETTINGS, android.content.Context.MODE_PRIVATE)
            .edit().putBoolean(KEY_AUTO_SAVE_LOG, enabled).apply()
    }

    val autoSaveLog: Boolean
        get() = app.getSharedPreferences(PREFS_SETTINGS, android.content.Context.MODE_PRIVATE)
            .getBoolean(KEY_AUTO_SAVE_LOG, true)

    /** Debug option: upload the complete raw log (do not truncate intermediate late-load output); disabled by default. */
    fun setRawLog(enabled: Boolean) {
        app.getSharedPreferences(PREFS_SETTINGS, android.content.Context.MODE_PRIVATE)
            .edit().putBoolean(KEY_RAW_LOG, enabled).apply()
    }

    val rawLog: Boolean
        get() = app.getSharedPreferences(PREFS_SETTINGS, android.content.Context.MODE_PRIVATE)
            .getBoolean(KEY_RAW_LOG, false)

    fun clearLog() {
        captured.clear()
        pendingPartial = ""
        currentStage = 0
        _state.value = _state.value.copy(logLines = emptyList(), currentStage = 0)
        runCatching { persistFile.delete() }
    }

    /** Append a message line for the UI (e.g. export result) without changing the stage. */
    fun notify(msg: String) {
        appendLog(msg)
    }

    /**
     * Request shell permission automatically using the current authorization method:
     * - Shizuku: return true if already granted; show the system permission prompt if Shizuku is
     *   running; return false if it is not running.
     * - Wireless debugging: return true if connected; otherwise return false (call
     *   connectAdbWireless first).
     * Idempotent and safe to call when a page loads.
     */
    suspend fun ensureShizukuPermission(): Boolean = when (authMethod) {
        AuthMethod.SHIZUKU -> {
            if (ShizukuController.isGranted()) true
            else if (ShizukuController.pingUntilRunning(timeoutMillis = 2_000)) ShizukuController.requestPermission()
            else false
        }
        AuthMethod.ADB_WIRELESS -> AdbWirelessController.isConnected()
    }

    /**
     * Direct Wireless debugging connection: connect to the IP:port shown in Developer options ->
     * Wireless debugging (connection port 39xxx). The first connection shows an RSA fingerprint
     * confirmation dialog; authentication completes when the user taps Allow.
     * @return null on success; otherwise the failure reason (including prompts such as needing
     * user approval).
     */
    suspend fun connectAdbWireless(host: String, portText: String): String? {
        val port = portText.trim().toIntOrNull()
            ?: return app.getString(R.string.adb_wireless_bad_port)
        val hostTrimmed = host.trim()
        if (hostTrimmed.isEmpty()) return app.getString(R.string.adb_wireless_bad_host)
        val (ok, message) = withContext(Dispatchers.IO) {
            AdbWirelessController.connect(hostTrimmed, port)
        }
        if (!ok) {
            // Common failures: connection refused (wrong port) or authentication timeout (Allow
            // was not tapped).
            return message
        }
        appendLog("✔ " + app.getString(R.string.adb_wireless_connected, hostTrimmed, port))
        return null
    }

    /** Disconnect Wireless debugging. */
    fun disconnectAdbWireless() {
        AdbWirelessController.disconnect()
    }

    /**
     * Wireless debugging pairing (`adb pair`): provide the IP and pairing port (37xxx) shown by
     * the system's "Pair device with pairing code" screen, plus the 6-digit pairing code, to
     * authorize this device's RSA public key.
     * After pairing, connect to the 39xxx port without an RSA fingerprint prompt.
     * @return null on success; otherwise the failure reason.
     */
    suspend fun pairAdbWireless(host: String, pairPortText: String, pairCode: String): String? {
        val port = pairPortText.trim().toIntOrNull()
            ?: return app.getString(R.string.adb_wireless_bad_port)
        val hostTrimmed = host.trim()
        if (hostTrimmed.isEmpty()) return app.getString(R.string.adb_wireless_bad_host)
        val code = pairCode.trim()
        if (code.isEmpty()) return app.getString(R.string.adb_wireless_bad_pair_code)
        if (code.length != 6 || !code.all { it in '0'..'9' }) {
            return app.getString(R.string.adb_wireless_bad_pair_code)
        }
        return withContext(Dispatchers.IO) {
            AdbWirelessController.pair(hostTrimmed, port, code)
        }?.also { err ->
            if (err.contains("pairing code", ignoreCase = true)) {
                appendLog("✘ " + app.getString(R.string.log_adb_pair_code_wrong))
            } else {
                appendLog("✘ " + app.getString(R.string.log_adb_pair_failed, err))
            }
        }
    }

    /**
     * Notification pairing: discover the local Wireless debugging pairing port through mDNS,
     * show a notification for the user to enter the 6-digit code (RemoteInput), then connect
     * automatically after pairing. No manual IP/port entry is needed.
     * Called by the "Pair via notification" button in AuthCard.
     * @return null if started; otherwise the failure reason (e.g. notifications are disabled).
     */
    fun startAdbPairingNotification(context: android.content.Context): String? {
        if (AdbPairingFlow.isSearching()) return null
        if (AdbWirelessController.getAdbKey() == null) {
            return app.getString(R.string.log_adb_key_not_ready)
        }
        val err = AdbPairingFlow.startSearch(context)
        if (err == null) {
            appendLog("ℹ " + app.getString(R.string.log_adb_pair_notify_started))
        }
        return err
    }

    /**
     * Read KNOX status (read-only properties through Shizuku; does not affect the fuse check).
     * Note: this flow does not trip KNOX; warranty_bit=0 means intact.
     */
    suspend fun refreshKnox() {
        val bit = runCatching {
            shellExecutor.capture(
                arrayOf("/system/bin/sh", "-c", "getprop ro.boot.warranty_bit 2>&1")
            ).trim()
        }.getOrDefault("")
        val vbs = runCatching {
            shellExecutor.capture(
                arrayOf("/system/bin/sh", "-c", "getprop ro.boot.verifiedbootstate 2>&1")
            ).trim()
        }.getOrDefault("")
        val text = when {
            bit == "1" -> app.getString(R.string.log_knox_tripped)
            bit == "0" && vbs == "green" -> app.getString(R.string.log_knox_green)
            bit == "0" -> app.getString(R.string.log_knox_ok, vbs.ifBlank { "?" })
            vbs.isNotBlank() -> app.getString(R.string.log_knox_unknown, vbs)
            else -> app.getString(R.string.log_knox_needs)
        }
        _state.value = _state.value.copy(knoxState = text)
    }

    /**
     * Check KernelSU status without root, tracking three independent facts:
     *   driverLive -- a KSU driver is actually running in the kernel (authoritative source:
     *   `version`/`lkm` from `ksud debug info`)
     *   lateLoad -- the driver was loaded in late-load/jailbreak mode (`late_load` in debug info)
     *   suUsable -- root is actually usable (`su` can obtain uid=0)
     * Also mark zombie entries separately: kernelsu remains in /proc/modules but the driver is
     * not working (failed late-load or denied insmod can leave this entry, which the old
     * implementation incorrectly reported as "loaded").
     *
     * The old implementation checked only /proc/modules or /sys/module/kernelsu, both of which
     * have pitfalls:
     *  - /proc/modules can retain zombie entries -> false "loaded" result.
     *  - /sys/module/kernelsu is often hidden/unavailable with Samsung KDP/late-load (hidden or
     *    namespaced), and direct app reads may be denied by SELinux -> false "not loaded" result.
     * Therefore, use `ksud debug info` first for driver status (requires only shell permission
     * and returns version/lkm/late_load); fall back to the old /proc/modules + /sys/module checks
     * only if ksud is unavailable.
     *
     * Detection must run through Shizuku/Wireless debugging (shell permission): direct reads of
     * /proc/modules by the app process may be denied by SELinux / KSU hiding (Permission denied),
     * while the shell can see kernelsu.
     */
    suspend fun refreshKsuStatus() = withContext(Dispatchers.IO) {
        val channel = if (shellExecutor.isReady()) ProbeChannel.SHELL else ProbeChannel.IN_PROCESS
        val probe = runCatching {
            if (channel == ProbeChannel.SHELL) probeKsuViaShell() else probeKsuInProcess()
        }.getOrDefault(KsuProbe())

        // Policy (updated 2026-10): in late-load (jailbreak) mode, shell su is naturally
        // unavailable (loaded with allow_shell=false and su is not installed system-wide).
        // KernelSU Manager grants root to apps individually. Therefore, a live late-loaded driver
        // means root is available; do not require shell su or the UI would remain unready even
        // after permission was granted.
        val rootAvailable = probe.driverLive && (probe.suUsable || probe.lateLoad)

        _state.value = _state.value.copy(
            ksuLoaded = probe.driverLive,
            ksuLateLoad = probe.lateLoad,
            ksuZombie = probe.zombie,
            rooted = rootAvailable,
            ksuDetail = buildKsuDetail(probe, channel),
        )
    }

    /** Probe channel: only shell (Shizuku / Wireless debugging) can provide a definitive result. */
    private enum class ProbeChannel {
        SHELL,
        IN_PROCESS,
    }

    /** KSU probe result. [driverLive] and [zombie] are mutually exclusive; a zombie entry is not loaded. */
    private data class KsuProbe(
        val driverLive: Boolean = false,
        val lateLoad: Boolean = false,
        val zombie: Boolean = false,
        val suUsable: Boolean = false,
        val ksudFound: Boolean = false,
        val ksudVersion: Int = 0,
        val procEntry: Boolean = false,
        val sysEntry: Boolean = false,
    )

    /** Parsed `ksud debug info`. [known]=false means no usable output was available, so no conclusion can be drawn. */
    private data class KsudInfo(
        val known: Boolean = false,
        val driverLive: Boolean = false,
        val lateLoad: Boolean = false,
        val version: Int = 0,
    )

    /** Probe through shell (Shizuku/Wireless debugging), the only path that provides an accurate result. */
    private suspend fun probeKsuViaShell(): KsuProbe {
        val ksud = shellExecutor.shell(
            "for k in /data/local/tmp/ksud-s25u-kdp /data/local/tmp/ksud; do " +
                "if [ -x \"\$k\" ]; then \"\$k\" debug info 2>/dev/null; exit 0; fi; done; " +
                "echo __KSUD_MISSING__"
        ).second
        val info = parseKsudDebugInfo(ksud)

        val modEntry = shellExecutor.shell(
            "grep -q '^kernelsu ' /proc/modules 2>/dev/null"
        ).first == 0
        val sysEntry = shellExecutor.shell("[ -d /sys/module/kernelsu ]").first == 0
        // Stale record with no working driver -> zombie entry (only classify it this way when
        // ksud provided a definitive result).
        val zombie = info.known && !info.driverLive && (modEntry || sysEntry)

        val driverLive = if (info.known) info.driverLive else (sysEntry || modEntry)
        val suUsable = if (driverLive) {
            runCatching {
                shellExecutor.shell("su -c id 2>/dev/null").second.contains("uid=0")
            }.getOrDefault(false)
        } else {
            false
        }
        return KsuProbe(
            driverLive = driverLive,
            lateLoad = if (info.known) info.lateLoad else false,
            zombie = zombie,
            suUsable = suUsable,
            ksudFound = info.known,
            ksudVersion = info.version,
            procEntry = modEntry,
            sysEntry = sysEntry,
        )
    }

    /** Fallback when the executor is unavailable: read from the app process (SELinux may deny it, so the result is approximate). */
    private fun probeKsuInProcess(): KsuProbe = runCatching {
        fun run(cmd: String): Boolean =
            runCatching {
                ProcessBuilder("/system/bin/sh", "-c", cmd).start().waitFor() == 0
            }.getOrDefault(false)
        val procEntry = run("grep -q '^kernelsu ' /proc/modules 2>/dev/null")
        val sysEntry = run("[ -d /sys/module/kernelsu ]")
        KsuProbe(
            driverLive = procEntry || sysEntry,
            procEntry = procEntry,
            sysEntry = sysEntry,
        )
    }.getOrDefault(KsuProbe())

    /** Parse `ksud debug info` output: version / lkm / late_load fields. */
    private fun parseKsudDebugInfo(out: String): KsudInfo {
        if (out.isBlank() || out.contains("__KSUD_MISSING__")) return KsudInfo()
        val version = Regex("""(?m)^version:\s*(\d+)""")
            .find(out)?.groupValues?.getOrNull(1)?.toIntOrNull()
            ?: return KsudInfo()
        val lkm = Regex("""(?m)^lkm:\s*(true|false)""")
            .find(out)?.groupValues?.getOrNull(1)?.toBooleanStrictOrNull() ?: false
        val lateLoad = Regex("""(?m)^late_load:\s*(true|false)""")
            .find(out)?.groupValues?.getOrNull(1)?.toBooleanStrictOrNull() ?: false
        return KsudInfo(
            known = true,
            driverLive = version > 0 && lkm,
            lateLoad = lateLoad,
            version = version,
        )
    }

    /** Build the KSU status details (shown when the status badge is tapped; string resources provide localization). */
    private fun buildKsuDetail(probe: KsuProbe, channel: ProbeChannel): String {
        val sb = StringBuilder()
        val driverState =
            when {
                probe.zombie -> app.getString(R.string.ksu_detail_driver_stale)
                probe.driverLive && probe.lateLoad -> app.getString(R.string.ksu_detail_driver_lateload)
                probe.driverLive -> app.getString(R.string.ksu_detail_driver_normal)
                else -> app.getString(R.string.ksu_detail_driver_none)
            }
        sb.appendLine(app.getString(R.string.ksu_detail_driver, driverState))
        sb.appendLine(
            if (probe.ksudFound) {
                app.getString(R.string.ksu_detail_ksud_found, probe.ksudVersion)
            } else {
                app.getString(R.string.ksu_detail_ksud_missing)
            }
        )
        sb.appendLine(
            app.getString(
                if (probe.procEntry) R.string.ksu_detail_proc_has else R.string.ksu_detail_proc_none
            )
        )
        sb.appendLine(
            app.getString(
                if (probe.sysEntry) R.string.ksu_detail_sys_present else R.string.ksu_detail_sys_absent
            )
        )
        sb.appendLine(
            app.getString(
                if (probe.suUsable) R.string.ksu_detail_su_usable else R.string.ksu_detail_su_unusable
            )
        )
        sb.appendLine(
            app.getString(
                if (channel == ProbeChannel.SHELL) {
                    R.string.ksu_detail_channel_shell
                } else {
                    R.string.ksu_detail_channel_inprocess
                }
            )
        )
        if (probe.driverLive && probe.lateLoad) {
            sb.appendLine()
            sb.appendLine(app.getString(R.string.ksu_detail_lateload_note))
        }
        if (probe.zombie) {
            sb.appendLine()
            sb.appendLine(app.getString(R.string.ksu_detail_zombie_note))
        }
        return sb.toString().trimEnd()
    }

    /**
     * Try to recover the current run when Shizuku is not running.
     *
     * Of 809 online runs, 240 (30%) stopped at stage 1, "Shizuku not ready," before reaching the
     * exploit; Shizuku being reclaimed by the system after screen-off is common. There are two
     * recovery paths:
     *
     *  1. Older Shizuku versions (11.x/12.x) include start.sh; try using it to start Shizuku.
     *  2. **This app's own Wireless debugging channel, if already connected**; switch to it and
     *     continue the current run. Both channels are uid 2000 shell and `ShellExecutor` already
     *     abstracts their differences, so this is a side-effect-free switch that can rescue a run
     *     that would otherwise fail.
     *
     * Note: Shizuku 13.x removed start.sh, and testing confirmed that launching it directly with
     * `app_process` is killed by the system (it requires its own native starter and in-app pairing
     * flow). An external app cannot start the Shizuku service for the user; use path 2 instead.
     *
     * @return true if recovered (the caller can continue).
     */
    private suspend fun recoverMissingShizuku(): Boolean {
        // 1) Older Shizuku start script (not present in newer versions; cheap to try).
        try {
            val script = "/storage/emulated/0/Android/data/moe.shizuku.privileged.api/start.sh"
            if (AdbWirelessController.isConnected()) {
                AdbWirelessController.shell(
                    "if [ -f $script ]; then sh $script >/dev/null 2>&1 && echo RMS24_TRIED; fi"
                )
                if (ShizukuController.pingUntilRunning(3_000)) {
                    appendLog("✔ Shizuku was started automatically by this app")
                    return true
                }
            }
        } catch (_: Throwable) {
            // Best-effort step; failure does not affect the main path below.
        }

        // 2) Main path: switch to this app's Wireless debugging channel if already connected.
        if (AdbWirelessController.isConnected()) {
            appendLog("ℹ Shizuku is not running; continue this run using the connected Wireless debugging channel")
            switchToAdbWireless()
            return true
        }
        return false
    }

    /**
     * SamTimer engine: CVE-2026-98260 (posix-cpu-timers UAF) -> pipe read/write primitives ->
     * forged workqueue -> call_usermodehelper -> uhexec -> KSU 32601 (3.3.0 KDP) late-load.
     *
     * Unlike GhostLock (43499), this chain does not write cred or use the KDP credential path;
     * kernel mode only hijacks control flow once to start uhexec. Root is provided by the kernel
     * module, making the chain more tolerant of kernel protections.
     * Payloads are built into assets/samtimer/. After success, the exploit process must **remain
     * parked** (it holds the page) and must not be force-killed.
     */
    private var samtimerBinder: IRootService? = null
    private var samtimerConn: android.content.ServiceConnection? = null
    private var samtimerArgs: Shizuku.UserServiceArgs? = null
    private val samtimerParked = java.util.concurrent.atomic.AtomicBoolean(false)

    /**
     * SamTimer engine (following the original SamTimer architecture):
     * run the exploit inside the **persistent Shizuku UserService process**, not via exec from
     * the app process.
     *
     * This is required because libtimer remains parked and holds a kernel page after success. If
     * it belongs to the app/Shizuku session, it may be reclaimed when the app goes to the
     * background or opens the manager, releasing the page early and causing a later hang/reboot.
     * UserService is a separate persistent process and is unaffected when the app switches away.
     */
    /** Current boot-session ID (`/proc/sys/kernel/random/boot_id`); returns an empty string on failure (the guard then expires). */
    private fun currentBootId(): String = runCatching {
        java.io.File("/proc/sys/kernel/random/boot_id").readText().trim()
    }.getOrDefault("")

    private suspend fun runSamTimer98260() = withContext(Dispatchers.IO) {
        appendLog("◆ Engine: 98260 UAF (posix-cpu-timers; based on SamTimer v1.3, persistent Shizuku UserService process)")
        if (!Shizuku.pingBinder()) {
            throw IllegalStateException("Shizuku is not running")
        }
        if (Shizuku.checkSelfPermission() != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            throw IllegalStateException("Shizuku permission not granted")
        }

        // 98260 rule: stale timer nodes can only be cleared by rebooting. Without this guard,
        // repeated runs in one boot left the kernel in a dirty state and the exploit panicked
        // during plant (run.log stopped at plant1 before reaching parking).
        val guardPrefs =
            app.getSharedPreferences("samtimer_guard", android.content.Context.MODE_PRIVATE)
        val bootId = currentBootId()
        val lastAttemptBoot = guardPrefs.getString("attempt_boot", null)
        val lastAttemptOk = guardPrefs.getBoolean("last_ok", false)
        if (bootId.isNotEmpty() && lastAttemptBoot == bootId && !lastAttemptOk) {
            throw IllegalStateException(
                "98260 has already run unsuccessfully during this boot; stale timer nodes can only be cleared by rebooting. " +
                    "Repeated attempts in one boot can dirty kernel state and panic mid-exploit. Reboot the phone before trying again."
            )
        }
        guardPrefs.edit().putString("attempt_boot", bootId).putBoolean("last_ok", false).apply()

        val callback = object : IRootCallback.Stub() {
            override fun onLog(line: String) {
                if (line.contains("parking without reap") || line.contains("zombie held")) {
                    samtimerParked.set(true)
                }
                publishLog(line + "\n")
            }

            override fun onComplete(exitCode: Int, ksuLoaded: Boolean) {
                appendLog("◆ UserService finished: exit=$exitCode ksu=$ksuLoaded")
            }
        }

        val args = Shizuku.UserServiceArgs(
            android.content.ComponentName(app, SamTimerUserService::class.java)
        ).daemon(false).processNameSuffix("samtimer").version(1).tag("samtimer")
        samtimerArgs = args
        samtimerParked.set(false)

        val conn = object : android.content.ServiceConnection {
            override fun onServiceConnected(name: android.content.ComponentName?, service: android.os.IBinder?) {
                samtimerBinder = IRootService.Stub.asInterface(service)
            }

            override fun onServiceDisconnected(name: android.content.ComponentName?) {
                samtimerBinder = null
            }
        }
        samtimerConn = conn
        Shizuku.bindUserService(args, conn)

        val t0 = SystemClock.elapsedRealtime()
        while (samtimerBinder == null && SystemClock.elapsedRealtime() - t0 < 15_000) delay(200)
        val svc = samtimerBinder ?: run {
            appendLog("✗ Could not connect to Shizuku UserService (is Shizuku running?)")
            throw IllegalStateException("UserService connection failed")
        }
        appendLog("✔ UserService connected (shell ready=${svc.isReady()})")

        if (svc.isRooted()) {
            appendLog("✔ KSU module is already live; skipping exploit")
            _state.value = _state.value.copy(rooted = true)
            runCatching { refreshKsuStatus() }
            return@withContext
        }

        // The selected KSU version determines which ksud performs late-load:
        //   3.3.0 (32601, multiple KMI) -> ksud restarts the manager itself (this caused the
        //   previous "KSU opened automatically" behavior).
        //   3.2.5 (original fork) -> most stable behavior; the 43499 chain also uses this family.
        val ksuVer = ksuVersionEffective(firmwareVersion)
        when {
            ksuVer == "3.3.1" ->
                appendLog("◆ Late-load driver 3.3.1 KDP: stock path runs the module stage (use with the official KernelSU v3.3.1 manager)")
            ksuVer == "3.3.0" ->
                appendLog("◆ Late-load driver 3.3.0: stock ksud does not support --ephemeral and will run the module stage normally")
            else ->
                appendLog("◆ Late-load uses --ephemeral (same as 43499): no /data/adb install, module stage, or manager restart")
        }
        val ksudAsset = when (ksuVer) {
            "3.3.1" -> "samtimer/ksud-331-kdp"
            "3.3.0" -> "samtimer/ksud-32601"
            else -> "samtimer/ksud-32525"
        }
        appendLog("◆ Late-load driver: $ksuVer ($ksudAsset)")
        svc.setTargetTag(effectiveBuildTag)
        svc.setKsudAsset(ksudAsset)
        svc.setDisableModules(disableKsuModules)
        svc.setHideSuCompat(hideSuCompat)
        if (disableKsuModules) appendLog("◆ \"Disable KSU modules\" is enabled: root context will move /data/adb/modules before late-load")
        if (hideSuCompat) appendLog("◆ \"Hide su compatibility mode\" is enabled: su_compat will be disabled after late-load (/system/bin/su disappears)")

        appendLog("◆ Starting exploit (umhpipe; wait up to 7 minutes)...")
        svc.runExploit(callback)

        var live = false
        val deadline = SystemClock.elapsedRealtime() + 7 * 60_000L
        while (SystemClock.elapsedRealtime() < deadline) {
            if (svc.isRooted()) { live = true; break }
            if (samtimerParked.get()) break
            delay(1000)
        }
        if (!live) live = svc.isRooted()

        if (live) {
            // **Do not unbind after success**: libtimer still holds the page, and unbinding would
            // make Shizuku kill the entire UserService.
            appendLog("✔ KernelSU module loaded (98260 driver); UserService remains alive and exploit stays parked")
            guardPrefs.edit().putBoolean("last_ok", true).apply()
            appendLog("◆ Do not clear background apps or close this app yet: the parked process still holds the page in UserService")
            appendLog("◆ A soft reboot (brief black/lock screen, then return to home) is normal; kernel uptime is unchanged, the KSU module remains loaded, and root is active")
            _state.value = _state.value.copy(rooted = true)
            runCatching { refreshKsuStatus() }
        } else if (samtimerParked.get()) {
            appendLog("◆ parking without reap (zombie held) -- expected state, not a failure")
            appendLog("◆ Follow the original flow: swipe this app away from Recents, reopen it, and run again")
            releaseSamTimerService()
            throw IllegalStateException("SamTimer is parked; swipe the app away from Recents and reopen it before trying again")
        } else {
            appendLog("✗ KSU module did not appear within 7 minutes (exploit remains parked); reboot and try again")
            throw IllegalStateException("SamTimer timed out")
        }
    }

    /**
     * Soft reboot (load modules): call patched `ksud soft-reboot` in UserService.
     *
     * Available only when KSU is loaded; reruns the module stage and restarts zygote without a
     * full reboot in the normal case. Framework restart kills the parked 98260 process and may
     * cause a full reboot, so the caller must confirm first.
     *
     * After the app is restarted by the framework or reclaimed by the system, `samtimerBinder`
     * is null but the KSU driver remains loaded. Bind a new UserService on demand (soft-reboot
     * only needs shell permission to run ksud).
     */
    suspend fun softRebootForModules(): Boolean = withContext(Dispatchers.IO) {
        val svc = ensureSamTimerService()
        if (svc == null) {
            appendLog("✗ Soft reboot failed: Shizuku is not running or UserService cannot be reached")
            return@withContext false
        }
        appendLog("◆ Requesting soft reboot (load modules)...")
        runCatching {
            svc.softReboot()
            true
        }.getOrElse {
            appendLog("✗ Soft reboot request failed: ${it.message}")
            false
        }
    }

    /** Ensure UserService is connected (reuse the existing connection or bind on demand and wait up to 10 seconds). */
    private suspend fun ensureSamTimerService(): IRootService? {
        samtimerBinder?.let { return it }
        return runCatching {
            if (!Shizuku.pingBinder()) {
                appendLog("✗ Shizuku is not running (soft reboot needs its shell permission)")
                return@runCatching null
            }
            val args = Shizuku.UserServiceArgs(
                android.content.ComponentName(app, SamTimerUserService::class.java)
            ).daemon(false).processNameSuffix("samtimer").version(1).tag("samtimer")
            samtimerArgs = args
            val conn = object : android.content.ServiceConnection {
                override fun onServiceConnected(name: android.content.ComponentName?, service: android.os.IBinder?) {
                    samtimerBinder = IRootService.Stub.asInterface(service)
                }

                override fun onServiceDisconnected(name: android.content.ComponentName?) {
                    samtimerBinder = null
                }
            }
            samtimerConn = conn
            Shizuku.bindUserService(args, conn)
            val t0 = SystemClock.elapsedRealtime()
            while (samtimerBinder == null && SystemClock.elapsedRealtime() - t0 < 10_000) delay(200)
            samtimerBinder
        }.getOrElse {
            appendLog("✗ Could not connect to UserService: ${it.message}")
            null
        }
    }

    /** Unbind and destroy UserService (used to retry a parked exploit or when the user explicitly cleans up). */
    private fun releaseSamTimerService() {
        val args = samtimerArgs ?: return
        val conn = samtimerConn ?: return
        runCatching { Shizuku.unbindUserService(args, conn, true) }
        samtimerBinder = null
        samtimerConn = null
    }

    /** Whether the kernel module is loaded (/proc/modules is readable through the shell channel). */
    private fun ksuModuleLive(): Boolean =
        try {
            shellExecutor.shell("grep kernelsu /proc/modules 2>/dev/null").first == 0
        } catch (_: Throwable) {
            false
        }

    private suspend fun runRootFlow() = withContext(Dispatchers.IO) {
        appendLog("◆ " + app.getString(R.string.log_starting))
        appendLog("◆ " + app.getString(R.string.log_payload, payloadName))

        // 1. Check authorization using the current method (Shizuku or Wireless debugging).
        appendLog(app.getString(R.string.log_check_shizuku))
        when (authMethod) {
            AuthMethod.SHIZUKU -> {
                if (!ShizukuController.pingUntilRunning()) {
                    // Shizuku is often reclaimed by the system after screen-off. Of 809 online
                    // runs, 240 (30%) stopped at stage 1 before reaching the exploit. Try to
                    // recover automatically first (see recoverMissingShizuku).
                    appendLog("ℹ Shizuku is not running; attempting automatic recovery...")
                    if (recoverMissingShizuku()) {
                        // Recovered: either Shizuku started or the Wireless debugging channel is in use.
                    } else {
                        // Show guidance only if both paths fail (the dialog can switch to Wireless debugging).
                        appendLog("ℹ " + app.getString(R.string.log_shizuku_lost_hint))
                        _shizukuLost.value = true
                        throw IllegalStateException(app.getString(R.string.log_shizuku_not_running))
                    }
                }
                if (authMethod == AuthMethod.SHIZUKU) {
                    if (!ShizukuController.requestPermission()) {
                        throw IllegalStateException(app.getString(R.string.log_shizuku_denied))
                    }
                    appendLog("✔ " + app.getString(R.string.log_shizuku_ready))
                } else {
                    appendLog("✔ " + app.getString(R.string.log_adb_ready))
                }
            }
            AuthMethod.ADB_WIRELESS -> {
                if (!AdbWirelessController.isConnected()) {
                    throw IllegalStateException(app.getString(R.string.log_adb_not_connected))
                }
                appendLog("✔ " + app.getString(R.string.log_adb_ready))
            }
        }

        // 1.5 Device report: write full device/firmware/kernel information to the log header so
        // the device can be identified from logs after a crash.
        collectDeviceInfo()
        if (bakasuKernelEnabled) {
            appendLog("◆ BakaSU mode: the module was tested only on DZH3 (6.1.145); kernel differences in other builds may cause load failure or a reboot")
        }

        // 1.6 Engine routing: SamTimer (98260) uses its own UMH pipe chain, not GhostLock's payload/helper.
        if (engineEffective(firmwareVersion) == Engine.SAMTIMER_98260) {
            runSamTimer98260()
            return@withContext
        }

        // 2. Push payload.
        appendLog(app.getString(R.string.log_push_payload))
        extractAsset(payloadName)
        extractAsset(rootHelperName)
        extractAsset(ksudName)
        val stagedPayload = copyToTmp(payloadName, tmpPayload, "755")
        val stagedHelper = copyToTmp(rootHelperName, tmpRootHelper, "755")
        val stagedKsud = copyToTmp(ksudName, tmpKsud, "755")
        // Record asset name / device path / expected byte count for the two later verifications.
        stagedFiles = listOf(
            Triple(payloadName, tmpPayload, stagedPayload.length()),
            Triple(rootHelperName, tmpRootHelper, stagedHelper.length()),
            Triple(ksudName, tmpKsud, stagedKsud.length()),
        )
        ensureStaged(stagedFiles)
        appendLog(
            "✔ " + app.getString(
                R.string.log_push_done,
                payloadName, stagedPayload.length(), rootHelperName, stagedHelper.length(),
            ) + " (verified on device)"
        )

        // 2.5 Diagnostics: pipe limits (investigate the cause of F_SETPIPE_SZ EPERM).
        val pipeMax = shellExecutor.capture(
            arrayOf("/system/bin/sh", "-c", "cat /proc/sys/fs/pipe-max-size 2>&1")
        ).trim()
        val pipeUser = shellExecutor.capture(
            arrayOf("/system/bin/sh", "-c", "cat /proc/sys/fs/pipe-user-pages-soft 2>&1 || cat /proc/sys/fs/pipe-user-pages-hard 2>&1 || echo n/a")
        ).trim()
        val uname = shellExecutor.capture(
            arrayOf("/system/bin/sh", "-c", "cat /proc/version 2>&1 | head -c 200")
        ).trim()
        appendLog("◆ " + app.getString(R.string.log_diag, pipeMax.ifBlank { "?" }, pipeUser.ifBlank { "?" }))
        appendLog("◆ " + app.getString(R.string.log_diag_version, uname.ifBlank { "?" }))

        // Runtime profile: GhostLock exploits a kernel race, so its success rate depends heavily
        // on how idle the kernel is (the app already turns off the screen during a run to reduce
        // load). Earlier cloud logs recorded only pipe limits and /proc/version, so they could not
        // show which conditions were suitable for a run or when to recommend rebooting. Collect
        // load, D-state task count, and available memory for future thresholds based on real data.
        val loadAvg = shellExecutor.capture(
            arrayOf("/system/bin/sh", "-c", "cat /proc/loadavg 2>&1")
        ).trim()
        val dStateCount = shellExecutor.capture(
            arrayOf("/system/bin/sh", "-c", "ps -A -o STAT 2>/dev/null | grep -c '^D'")
        ).trim()
        val memInfo = shellExecutor.capture(
            arrayOf(
                "/system/bin/sh", "-c",
                "grep -E 'MemAvailable|SwapTotal|SwapFree' /proc/meminfo 2>&1 | tr '\\n' ' '"
            )
        ).trim()
        appendLog("◆ Environment: load=[$loadAvg] D-state tasks=[$dStateCount] $memInfo")
        val load1 = loadAvg.substringBefore(' ').toDoubleOrNull() ?: 0.0
        val dCount = dStateCount.toIntOrNull() ?: 0
        val cores = Runtime.getRuntime().availableProcessors()
        if (load1 > cores * 1.5 || dCount > 50) {
            appendLog("⚠ Current kernel load is high (load1=$load1, cores=$cores, D-state tasks=$dCount): " +
                "race success rates may drop significantly. Reboot before running, or wait a while and retry.")
        }
        if (pipeMax.isNotBlank()) {
            val maxKb = pipeMax.toLongOrNull() ?: 0
            if (maxKb > 0 && maxKb < 131072) {
                appendLog("⚠ " + app.getString(R.string.log_pipe_warn, maxKb))
            }
        }

        // 2.5.1 Power-saving mode check: it may hotplug some cores off (online cores < possible
        // cores), causing a mismatch between userspace futex_hashsize = online cores x 256 and
        // kernel roundup_pow2(possible x 256) (e.g. 7 cores -> 1792 != 2048), which makes the
        // KernelSnitch mm leak fail. (The v2.5.4 payload lacks the roundup fix, so this check is
        // especially important for unpatched payloads.)
        val powerSave = shellExecutor.capture(
            arrayOf("/system/bin/sh", "-c",
                "dumpsys power 2>/dev/null | grep -oE 'mPowerSaveMode=[a-z]+' | head -1 | cut -d= -f2")
        ).trim().lowercase()
        if (powerSave == "true") {
            appendLog("⚠ " + app.getString(R.string.log_power_save_on))
        }

        // 2.6 Clean leftovers: exploit subprocesses/daemons from a previous failed run can remain
        // and contaminate the uid 2000 pipe_bufs quota, causing F_SETPIPE_SZ EPERM (one cause of
        // 16/16 failures).
        appendLog(app.getString(R.string.log_cleanup))
        // Also remove old payloads in /data/local/tmp; they are root-owned leftovers from a
        // previous successful root run (and cause the [2/5] stall). Remove them if shell has
        // permission; if this run has fallen back to the top-level directory, do not delete the
        // payloads just pushed for this run.
        val legacyResidue = if (stagingBase() == "/data/local/tmp") {
            ""
        } else {
            "rm -f /data/local/tmp/$payloadName /data/local/tmp/$rootHelperName 2>/dev/null; "
        }
        val cleanup = shellExecutor.shell(
            "pkill -9 -f 'cve-2026-43499' 2>/dev/null; " +
                "pkill -9 -f 'cve43499' 2>/dev/null; " +
                legacyResidue +
                "rm -f /data/local/tmp/temp_su.sock /data/local/tmp/ksud-s25u-kdp /data/local/tmp/.ksud-stage; echo ok"
        )
        appendLog("✔ " + app.getString(R.string.log_cleanup_done, cleanup.first))

        // 2.7 Route by engine: select an exploit chain based on the kernel KMI.
        // Whether a vulnerability is reachable on a given kernel line is binary (see the Kmi
        // comments and the reachability matrix in FEASIBILITY_VERDICT.md), so choose the engine
        // before continuing. Forcing an exploit on an unreachable kernel wastes time and is not
        // harmless: even if it cannot write to the page cache, the probe sends real ESP packets
        // and dirties the /apex and /vendor page caches.
        val kernelRelease = System.getProperty("os.version").orEmpty()
        val kmi = Kmi.fromKernelRelease(kernelRelease)
        val dfReachable = Kmi.dirtyFragReachable(kmi)
        appendLog(
            "◆ Kernel $kernelRelease\n" +
                "◆ KMI ${kmi ?: "unrecognized"} · DirtyFrag " +
                (if (dfReachable) "reachable ✓" else "unreachable ✗") +
                " · Engine " + Kmi.engineFor(kmi)
        )

        if (dfEngineEnabled) {
            // Implementation step 1 (ESP loopback): independent of kernel version and confined to
            // app permissions. It is harmless on failure, so run it whenever possible to verify
            // SA parameters, ESP layout, and ICV coverage. If step 1 fails, there is no point
            // proceeding to splice.
            val esp =
                runCatching { DirtyFragEngine.verifyEspLoopback(app) }
                    .getOrElse {
                        DirtyFragEngine.Step1Result(
                            false,
                            "${it.javaClass.simpleName}: ${it.message}",
                            listOf("✗ Exception: ${it.javaClass.simpleName}: ${it.message}"),
                        )
                    }
            esp.log.forEach { appendLog("  $it") }
            appendLog(
                (if (esp.ok) "✔ " else "✗ ") +
                    "DirtyFrag step 1 (ESP loopback): ${esp.detail}"
            )
        }

        if (dfEngineEnabled && dfReachable && kmi != null) {
            val lkmAsset = Kmi.dirtyFragLkmAsset(kmi)
            val lkmReady =
                runCatching {
                    app.assets.open(lkmAsset).use { }
                    true
                }.getOrDefault(false)
            appendLog(
                "◆ DirtyFrag engine (alpha): LKM $lkmAsset " +
                    (if (lkmReady) "ready ✓" else "missing ✗ (not adapted for this KMI)")
            )
            appendLog(
                DfDeviceCheck.collect(android.os.Build.MODEL, kernelRelease).render().trimEnd()
            )
            appendLog("ℹ Alpha checks are complete (KMI detection, payload readiness, device self-check, and ESP loopback); the injection stage (starting with splice page attachment) is not implemented yet, so this run will use GhostLock.")
        } else if (dfEngineEnabled && !dfReachable) {
            appendLog("ℹ DirtyFrag primitives are unreachable on this kernel (6.1 series lacks MSG_SPLICE_PAGES); keeping the GhostLock chain. ESP loopback results are for engine self-check only.")
        }

        // 3. Trigger the exploit.
        appendLog(app.getString(R.string.log_trigger))
        // Turn off the screen during the run: stopping the display driver removes the main crash
        // source (worklist race).
        if (autoScreenOff) {
            shellExecutor.shell("input keyevent 26")
            appendLog("◆ " + app.getString(R.string.log_screen_off))
            // Explain this side effect in advance: screen-off is needed to reduce the race, but
            // Shizuku is a background process started by ADB and is often reclaimed by the system
            // after screen-off; users may otherwise think "the tool broke Shizuku."
            if (authMethod == AuthMethod.SHIZUKU) {
                appendLog("ℹ The screen will turn off during this run, and the system may reclaim Shizuku afterward. " +
                    "To avoid this, switch to \"Direct Wireless debugging\" in the home-screen authorization card.")
            }
        }
        // Verify once more before triggering: online logs showed a successful 104128-byte push,
        // but the device copy was 0 bytes at LD_PRELOAD time (CANNOT LINK ... >= file size: 0 >= 0).
        ensureStaged(stagedFiles)
        val env = arrayOf(
            // ⚠ Online data (rms24 statistics, 2026-10): builds with attempts=30 succeeded on
            // EZIF at 76-100%. After it was mistakenly changed to 1 on 2026-10-31, 232/233 runs
            // dropped to 0-20%. The actual 43499 success rate relies heavily on internal retries
            // (the payload often succeeds on attempts 3-7), so restore 30. Safety: 15-minute app
            // timeout, payload's built-in P0 session guard, and user cancellation.
            "EXPLOIT_ATTEMPTS=30",
            "P0_ATTEMPT_TIMEOUT_SEC=45",
            "EXPLOIT_ATTEMPT_TIMEOUT_SEC=120",
            "CVE43499_ROOT_HELPER=$tmpRootHelper",
            "LD_PRELOAD=$tmpPayload",
        )
        val process = shellExecutor.exec(
            arrayOf("/system/bin/sh", "-c", "true"),
            env,
        )
        val startedAt = SystemClock.elapsedRealtime()
        var exploitCompleted = false
        var rootObtained = false
        while (process.isAlive) {
            val delta = drainProcessOutput(process)
            if (delta.isNotEmpty()) {
                publishLog(delta)
                if (delta.contains("exploit completed")) exploitCompleted = true
                if (delta.contains("retval=0 socket=1") || delta.contains("done=1 root=1")) {
                    rootObtained = true
                }
            }
            if (SystemClock.elapsedRealtime() - startedAt > 15 * 60_000L) {
                process.destroy()
                throw IllegalStateException(app.getString(R.string.log_exploit_timeout))
            }
            delay(500)
        }
        val finalLog = drainProcessOutput(process)
        publishLog(finalLog)
        if (finalLog.contains("exploit completed")) exploitCompleted = true
        if (finalLog.contains("retval=0 socket=1") || finalLog.contains("done=1 root=1")) {
            rootObtained = true
        }
        val exitCode = try { process.exitValue() } catch (_: Throwable) { -1 }
        if (!exploitCompleted) {
            // Silent exit (27/809 online runs): the payload ended without reporting a result, and
            // the log stopped after "fresh physrw pipe page=..." (the P0 oracle had run).
            // Previously, only "unknown error" was reported, giving no diagnosis or guidance.
            // Include the exit code/possible signal in the log for later cloud analysis, and
            // explain why a reboot is recommended: the payload's own guard requires a reboot
            // after consuming a P0 session. Do not risk a blind retry; retrying with unknown
            // kernel state may be more dangerous.
            val killedBy = if (exitCode >= 128) exitCode - 128 else 0
            appendLog(
                if (killedBy > 0) "⚠ Payload terminated without a result: exit=$exitCode (possible signal $killedBy)"
                else "⚠ Payload ended without a result: exit=$exitCode"
            )
            appendLog("◆ No exploit result was obtained; kernel state may be dirty (P0 oracle / pipe page). " +
                "Reboot before trying again to clear page-cache pollution and leftovers; this also gives the best chance of success.")
            throw IllegalStateException(app.getString(R.string.log_exploit_incomplete))
        }
        if (!rootObtained) {
            throw IllegalStateException(app.getString(R.string.log_no_root))
        }
        appendLog("✔ " + app.getString(R.string.log_temp_root))

        // [S9280 local debugging] Run the info script through the root daemon as soon as the
        // temporary root window opens. SELinux is usually still Permissive from the exploit;
        // later it may return to Enforcing, preventing the shell-domain helper from connecting to
        // temp_su.sock. The script sets Permissive, collects kallsyms/slabinfo/trace IDs, and
        // attempts to disable Knox Guard.
        runCatching {
            val info = shellExecutor.shell(
                "$tmpRootHelper -c '/system/bin/sh /data/local/tmp/rootinfo.sh' 2>&1")
            appendLog("◆ rootinfo(early): exit=${info.first}\n${info.second.trim().takeLast(300)}")
        }.onFailure { appendLog("⚠ rootinfo(early) error: ${it.message}") }

        // BakaSU mode: install the manager while the root channel is alive (SELinux may reclaim
        // the root daemon after the module loads).
        if (bakasuKernelEnabled) {
            runCatching {
                extractAsset("bakasu-manager.apk")
                val apk = copyToTmp("bakasu-manager.apk", "/data/local/tmp/bakasu-manager.apk", "644")
                appendLog("◆ Installing BakaSU Manager (${apk.length() / 1024 / 1024} MB)...")
                val r = shellExecutor.shell(
                    "$tmpRootHelper -c 'pm install -r /data/local/tmp/bakasu-manager.apk' 2>&1"
                )
                appendLog(
                    if (r.first == 0) "✔ BakaSU Manager installed"
                    else "⚠ BakaSU Manager installation failed: ${r.second.trim().takeLast(200)}"
                )
            }.onFailure { appendLog("⚠ BakaSU Manager installation error: ${friendlyError(it)}") }
        }

        // The race-sensitive stage has ended. The remaining ksud late-load/verification steps do
        // not need the screen off to reduce kernel work, so wake it now. A failed run can keep the
        // screen off for 15 minutes, increasing the chance that the system reclaims Shizuku.
        // Waking it early significantly shortens this window.
        if (autoScreenOff) {
            runCatching { shellExecutor.shell("input keyevent 26") }
            appendLog("◆ Screen awakened (race-sensitive stage complete; screen-off is no longer needed)")
        }

        // 3.5 Optionally disable KernelSU modules; this must happen before late-load.
        // Conflicting modules may immediately run post-fs-data / uninstall scripts after the
        // driver loads and, in the worst case, reboot the device (issue #407).
        if (disableKsuModules) {
            disableKsuModulesBeforeLateLoad()
        }

        // 4. KernelSU late-load (run as root through the root daemon's temp_su.sock).
        appendLog(app.getString(R.string.log_lateload))
        appendLog("◆ " + app.getString(R.string.log_screen_off_hint))
        // ksud must be placed at the loader path hardcoded in the daemon (su_daemon's KSU_LOADER_PATH).
        val stageCmd = "cp $tmpKsud /data/local/tmp/ksud-s25u-kdp && " +
            "cp $tmpKsud /data/local/tmp/.ksud-stage && " +
            "chmod 755 /data/local/tmp/ksud-s25u-kdp /data/local/tmp/.ksud-stage"
        val stageResult = shellExecutor.shell(stageCmd)
        if (stageResult.first != 0) {
            throw IllegalStateException(app.getString(R.string.log_stage_fail, stageResult.first, stageResult.second.trim().takeLast(200)))
        }
        appendLog("✔ " + app.getString(R.string.log_ksud_staged))
        // Connect to the root daemon in su-client mode; the daemon forks a root subprocess to execute:
        //   ksud late-load --ephemeral --package-name me.weishu.kernelsu
        val ksu = shellExecutor.shell("$tmpRootHelper --late-load 2>&1")
        // When the raw-log option is enabled, preserve the complete output. The decision point
        // (`loaded successfully` / `already loaded, skip`) is often in the middle and would be
        // removed by takeLast(300), leaving the server unable to see it.
        val lateLoadOut = if (rawLog) ksu.second.trim() else ksu.second.trim().takeLast(300)
        appendLog("ksud late-load: exit=${ksu.first}\n$lateLoadOut")
        if (ksu.first != 0) {
            throw IllegalStateException(app.getString(R.string.log_lateload_fail, ksu.first))
        }
        appendLog("✔ " + app.getString(R.string.log_driver_loaded))

        // 4.5 Diagnostics: capture kernel insmod/late-load decision logs while the root window is
        // still open. On-device, exit=0 can coexist with a zombie in /proc/modules, no
        // /sys/module/kernelsu entry, and an unrecognized driver in Manager. Only kernel dmesg
        // can reveal whether the first finit_module call was blocked by vermagic, signature, or
        // KDP. Use the same $tmpRootHelper root channel.
        val diag = shellExecutor.shell(
            "$tmpRootHelper -c 'dmesg 2>/dev/null | grep -iE " +
            "\"kernelsu|finit_module|insmod|vermagic|module|cfi|defex|kdp|rkp|denied|unauthorized|signature\" | tail -60' 2>&1"
        )
        appendLog("◆ dmesg (kernel decision): exit=${diag.first}\n${diag.second.trim().takeLast(2500)}")

        // [S9280 local debugging] Run /data/local/tmp/rootinfo.sh during the root window:
        //   1) Set SELinux to Permissive; the root daemon socket allows shell-domain connections
        //      only in this mode, after which a regular adb shell can reuse it for root commands.
        //   2) Collect kallsyms / slabinfo / trace event IDs / perf and other research information.
        runCatching {
            val info = shellExecutor.shell(
                "$tmpRootHelper -c '/system/bin/sh /data/local/tmp/rootinfo.sh' 2>&1")
            appendLog("◆ rootinfo: exit=${info.first}\n${info.second.trim().takeLast(400)}")
        }.onFailure { appendLog("⚠ rootinfo execution error: ${it.message}") }

        // 5. Verify (late-load already checked the KSU driver via ioctl; root is provided by KernelSU Manager).
        appendLog(app.getString(R.string.log_verify))
        val daemonCheck = shellExecutor.capture(
            arrayOf("/system/bin/sh", "-c", "ls -la /data/local/tmp/temp_su.sock 2>&1")
        )
        appendLog(app.getString(R.string.log_daemon_check, daemonCheck.trim()))
        // Report **the manager actually installed** instead of hardcoding "v3.2.5 / versionCode 32525".
        // Hardcoding that would imply 32525 is required even though our 32601 manager also works.
        val managerPkg = if (bakasuKernelEnabled) "com.resukisu.resukisu" else "me.weishu.kernelsu"
        val managerName = if (bakasuKernelEnabled) "BakaSU Manager" else "KernelSU Manager"
        runCatching {
            val pm = app.packageManager
            val info = pm.getPackageInfo(managerPkg, 0)
            @Suppress("DEPRECATION")
            val code = info.versionCode
            appendLog(
                "✔ $managerName ready: " + info.versionName + " (" + code + ")" +
                    if (!bakasuKernelEnabled && code < 32601) "; update to 32601 (3.3.0) to match the 3.3.0 driver"
                    else ""
            )
        }.onFailure {
            appendLog("⚠ $managerName not detected ($managerPkg): install it to manage root / modules")
        }

        _state.value = _state.value.copy(rooted = true)
        appendLog("🎉 " + app.getString(R.string.log_flow_done))
        notifyRootSuccess()

        // Donation milestones: notify once when root succeeds 10/25/50/75/100... times.
        if (donationManager.recordSuccess()) {
            _donationEvent.tryEmit(donationManager.successCount)
        }
    }

    /**
     * Move the KernelSU modules directory before late-load (ported from fawyrad's Disable KSU Modules).
     *
     * Rename, do not delete: `/data/adb/modules` -> `/data/adb/modules_bak`; append a number if
     * the backup name already exists. Do the same for `modules_update` to prevent pending-update
     * scripts from running.
     * ksud then sees an empty module tree while loading the driver, preventing a conflicting
     * module from rebooting the device just after root is obtained.
     *
     * Run through the temporary root daemon (/data/adb is root-owned, so shell cannot rename it).
     * Abort the run on failure rather than proceeding with late-load, which could reboot the
     * device and lose all logs.
     */
    private fun disableKsuModulesBeforeLateLoad() {
        val script = """
            set -e
            moved=""
            for dir in /data/adb/modules /data/adb/modules_update; do
                if [ -d "${'$'}dir" ]; then
                    bak="${'$'}{dir}_bak"
                    if [ -e "${'$'}bak" ]; then
                        n=1
                        while [ -e "${'$'}{bak}_${'$'}n" ]; do n=${'$'}((n + 1)); done
                        bak="${'$'}{bak}_${'$'}n"
                    fi
                    /system/bin/mv "${'$'}dir" "${'$'}bak"
                    /system/bin/chmod 755 "${'$'}bak"
                    moved="${'$'}moved ${'$'}bak"
                fi
            done
            echo "RMS24_MODULES_DISABLED:${'$'}moved"
        """.trimIndent()
        val (code, output) = shellExecutor.shell("$tmpRootHelper -c '$script' 2>&1")
        require(code == 0 && output.contains("RMS24_MODULES_DISABLED:")) {
            app.getString(
                R.string.log_disable_ksu_modules_fail,
                code,
                output.trim().takeLast(200),
            )
        }
        val moved = output.lineSequence()
            .firstOrNull { it.startsWith("RMS24_MODULES_DISABLED:") }
            ?.substringAfter(':')
            ?.trim()
            .orEmpty()
        appendLog(
            "✔ " + if (moved.isEmpty()) {
                app.getString(R.string.log_disable_ksu_modules_empty)
            } else {
                app.getString(R.string.log_disable_ksu_modules_done, moved)
            }
        )
    }

    /** Send a root-success notification (alert the user when the screen is off or the app is in the background; the system may omit an on-screen toast). */
    @android.annotation.SuppressLint("MissingPermission")  // areNotificationsEnabled is checked at runtime.
    private fun notifyRootSuccess() {
        try {
            if (Build.VERSION.SDK_INT >= 33 &&
                !NotificationManagerCompat.from(app).areNotificationsEnabled()
            ) {
                // Android 13+ notifications may be silently dropped without permission; skip the
                // notification and add a note to the log.
                appendLog("⚠ " + app.getString(R.string.log_notification_no_permission))
                return
            }
            val channelId = "root_success"
            val manager = app.getSystemService(NotificationManager::class.java)
            manager.createNotificationChannel(
                NotificationChannel(
                    channelId,
                    app.getString(R.string.notification_channel_root_success),
                    NotificationManager.IMPORTANCE_HIGH,
                ).apply {
                    setSound(null, null)
                    setShowBadge(true)
                }
            )
            val contentIntent = PendingIntent.getActivity(
                app, 0,
                Intent(app, cn.nanoturtle.rootmys9280.manager.ui.MainActivity::class.java),
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S)
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
                else PendingIntent.FLAG_UPDATE_CURRENT
            )
            val notification: Notification =
                NotificationCompat.Builder(app, channelId)
                    .setSmallIcon(android.R.drawable.stat_sys_warning)
                    .setContentTitle(app.getString(R.string.notification_root_success_title))
                    .setContentText(app.getString(R.string.notification_root_success_text))
                    .setContentIntent(contentIntent)
                    .setAutoCancel(true)
                    .setCategory(NotificationCompat.CATEGORY_SERVICE)
                    .build()
            NotificationManagerCompat.from(app).notify(1001, notification)
        } catch (t: Throwable) {
            Log.w("RootViewModel", "notifyRootSuccess failed", t)
        }
    }

    /**
     * Place an asset in filesDir, downloading it from the server and checking its sha256 when
     * needed.
     *
     * Order: if the asset already exists in filesDir and its sha256 matches, use it; otherwise,
     * if it has an online download URL, download to a temporary file, validate sha256 when
     * provided, then atomically rename to the target location. Assets bundled in the APK (no URL)
     * are still extracted directly with extractAsset.
     */
    private fun extractAsset(name: String): File {
        val out = File(app.filesDir, name)
        val remote = remoteAsset(name)

        // 1) Reuse a local copy if it exists, passes sha256 validation (when present), and is an ELF.
        //    Some online runs found a local cache with the correct length but all-zero content.
        //    Checking only length would keep reusing it and produce `bad ELF magic: 00000000` on
        //    the device, so the file header is also a reuse condition.
        if (out.exists() && out.length() > 0 && looksElf(out)) {
            if (remote == null || remote.sha256.isBlank() || sha256Hex(out) == remote.sha256) {
                return out
            }
            // Delete and download again if validation fails.
            out.delete()
        }

        // 1b) The size is sufficient but the file is not an ELF (zeroed or truncated and then
        // padded); delete it and fetch a new copy.
        if (out.exists() && !looksElf(out)) {
            appendLog("⚠ Local payload cache validation failed; extracting again: ${out.name}")
            out.delete()
        }

        // 2) Online URL available -> download and validate.
        if (remote != null && remote.url.isNotBlank()) {
            downloadAsset(remote.url, out, remote.sha256)
            check(looksElf(out)) { "Downloaded payload is not an ELF (${out.name}, ${out.length()} B)" }
            return out
        }

        // 3) Fall back to the bundled asset.
        app.assets.open(name).use { input ->
            out.outputStream().use { output -> input.copyTo(output) }
        }
        check(looksElf(out)) { "Extracted payload is not an ELF (${out.name}, ${out.length()} B)" }
        return out
    }

    /** Whether a local file is an ELF (first 4 bytes `7f 45 4c 46`); rejects cached copies filled with zeros. */
    private fun looksElf(file: File): Boolean = runCatching {
        file.length() >= 64 && file.inputStream().use { input ->
            val head = ByteArray(4)
            input.read(head) == 4 &&
                head[0] == 0x7f.toByte() &&
                head[1] == 'E'.code.toByte() &&
                head[2] == 'L'.code.toByte() &&
                head[3] == 'F'.code.toByte()
        }
    }.getOrDefault(false)

    /** Whether the asset has online download metadata (url/sha256), provided by the server's KSU list. */
    private fun remoteAsset(name: String): PayloadStatus.KsuOption? =
        payloadStatus.value.entries.values
            .flatMap { it.ksu }
            .firstOrNull { it.asset == name && it.url.isNotBlank() }

    private fun sha256Hex(f: File): String {
        val md = java.security.MessageDigest.getInstance("SHA-256")
        f.inputStream().use { input ->
            val buf = ByteArray(1 shl 16)
            while (true) {
                val n = input.read(buf)
                if (n <= 0) break
                md.update(buf, 0, n)
            }
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }

    private fun downloadAsset(url: String, out: File, expectedSha: String) {
        val tmp = File(app.filesDir, out.name + ".dl")
        val client = okhttp3.OkHttpClient.Builder()
            .connectTimeout(20, java.util.concurrent.TimeUnit.SECONDS)
            .readTimeout(120, java.util.concurrent.TimeUnit.SECONDS)
            .build()
        val req = okhttp3.Request.Builder().url(url).build()
        appendLog("◆ Downloading payload: ${out.name}...")
        client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) {
                throw IllegalStateException(app.getString(R.string.log_asset_download_fail, resp.code))
            }
            val body = resp.body ?: throw IllegalStateException("empty body")
            tmp.outputStream().use { os -> body.byteStream().use { it.copyTo(os) } }
        }
        if (expectedSha.isNotBlank()) {
            val got = sha256Hex(tmp)
            if (!got.equals(expectedSha, ignoreCase = true)) {
                tmp.delete()
                throw IllegalStateException(
                    app.getString(R.string.log_asset_sha_mismatch, expectedSha.take(16), got.take(16))
                )
            }
        }
        if (!tmp.renameTo(out)) {
            tmp.copyTo(out, overwrite = true)
            tmp.delete()
        }
        appendLog("✔ Payload ready: ${out.name} (${out.length()} B)")
    }

    /**
     * Collect full device/firmware/kernel information for the log header (device report).
     * The device can still be identified from logs after a crash/reboot, making it easier to
     * organize and troubleshoot by model.
     */
    private suspend fun collectDeviceInfo() {
        // Collection failure (e.g. Shizuku was reclaimed) must not interrupt the root flow:
        // device information is diagnostic, not a prerequisite. Log the failure so the missing
        // device information remains visible.
        try {
        val props = listOf(
            "ro.product.model",       // SM-S9280
            "ro.product.board",       // e3q
            "ro.build.version.release", // 15
            "ro.build.version.sdk",   // 35
            "ro.build.version.security_patch", // 2026-06-01
            "ro.build.version.incremental", // S9280ZCS6DZF2
            "ro.build.fingerprint",   // Full fingerprint.
            "ro.bootloader",          // S9280ZCS6DZF2
            "ro.boot.warranty_bit",   // KNOX fuse state.
            "ro.boot.verifiedbootstate", // green
        )
        val values = mutableMapOf<String, String>()
        props.forEach { name ->
            // Shizuku binder calls may return null (timeout/remote process reclaimed), causing
            // Kotlin's .trim() to throw "null object reference" here. Device information is only
            // diagnostic: leave it blank if unavailable and never fail the whole run.
            values[name] = runCatching {
                    shellExecutor.capture(arrayOf("/system/bin/sh", "-c", "getprop $name 2>&1"))
                }
                .getOrNull()
                ?.trim()
                .orEmpty()
        }
        val model = values["ro.product.model"].orEmpty()
        val board = values["ro.product.board"].orEmpty()
        val buildInc = values["ro.build.version.incremental"].orEmpty()
        val release = values["ro.build.version.release"].orEmpty()
        val patch = values["ro.build.version.security_patch"].orEmpty()
        val fingerprint = values["ro.build.fingerprint"].orEmpty()
        val bootloader = values["ro.bootloader"].orEmpty()
        val warranty = values["ro.boot.warranty_bit"].orEmpty()
        val vbs = values["ro.boot.verifiedbootstate"].orEmpty()

        appendLog("◆ Device: ${model.ifBlank { "?" }} (${board.ifBlank { "?" }})")
        val sysLine = "Android " + release.ifBlank { "?" } +
            if (patch.isBlank()) "" else " / Security patch $patch"
        appendLog("◆ System: $sysLine")
        val fwLine = buildInc.ifBlank { "?" } +
            if (bootloader.isBlank()) "" else " (bootloader $bootloader)"
        appendLog("◆ Firmware: $fwLine")
        if (fingerprint.isNotBlank()) appendLog("◆ Fingerprint: $fingerprint")
        val knox = when {
            warranty == "1" -> "Tripped (warranty_bit=1)"
            warranty == "0" && vbs == "green" -> "Intact (warranty_bit=0, verifiedbootstate=green)"
            else -> "warranty_bit=${warranty.ifBlank { "?" }}, verifiedbootstate=${vbs.ifBlank { "?" }}"
        }
        appendLog("◆ KNOX: $knox")

        // Version: makes the build easy to identify from exported logs.
        val verName = try {
            app.packageManager.getPackageInfo(app.packageName, 0).versionName.orEmpty()
        } catch (_: Exception) { "?" }
        val verCode = try {
            val pi = app.packageManager.getPackageInfo(app.packageName, 0)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) pi.longVersionCode else pi.versionCode.toLong()
        } catch (_: Exception) { 0L }
        appendLog("◆ Version: RootMyS24 v${verName} (build ${verCode})")

        // Record the device identifier for the export filename (rootmys9280-S9280ZCS6DZF2.txt)
        // and log uploads. Prefer the firmware string to the model: logs are analyzed by build,
        // and the model does not indicate compatibility (all S24 models with the same build can
        // share a payload). Previously, using the model made every cloud build_tag look like
        // SM-S9280.
        val buildTag = listOf(buildInc, bootloader, model)
            .firstOrNull { it.isNotBlank() && !it.contains("?") }
        val normalized = buildTag
            ?.replace(Regex("[^A-Za-z0-9._-]"), "_")
            ?.take(40)
            ?: "unknown"
        deviceBuildTag = normalized
        } catch (t: Throwable) {
            appendLog("⚠ " + app.getString(R.string.log_device_info_failed, friendlyError(t)))
        }
    }

    private fun copyToTmp(sourceName: String, target: String, mode: String): File {
        val src = File(app.filesDir, sourceName)
        shellExecutor.writeFile(target, mode, src.inputStream())
        return src
    }

    /** Return only output added since the previous call (the accumulated buffer is a member). */
    private fun drainProcessOutput(process: Process): String {
        val before = captured.length
        try {
            val data = ByteArray(4096)
            while (process.inputStream.available() > 0) {
                val n = process.inputStream.read(data)
                if (n <= 0) break
                captured.append(String(data, 0, n, Charsets.UTF_8))
            }
            while (process.errorStream.available() > 0) {
                val n = process.errorStream.read(data)
                if (n <= 0) break
                captured.append(String(data, 0, n, Charsets.UTF_8))
            }
        } catch (_: Throwable) {
        }
        return if (captured.length > before) captured.substring(before) else ""
    }

    private fun publishLog(delta: String) {
        if (delta.isEmpty()) return
        appendRawStream(stripAnsi(delta))
    }

    /** Enqueue a complete line emitted by the app immediately (no partial-line buffering); [n/5] headings drive stage changes. */
    private fun appendLog(line: String) {
        val clean = stripAnsi(line).replace(Regex("[\\p{Han}]"), "").trimEnd()
        if (clean.isEmpty()) return
        val stage = stageOf(clean)
        if (stage > 0) currentStage = stage
        addLines(listOf(LogLine(currentStage, clean, summary = isSummary(clean))))
        if (stage > 0) {
            _state.value = _state.value.copy(currentStage = stage)
        }
    }

    /** Raw exploit output stream: split into lines and merge partial lines; each line belongs to the current stage. */
    private fun appendRawStream(text: String) {
        if (text.isEmpty()) return
        val combined = pendingPartial + text.replace(Regex("[\\p{Han}]"), "")
        val pieces = combined.split("\n")
        val complete: List<String>
        if (combined.endsWith("\n")) {
            complete = pieces.dropLast(1) // The final empty string is produced by splitting.
            pendingPartial = ""
        } else {
            complete = pieces.dropLast(1)
            pendingPartial = pieces.last()
        }
        if (complete.isEmpty()) return
        val cleaned = complete.map { stripAnsi(it).trimEnd() }
        addLines(cleaned.map { LogLine(currentStage, it, summary = isSummary(it)) })
    }

    private fun addLines(lines: List<LogLine>) {
        if (lines.isEmpty()) return
        val newLines = (_state.value.logLines + lines).takeLast(MAX_LOG_LINES)
        _state.value = _state.value.copy(logLines = newLines)
        persistLines(lines)
    }

    /** Parse the stage number from a "[n/5] heading"; return 0 for non-stage lines. */
    private fun stageOf(line: String): Int {
        val m = STAGE_PATTERN.find(line) ?: return 0
        return m.groupValues[1].toInt()
    }

    /** Whether this is a summary heading (only these are shown in brief mode). */
    private fun isSummary(line: String): Boolean {
        val t = line.trim()
        if (t.isEmpty()) return false
        if (t.startsWith("✔") || t.startsWith("✗") || t.startsWith("🎉") ||
            t.startsWith("⚠") || t.startsWith("◆")
        ) return true
        if (STAGE_PATTERN.containsMatchIn(t)) return true
        if (t.startsWith("[+]") || t.startsWith("[-]")) {
            return SUMMARY_RAW_ANY.any { t.contains(it) }
        }
        return SUMMARY_KEYWORDS.any { t.contains(it) }
    }

    /** Reason the most recent persistence write failed (null = OK; shown during restore/export diagnostics). */
    @Volatile
    private var persistFailure: String? = null

    /**
     * Append logs to a persistent file in the app-private directory, one line at a time, and
     * fsync to disk. [restorePersistedLog] restores them after a crash/reboot so logs are not
     * lost if the exploit causes a kernel panic (One UI 7 testing once rebooted immediately after
     * root success and lost the logs).
     * If the file exceeds its limit, retain its last [MAX_LOG_LINES] lines (same as the memory
     * limit). Do not silently discard write failures: record [persistFailure] and show diagnostics
     * during restore/export.
     */
    private fun persistLines(lines: List<LogLine>) {
        if (lines.isEmpty()) return
        if (!autoSaveLog) return // Do not persist logs when the debug option is disabled.
        try {
            persistFile.parentFile?.mkdirs()
            FileOutputStream(persistFile, true).use { fos ->
                val writer = OutputStreamWriter(fos, Charsets.UTF_8)
                lines.forEach { line -> writer.write(line.text); writer.write('\n'.code) }
                writer.flush()
                fos.fd.sync() // Flush to disk to prevent data loss after power failure/panic.
            }
            persistFailure = null
        } catch (t: Throwable) {
            persistFailure = t.message ?: t.javaClass.simpleName
        }
        runCatching { trimPersistFile() }
    }

    /** Keep only the last [MAX_LOG_LINES] lines in the persistent file (prevent unbounded growth). */
    private fun trimPersistFile() {
        if (!persistFile.exists() || persistFile.length() < MAX_PERSIST_BYTES) return
        val all = persistFile.readLines()
        if (all.size <= MAX_LOG_LINES) return
        persistFile.writeText(all.takeLast(MAX_LOG_LINES).joinToString("\n") + "\n")
    }

    /** Restore the previous run's logs from the persistent file after app restart (re-derive stages from [n/5]). */
    private fun restorePersistedLog() {
        runCatching {
            if (!persistFile.exists()) return
            val lines = persistFile.readLines().filter { it.isNotBlank() }
            if (lines.isEmpty()) return
            var stage = 0
            val restored = lines.map { text ->
                val s = stageOf(text)
                if (s > 0) stage = s
                LogLine(stage, text, summary = isSummary(text))
            }
            // Show a visible restoration notice, including the line count, so testers know the
            // previous logs were restored automatically rather than assuming they were lost and
            // must be exported manually.
            val notes = buildList {
                val failure = persistFailure
                if (failure != null) {
                    add(LogLine(0, "⚠ " + app.getString(R.string.log_persist_failed, failure), summary = true))
                }
                add(LogLine(0, "↻ " + app.getString(R.string.log_restored, lines.size), summary = true))
            }
            _state.value = _state.value.copy(
                logLines = (notes + restored).takeLast(MAX_LOG_LINES),
                currentStage = stage,
            )
        }
    }

    /**
     * Export the full log to the system Downloads directory (MediaStore, no permission required).
     * Name the file by device/firmware (e.g. rootmys9280-S9280ZCS6DZF2.txt) for easier
     * organization by model when testing multiple devices.
     * @return A message describing the result.
     */
    suspend fun dumpLog(): String = withContext(Dispatchers.IO) {
        runCatching {
            val content = buildLogText()
            val displayName = "rootmys9280-$deviceBuildTag.txt"
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val values = ContentValues().apply {
                    put(MediaStore.Downloads.DISPLAY_NAME, displayName)
                    put(MediaStore.Downloads.MIME_TYPE, "text/plain")
                    put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
                }
                val uri = app.contentResolver
                    .insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                    ?: error(app.getString(R.string.log_export_entry_fail))
                app.contentResolver.openOutputStream(uri)?.use { out ->
                    out.write(content.toByteArray())
                    out.flush()
                    // MediaStore streams use ParcelFileDescriptor underneath; fsync when
                    // possible to avoid an empty/zero-filled export if a kernel panic/reboot
                    // happens immediately afterward.
                    runCatching {
                        (out as? java.io.FileOutputStream)?.fd?.sync()
                    }
                } ?: error(app.getString(R.string.log_export_write_fail))
                app.getString(R.string.log_export_ok_name, displayName, content.length)
            } else {
                @Suppress("DEPRECATION")
                val dir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
                dir.mkdirs()
                val f = File(dir, displayName)
                f.writeText(content)
                app.getString(R.string.log_export_ok_path, f.absolutePath)
            }
        }.getOrElse { app.getString(R.string.log_export_fail, it.message) }
    }

    /** Generate a run ID: first 8 characters of device ID + start time in milliseconds (ASCII for easy server parsing). */
    private fun newRunId(): String {
        val prefix = LogUploader.installId(app).take(8).ifBlank { "unknown" }
        return "$prefix-${System.currentTimeMillis()}"
    }

    /**
     * User-facing error message.
     *
     * Passing an exception message directly to the user can expose Java null-pointer errors such
     * as "Attempt to invoke virtual method ... on a null object reference," which are not useful.
     * Replace these internal exceptions with a readable message (details remain in the log);
     * display other errors as-is.
     */
    private fun friendlyError(t: Throwable): String {
        val raw = t.message?.trim().orEmpty()
        if (raw.isEmpty()) return app.getString(R.string.log_error_unknown)
        val internal =
            raw.contains("null object reference", ignoreCase = true) ||
                raw.contains("Attempt to invoke", ignoreCase = true) ||
                raw.startsWith("java.") ||
                raw.startsWith("kotlin.")
        return if (internal) app.getString(R.string.log_error_internal) else raw
    }

    private fun stripAnsi(s: String): String =
        s.replace(ANSI_ESCAPE, "").replace("\r", "")

    /**
     * Full text of the current log (including the version header).
     *
     * Prefer the in-memory log; fall back to the persistent file when memory is empty (e.g. after
     * restart or failed restore) so export/upload always has content. Export and upload share this
     * source to avoid inconsistencies from building the log twice.
     */
    private fun buildLogText(onlyCurrentRun: Boolean = true): String = buildString {
        val verName = try {
            app.packageManager.getPackageInfo(app.packageName, 0).versionName.orEmpty()
        } catch (_: Exception) { "?" }
        val verCode = try {
            val pi = app.packageManager.getPackageInfo(app.packageName, 0)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) pi.longVersionCode else pi.versionCode.toLong()
        } catch (_: Exception) { 0L }
        appendLine("RootMyS24 v${verName} (build ${verCode})")
        val all = _state.value.logLines
        // Include only this run, from runStartIndex to the end. Fall back to the full log if the
        // index is invalid (e.g. after restart or log clear), so there is always something to report.
        val memLines =
            if (onlyCurrentRun && runStartIndex in 0 until all.size) {
                all.subList(runStartIndex, all.size)
            } else {
                all
            }
        if (memLines.isNotEmpty()) {
            memLines.forEach { appendLine(it.text) }
        } else if (persistFile.exists()) {
            persistFile.readLines().forEach { appendLine(it) }
        } else {
            val failure = persistFailure
            if (failure != null) {
                appendLine("⚠ " + app.getString(R.string.log_persist_failed, failure))
            }
        }
    }

    /**
     * Upload the current log to the collection endpoint.
     *
     * @return A user-facing result message (success/failure/not configured/disabled).
     */
    /**
     * Upload a log.
     *
     * @param source Upload source: `auto` = sent automatically after a run, `prompt` = sent from
     *   the "Ask every time" dialog, `manual` = uploaded manually from the log page. The server
     *   uses this to distinguish a run attempt from user-submitted diagnostics; manual uploads do
     *   not count toward the success rate, otherwise repeated uploads of one log could inflate it.
     */
    suspend fun uploadLog(source: String = SOURCE_AUTO): String = withContext(Dispatchers.IO) {
        if (OnboardingPrefs.logSharing(app) == LogSharing.NEVER && source != SOURCE_MANUAL) {
            return@withContext app.getString(R.string.log_upload_off)
        }
        if (!LogUploader.isConfigured(app)) {
            return@withContext app.getString(R.string.log_upload_not_configured)
        }
        val manual = source == SOURCE_MANUAL
        // Manual upload means "send the logs I can see," so include the full buffer. Automatic and
        // prompt uploads include only this run so the outcome matches the log content.
        val log = buildLogText(onlyCurrentRun = !manual)
        val outcome =
            if (manual) {
                "manual"
            } else {
                // stage < 3 means the exploit was never reached (authorization not ready, internal
                // error, etc.), not an exploit failure. Mark separately so reports and dashboards
                // can weight it appropriately without guessing from the log text.
                when {
                    _state.value.rooted -> "success"
                    currentStage < 3 -> "not-started@stage${currentStage}"
                    else -> "failed@stage${currentStage}"
                }
            }
        val error = LogUploader.upload(app, log, effectiveBuildTag, outcome, source)
        if (error == null) app.getString(R.string.log_upload_ok)
        else app.getString(R.string.log_upload_fail, error)
    }

    /**
     * Permission-free source for the build string (fallback).
     *
     * Normally, collectDeviceInfo() uses getprop to read ro.build.version.incremental, but that
     * requires authorization. Users often report issues precisely when authorization is
     * unavailable or stage 1 fails, leaving buildTag as unknown (43% of cloud logs lacked
     * firmware information for this reason).
     * Build.FINGERPRINT and os.version need no permission and contain the same build string.
     */
    private fun detectedBuildTag(): String {
        // samsung/e3qzcx/e3q:16/BP4A.251205.006/S9280ZCS6DZH3:user/release-keys
        val fromFingerprint =
            Build.FINGERPRINT.split("/").getOrNull(4)?.substringBefore(":")?.trim().orEmpty()
        if (fromFingerprint.isNotEmpty()) return fromFingerprint
        // 6.1.145-android14-11-3254743-abS9280ZCS6DZH3
        val kernel = System.getProperty("os.version").orEmpty()
        return Regex("ab([A-Z0-9]{8,})").find(kernel)?.groupValues?.get(1).orEmpty()
    }

    /** Build string for uploads/feedback/display: prefer the collected value, infer it on demand if missing. */
    val effectiveBuildTag: String
        get() =
            deviceBuildTag.takeIf { it.isNotBlank() && it != "unknown" }
                ?: detectedBuildTag().ifEmpty { "unknown" }

    /** Feedback issue types. These cover the issues actually received, so users can choose rather than compose a description. */
    enum class FeedbackKind {
        NEVER_ROOT,
        STUCK,
        AFTER_ROOT,
        UI,
        OTHER,
    }

    /**
     * Runtime environment details to include with feedback.
     *
     * Use sources directly readable by this process (Build / system properties / PowerManager),
     * without shell. Users often submit feedback when authorization is unavailable; relying on
     * getprop would make the feedback request fail too.
     */
    fun feedbackInfo(): Map<String, String> {
        val power =
            runCatching {
                    val pm = app.getSystemService(android.content.Context.POWER_SERVICE)
                        as android.os.PowerManager
                    if (pm.isPowerSaveMode) "on" else "off"
                }
                .getOrDefault("?")
        return linkedMapOf(
            "model" to Build.MODEL,
            "device" to Build.DEVICE,
            "android" to Build.VERSION.RELEASE,
            "sdk" to Build.VERSION.SDK_INT.toString(),
            "firmware" to effectiveBuildTag,
            "kernel" to (System.getProperty("os.version") ?: "?"),
            "payload" to firmwareVersion.assetName,
            "payloadScope" to "${firmwareVersion.device} / ${firmwareVersion.range}",
            "authMethod" to authMethod.name,
            "powerSave" to power,
            "ksu" to if (_state.value.rooted) "loaded" else "not-loaded",
        )
    }

    /**
     * Submit feedback.
     *
     * @param includeLog Whether to attach the current run log (explicitly selected by the user in
     * the UI).
     * @return A user-facing result message.
     */
    /** Feedback submission result: includes a lookup token on success or the failure reason. */
    data class FeedbackSubmitResult(val message: String, val token: String?)

    suspend fun submitFeedback(
        kind: FeedbackKind,
        note: String,
        includeLog: Boolean,
    ): FeedbackSubmitResult = withContext(Dispatchers.IO) {
        if (!LogUploader.isConfigured(app)) {
            return@withContext FeedbackSubmitResult(app.getString(R.string.log_upload_not_configured), null)
        }
        val r =
            LogUploader.sendFeedback(
                context = app,
                kind = kind.name,
                note = note.trim(),
                info = feedbackInfo(),
                log = if (includeLog) buildLogText() else null,
            )
        if (r.error != null) {
            FeedbackSubmitResult(app.getString(R.string.feedback_fail, r.error), null)
        } else {
            // Save the token locally so the user can check developer replies to this feedback later.
            r.token?.let { saveFeedbackToken(it) }
            FeedbackSubmitResult(app.getString(R.string.feedback_ok), r.token)
        }
    }

    /** Saved feedback lookup tokens, used by "My Feedback" to view replies. */
    val savedFeedbackTokens: List<String>
        get() =
            app.getSharedPreferences(PREFS_SETTINGS, android.content.Context.MODE_PRIVATE)
                .getString(KEY_FEEDBACK_TOKENS, null)
                ?.split(',')
                ?.filter { it.isNotBlank() }
                ?: emptyList()

    private fun saveFeedbackToken(token: String) {
        val prefs = app.getSharedPreferences(PREFS_SETTINGS, android.content.Context.MODE_PRIVATE)
        val cur = savedFeedbackTokens.toMutableSet()
        cur.add(token.trim())
        prefs.edit().putString(KEY_FEEDBACK_TOKENS, cur.joinToString(",")).apply()
    }

    /**
     * Look up feedback details and developer replies using a locally stored token.
     *
     * Return a status (replied / pending / record not found / lookup failed) so the UI can
     * distinguish outcomes rather than misreporting a lookup failure as "no reply yet."
     * [LogUploader.fetchFeedbackReply] already performs network calls on the IO thread.
     */
    suspend fun fetchFeedbackReply(token: String): LogUploader.FeedbackReply =
        LogUploader.fetchFeedbackReply(app, token)

    /**
     * Debug option: test whether the log collection endpoint is reachable. The server only checks
     * database connectivity and does not store a log, so this can be repeated.
     *
     * @return A user-facing result message.
     */
    suspend fun testLogEndpoint(): String = withContext(Dispatchers.IO) {
        if (!LogUploader.isConfigured(app)) {
            return@withContext app.getString(R.string.log_upload_not_configured)
        }
        val error = LogUploader.ping(app)
        if (error == null) app.getString(R.string.log_test_ok)
        else app.getString(R.string.log_upload_fail, error)
    }

    companion object {

        /**
         * Default for the "Untested payloads" toggle: enabled for test builds (exp flavor), and
         * disabled for other builds (users can enable it in Settings).
         */
        val untestedPayloadsDefault: Boolean =
            BuildConfig.SERIES == "EXP" || BuildConfig.SERIES == "GAMMA"
        /** Upload source marker for statistics (manual uploads do not count toward the success rate). */
        const val SOURCE_AUTO = "auto"
        const val SOURCE_PROMPT = "prompt"
        const val SOURCE_MANUAL = "manual"

        const val MAX_LOG_LINES = 4000

        /** Persistent-file size limit (truncate to the last MAX_LOG_LINES when exceeded). */
        private const val MAX_PERSIST_BYTES = 1L shl 20 // 1 MiB

        private val ANSI_ESCAPE = Regex("\u001B\\[[0-9;]*[a-zA-Z]")
        private val STAGE_PATTERN = Regex("^\\[([1-5])/5]")

        /** Content treated as a summary in lines prefixed with [+] / [-]. */
        private val SUMMARY_RAW_ANY = listOf(
            "attempt=", "preload supervisor", "slide-kaslr-ok",
            "umh result", "completed", "physrw-summary", "root=1", "root=0",
        )

        /** Summary keywords in other lines. */
        private val SUMMARY_KEYWORDS = listOf(
            "slide-kaslr-ok", "root umh result", "exploit completed",
            "retval=0 socket=1", "done=1 root=1", "uid=2000->0",
            "late-load", "exit=", "Permission denied", "failed", "success", "error",
        )
    }
}
