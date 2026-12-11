package cn.nanoturtle.rootmys9280.manager.ui.screens.settings

import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Notes
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.BugReport
import androidx.compose.material.icons.rounded.CloudUpload
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Feedback
import androidx.compose.material.icons.rounded.Fingerprint
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.MenuBook
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.SettingsRemote
import androidx.compose.material.icons.rounded.Update
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import cn.nanoturtle.rootmys9280.manager.rootmy.RootViewModel
import cn.nanoturtle.rootmys9280.manager.BuildConfig
import cn.nanoturtle.rootmys9280.manager.R
import cn.nanoturtle.rootmys9280.manager.di.ServiceLocator
import cn.nanoturtle.rootmys9280.manager.rootmy.LogSharing
import cn.nanoturtle.rootmys9280.manager.rootmy.LogUploader
import cn.nanoturtle.rootmys9280.manager.rootmy.UpdateChecker
import cn.nanoturtle.rootmys9280.manager.rootmy.OnboardingPrefs
import cn.nanoturtle.rootmys9280.manager.ui.theme.VectorMono
import kotlinx.coroutines.launch

private const val PREFS_SETTINGS = "settings"
private const val KEY_AUTO_SCREEN_OFF = "auto_screen_off"
private const val KEY_BRIEF_LOG = "brief_log"
private const val KEY_AUTO_SAVE_LOG = "auto_save_log"
private const val KEY_RAW_LOG = "raw_log"
private const val KEY_ADB_WIRELESS_ENABLED = "adb_wireless_enabled"
private const val KEY_UNTESTED_PAYLOADS_ENABLED = "untested_payloads_enabled"
private const val KEY_DF_ENGINE_ENABLED = "df_engine_enabled"
private const val KEY_DISABLE_KSU_MODULES = "disable_ksu_modules"
private const val KEY_HIDE_SU_COMPAT = "hide_su_compat"
private const val KEY_DEBUG_MODE = "debug_mode"

/** Number of taps on the version number required to enable debug mode. */
private const val DEBUG_TAPS = 7

/** Use a transparent container color for rows in grouped cards to avoid an extra color block
 * behind ListItem inside the Card. */
private val cardRowColors
    @Composable get() = ListItemDefaults.colors(containerColor = Color.Transparent)

/**
 * Settings page: runtime (auto screen-off / log mode) + about (check for updates / project page)
 * + version information.
 * Static UI; preferences are read/written directly in SharedPreferences("settings"), with no ViewModel.
 */
