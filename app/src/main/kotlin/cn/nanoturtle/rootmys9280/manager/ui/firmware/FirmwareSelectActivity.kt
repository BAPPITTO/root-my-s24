package cn.nanoturtle.rootmys9280.manager.ui.firmware

import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cn.nanoturtle.rootmys9280.manager.R
import cn.nanoturtle.rootmys9280.manager.di.ServiceLocator
import cn.nanoturtle.rootmys9280.manager.logI
import cn.nanoturtle.rootmys9280.manager.rootmy.RootViewModel
import cn.nanoturtle.rootmys9280.manager.ui.theme.LocalizedContent
import cn.nanoturtle.rootmys9280.manager.ui.theme.VectorTheme

/**
 * System-version selection Activity (standalone page):
 * opened from the version card in RootFlow; lists payloads for all firmware ranges as radio options.
 *
 * Shares [ServiceLocator.rootViewModel] (a process-wide singleton). Selection is persisted
 * immediately and written to Compose MutableState, so RootFlow redraws automatically when
 * returning to the main screen; no manual refresh is needed.
 */
class FirmwareSelectActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContent {
            LocalizedContent {
                VectorTheme {
                    FirmwareSelectContent(
                        vm = ServiceLocator.rootViewModel,
                        onBack = { finish() },
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun FirmwareSelectContent(
    vm: RootViewModel,
    onBack: () -> Unit,
) {
    val firmwareVersion by vm.firmwareVersionState.collectAsStateWithLifecycle()
    val untestedEnabled by vm.untestedPayloadsEnabled.collectAsStateWithLifecycle()
    // Online payload status ("Tested" status + KSU version list + recent success rate).
    // If unavailable, keep it empty and use built-in defaults.
    val payload by vm.payloadStatus.collectAsStateWithLifecycle()
    // On entry, refresh according to TTL (force=false: do not contact the server if the cache is fresh).
    LaunchedEffect(Unit) { vm.refreshPayloadStatus(force = false) }
    var query by rememberSaveable { mutableStateOf("") }
    // null = all regions; otherwise, show only the selected region.
    var filterRegion by remember { mutableStateOf<RootViewModel.Region?>(null) }
    // null = all device families; otherwise, show only the selected family.
    var filterSeries by remember { mutableStateOf<RootViewModel.Series?>(null) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.rootflow_firmware_label)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                    }
                },
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
        ) {
            // Auto-detection card (first step of the Target model): show "current device +
            // recommended configuration" by default, so most users do not need to scroll.
            val recommended = remember(payload, untestedEnabled, firmwareVersion) {
                vm.detectRecommendedTarget()
            }
            if (recommended != null) {
                val kernelRelease = System.getProperty("os.version").orEmpty()
                val currentApplied = recommended.name == firmwareVersion.name
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 6.dp),
                    shape = MaterialTheme.shapes.medium,
                    color = MaterialTheme.colorScheme.primaryContainer,
                ) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Text(
                            text = stringResource(R.string.firmware_auto_title),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = "${Build.MODEL} · ${vm.effectiveBuildTag}",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                        )
                        Text(
                            text = kernelRelease,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f),
                        )
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = stringResource(
                                R.string.firmware_auto_recommend,
                                vm.payloadLabelFor(recommended),
                                vm.ksuLabelFor(recommended),
                                stringResource(
                                    if (recommended.tested) R.string.firmware_auto_tested
                                    else R.string.firmware_auto_untested
                                ),
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                        )
                        if (!currentApplied) {
                            Spacer(Modifier.height(8.dp))
                            androidx.compose.material3.FilledTonalButton(
                                onClick = { vm.firmwareVersion = recommended },
                            ) {
                                Text(stringResource(R.string.firmware_auto_apply))
                            }
                        } else {
                            Spacer(Modifier.height(6.dp))
                            Text(
                                text = stringResource(R.string.firmware_auto_applied),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                            )
                        }
                    }
                }
            }


            // MD3 search field: fully rounded pill shape.
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                placeholder = { Text(stringResource(R.string.rootflow_firmware_search_hint)) },
                leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                trailingIcon = {
                    if (query.isNotEmpty()) {
                        IconButton(onClick = { query = "" }) {
                            Icon(Icons.Filled.Clear, contentDescription = "Clear")
                        }
                    }
                },
                singleLine = true,
                shape = MaterialTheme.shapes.large,
                colors = OutlinedTextFieldDefaults.colors(
                    unfocusedBorderColor = MaterialTheme.colorScheme.surfaceVariant,
                    unfocusedContainerColor = MaterialTheme.colorScheme.surfaceVariant,
                ),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(),
            )
            // Region filter (horizontal scrolling; does not overflow on narrow screens).
            LazyRow(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp),
            ) {
                item {
                    FilterChip(
                        selected = filterRegion == null,
                        onClick = { filterRegion = null },
                        label = { Text(stringResource(R.string.rootflow_firmware_filter_all)) },
                    )
                }
                items(RootViewModel.Region.entries.toList()) { region ->
                    FilterChip(
                        selected = filterRegion == region,
                        onClick = { filterRegion = if (filterRegion == region) null else region },
                        label = { Text(region.label) },
                    )
                }
            }
            // Device-family filter (horizontal scrolling).
            //
            // A series-specific package (flavor != all) contains only one family, so hide this
            // redundant row. If the current device does not match the package family, show a
            // clear warning so the user does not mistake it for unsupported firmware.
            val packagedSeries = vm.packagedSeries
            if (packagedSeries != null) {
                val deviceSeries = RootViewModel.Series.fromModel(Build.MODEL)
                if (deviceSeries != null && deviceSeries != packagedSeries) {
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 4.dp),
                        shape = MaterialTheme.shapes.small,
                        color = MaterialTheme.colorScheme.errorContainer,
                    ) {
                        Text(
                            text = stringResource(
                                R.string.firmware_wrong_series_pack,
                                deviceSeries.label,
                                packagedSeries.label,
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.padding(12.dp),
                        )
                    }
                }
            } else {
                LazyRow(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp),
                    horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp),
                ) {
                    item {
                        FilterChip(
                            selected = filterSeries == null,
                            onClick = { filterSeries = null },
                            label = { Text(stringResource(R.string.rootflow_firmware_filter_all)) },
                        )
                    }
                    items(RootViewModel.Series.entries.toList()) { series ->
                        FilterChip(
                            selected = filterSeries == series,
                            onClick = { filterSeries = if (filterSeries == series) null else series },
                            label = { Text(series.label) },
                        )
                    }
                }
            }
            // Status source notice: editing the server's payloads.json remotely updates the
            // "Tested" status and KSU list.
            Text(
                text =
                    stringResource(
                        if (payload.entries.isEmpty()) R.string.rootflow_status_bundled
                        else R.string.rootflow_status_online,
                    ),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp),
            )
            Spacer(Modifier.height(4.dp))

            // Filters: region + device family + KSU version + search query (device model/system
            // version/firmware range). Untested payloads appear only when enabled in Settings.
            val normalizedQuery = query.trim().lowercase()
            val allVersions = vm.availableFirmwareVersions
                // "Tested" status: server result first, then built-in value (the server can
                // remotely enable or disable online status).
                // Use the subscribed snapshot to determine status: vm.isTested() reads .value internally.
                .filter { untestedEnabled || (payload.entries[it.name]?.tested ?: it.tested) }
                .filter { filterRegion == null || it.region == filterRegion }
                .filter { filterSeries == null || it.series == filterSeries }
                .filter { version ->
                    normalizedQuery.isEmpty() ||
                        version.label.lowercase().contains(normalizedQuery) ||
                        version.device.lowercase().contains(normalizedQuery) ||
                        version.range.lowercase().contains(normalizedQuery)
                }

            if (allVersions.isEmpty()) {
                // No matching results.
                Text(
                    text = stringResource(R.string.rootflow_firmware_no_match),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(16.dp),
                )
            } else if (normalizedQuery.isEmpty() && filterRegion == null && filterSeries == null &&
                true
            ) {
                // No query and no filters -> group by region.
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                ) {
                    item { SelectionTabs(vm = vm, firmwareVersion = firmwareVersion) }
                    // Compatibility notice: payloads are calibrated by build and shared across
                    // the S24 family. This is easily misunderstood, so show it above the list.
                    item {
                        Surface(
                            modifier =
                                Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 4.dp),
                            shape = MaterialTheme.shapes.small,
                            color = MaterialTheme.colorScheme.surfaceContainer,
                        ) {
                            Text(
                                text = stringResource(R.string.rootflow_series_hint),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(12.dp),
                            )
                        }
                    }
                    RootViewModel.Region.entries.forEach { region ->
                        val versions = allVersions.filter { it.region == region }
                        if (versions.isEmpty()) return@forEach
                        item {
                            Text(
                                text = region.label,
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                            )
                        }
                        // Reduce redundancy (proposal phase 2): show one row for multiple models /
                        // builds that use the same payload, expanding only for precise selection.
                        val groups = versions.groupBy { it.engine.name + "|" + it.assetName }
                            .values
                            .sortedWith(
                                compareByDescending<List<RootViewModel.FirmwareVersion>> { g -> g.any { it.tested } }
                                    .thenByDescending { g -> g.first().engine == RootViewModel.Engine.SAMTIMER_98260 }
                                    .thenByDescending { g -> g.size },
                            )
                        groups.forEach { group ->
                            item(key = "target-" + group.first().name) {
                                TargetGroupCard(
                                    vm = vm,
                                    versions = group,
                                    selected = firmwareVersion,
                                    onSelect = {
                                        vm.firmwareVersion = it
                                    },
                                )
                            }
                        }
                    }
                    item {
                        Spacer(Modifier.height(24.dp))
                    }
                }
            } else {
                // Query or filter applied -> show a flat list (no groups).
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                ) {
                    item { SelectionTabs(vm = vm, firmwareVersion = firmwareVersion) }
                    item {
                        FirmwareVersionCard(
                            vm = vm,
                            versions = allVersions,
                            selected = firmwareVersion,
                            onSelect = {
                                vm.firmwareVersion = it
                            },
                        )
                    }
                    item {
                        Spacer(Modifier.height(24.dp))
                    }
                }
            }
        }
    }
}

