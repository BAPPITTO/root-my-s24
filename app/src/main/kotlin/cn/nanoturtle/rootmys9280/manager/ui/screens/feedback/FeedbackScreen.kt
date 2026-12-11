package cn.nanoturtle.rootmys9280.manager.ui.screens.feedback

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cn.nanoturtle.rootmys9280.manager.R
import cn.nanoturtle.rootmys9280.manager.di.ServiceLocator
import cn.nanoturtle.rootmys9280.manager.rootmy.LogSharing
import cn.nanoturtle.rootmys9280.manager.rootmy.LogUploader
import cn.nanoturtle.rootmys9280.manager.rootmy.OnboardingPrefs
import cn.nanoturtle.rootmys9280.manager.rootmy.RootViewModel
import cn.nanoturtle.rootmys9280.manager.ui.theme.VectorMono
import kotlinx.coroutines.launch

/**
 * Send feedback.
 *
 * Design: **make key details selectable**. Users may have trouble describing which firmware,
 * which step failed, and which authorization method they used, even though these details are
 * essential for diagnosis. Make the issue type a radio choice, automatically collect and show
 * environment details as submitted, and attach logs by default with an option to remove them.
 */
@Composable
fun FeedbackScreen(onNavigateBack: () -> Unit) {
    val context = LocalContext.current
    val vm = ServiceLocator.rootViewModel
    val state by vm.state.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()

    var kind by remember { mutableStateOf<RootViewModel.FeedbackKind?>(null) }
    var note by remember { mutableStateOf("") }
    // Checked by default, unless the user chose "Do not share" during onboarding.
    var attachLog by remember {
        mutableStateOf(OnboardingPrefs.logSharing(context) != LogSharing.NEVER)
    }
    var result by remember { mutableStateOf<String?>(null) }
    var sending by remember { mutableStateOf(false) }
    var lastToken by remember { mutableStateOf<String?>(null) }
    val savedTokens = remember { vm.savedFeedbackTokens }

    val info = remember(state.logLines.size) { vm.feedbackInfo() }
    val kinds = RootViewModel.FeedbackKind.entries

    Scaffold(
        topBar = {
            CenterAlignedTopAppBar(
                title = { Text(stringResource(R.string.feedback_title)) },
                navigationIcon = {
                    IconButton(onClick = onNavigateBack) {
                        Icon(
                            Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = stringResource(R.string.donate_back),
                        )
                    }
                },
            )
        },
    ) { innerPadding ->
        LazyColumn(
            modifier =
                Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .padding(horizontal = 16.dp),
            contentPadding = PaddingValues(bottom = 24.dp),
        ) {
            item {
                Text(
                    text = stringResource(R.string.feedback_subtitle),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(bottom = 12.dp),
                )
            }

            // 1) Issue type: radio choices covering the problems actually reported.
            item { FeedbackSectionLabel(stringResource(R.string.feedback_kind_label)) }
            item {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    kinds.forEach { k ->
                        Surface(
                            modifier =
                                Modifier
                                    .fillMaxWidth()
                                    .selectable(selected = kind == k, onClick = { kind = k }),
                            shape = MaterialTheme.shapes.small,
                            color =
                                if (kind == k) MaterialTheme.colorScheme.primaryContainer
                                else MaterialTheme.colorScheme.surfaceContainer,
                        ) {
                            Row(
                                modifier =
                                    Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                RadioButton(selected = kind == k, onClick = null)
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    text = stringResource(kindLabel(k)),
                                    style = MaterialTheme.typography.bodyLarge,
                                )
                            }
                        }
                    }
                }
            }

            // 2) Additional notes: optional; the structured details are usually enough to diagnose.
            item { FeedbackSectionLabel(stringResource(R.string.feedback_note_label)) }
            item {
                OutlinedTextField(
                    value = note,
                    onValueChange = { note = it.take(500) },
                    modifier = Modifier.fillMaxWidth(),
                    placeholder = { Text(stringResource(R.string.feedback_note_hint)) },
                    minLines = 3,
                    maxLines = 6,
                )
            }

            // 3) Automatically collected environment details: shown as submitted so the user
            // knows what is being sent.
            item { FeedbackSectionLabel(stringResource(R.string.feedback_info_label)) }
            item {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = MaterialTheme.shapes.medium,
                    color = MaterialTheme.colorScheme.surfaceContainer,
                ) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        info.forEach { (k, v) ->
                            Row(Modifier.fillMaxWidth()) {
                                Text(
                                    text = k,
                                    style = VectorMono,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.width(96.dp),
                                )
                                Text(text = v, style = VectorMono)
                            }
                        }
                    }
                }
            }

            // 4) Whether to attach logs.
            item {
                Spacer(Modifier.height(12.dp))
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = MaterialTheme.shapes.medium,
                    color = MaterialTheme.colorScheme.surfaceContainer,
                ) {
                    Row(
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .selectable(selected = attachLog, onClick = { attachLog = !attachLog })
                                .padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.feedback_attach_log),
                                style = MaterialTheme.typography.bodyLarge,
                            )
                            Text(
                                text = stringResource(R.string.feedback_attach_log_summary),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Switch(checked = attachLog, onCheckedChange = { attachLog = it })
                    }
                }
            }

            // 5) Submit + show the result inline.
            item {
                Spacer(Modifier.height(16.dp))
                Button(
                    onClick = {
                        val selected = kind ?: return@Button
                        sending = true
                        result = null
                        scope.launch {
                            val r = vm.submitFeedback(selected, note, attachLog)
                            result = r.message
                            lastToken = r.token
                            sending = false
                        }
                    },
                    enabled = kind != null && !sending,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(stringResource(R.string.feedback_submit))
                }
            }
            result?.let { msg ->
                item {
                    Text(
                        text = msg,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.primary,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
                    )
                }
            }
            // After submission, tell the user they can view the developer's reply under "My feedback".
            if (lastToken != null) {
                item {
                    Text(
                        text = stringResource(R.string.feedback_token_saved_hint),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                    )
                }
            }

            // 6) My feedback: check for developer replies using locally saved credentials.
            if (savedTokens.isNotEmpty()) {
                item { FeedbackSectionLabel(stringResource(R.string.feedback_mine_label)) }
                items(savedTokens) { token ->
                    FeedbackReplyCard(token = token, vm = vm)
                }
            }
        }
    }
}

