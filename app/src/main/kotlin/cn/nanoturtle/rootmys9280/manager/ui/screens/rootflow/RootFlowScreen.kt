package cn.nanoturtle.rootmys9280.manager.ui.screens.rootflow

import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import cn.nanoturtle.rootmys9280.manager.ui.navigation.LocalNavigator
import cn.nanoturtle.rootmys9280.manager.ui.navigation.TopLevelRoute
import cn.nanoturtle.rootmys9280.manager.rootmy.Announcer
import cn.nanoturtle.rootmys9280.manager.ui.components.AnnouncerCard
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.app.NotificationManagerCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cn.nanoturtle.rootmys9280.manager.R
import cn.nanoturtle.rootmys9280.manager.di.ServiceLocator
import cn.nanoturtle.rootmys9280.manager.rootmy.AdbPairingFlow
import cn.nanoturtle.rootmys9280.manager.rootmy.AdbWirelessController
import cn.nanoturtle.rootmys9280.manager.rootmy.RootViewModel
import cn.nanoturtle.rootmys9280.manager.ui.components.VectorAmbienceSettings
import cn.nanoturtle.rootmys9280.ui.StatusHeader
import cn.nanoturtle.rootmys9280.ui.StatusTone
import cn.nanoturtle.rootmys9280.ui.ambience.AmbienceKind
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Unlock-free Root tab (Material3):
 * Start button + settings card (auto screen-off/KNOX/export logs) + run logs (detailed/brief).
 */
@Composable
fun RootFlowScreen(
    vm: RootViewModel = ServiceLocator.rootViewModel,
    onGoAbout: (() -> Unit)? = null,
    onOpenFirmwareSelect: (() -> Unit)? = null,
    onOpenAnnouncements: (() -> Unit)? = null,
) {
    val state by vm.state.collectAsStateWithLifecycle()
    RootFlowContent(
        vm = vm,
        state = state,
        firmwareVersion = vm.firmwareVersionState.collectAsStateWithLifecycle().value,
        onGoAbout = onGoAbout,
        onOpenFirmwareSelect = onOpenFirmwareSelect,
        onOpenAnnouncements = onOpenAnnouncements,
    )
}