@Composable
fun SettingsScreen(
    onOpenUrl: (String) -> Unit,
    onOpenFeedback: () -> Unit = {},
    onOpenPrivacy: () -> Unit = {},
) {
    val context = LocalContext.current
    val prefs =
        remember(context) {
            context.getSharedPreferences(PREFS_SETTINGS, Context.MODE_PRIVATE)
        }
    var autoScreenOff by remember {
        mutableStateOf(prefs.getBoolean(KEY_AUTO_SCREEN_OFF, true))
    }
    var briefLog by remember {
        mutableStateOf(prefs.getBoolean(KEY_BRIEF_LOG, false))
    }
    var autoSaveLog by remember {
        mutableStateOf(prefs.getBoolean(KEY_AUTO_SAVE_LOG, true))
    }
    var rawLog by remember {
        mutableStateOf(prefs.getBoolean(KEY_RAW_LOG, false))
    }
    var adbWirelessEnabled by remember {
        mutableStateOf(prefs.getBoolean(KEY_ADB_WIRELESS_ENABLED, false))
    }
    var untestedPayloadsEnabled by remember {
        mutableStateOf(prefs.getBoolean(
                    KEY_UNTESTED_PAYLOADS_ENABLED,
                    RootViewModel.untestedPayloadsDefault,
                ))
    }
    // DirtyFrag engine (alpha): disabled by default; enabling it runs a device check before root.
    var dfEngineEnabled by remember {
        mutableStateOf(prefs.getBoolean(KEY_DF_ENGINE_ENABLED, false))
    }
    // Disable installed KernelSU modules before late-load: off by default; helps avoid automatic
    // reboots caused by conflicting modules.
    // Settings are split into two pages: General / Advanced and diagnostics (proposal: keep the
    // home page within one screen).
    var settingsTab by rememberSaveable { mutableStateOf(0) }

    var hideSuCompat by remember {
        mutableStateOf(prefs.getBoolean(KEY_HIDE_SU_COMPAT, false))
    }
    var disableKsuModules by remember {
        mutableStateOf(prefs.getBoolean(KEY_DISABLE_KSU_MODULES, false))
    }
    // Log-sharing preference: initialized by onboarding, read here, and written back on change.
    var logSharing by remember {
        mutableStateOf(OnboardingPrefs.logSharing(context))
    }
    // Update check: query the remote manifest -> prompt if newer version is available ->
    // use the system downloader -> launch installer when complete.
    var checkingUpdate by remember { mutableStateOf(false) }
    var updateError by remember { mutableStateOf<String?>(null) }
    var pendingRelease by remember { mutableStateOf<UpdateChecker.Release?>(null) }
    var downloadId by remember { mutableStateOf<Long?>(null) }
    val downloadingMsg = stringResource(R.string.update_downloading)
    // Use configuration-aware Resources to build text in click callbacks and avoid the
    // LocalContextGetResourceValueCall lint warning.
    val resources = androidx.compose.ui.platform.LocalResources.current
    val scope = rememberCoroutineScope()

    // Finalize the previous download: check its actual status -> verify SHA-256 -> launch the
    // installer only if verification succeeds.
    // Run I/O in the background and return to the main thread for installation (startActivity
    // must be called on the main thread).
    suspend fun settleDownload(ctx: android.content.Context): String? {
        val done = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            UpdateChecker.consumeIfFinished(ctx)
        }
        return when (done) {
            is UpdateChecker.Completion.None -> null
            is UpdateChecker.Completion.Ready -> {
                UpdateChecker.install(ctx, done.id)
                ctx.getString(R.string.update_install_ready)
            }
            is UpdateChecker.Completion.ShaMismatch -> ctx.getString(R.string.update_sha_mismatch)
            is UpdateChecker.Completion.Failed ->
                ctx.getString(R.string.update_download_failed, done.code, done.hint)
        }
    }

    // Download-completion callback: the system downloader broadcasts ACTION_DOWNLOAD_COMPLETE;
    // launch the installer for the completed download.
    DisposableEffect(downloadId) {
        val id = downloadId
        if (id == null) {
            onDispose {}
        } else {
            val receiver =
                object : android.content.BroadcastReceiver() {
                    override fun onReceive(ctx: android.content.Context, intent: android.content.Intent) {
                        val done = intent.getLongExtra(android.app.DownloadManager.EXTRA_DOWNLOAD_ID, -1L)
                        if (done == id) {
                            // Do not install immediately on receipt of the broadcast; always
                            // finalize first (check actual status -> verify SHA-256 -> decide).
                            scope.launch { updateError = settleDownload(context) }
                        }
                    }
                }
            androidx.core.content.ContextCompat.registerReceiver(
                context,
                receiver,
                android.content.IntentFilter(android.app.DownloadManager.ACTION_DOWNLOAD_COMPLETE),
                androidx.core.content.ContextCompat.RECEIVER_EXPORTED,
            )
            onDispose { runCatching { context.unregisterReceiver(receiver) } }
        }
    }

    // Finalize once upon returning to Settings: the completion broadcast is received only while
    // the page is alive (it is missed after leaving the page or backgrounding the app), even if
    // the download has already finished. This provides a "check status on return" path.
    LaunchedEffect(Unit) {
        val msg = settleDownload(context)
        if (msg != null) updateError = msg
        if (!UpdateChecker.hasPending(context)) downloadId = null
    }

    // Debug mode: tap the version number seven times to enable (same convention as Android developer options).
    var debugMode by remember { mutableStateOf(prefs.getBoolean(KEY_DEBUG_MODE, false)) }
    var versionTaps by remember { mutableIntStateOf(0) }
    val vm = ServiceLocator.rootViewModel
    // Resolve strings in the composition scope to avoid stale values from context.getString
    // inside click callbacks after configuration changes.
    val rerunGuideMsg = stringResource(R.string.settings_debug_rerun_onboarding)
    val debugOnMsg = stringResource(R.string.settings_debug_on)
    val testingMsg = stringResource(R.string.settings_debug_testing)
    // Rapid taps may outpace recomposition and make versionTaps exceed DEBUG_TAPS; clamp it so
    // the prompt never shows a negative number.
    val tapsRemaining = (DEBUG_TAPS - versionTaps).coerceAtLeast(0)
    val tapsLeftMsg = stringResource(R.string.settings_debug_taps_left, tapsRemaining)
    // Show debug-test results in place instead of a Toast, so keep them in state.
    var debugResult by remember { mutableStateOf<String?>(null) }
    var testing by remember { mutableStateOf(false) }
    // In-place test state for DirtyFrag stage 1 (ESP loopback).
    var dfResult by remember { mutableStateOf<String?>(null) }
    var dfTesting by remember { mutableStateOf(false) }

    pendingRelease?.let { latest ->
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { pendingRelease = null },
            title = { Text(stringResource(R.string.update_new_title, latest.versionName)) },
            text = {
                Column {
                    Text(
                        stringResource(
                            R.string.update_new_body,
                            UpdateChecker.currentVersionName(context),
                            UpdateChecker.currentVersionCode(context),
                            latest.versionName,
                            latest.versionCode,
                        )
                    )
                    if (latest.notes.isNotBlank()) {
                        Spacer(Modifier.height(8.dp))
                        Text(latest.notes, style = MaterialTheme.typography.bodySmall)
                    }
                    Spacer(Modifier.height(8.dp))
                    Text(
                        stringResource(R.string.update_new_source, latest.url),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        // Prefer the self-hosted server; fall back to the GitHub mirror on failure.
                        val url = latest.url.ifBlank { latest.mirror }
                        val fileName = "RootMyS24-v${latest.versionName}-build${latest.versionCode}.apk"
                        runCatching {
                                // startDownload generates a unique destination filename (a fixed
                                // name causes ERROR_FILE_ALREADY_EXISTS, the root cause of the second bug).
                                UpdateChecker.startDownload(context, url, fileName, latest.sha256)
                            }
                            .onSuccess {
                                downloadId = it
                                pendingRelease = null
                                updateError = downloadingMsg
                            }
                            .onFailure {
                                // This used to be getOrElse { -1L }, silently swallowing enqueue
                                // failures and leaving the UI stuck on "Downloading" with no
                                // response to user taps.
                                pendingRelease = null
                                updateError = resources.getString(
                                    R.string.update_download_failed_start,
                                    friendlyMessage(it),
                                )
                            }
                    },
                ) {
                    Text(stringResource(R.string.update_download_install))
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingRelease = null }) {
                    Text(stringResource(R.string.update_later))
                }
            },
        )
    }

    LazyColumn(
        modifier =
            Modifier
                .fillMaxSize()
                .padding(horizontal = 16.dp),
    ) {
        item {
            cn.nanoturtle.rootmys9280.manager.ui.components.BannerHeader(
                title = stringResource(R.string.settings_screen_title),
                subtitle = stringResource(R.string.settings_screen_subtitle),
                modifier = Modifier.padding(top = 24.dp),
            )
        }

        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                FilterChip(
                    selected = settingsTab == 0,
                    onClick = { settingsTab = 0 },
                    label = { Text(stringResource(R.string.settings_tab_common)) },
                )
                FilterChip(
                    selected = settingsTab == 1,
                    onClick = { settingsTab = 1 },
                    label = { Text(stringResource(R.string.settings_tab_advanced)) },
                )
            }
        }

        if (settingsTab == 0) {
        item {
            SectionLabel(stringResource(R.string.settings_section_run))
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                GroupedRow(index = 0, count = 2) {
                    ListItem(
                        modifier =
                            Modifier.toggleable(
                                value = autoScreenOff,
                                role = Role.Switch,
                                onValueChange = { enabled ->
                                    autoScreenOff = enabled
                                    prefs.edit().putBoolean(KEY_AUTO_SCREEN_OFF, enabled).apply()
                                },
                            ),
                        leadingContent = { Icon(Icons.Rounded.Bedtime, contentDescription = null) },
                        supportingContent = { Text(stringResource(R.string.settings_auto_screen_off_summary)) },
                        trailingContent = { Switch(checked = autoScreenOff, onCheckedChange = null) },
                        colors = cardRowColors,
                    ) { Text(stringResource(R.string.settings_auto_screen_off)) }
                }
                GroupedRow(index = 1, count = 2) {
                    ListItem(
                        modifier =
                            Modifier.toggleable(
                                value = adbWirelessEnabled,
                                role = Role.Switch,
                                onValueChange = { enabled ->
                                    adbWirelessEnabled = enabled
                                    prefs.edit().putBoolean(KEY_ADB_WIRELESS_ENABLED, enabled).apply()
                                    runCatching {
                                        ServiceLocator.rootViewModel.setAdbWirelessEnabled(enabled)
                                    }
                                },
                            ),
                        leadingContent = { Icon(Icons.Rounded.SettingsRemote, contentDescription = null) },
                        supportingContent = { Text(stringResource(R.string.settings_adb_wireless_summary)) },
                        trailingContent = { Switch(checked = adbWirelessEnabled, onCheckedChange = null) },
                        colors = cardRowColors,
                    ) { Text(stringResource(R.string.settings_adb_wireless)) }
                }
            }
        }
        }

        if (settingsTab == 0) {
        item {
            SectionLabel(stringResource(R.string.settings_section_root_channel))
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                GroupedRow(index = 0, count = 2) {
                    ListItem(
                        modifier =
                            Modifier.clickable {
                                scope.launch {
                                    val (code, out) =
                                        ServiceLocator.rootViewModel.setSelinuxPermissive(true)
                                    val msg =
                                        if (code == 0) out.trim().ifEmpty { "Permissive" }
                                        else "Failed ($code): " + out.trim().takeLast(120)
                                    Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
                                }
                            },
                        leadingContent = { Icon(Icons.Rounded.LockOpen, contentDescription = null) },
                        supportingContent = {
                            Text(stringResource(R.string.settings_selinux_permissive_summary))
                        },
                        colors = cardRowColors,
                    ) { Text(stringResource(R.string.settings_selinux_permissive)) }
                }
                GroupedRow(index = 1, count = 2) {
                    ListItem(
                        modifier =
                            Modifier.clickable {
                                scope.launch {
                                    val (code, out) =
                                        ServiceLocator.rootViewModel.setSelinuxPermissive(false)
                                    val msg =
                                        if (code == 0) out.trim().ifEmpty { "Enforcing" }
                                        else "Failed ($code): " + out.trim().takeLast(120)
                                    Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
                                }
                            },
                        leadingContent = { Icon(Icons.Rounded.Lock, contentDescription = null) },
                        supportingContent = {
                            Text(stringResource(R.string.settings_selinux_enforcing_summary))
                        },
                        colors = cardRowColors,
                    ) { Text(stringResource(R.string.settings_selinux_enforcing)) }
                }
            }
        }
        }

        if (settingsTab == 1) {
        item {
            SectionLabel(stringResource(R.string.settings_section_log))
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                GroupedRow(index = 0, count = 3) {
                    ListItem(
                        modifier =
                            Modifier.toggleable(
                                value = briefLog,
                                role = Role.Switch,
                                onValueChange = { enabled ->
                                    briefLog = enabled
                                    prefs.edit().putBoolean(KEY_BRIEF_LOG, enabled).apply()
                                },
                            ),
                        leadingContent = { Icon(Icons.AutoMirrored.Rounded.Notes, contentDescription = null) },
                        supportingContent = { Text(stringResource(R.string.settings_brief_log_summary)) },
                        trailingContent = { Switch(checked = briefLog, onCheckedChange = null) },
                        colors = cardRowColors,
                    ) { Text(stringResource(R.string.settings_brief_log)) }
                }
                GroupedRow(index = 1, count = 3) {
                    ListItem(
                        modifier =
                            Modifier.toggleable(
                                value = autoSaveLog,
                                role = Role.Switch,
                                onValueChange = { enabled ->
                                    autoSaveLog = enabled
                                    prefs.edit().putBoolean(KEY_AUTO_SAVE_LOG, enabled).apply()
                                },
                            ),
                        leadingContent = { Icon(Icons.Rounded.Save, contentDescription = null) },
                        supportingContent = { Text(stringResource(R.string.settings_auto_save_log_summary)) },
                        trailingContent = { Switch(checked = autoSaveLog, onCheckedChange = null) },
                        colors = cardRowColors,
                    ) { Text(stringResource(R.string.settings_auto_save_log)) }
                }
                GroupedRow(index = 2, count = 3) {
                    ListItem(
                        modifier =
                            Modifier.toggleable(
                                value = rawLog,
                                role = Role.Switch,
                                onValueChange = { enabled ->
                                    rawLog = enabled
                                    prefs.edit().putBoolean(KEY_RAW_LOG, enabled).apply()
                                },
                            ),
                        leadingContent = { Icon(Icons.AutoMirrored.Rounded.Notes, contentDescription = null) },
                        supportingContent = { Text(stringResource(R.string.settings_raw_log_summary)) },
                        trailingContent = { Switch(checked = rawLog, onCheckedChange = null) },
                        colors = cardRowColors,
                    ) { Text(stringResource(R.string.settings_raw_log)) }
                }
            }
        }
        }

        if (settingsTab == 1) {
        item {
            SectionLabel(stringResource(R.string.settings_section_experimental))
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                GroupedRow(index = 0, count = 3) {
                    ListItem(
                        modifier =
                            Modifier.toggleable(
                                value = untestedPayloadsEnabled,
                                role = Role.Switch,
                                onValueChange = { enabled ->
                                    untestedPayloadsEnabled = enabled
                                    prefs.edit().putBoolean(KEY_UNTESTED_PAYLOADS_ENABLED, enabled).apply()
                                    runCatching {
                                        ServiceLocator.rootViewModel.setUntestedPayloadsEnabled(enabled)
                                    }
                                },
                            ),
                        leadingContent = { Icon(Icons.Rounded.WarningAmber, contentDescription = null) },
                        supportingContent = { Text(stringResource(R.string.settings_untested_payloads_summary)) },
                        trailingContent = { Switch(checked = untestedPayloadsEnabled, onCheckedChange = null) },
                        colors = cardRowColors,
                    ) { Text(stringResource(R.string.settings_untested_payloads)) }
                }
                GroupedRow(index = 1, count = 3) {
                    ListItem(
                        modifier =
                            Modifier.toggleable(
                                value = dfEngineEnabled,
                                role = Role.Switch,
                                onValueChange = { enabled ->
                                    dfEngineEnabled = enabled
                                    prefs.edit().putBoolean(KEY_DF_ENGINE_ENABLED, enabled).apply()
                                    runCatching {
                                        ServiceLocator.rootViewModel.setDfEngineEnabled(enabled)
                                    }
                                },
                            ),
                        leadingContent = { Icon(Icons.Rounded.Code, contentDescription = null) },
                        supportingContent = { Text(stringResource(R.string.settings_df_engine_summary)) },
                        trailingContent = { Switch(checked = dfEngineEnabled, onCheckedChange = null) },
                        colors = cardRowColors,
                    ) { Text(stringResource(R.string.settings_df_engine)) }
                }
                GroupedRow(index = 2, count = 3) {
                    ListItem(
                        modifier =
                            Modifier.toggleable(
                                value = disableKsuModules,
                                role = Role.Switch,
                                onValueChange = { enabled ->
                                    disableKsuModules = enabled
                                    prefs.edit().putBoolean(KEY_DISABLE_KSU_MODULES, enabled).apply()
                                    runCatching {
                                        ServiceLocator.rootViewModel.setDisableKsuModules(enabled)
                                    }
                                },
                            ),
                        leadingContent = { Icon(Icons.Rounded.Block, contentDescription = null) },
                        supportingContent = { Text(stringResource(R.string.settings_disable_ksu_modules_summary)) },
                        trailingContent = { Switch(checked = disableKsuModules, onCheckedChange = null) },
                        colors = cardRowColors,
                    ) { Text(stringResource(R.string.settings_disable_ksu_modules)) }
                }
                GroupedRow(index = 0, count = 1) {
                    ListItem(
                        modifier =
                            Modifier.toggleable(
                                value = hideSuCompat,
                                role = Role.Switch,
                                onValueChange = { enabled ->
                                    hideSuCompat = enabled
                                    prefs.edit().putBoolean(KEY_HIDE_SU_COMPAT, enabled).apply()
                                    runCatching {
                                        ServiceLocator.rootViewModel.setHideSuCompat(enabled)
                                    }
                                },
                            ),
                        leadingContent = { Icon(Icons.Rounded.Lock, contentDescription = null) },
                        supportingContent = { Text(stringResource(R.string.settings_hide_su_compat_summary)) },
                        trailingContent = { Switch(checked = hideSuCompat, onCheckedChange = null) },
                        colors = cardRowColors,
                    ) { Text(stringResource(R.string.settings_hide_su_compat)) }
                }
            }
        }
        }

        if (settingsTab == 1) {
        item {
            SectionLabel(stringResource(R.string.settings_section_about))
            // Grouped with large/small corner radii: two rows, large radius on the first row's
            // top and the last row's bottom.
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                GroupedRow(
                    index = 0,
                    count = 2,
                ) {
                    ListItem(
                        modifier =
                            Modifier.clickable {
                                // Check the self-hosted version manifest (more reliable than
                                // GitHub) and download/install an update in place if available.
                                if (checkingUpdate) return@clickable
                                checkingUpdate = true
                                updateError = null
                                scope.launch {
                                    // rememberCoroutineScope uses the main-thread dispatcher by
                                    // default, while fetchLatest() uses blocking OkHttp. Without
                                    // switching to IO, this throws NetworkOnMainThreadException
                                    // (the reason "Check for updates" kept failing).
                                    runCatching {
                                        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                                            UpdateChecker.fetchLatest()
                                        }
                                    }
                                        .onSuccess { latest ->
                                            if (latest.versionCode >
                                                UpdateChecker.currentVersionCode(context)
                                            ) {
                                                pendingRelease = latest
                                            } else {
                                                updateError = resources.getString(
                                                    R.string.update_latest,
                                                    UpdateChecker.currentVersionName(context),
                                                )
                                            }
                                        }
                                        .onFailure {
                                            updateError = resources.getString(
                                                R.string.update_check_failed,
                                                friendlyMessage(it),
                                            )
                                        }
                                    checkingUpdate = false
                                }
                            },
                        leadingContent = { Icon(Icons.Rounded.Update, contentDescription = null) },
                        supportingContent = {
                            Text(
                                updateError
                                    ?: stringResource(R.string.settings_check_update_summary)
                            )
                        },
                        trailingContent = {
                            if (checkingUpdate) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    strokeWidth = 2.dp,
                                )
                            } else {
                                Icon(Icons.Rounded.Download, contentDescription = null)
                            }
                        },
                        colors = cardRowColors,
                    ) { Text(stringResource(R.string.settings_check_update)) }
                }
                GroupedRow(
                    index = 1,
                    count = 2,
                ) {
                    ListItem(
                        modifier =
                            Modifier.clickable {
                                onOpenUrl("https://github.com/NanoTurtle1145/root-my-s24")
                            },
                        leadingContent = { Icon(Icons.Rounded.Code, contentDescription = null) },
                        supportingContent = { Text(stringResource(R.string.settings_project_home_summary)) },
                        trailingContent = {
                            Icon(Icons.AutoMirrored.Rounded.OpenInNew, contentDescription = null)
                        },
                        colors = cardRowColors,
                    ) { Text(stringResource(R.string.settings_project_home)) }
                }
            }
        }
        }

        if (settingsTab == 1) {
        item {
            SectionLabel(stringResource(R.string.settings_section_feedback))
            GroupedRow(index = 0, count = 1) {
                ListItem(
                    modifier = Modifier.fillMaxWidth().clickable { onOpenFeedback() },
                    leadingContent = {
                        Icon(Icons.Rounded.Feedback, contentDescription = null)
                    },
                    supportingContent = { Text(stringResource(R.string.settings_feedback_summary)) },
                    colors = cardRowColors,
                ) { Text(stringResource(R.string.settings_feedback)) }
            }
        }
        }

        if (settingsTab == 0) {
        item {
            SectionLabel(stringResource(R.string.settings_section_privacy))
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                // This was asked once on first launch and can be changed here anytime.
                GroupedRow(index = 0, count = 3) {
                    Column(Modifier.padding(vertical = 12.dp)) {
                        ListItem(
                            leadingContent = {
                                Icon(Icons.Rounded.CloudUpload, contentDescription = null)
                            },
                            supportingContent = {
                                Text(stringResource(R.string.settings_log_sharing_summary))
                            },
                            colors = cardRowColors,
                        ) { Text(stringResource(R.string.settings_log_sharing)) }
                        LogSharing.entries.forEach { mode ->
                            LogSharingOption(
                                mode = mode,
                                selected = logSharing == mode,
                                onSelect = {
                                    logSharing = mode
                                    OnboardingPrefs.setLogSharing(context, mode)
                                },
                            )
                        }
                    }
                }
                // Privacy policy: render privacy.md from assets (same content as docs/PRIVACY.md).
                GroupedRow(index = 1, count = 3) {
                    ListItem(
                        modifier = Modifier.clickable { onOpenPrivacy() },
                        leadingContent = {
                            Icon(Icons.Rounded.Security, contentDescription = null)
                        },
                        supportingContent = {
                            Text(stringResource(R.string.settings_privacy_policy_summary))
                        },
                        colors = cardRowColors,
                    ) { Text(stringResource(R.string.settings_privacy_policy)) }
                }

                // Installation ID: the privacy policy says it is available under Settings ->
                // Privacy, so it must appear here rather than only in the debug section hidden
                // behind seven taps on the version number.
                GroupedRow(index = 2, count = 3) {
                    Column {
                        ListItem(
                            leadingContent = {
                                Icon(Icons.Rounded.Fingerprint, contentDescription = null)
                            },
                            supportingContent = {
                                Text(stringResource(R.string.settings_privacy_install_id_summary))
                            },
                            colors = cardRowColors,
                        ) { Text(stringResource(R.string.settings_privacy_install_id)) }
                        Text(
                            text = LogUploader.installId(context),
                            style = VectorMono,
                            modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 12.dp),
                        )
                    }
                }

            }
        }
        }

        // Privacy policy: render privacy.md from assets (same content as docs/PRIVACY.md).

        // The debug section appears only after seven taps on the version number, keeping these
        // risky/diagnostic actions hidden from regular users.
        if (debugMode) {
            if (settingsTab == 1) {
            item {
                SectionLabel(stringResource(R.string.settings_section_debug))
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    GroupedRow(index = 0, count = 5) {
                        Column {
                            ListItem(
                                modifier =
                                    Modifier.clickable {
                                        if (testing) return@clickable
                                        // Show results in place rather than in a Toast: diagnostic
                                        // information should remain visible for review; a Toast
                                        // disappears too quickly and requires another run to reproduce.
                                        testing = true
                                        debugResult = testingMsg
                                        scope.launch {
                                            debugResult = vm.testLogEndpoint()
                                            testing = false
                                        }
                                    },
                                leadingContent = {
                                    Icon(Icons.Rounded.CloudUpload, contentDescription = null)
                                },
                                supportingContent = {
                                    Text(LogUploader.endpoint(context), style = VectorMono)
                                },
                                colors = cardRowColors,
                            ) { Text(stringResource(R.string.settings_debug_test_db)) }
                            debugResult?.let { result ->
                                Text(
                                    text = result,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 12.dp),
                                )
                            }
                        }
                    }
                    GroupedRow(index = 1, count = 5) {
                        ListItem(
                            leadingContent = {
                                Icon(Icons.Rounded.Fingerprint, contentDescription = null)
                            },
                            supportingContent = {
                                Text(LogUploader.installId(context), style = VectorMono)
                            },
                            colors = cardRowColors,
                        ) { Text(stringResource(R.string.settings_debug_install_id)) }
                    }
                    GroupedRow(index = 2, count = 5) {
                        ListItem(
                            modifier =
                                Modifier.clickable {
                                    OnboardingPrefs.resetOnboarding(context)
                                    debugResult = rerunGuideMsg
                                },
                            leadingContent = {
                                Icon(Icons.Rounded.MenuBook, contentDescription = null)
                            },
                            colors = cardRowColors,
                        ) { Text(stringResource(R.string.settings_debug_rerun_onboarding)) }
                    }
                    GroupedRow(index = 3, count = 5) {
                        ListItem(
                            modifier =
                                Modifier.clickable {
                                    prefs.edit().putBoolean(KEY_DEBUG_MODE, false).apply()
                                    debugMode = false
                                },
                            leadingContent = {
                                Icon(Icons.Rounded.WarningAmber, contentDescription = null)
                            },
                            colors = cardRowColors,
                        ) { Text(stringResource(R.string.settings_debug_off)) }
                    }

                    GroupedRow(index = 4, count = 5) {
                        Column {
                            ListItem(
                                modifier =
                                    Modifier.clickable {
                                        if (dfTesting) return@clickable
                                        dfTesting = true
                                        dfResult = testingMsg
                                        scope.launch {
                                            val r =
                                                kotlinx.coroutines.withContext(
                                                    kotlinx.coroutines.Dispatchers.IO
                                                ) {
                                                    cn.nanoturtle.rootmys9280.manager.rootmy
                                                        .dirtyfrag.NativeDirtyFrag
                                                        .verifyPrimitive(context)
                                                }
                                            r.log.forEach { android.util.Log.i("NativeDirtyFrag", it) }
                                            dfResult =
                                                (if (r.ok) "\u2714 " else "\u2717 ") +
                                                    r.detail +
                                                    if (r.icvLen >= 0) " · ICV=${r.icvLen}B" else ""
                                            dfTesting = false
                                        }
                                    },
                                leadingContent = {
                                    Icon(Icons.Rounded.BugReport, contentDescription = null)
                                },
                                supportingContent = {
                                    Text(stringResource(R.string.settings_debug_df_esp_summary))
                                },
                                colors = cardRowColors,
                            ) { Text(stringResource(R.string.settings_debug_df_esp)) }
                            dfResult?.let { result ->
                                Text(
                                    text = result,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 12.dp),
                                )
                            }
                        }
                    }
                }
            }
            }
        }

        item {
            Column {
                Text(
                    text =
                        stringResource(
                            R.string.settings_version,
                            BuildConfig.VERSION_NAME,
                            BuildConfig.VERSION_CODE,
                        ),
                    style = VectorMono,
                    color =
                        if (debugMode) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier =
                        Modifier.padding(top = 16.dp).clickable {
                            // Tap seven times to enable debug mode; further taps have no effect
                            // once enabled (to prevent accidentally disabling it).
                            if (debugMode) return@clickable
                            versionTaps++
                            if (!debugMode && versionTaps >= DEBUG_TAPS) {
                                // Use commit() rather than apply(): this is the user's immediate
                                // choice and must not be lost if the system kills the process.
                                prefs.edit().putBoolean(KEY_DEBUG_MODE, true).commit()
                                debugMode = true
                                // Reset the counter when used up: it cannot go negative or trigger again.
                                versionTaps = 0
                            }
                        },
                )
                // Show progress in place rather than in a Toast.
                if (debugMode) {
                    Text(
                        text = debugOnMsg,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                } else if (versionTaps > 0) {
                    Text(
                        text = tapsLeftMsg,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }
                Spacer(Modifier.height(24.dp))
            }
        }
    }
}