/**
 * Individual feedback card: fetch automatically on entering the page and show
 * "issue type / submission time / reply status".
 *
 * Previously, users had to tap "Expand" on each card to fetch it, and only the first 8 token
 * characters were shown; the issue type and time were unavailable, making multiple cards
 * indistinguishable. Network requests on the main thread were also silently swallowed, so users
 * effectively "never received a reply." Fixes:
 *  - automatic lookup ([LaunchedEffect]), no manual tap required;
 *  - distinguish four states (replied / pending / record not found / lookup failed), with retry
 *    on failure;
 *  - display kind / note / received_at / replied_at already returned by the server but previously discarded.
 */
@Composable
private fun FeedbackReplyCard(token: String, vm: RootViewModel) {
    val scope = rememberCoroutineScope()
    var data by remember { mutableStateOf<LogUploader.FeedbackReply?>(null) }
    var loading by remember { mutableStateOf(false) }
    var opened by remember { mutableStateOf(false) }

    fun load() {
        scope.launch {
            loading = true
            data = vm.fetchFeedbackReply(token)
            loading = false
        }
    }

    LaunchedEffect(token) {
        if (data == null) load()
    }

    val detail = data
    val statusText =
        when (detail?.status) {
            LogUploader.FeedbackReply.Status.REPLIED -> stringResource(R.string.feedback_mine_replied)
            LogUploader.FeedbackReply.Status.PENDING -> stringResource(R.string.feedback_mine_no_reply)
            LogUploader.FeedbackReply.Status.NOT_FOUND -> stringResource(R.string.feedback_mine_gone)
            LogUploader.FeedbackReply.Status.ERROR -> stringResource(R.string.feedback_mine_failed)
            null -> stringResource(R.string.feedback_mine_loading)
        }
    val statusColor =
        when (detail?.status) {
            LogUploader.FeedbackReply.Status.REPLIED -> MaterialTheme.colorScheme.primary
            LogUploader.FeedbackReply.Status.ERROR -> MaterialTheme.colorScheme.error
            else -> MaterialTheme.colorScheme.onSurfaceVariant
        }

    Card(
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant,
        ),
    ) {
        Column(Modifier.padding(12.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = stringResource(R.string.feedback_mine_item, token.take(8)),
                    style = MaterialTheme.typography.labelLarge,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text = statusText,
                    style = MaterialTheme.typography.bodySmall,
                    color = statusColor,
                )
                TextButton(onClick = { load() }, enabled = !loading) {
                    Text(stringResource(R.string.feedback_mine_refresh))
                }
            }
            if (detail != null && detail.status != LogUploader.FeedbackReply.Status.NOT_FOUND) {
                val meta =
                    listOf(detail.kind.let { feedbackKindLabel(it) }, detail.receivedAt)
                        .filter { it.isNotBlank() }
                        .joinToString(" · ")
                if (meta.isNotBlank()) {
                    Text(
                        text = meta,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (detail.note.isNotBlank()) {
                    val long = detail.note.length > 80
                    Text(
                        text = if (opened || !long) detail.note else detail.note.take(80) + "…",
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                    if (!opened && long) {
                        TextButton(onClick = { opened = true }) {
                            Text(stringResource(R.string.feedback_mine_expand))
                        }
                    }
                }
                when (detail.status) {
                    LogUploader.FeedbackReply.Status.REPLIED -> {
                        Text(
                            text =
                                if (detail.repliedAt.isNotBlank())
                                    stringResource(R.string.feedback_mine_replied_at, detail.repliedAt)
                                else stringResource(R.string.feedback_mine_replied),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(top = 8.dp),
                        )
                        Text(
                            text = detail.reply,
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }

                    LogUploader.FeedbackReply.Status.ERROR -> {
                        Text(
                            text = stringResource(R.string.feedback_mine_error, detail.error),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                            modifier = Modifier.padding(top = 4.dp),
                        )
                    }

                    else -> Unit
                }
            }
        }
    }
}

/** Map the server's kind string to localized text; show unknown values as-is (do not lose information). */
@Composable
private fun feedbackKindLabel(kind: String): String {
    val id =
        when (kind.uppercase()) {
            "NEVER_ROOT" -> R.string.feedback_kind_never_root
            "STUCK" -> R.string.feedback_kind_stuck
            "AFTER_ROOT" -> R.string.feedback_kind_after_root
            "UI" -> R.string.feedback_kind_ui
            "OTHER" -> R.string.feedback_kind_other
            else -> 0
        }
    return if (id != 0) stringResource(id) else kind
}

/** Section subtitle. */
@Composable
private fun FeedbackSectionLabel(title: String) {
    Text(
        text = title,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        fontWeight = FontWeight.SemiBold,
        modifier = Modifier.padding(top = 16.dp, bottom = 6.dp),
    )
}

/** Issue type -> string resource. */
private fun kindLabel(kind: RootViewModel.FeedbackKind): Int =
    when (kind) {
        RootViewModel.FeedbackKind.NEVER_ROOT -> R.string.feedback_kind_never_root
        RootViewModel.FeedbackKind.STUCK -> R.string.feedback_kind_stuck
        RootViewModel.FeedbackKind.AFTER_ROOT -> R.string.feedback_kind_after_root
        RootViewModel.FeedbackKind.UI -> R.string.feedback_kind_ui
        RootViewModel.FeedbackKind.OTHER -> R.string.feedback_kind_other
    }