/** Firmware-version list: each row shows OS version + supported model + supported OS range,
 * grouped with large/ small corner radii. */
@Composable
private fun TargetGroupCard(
    vm: RootViewModel,
    versions: List<RootViewModel.FirmwareVersion>,
    selected: RootViewModel.FirmwareVersion,
    onSelect: (RootViewModel.FirmwareVersion) -> Unit,
) {
    // Merge multiple models/builds sharing a payload (engine + asset) into one row; expansion
    // retains the original radio-button list.
    var expanded by rememberSaveable { mutableStateOf(false) }
    val anyTested = versions.any { it.tested }
    val containsSelected = versions.any { it.name == selected.name }
    val engineLabel =
        if (versions.first().engine == RootViewModel.Engine.SAMTIMER_98260) "98260 UAF"
        else "GhostLock 43499"
    val title = versions.first().kernelBuildNumber?.let { "kernel $it" } ?: versions.first().range
    val aliases = versions.map { it.device }.distinct()
    val defaultEntry = versions.firstOrNull { it.name == selected.name }
        ?: versions.firstOrNull { it.tested }
        ?: versions.first()

    Column(
        modifier = Modifier
            .padding(horizontal = 16.dp, vertical = 3.dp)
            .fillMaxWidth(),
    ) {
        Surface(
            shape = MaterialTheme.shapes.medium,
            color =
                if (containsSelected) MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.5f)
                else MaterialTheme.colorScheme.surfaceContainer,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onSelect(defaultEntry) }
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "$engineLabel · $title",
                            style = MaterialTheme.typography.titleSmall,
                        )
                        Text(
                            text = aliases.take(3).joinToString(" / ") +
                                if (aliases.size > 3) " and ${aliases.size} more models" else "",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                        )
                    }
                    Text(
                        text = stringResource(
                            if (anyTested) R.string.firmware_auto_tested else R.string.firmware_auto_untested
                        ),
                        style = MaterialTheme.typography.labelSmall,
                        color =
                            if (anyTested) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = versions.size.toString() + " builds",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.weight(1f))
                    if (versions.size > 1) {
                        androidx.compose.material3.TextButton(onClick = { expanded = !expanded }) {
                            Text(
                                stringResource(
                                    if (expanded) R.string.firmware_target_collapse
                                    else R.string.firmware_target_expand
                                )
                            )
                        }
                    }
                }
            }
        }
        if (expanded) {
            Spacer(Modifier.height(4.dp))
            FirmwareVersionCard(
                vm = vm,
                versions = versions,
                selected = selected,
                onSelect = onSelect,
            )
        }
    }
}