/** A log-sharing radio option in Settings (uses the same text as first-launch onboarding). */
@Composable
private fun LogSharingOption(
    mode: LogSharing,
    selected: Boolean,
    onSelect: () -> Unit,
) {
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .selectable(selected = selected, role = Role.RadioButton, onClick = onSelect)
                .padding(horizontal = 16.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = selected, onClick = null)
        Spacer(Modifier.width(8.dp))
        Column(Modifier.weight(1f)) {
            Text(
                text =
                    stringResource(
                        cn.nanoturtle.rootmys9280.manager.ui.screens.onboarding.logSharingLabel(mode)
                    ),
                style = MaterialTheme.typography.bodyLarge,
            )
            Text(
                text =
                    stringResource(
                        cn.nanoturtle.rootmys9280.manager.ui.screens.onboarding
                            .logSharingDescription(mode)
                    ),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** Update-check failure message, with a fallback if the exception message is empty. */
private fun friendlyMessage(t: Throwable): String =
    t.message?.takeIf { it.isNotBlank() } ?: t.javaClass.simpleName

/** Group title styled consistently with section titles across Vector pages. */
@Composable
private fun SectionLabel(title: String) {
    Text(
        text = title,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(top = 16.dp, bottom = 4.dp),
    )
}

/**
 * Row container with grouped large/small corner radii: large at the top of the first row and
 * bottom of the last row; smaller on both sides of middle rows.
 * Each row is a separate Surface (surfaceContainer background), with spacing between rows
 * supplied by the caller.
 */
@Composable
private fun GroupedRow(
    index: Int,
    count: Int,
    content: @Composable () -> Unit,
) {
    val shape =
        RoundedCornerShape(
            topStart = if (index == 0) 20.dp else 4.dp,
            topEnd = if (index == 0) 20.dp else 4.dp,
            bottomStart = if (index == count - 1) 20.dp else 4.dp,
            bottomEnd = if (index == count - 1) 20.dp else 4.dp,
        )
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = shape,
        color = MaterialTheme.colorScheme.surfaceContainer,
    ) {
        content()
    }
}