@Composable
private fun RootFlowContent(
    vm: RootViewModel,
    state: RootViewModel.UiState,
    firmwareVersion: RootViewModel.FirmwareVersion,
    modifier: Modifier = Modifier,
    onGoAbout: (() -> Unit)? = null,
    onOpenFirmwareSelect: (() -> Unit)? = null,
    onOpenAnnouncements: (() -> Unit)? = null,
) {
    // Announcements: text comes from the server; the client renders only allowlisted actions.
    // See the constraints at the top of Announcer. Fetch failures/no announcements are treated
    // as none; never block the home page.
    val announcerContext = LocalContext.current
    var announcements by remember { mutableStateOf<List<Announcer.Item>>(emptyList()) }
    // Show the entry based on whether the server has announcements and cards based on whether
    // they are dismissed, so dismissing all of them does not hide the entry.
    var hasAnyAnnouncement by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        val feed = withContext(Dispatchers.IO) { Announcer.feed(announcerContext) }
        announcements = feed.fresh
        hasAnyAnnouncement = feed.all.isNotEmpty()
    }

    // Navigate directly to the log page when a run starts: logs are no longer shown on the home
    // page, and progress is shown in one place.
    val navigator = LocalNavigator.current
    LaunchedEffect(state.busy) {
        if (state.busy) navigator.switchTo(TopLevelRoute.Logs)
    }

    var exportResult by remember { mutableStateOf<String?>(null) }
    var showAppearance by remember { mutableStateOf(false) }
    var showLanguage by remember { mutableStateOf(false) }
    // Tap the status badge to view KernelSU details (driver/late-load/ksud/proc/sys/su probe results).
    var showKsuDetail by remember { mutableStateOf(false) }
    var donationMilestone by remember { mutableIntStateOf(0) }
    // Whether to show an upload prompt after a run when the preference is "Ask every time".
    val uploadPrompt by vm.uploadPrompt.collectAsStateWithLifecycle()
    // Confirmation prompt when payload and firmware build do not match (non-null means show dialog).
    val buildMismatch by vm.buildMismatch.collectAsStateWithLifecycle()
    // Shizuku disconnected during root: prompt to switch to direct wireless-debugging authorization.
    val shizukuLost by vm.shizukuLost.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val context = androidx.compose.ui.platform.LocalContext.current
    val listState = rememberLazyListState()

    // Donation milestone event: shown once after 10/25/50/75/100... successful root operations.
    LaunchedEffect(Unit) {
        vm.donationEvent.collect { count -> donationMilestone = count }
    }

    // Poll KSU driver status: the root flow may finish after the page opens, so a single check
    // could miss it. Refresh every 2 seconds and show "Activated" as soon as the driver loads.
    LaunchedEffect(Unit) {
        // Request Shizuku permission automatically (shows the system prompt if not authorized; idempotent).
        vm.ensureShizukuPermission()
        vm.refreshKsuStatus()
        vm.refreshKnox()
        while (true) {
            delay(2_000)
            vm.refreshKsuStatus()
        }
    }


    if (showAppearance) {
        cn.nanoturtle.rootmys9280.manager.ui.components.HomeAppearanceSheet(
            onDismiss = { showAppearance = false },
        )
    }
    if (showLanguage) {
        cn.nanoturtle.rootmys9280.ui.locale.LanguageSheet(
            controller = cn.nanoturtle.rootmys9280.manager.di.VectorLocaleController,
            onDismiss = { showLanguage = false },
        )
    }
    if (showKsuDetail) {
        AlertDialog(
            onDismissRequest = { showKsuDetail = false },
            title = { Text(stringResource(R.string.ksu_detail_title)) },
            text = {
                Text(
                    state.ksuDetail.ifBlank { stringResource(R.string.ksu_detail_unknown) },
                    style = MaterialTheme.typography.bodySmall,
                )
            },
            confirmButton = {
                TextButton(onClick = { showKsuDetail = false }) {
                    Text(stringResource(R.string.ksu_detail_close))
                }
            },
        )
    }

    if (donationMilestone > 0) {
        AlertDialog(
            onDismissRequest = { donationMilestone = 0 },
            title = {
                Text(stringResource(R.string.donation_title))
            },
            text = {
                Text(
                    stringResource(
                        R.string.donation_body,
                        donationMilestone,
                    ),
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        donationMilestone = 0
                        onGoAbout?.invoke()
                    },
                ) {
                    Text(stringResource(R.string.donation_go_about))
                }
            },
            dismissButton = {
                TextButton(onClick = { donationMilestone = 0 }) {
                    Text(stringResource(R.string.donation_later))
                }
            },
        )
    }

    // Build mismatch: ask before running to avoid wasting dozens of attempts with a payload for
    // another build.
    buildMismatch?.let { message ->
        AlertDialog(
            onDismissRequest = { vm.dismissBuildMismatch() },
            title = { Text(stringResource(R.string.rootflow_build_mismatch_title)) },
            text = { Text(message) },
            confirmButton = {
                TextButton(onClick = { vm.confirmStartAnyway() }) {
                    Text(stringResource(R.string.rootflow_build_mismatch_continue))
                }
            },
            dismissButton = {
                TextButton(onClick = { vm.dismissBuildMismatch() }) {
                    Text(stringResource(R.string.rootflow_build_mismatch_cancel))
                }
            },
        )
    }

    // Shizuku reclaimed by the system: provide a recovery path rather than making users tap Start repeatedly.
    if (shizukuLost) {
        AlertDialog(
            onDismissRequest = { vm.dismissShizukuLost() },
            title = { Text(stringResource(R.string.rootflow_shizuku_lost_title)) },
            text = { Text(stringResource(R.string.rootflow_shizuku_lost_body)) },
            confirmButton = {
                TextButton(onClick = { vm.switchToAdbWireless() }) {
                    Text(stringResource(R.string.rootflow_shizuku_lost_switch))
                }
            },
            dismissButton = {
                TextButton(onClick = { vm.dismissShizukuLost() }) {
                    Text(stringResource(R.string.rootflow_shizuku_lost_later))
                }
            },
        )
    }

    // "Ask every time" mode: prompt once after each run and let the user decide whether to upload.
    // Upload in a background coroutine and report the result with a Toast without blocking the UI.
    if (uploadPrompt) {
        AlertDialog(
            onDismissRequest = { vm.dismissUploadPrompt() },
            title = { Text(stringResource(R.string.log_upload_prompt_title)) },
            text = { Text(stringResource(R.string.log_upload_prompt_body)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        vm.dismissUploadPrompt()
                        scope.launch {
                            val result = vm.uploadLog(RootViewModel.SOURCE_PROMPT)
                            android.widget.Toast.makeText(
                                    context,
                                    result,
                                    android.widget.Toast.LENGTH_LONG,
                                )
                                .show()
                        }
                    },
                ) {
                    Text(stringResource(R.string.logs_upload))
                }
            },
            dismissButton = {
                TextButton(onClick = { vm.dismissUploadPrompt() }) {
                    Text(stringResource(R.string.log_upload_skip))
                }
            },
        )
    }

    LazyColumn(
        state = listState,
        modifier = modifier
            .fillMaxSize(),
    ) {
        item {
            // Full status banner matching Vector: animated background + branding + breathing
            // status badge + detail row. Full-bleed to both screen edges with no horizontal padding.
            val ambienceKey by ServiceLocator.settings.headerAmbience.collectAsStateWithLifecycle()
            // Four status levels (as of 2026-10):
            //   rooted      -- driver available: in late-load (jailbreak) mode, a live driver is
            //                  sufficient; root is granted per app by the KernelSU manager, so
            //                  shell su is not required. Regular LKM still requires su to return uid=0.
            //   ksuZombie   -- kernelsu remains in /proc/modules but the driver is not working (late-load failed).
            //   ksuLoaded   -- driver is in the kernel but rooted conditions are not met (regular LKM and su unavailable).
            //   neither     -- not activated.
            // Values are measured by refreshKsuStatus(); tap the badge to see details.
            val tone: StatusTone =
                when {
                    state.busy -> StatusTone.Neutral
                    state.ksuZombie -> StatusTone.Error
                    state.rooted -> StatusTone.Active
                    state.ksuLoaded -> StatusTone.Neutral
                    else -> StatusTone.Error
                }
            val statusWord =
                when {
                    state.busy -> stringResource(R.string.status_checking)
                    state.ksuZombie -> stringResource(R.string.status_driver_stale)
                    state.rooted && state.ksuLateLoad ->
                        stringResource(R.string.status_active_lateload)
                    state.rooted -> stringResource(R.string.status_active)
                    state.ksuLoaded -> stringResource(R.string.status_driver_only)
                    else -> stringResource(R.string.status_inactive)
                }
            StatusHeader(
                brand = "RootMyS24",
                statusWord = statusWord,
                tone = tone,
                ambience = AmbienceKind.from(ambienceKey),
                ambienceSettings = VectorAmbienceSettings,
                onOpenStatus = { showKsuDetail = true },
                detail = { contentColor ->
                    Text(
                        text = state.knoxState.ifBlank { stringResource(R.string.rootflow_detail_fallback) },
                        style = MaterialTheme.typography.bodyMedium,
                        color = contentColor,
                    )
                },
                appearanceLabel = stringResource(R.string.appearance_title),
                onOpenAppearance = { showAppearance = true },
                languageLabel = stringResource(R.string.language_title),
                onOpenLanguage = { showLanguage = true },
            )
        }

        if (hasAnyAnnouncement || announcements.isNotEmpty()) {
            item {
                AnnouncerCard(
                    items = announcements,
                    onOpenAll = onOpenAnnouncements,
                    // Persist on the home page; tap an item to view the full announcement.
                    onOpenItem = { onOpenAnnouncements?.invoke() },
                    // X: dismiss this entry (ID remembered locally). The section entry remains visible.
                    onDismiss = { item ->
                        announcements = announcements.filterNot { it.id == item.id }
                        Announcer.dismiss(announcerContext, item.id)
                    },
                    onOpenLink = { url ->
                        // The URL already passed Announcer.safeLink's http/https allowlist;
                        // still wrap in runCatching so the app does not crash if no browser is installed.
                        runCatching {
                            announcerContext.startActivity(
                                android.content.Intent(
                                    android.content.Intent.ACTION_VIEW,
                                    android.net.Uri.parse(url),
                                )
                            )
                        }
                    },
                    onAction = { item ->
                        when (item.action) {
                            // Allowlisted actions only; unknown actions do nothing.
                            Announcer.Action.OPEN_ABOUT -> onGoAbout?.invoke()
                            Announcer.Action.DISMISS -> {
                                announcements = announcements.filterNot { it.id == item.id }
                                Announcer.dismiss(announcerContext, item.id)
                            }
                            else -> Unit
                        }
                    },
                )
            }
        }

        item {
            // Firmware card: first in the sequence—large top corners; smaller bottom corners
            // because the authorization card follows.
            Card(
                modifier = Modifier
                    .padding(start = 16.dp, end = 16.dp, top = 16.dp)
                    .fillMaxWidth(),
                shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp, bottomStart = 4.dp, bottomEnd = 4.dp),
            ) {
                Column(Modifier.padding(16.dp)) {
                    // Target system-version selection (entry card -> standalone selection Activity).
                    Text(
                        text = stringResource(R.string.rootflow_firmware_label),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(4.dp))
                    // Summary of the selected version; tap to open the standalone selection page.
                    val selectedVersion = firmwareVersion
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(enabled = !state.busy) { onOpenFirmwareSelect?.invoke() }
                            .padding(vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        androidx.compose.material3.RadioButton(
                            selected = true,
                            onClick = { onOpenFirmwareSelect?.invoke() },
                            enabled = !state.busy,
                        )
                        Column(Modifier.weight(1f)) {
                            Text(
                                text = "${selectedVersion.region.label} · ${selectedVersion.label}",
                                style = MaterialTheme.typography.bodyLarge,
                            )
                            Text(
                                text = stringResource(
                                    R.string.rootflow_firmware_device,
                                    selectedVersion.device,
                                ),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Text(
                                text = stringResource(
                                    R.string.rootflow_firmware_range,
                                    selectedVersion.range,
                                ),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = stringResource(R.string.rootflow_firmware_change),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = stringResource(R.string.rootflow_firmware_hint, vm.payloadLabelFor(selectedVersion)),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(8.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        androidx.compose.material3.Button(
                            onClick = { vm.start() },
                            enabled = !state.busy,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.primary,
                            ),
                        ) {
                            if (!state.busy) {
                                Icon(
                                    Icons.Rounded.PlayArrow,
                                    contentDescription = null,
                                    modifier = Modifier.width(18.dp).height(18.dp),
                                )
                                Spacer(Modifier.width(6.dp))
                            }
                            Text(
                                if (state.busy) {
                                    stringResource(R.string.rootflow_running)
                                } else {
                                    stringResource(R.string.rootflow_start)
                                },
                            )
                        }
                        Spacer(Modifier.width(12.dp))
                        if (state.busy) {
                            CircularProgressIndicator(modifier = Modifier.height(20.dp).width(20.dp))
                        }
                        if (state.rooted) {
                            Surface(
                                shape = MaterialTheme.shapes.small,
                                color = Color(0xFF4CAF50).copy(alpha = 0.15f),
                                contentColor = Color(0xFF2E7D32),
                            ) {
                                Text(
                                    "✓ ${stringResource(R.string.rootflow_done)}",
                                    style = MaterialTheme.typography.labelMedium,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                )
                            }
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = stringResource(R.string.rootflow_screen_off_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

        item {
            // Authorization card: middle of the sequence, with smaller top and bottom corners
            // (firmware card above, settings card below).
            AuthCard(
                vm = vm,
                state = state,
                modifier = Modifier.padding(start = 16.dp, end = 16.dp),
            )
        }

        item {
            // Settings card: second-to-last, with smaller top corners and smaller bottom corners
            // because the log title follows.
            SettingsCard(
                vm = vm,
                state = state,
                exportResult = exportResult,
                onExport = {
                    scope.launch { exportResult = vm.dumpLog() }
                },
                onExportResultShown = { exportResult = null },
                modifier = Modifier.padding(start = 16.dp, end = 16.dp),
            )
        }

        item {
            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
private fun AuthCard(
    vm: RootViewModel,
    state: RootViewModel.UiState,
    modifier: Modifier = Modifier,
) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    // Read static string resources in advance (they update with configuration changes in the composable).
    val noNotificationPermissionText = stringResource(R.string.notification_adb_pairing_no_permission)
    val method = vm.authMethod
    // Whether wireless-debugging authorization is enabled (Settings switch, off by default);
    // hide all wireless-debugging controls on the home page when disabled.
    val adbEnabled by vm.adbWirelessEnabled.collectAsStateWithLifecycle()
    val effectiveMethod = if (adbEnabled) method else RootViewModel.AuthMethod.SHIZUKU
    var host by remember { mutableStateOf("") }
    var port by remember { mutableStateOf("") }
    var pairPort by remember { mutableStateOf("") }
    var pairCode by remember { mutableStateOf("") }
    var connecting by remember { mutableStateOf(false) }
    var pairing by remember { mutableStateOf(false) }
    var paired by remember { mutableStateOf(false) }
    var pairError by remember { mutableStateOf<String?>(null) }
    // Android 13+ notification permission: after denial, another tap opens system settings directly.
    val requestNotificationPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            val err = vm.startAdbPairingNotification(context)
            if (err != null) pairError = err
        } else {
            pairError = noNotificationPermissionText
        }
    }

    Card(
        modifier = modifier.padding(top = 8.dp).fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
    ) {
        Column(Modifier.padding(horizontal = 16.dp)) {
            Text(
                text = stringResource(R.string.rootflow_auth_label),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 10.dp),
            )

            // Authorization method: Shizuku / wireless debugging (the latter appears only when enabled in Settings).
            Row(
                modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(R.string.rootflow_auth_shizuku),
                    style = MaterialTheme.typography.bodyLarge,
                    modifier = Modifier
                        .weight(1f)
                        .clickable(enabled = !state.busy) {
                            vm.setAuthMethod(RootViewModel.AuthMethod.SHIZUKU)
                            pairError = null
                        },
                )
                androidx.compose.material3.RadioButton(
                    selected = effectiveMethod == RootViewModel.AuthMethod.SHIZUKU,
                    onClick = {
                        vm.setAuthMethod(RootViewModel.AuthMethod.SHIZUKU)
                        pairError = null
                    },
                    enabled = !state.busy,
                )
            }
            if (adbEnabled) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = stringResource(R.string.rootflow_auth_adb),
                        style = MaterialTheme.typography.bodyLarge,
                        modifier = Modifier
                            .weight(1f)
                            .clickable(enabled = !state.busy) {
                                vm.setAuthMethod(RootViewModel.AuthMethod.ADB_WIRELESS)
                                pairError = null
                            },
                    )
                    androidx.compose.material3.RadioButton(
                        selected = effectiveMethod == RootViewModel.AuthMethod.ADB_WIRELESS,
                        onClick = {
                            vm.setAuthMethod(RootViewModel.AuthMethod.ADB_WIRELESS)
                            pairError = null
                        },
                        enabled = !state.busy,
                    )
                }
            }

            // Wireless-debugging mode: pairing + connection (shown only when enabled in Settings).
            if (adbEnabled && effectiveMethod == RootViewModel.AuthMethod.ADB_WIRELESS) {
                HorizontalDivider(Modifier.padding(vertical = 6.dp))
                val connected = AdbWirelessController.isConnected()
                Text(
                    text = if (connected) {
                        stringResource(R.string.rootflow_auth_adb_connected)
                    } else if (paired) {
                        stringResource(R.string.rootflow_auth_adb_paired)
                    } else {
                        stringResource(R.string.rootflow_auth_adb_hint)
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = if (connected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                )

                // ---- Pairing section (shown when disconnected) ----
                if (!connected) {
                    // Notification pairing: discover with mDNS and enter the pairing code in a
                    // notification (Android 11+).
                    if (AdbPairingFlow.isAvailable()) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = stringResource(R.string.rootflow_auth_adb_pair_notify_hint),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.weight(1f).padding(end = 8.dp),
                            )
                            androidx.compose.material3.Button(
                                onClick = {
                                    pairError = null
                                    // On Android 13+, request notification permission before starting pairing.
                                    val granted = Build.VERSION.SDK_INT < 33 ||
                                        NotificationManagerCompat.from(context).areNotificationsEnabled()
                                    if (granted) {
                                        val err = vm.startAdbPairingNotification(context)
                                        if (err != null) pairError = err
                                    } else {
                                        requestNotificationPermissionLauncher.launch(
                                            android.Manifest.permission.POST_NOTIFICATIONS
                                        )
                                    }
                                },
                                enabled = !connecting && !pairing && !AdbPairingFlow.isSearching(),
                            ) {
                                Text(stringResource(R.string.rootflow_auth_adb_pair_notify))
                            }
                        }
                        if (AdbPairingFlow.isSearching()) {
                            Text(
                                text = stringResource(R.string.rootflow_auth_adb_pairing),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.padding(top = 2.dp),
                            )
                        }
                        HorizontalDivider(Modifier.padding(vertical = 6.dp))
                    }

                    // Manual pairing: enter the pairing code.
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        androidx.compose.material3.OutlinedTextField(
                            value = host,
                            onValueChange = { host = it },
                            label = { Text(stringResource(R.string.rootflow_auth_adb_host)) },
                            singleLine = true,
                            enabled = !connecting && !pairing,
                            modifier = Modifier.weight(1.4f),
                        )
                        Spacer(Modifier.width(8.dp))
                        androidx.compose.material3.OutlinedTextField(
                            value = pairPort,
                            onValueChange = { pairPort = it },
                            label = { Text(stringResource(R.string.rootflow_auth_adb_pair_port)) },
                            singleLine = true,
                            enabled = !connecting && !pairing,
                            modifier = Modifier.weight(1f),
                        )
                        Spacer(Modifier.width(8.dp))
                        androidx.compose.material3.OutlinedTextField(
                            value = pairCode,
                            onValueChange = { pairCode = it.filter { ch -> ch in '0'..'9' }.take(6) },
                            label = { Text(stringResource(R.string.rootflow_auth_adb_pair_code)) },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                            enabled = !connecting && !pairing,
                            modifier = Modifier.weight(1f),
                        )
                        Spacer(Modifier.width(8.dp))
                        androidx.compose.material3.Button(
                            onClick = {
                                scope.launch {
                                    pairing = true
                                    pairError = null
                                    val result = vm.pairAdbWireless(host, pairPort, pairCode)
                                    if (result == null) {
                                        paired = true
                                    } else {
                                        pairError = result
                                    }
                                    pairing = false
                                }
                            },
                            enabled = !connecting && !pairing,
                        ) {
                            if (pairing) {
                                CircularProgressIndicator(modifier = Modifier.height(16.dp).width(16.dp))
                            } else {
                                Text(stringResource(R.string.rootflow_auth_adb_pair))
                            }
                        }
                    }

                    // Connection section (IP above + connection port + Connect button).
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = stringResource(R.string.rootflow_auth_adb_host),
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.weight(0.6f),
                        )
                        Spacer(Modifier.width(8.dp))
                        androidx.compose.material3.OutlinedTextField(
                            value = port,
                            onValueChange = { port = it },
                            label = { Text(stringResource(R.string.rootflow_auth_adb_port)) },
                            singleLine = true,
                            enabled = !connecting && !pairing,
                            modifier = Modifier.weight(1f),
                        )
                        Spacer(Modifier.width(8.dp))
                        androidx.compose.material3.Button(
                            onClick = {
                                scope.launch {
                                    connecting = true
                                    pairError = null
                                    pairError = vm.connectAdbWireless(host, port)
                                    connecting = false
                                }
                            },
                            enabled = !connecting && !pairing,
                        ) {
                            if (connecting) {
                                CircularProgressIndicator(modifier = Modifier.height(16.dp).width(16.dp))
                            } else {
                                Text(stringResource(R.string.rootflow_auth_adb_connect))
                            }
                        }
                    }
                } else {
                    TextButton(
                        onClick = {
                            vm.disconnectAdbWireless()
                            pairError = null
                        },
                        enabled = !state.busy,
                    ) {
                        Text(stringResource(R.string.rootflow_auth_adb_disconnect))
                    }
                }
                if (pairError != null) {
                    Text(
                        text = pairError.orEmpty(),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
        }
    }
}

@Composable
private fun SettingsCard(
    vm: RootViewModel,
    state: RootViewModel.UiState,
    exportResult: String?,
    onExport: () -> Unit,
    onExportResultShown: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val bakasuEnabled by vm.bakasuKernelEnabledFlow.collectAsStateWithLifecycle()
    LaunchedEffect(exportResult) {
        if (exportResult != null) {
            delay(6_000)
            onExportResultShown()
        }
    }
    Card(
        modifier = modifier
            .padding(top = 8.dp)
            .fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
    ) {
        Column(Modifier.padding(horizontal = 16.dp)) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.rootflow_auto_screen_off), style = MaterialTheme.typography.bodyLarge)
                    Text(
                        stringResource(R.string.rootflow_auto_screen_off_summary),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(
                    checked = vm.autoScreenOff,
                    onCheckedChange = { vm.setAutoScreenOff(it) },
                )
            }
            HorizontalDivider()
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.rootflow_bakasu_kernel), style = MaterialTheme.typography.bodyLarge)
                    Text(
                        stringResource(R.string.rootflow_bakasu_kernel_summary),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(
                    checked = bakasuEnabled,
                    onCheckedChange = { vm.setBakasuKernelEnabled(it) },
                )
            }
            HorizontalDivider()
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.rootflow_knox_status), style = MaterialTheme.typography.bodyLarge)
                    Text(
                        state.knoxState.ifBlank { stringResource(R.string.rootflow_knox_loading) },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            HorizontalDivider()
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.rootflow_export_log), style = MaterialTheme.typography.bodyLarge)
                    Text(
                        exportResult ?: stringResource(R.string.rootflow_export_log_placeholder),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                TextButton(
                    onClick = onExport,
                ) {
                    Text(stringResource(R.string.rootflow_export))
                }
            }
        }
    }
}