@Composable
private fun FirmwareVersionCard(
    vm: RootViewModel,
    versions: List<RootViewModel.FirmwareVersion>,
    selected: RootViewModel.FirmwareVersion,
    onSelect: (RootViewModel.FirmwareVersion) -> Unit,
) {
    // The card **subscribes to its own** required state.
    // During parent recomposition, Compose may skip a child whose parameters have not changed,
    // so reading vm's `.value` here is unreliable and could make the UI appear not to refresh
    // when the server changes a "Tested" badge.
    val payloadInCard by vm.payloadStatus.collectAsStateWithLifecycle()
    Column(
        modifier = Modifier
            .padding(horizontal = 16.dp)
            .fillMaxWidth(),
        verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(4.dp),
    ) {
        versions.forEachIndexed { index, version ->
            val isSelected = selected == version
            val isLast = index == versions.lastIndex
            val shape =
                RoundedCornerShape(
                    topStart = if (index == 0) 20.dp else 4.dp,
                    topEnd = if (index == 0) 20.dp else 4.dp,
                    bottomStart = if (isLast) 20.dp else 4.dp,
                    bottomEnd = if (isLast) 20.dp else 4.dp,
                )
            val container =
                if (isSelected) MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.5f)
                else MaterialTheme.colorScheme.surfaceContainer
            androidx.compose.material3.Surface(
                color = container,
                shape = shape,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(enabled = version.enabled) { onSelect(version) }
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RadioButton(
                        selected = isSelected,
                        onClick = { if (version.enabled) onSelect(version) },
                        enabled = version.enabled,
                    )
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        // Main OS-version title.
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = version.label,
                                style = MaterialTheme.typography.bodyLarge,
                            )
                            // Three test-status states: tested -> primary-color badge; untested ->
                            // hidden (preserving prior behavior); unknown -> gray badge. The third
                            // state occurs only for "non-official build + no server manifest entry",
                            // i.e. a fork's own payload: it must not impersonate an official result
                            // or inherit the built-in tested status.
                            when (vm.testStateOf(version)) {
                                RootViewModel.PayloadTestState.TESTED -> {
                                    Spacer(Modifier.width(6.dp))
                                    TestStateChip(
                                        text = stringResource(R.string.rootflow_firmware_tested),
                                        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.12f),
                                        contentColor = MaterialTheme.colorScheme.primary,
                                    )
                                }
                                RootViewModel.PayloadTestState.UNKNOWN -> {
                                    Spacer(Modifier.width(6.dp))
                                    TestStateChip(
                                        text = stringResource(R.string.rootflow_firmware_unknown),
                                        color = MaterialTheme.colorScheme.surfaceVariant,
                                        contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                RootViewModel.PayloadTestState.UNTESTED -> Unit
                            }
                        }
                        // Supported device model.
                        Text(
                            text = stringResource(
                                R.string.rootflow_firmware_device,
                                version.device,
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        // Supported OS range.
                        Text(
                            text = stringResource(
                                R.string.rootflow_firmware_range,
                                version.range,
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        // Server-provided notes and recent success rate (from actual run logs).
                        val entry = payloadInCard.entries[version.name]
                        val note = entry?.note.orEmpty()
                        if (note.isNotEmpty()) {
                            Text(
                                text = note,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        val stats = entry?.rateText.orEmpty()
                        if (stats.isNotEmpty()) {
                            Text(
                                text = stringResource(R.string.rootflow_firmware_stats, stats),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * Tested-status badge displayed after the firmware row title.
 *
 * This only draws the badge; the caller sets its color: primary for tested, surfaceVariant
 * (gray) for unknown, and hidden if untested, matching the old behavior of showing only tested.
 */
@Composable
private fun TestStateChip(
    text: String,
    color: Color,
    contentColor: Color,
) {
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = color,
        contentColor = contentColor,
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp),
        )
    }
}

/**
 * "KSU driver version + root engine" option cards at the top of the device-selection page.
 *
 * Moved from a fixed area to the top of LazyColumn so they scroll with the device list;
 * otherwise, two option cards + search + region/family filters take up half the screen and
 * leave too little visible space.
 */
@Composable
private fun SelectionTabs(
    vm: RootViewModel,
    firmwareVersion: RootViewModel.FirmwareVersion,
) {
    val ksuVersions =
        vm.availableFirmwareVersions
            .flatMap { vm.ksuVersionsFor(it) }
            .distinct()
            .sortedDescending()
    val ksuPref by vm.ksuVersionState.collectAsStateWithLifecycle()
    val ksuEffective = vm.ksuVersionEffective(firmwareVersion, ksuPref)
    if (ksuVersions.size > 1) {
        Surface(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 6.dp),
            shape = MaterialTheme.shapes.medium,
            color = MaterialTheme.colorScheme.surfaceContainer,
        ) {
            Column(Modifier.padding(horizontal = 14.dp, vertical = 12.dp)) {
                Text(
                    text = stringResource(R.string.rootflow_ksu_tab_title),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                )
                Spacer(Modifier.height(8.dp))
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                    ksuVersions.forEachIndexed { index, version ->
                        SegmentedButton(
                            selected = version == ksuEffective,
                            onClick = { vm.setKsuVersion(version) },
                            shape = SegmentedButtonDefaults.itemShape(index, ksuVersions.size),
                            label = { Text(version) },
                        )
                    }
                }
                Spacer(Modifier.height(6.dp))
                Text(
                    text =
                        stringResource(
                            R.string.rootflow_ksu_tab_hint,
                            ksuEffective.ifEmpty { "—" },
                        ),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }

    val engineOptions = vm.engineOptionsFor(firmwareVersion)
    val enginePref by vm.engineState.collectAsStateWithLifecycle()
    val engineEffective = vm.engineEffective(firmwareVersion, enginePref)
    if (engineOptions.size > 1) {
        Surface(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 6.dp),
            shape = MaterialTheme.shapes.medium,
            color = MaterialTheme.colorScheme.surfaceContainer,
        ) {
            Column(Modifier.padding(horizontal = 14.dp, vertical = 12.dp)) {
                Text(
                    text = stringResource(R.string.rootflow_engine_tab_title),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                )
                Spacer(Modifier.height(8.dp))
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                    engineOptions.forEachIndexed { index, engine ->
                        SegmentedButton(
                            selected = engine == engineEffective,
                            onClick = { vm.setEngine(engine) },
                            shape = SegmentedButtonDefaults.itemShape(index, engineOptions.size),
                            label = {
                                Text(
                                    stringResource(
                                        if (engine == RootViewModel.Engine.SAMTIMER_98260) {
                                            R.string.rootflow_engine_samtimer
                                        } else {
                                            R.string.rootflow_engine_ghostlock
                                        }
                                    )
                                )
                            },
                        )
                    }
                }
                Spacer(Modifier.height(6.dp))
                if (engineEffective == RootViewModel.Engine.SAMTIMER_98260 && ksuEffective == "3.3.0") {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.errorContainer,
                    ) {
                        Text(
                            text = stringResource(R.string.rootflow_ksu330_warning),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.padding(10.dp),
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                }
                Spacer(Modifier.height(6.dp))
                  if (engineEffective == RootViewModel.Engine.SAMTIMER_98260) {
                      Spacer(Modifier.height(6.dp))
                      Surface(
                          modifier = Modifier.fillMaxWidth(),
                          shape = RoundedCornerShape(10.dp),
                          color = MaterialTheme.colorScheme.errorContainer,
                      ) {
                          Text(
                              text = stringResource(R.string.rootflow_engine_98260_warning),
                              style = MaterialTheme.typography.labelSmall,
                              color = MaterialTheme.colorScheme.onErrorContainer,
                              modifier = Modifier.padding(10.dp),
                          )
                      }
                  }

                Text(
                    text =
                        stringResource(
                            R.string.rootflow_engine_tab_hint,
                            stringResource(
                                if (engineEffective == RootViewModel.Engine.SAMTIMER_98260) {
                                    R.string.rootflow_engine_samtimer
                                } else {
                                    R.string.rootflow_engine_ghostlock
                                }
                            ),
                        ),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}
