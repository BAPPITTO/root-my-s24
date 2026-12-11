package cn.nanoturtle.rootmys9280.manager.ui.screens.about

import android.os.Build
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Android
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Fingerprint
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Forum
import androidx.compose.material.icons.rounded.MenuBook
import androidx.compose.material.icons.rounded.Smartphone
import androidx.compose.material.icons.rounded.VolunteerActivism
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import kotlinx.coroutines.withContext
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import cn.nanoturtle.rootmys9280.manager.rootmy.Forum
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.AlertDialog
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import cn.nanoturtle.rootmys9280.manager.BuildConfig
import cn.nanoturtle.rootmys9280.manager.R
import cn.nanoturtle.rootmys9280.manager.ui.theme.VectorMono

/** Use a transparent container color for rows in grouped cards to avoid an extra color block
 * behind ListItem inside the Card. */
private val cardRowColors
    @Composable get() = ListItemDefaults.colors(containerColor = Color.Transparent)

/** One frequently asked question. */
private data class Faq(val question: String, val answer: String)

/** FAQ list: text comes from string resources and follows the system language. */
@Composable
private fun faqList(): List<Faq> =
    listOf(
        Faq(
            question = stringResource(R.string.about_faq_knox_q),
            answer = stringResource(R.string.about_faq_knox_a),
        ),
        Faq(
            question = stringResource(R.string.about_faq_devices_q),
            answer = stringResource(R.string.about_faq_devices_a),
        ),
        Faq(
            question = stringResource(R.string.about_faq_manager_q),
            answer = stringResource(R.string.about_faq_manager_a),
        ),
        Faq(
            question = stringResource(R.string.about_faq_retry_q),
            answer = stringResource(R.string.about_faq_retry_a),
        ),
        Faq(
            question = stringResource(R.string.about_faq_restart_q),
            answer = stringResource(R.string.about_faq_restart_a),
        ),
        Faq(
            question = stringResource(R.string.about_faq_untested_q),
            answer = stringResource(R.string.about_faq_untested_a),
        ),
        Faq(
            question = stringResource(R.string.about_faq_adb_q),
            answer = stringResource(R.string.about_faq_adb_a),
        ),
        Faq(
            question = stringResource(R.string.about_faq_uninstall_q),
            answer = stringResource(R.string.about_faq_uninstall_a),
        ),
    )

/**
 * About page: app icon and version, device information, source code and licenses, FAQs, and
 * disclaimer. Static UI; no ViewModel required.
 */
@Composable
fun AboutScreen(
    onOpenUrl: (String) -> Unit,
    onOpenDonate: () -> Unit = {},
    onOpenWiki: () -> Unit = {},
    onOpenPrivacy: () -> Unit = {},
    onOpenForumUrl: (String) -> Unit = {},
) {
    val context = LocalContext.current
    var showLicense by remember { mutableStateOf(false) }
    val licenseFallback = stringResource(R.string.about_license_load_failed)
    val licenseText = remember(context) {
        runCatching {
            context.resources.openRawResource(R.raw.gpl_v3_license).bufferedReader().readText()
        }.getOrDefault(licenseFallback)
    }
    // Read the installed app icon at runtime instead of depending on a specific mipmap resource name.
    val appIcon =
        remember(context) {
            runCatching {
                val info = context.packageManager.getApplicationInfo(context.packageName, 0)
                info.loadIcon(context.packageManager).toBitmap().asImageBitmap()
            }.getOrNull()
        }

    if (showLicense) {
        LicenseDialog(
            title = stringResource(R.string.about_license_title),
            text = licenseText,
            onDismiss = { showLicense = false },
        )
    }

    // Forum: exchange the password for a ticket (no secrets are stored on the client; see Forum comments).
    val forumContext = LocalContext.current
    val forumScope = rememberCoroutineScope()
    var showForumDialog by remember { mutableStateOf(false) }
    // About-page simplification (proposal phase 4): collapse FAQs by default so eight questions
    // do not fill the initial screen.
    var faqExpanded by remember { mutableStateOf(false) }
    var forumToken by remember { mutableStateOf("") }
    var forumBusy by remember { mutableStateOf(false) }
    var forumError by remember { mutableStateOf<String?>(null) }

    if (showForumDialog) {
        AlertDialog(
            onDismissRequest = { if (!forumBusy) showForumDialog = false },
            title = { Text(stringResource(R.string.about_forum_dialog_title)) },
            text = {
                Column {
                    Text(stringResource(R.string.about_forum_dialog_body))
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = forumToken,
                        onValueChange = { forumToken = it },
                        singleLine = true,
                        label = { Text(stringResource(R.string.about_forum_token_label)) },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    forumError?.let {
                        Spacer(Modifier.height(6.dp))
                        Text(it, color = MaterialTheme.colorScheme.error)
                    }
                }
            },
            confirmButton = {
                TextButton(
                    enabled = !forumBusy && forumToken.isNotBlank(),
                    onClick = {
                        forumBusy = true
                        forumError = null
                        forumScope.launch {
                            runCatching {
                                withContext(Dispatchers.IO) {
                                    Forum.requestTicket(
                                        forumContext, forumToken,
                                        cn.nanoturtle.rootmys9280.manager.rootmy.LogUploader
                                            .installId(forumContext),
                                    )
                                }
                            }.onSuccess { url ->
                                Forum.saveToken(forumContext, forumToken)
                                forumBusy = false
                                showForumDialog = false
                                forumToken = ""
                                onOpenForumUrl(url)
                            }.onFailure {
                                forumBusy = false
                                forumError = Forum.describe(it.message.orEmpty())
                            }
                        }
                    },
                ) { Text(stringResource(R.string.about_forum_confirm)) }
            },
            dismissButton = {
                TextButton(onClick = { showForumDialog = false }) {
                    Text(stringResource(R.string.about_forum_cancel))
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
                title = stringResource(R.string.about_screen_title),
                subtitle = stringResource(R.string.about_screen_subtitle),
                modifier = Modifier.padding(top = 24.dp),
            )
        }

        item {
            Column(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .padding(vertical = 20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                if (appIcon != null) {
                    Image(
                        bitmap = appIcon,
                        contentDescription = null,
                        modifier =
                            Modifier
                                .size(72.dp)
                                .clip(RoundedCornerShape(16.dp)),
                    )
                } else {
                    Icon(
                        Icons.Rounded.Info,
                        contentDescription = null,
                        modifier = Modifier.size(72.dp),
                        tint = MaterialTheme.colorScheme.primary,
                    )
                }
                Spacer(Modifier.height(12.dp))
                Text("RootMyS24", style = MaterialTheme.typography.titleLarge)
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "v${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})",
                    style = VectorMono,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    text = stringResource(R.string.about_tagline),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.fillMaxWidth(),
                    textAlign = TextAlign.Center,
                )
            }
        }

        item {
            SectionLabel(stringResource(R.string.about_section_device))
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                GroupedRow(index = 0, count = 3) {
                    ListItem(
                        leadingContent = {
                            Icon(Icons.Rounded.Smartphone, contentDescription = null)
                        },
                        supportingContent = { Text(Build.MODEL, style = VectorMono) },
                        colors = cardRowColors,
                    ) { Text(stringResource(R.string.about_device_model)) }
                }
                GroupedRow(index = 1, count = 3) {
                    ListItem(
                        leadingContent = { Icon(Icons.Rounded.Android, contentDescription = null) },
                        supportingContent = {
                            Text("Android ${Build.VERSION.RELEASE}", style = VectorMono)
                        },
                        colors = cardRowColors,
                    ) { Text(stringResource(R.string.about_system_version)) }
                }
                GroupedRow(index = 2, count = 3) {
                    ListItem(
                        leadingContent = { Icon(Icons.Rounded.Fingerprint, contentDescription = null) },
                        supportingContent = { Text(Build.FINGERPRINT, style = VectorMono) },
                        colors = cardRowColors,
                    ) { Text(stringResource(R.string.about_build_fingerprint)) }
                }
            }
        }

        item {
            SectionLabel(stringResource(R.string.about_section_source))
            GroupedRow(index = 0, count = 1) {
                ListItem(
                    modifier = Modifier.fillMaxWidth().clickable { showLicense = true },
                    leadingContent = { Icon(Icons.Rounded.Code, contentDescription = null) },
                    headlineContent = { Text(stringResource(R.string.about_open_source_title)) },
                    supportingContent = { Text(stringResource(R.string.about_open_source_summary)) },
                    trailingContent = { Icon(Icons.AutoMirrored.Rounded.OpenInNew, contentDescription = null) },
                    colors = cardRowColors,
                )
            }
        }

        item {
            SectionLabel(stringResource(R.string.about_section_forum))
            GroupedRow(index = 0, count = 1) {
                ListItem(
                    modifier = Modifier.fillMaxWidth().clickable {
                        // Exchange the saved password for a ticket, or prompt for it if none is saved.
                        val saved = Forum.savedToken(forumContext)
                        if (saved.isNotBlank()) {
                            forumBusy = true
                            forumError = null
                            forumScope.launch {
                                runCatching {
                                    withContext(Dispatchers.IO) {
                                        Forum.requestTicket(
                                            forumContext, saved,
                                            cn.nanoturtle.rootmys9280.manager.rootmy.LogUploader
                                                .installId(forumContext),
                                        )
                                    }
                                }.onSuccess { url ->
                                    forumBusy = false
                                    onOpenForumUrl(url)
                                }.onFailure {
                                    forumBusy = false
                                    // Passwords may expire or be rotated; prompt the user to enter it again.
                                    showForumDialog = true
                                    forumError = Forum.describe(it.message.orEmpty())
                                }
                            }
                        } else {
                            showForumDialog = true
                        }
                    },
                    leadingContent = {
                        Icon(
                            Icons.Rounded.Forum,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                        )
                    },
                    headlineContent = { Text(stringResource(R.string.about_forum)) },
                    supportingContent = {
                        Text(
                            if (forumBusy) stringResource(R.string.about_forum_opening)
                            else stringResource(R.string.about_forum_summary)
                        )
                    },
                    trailingContent = {
                        Icon(Icons.AutoMirrored.Rounded.OpenInNew, contentDescription = null)
                    },
                    colors = cardRowColors,
                )
            }
        }

        item {
            SectionLabel(stringResource(R.string.about_section_guide))
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            GroupedRow(index = 0, count = 2) {
                ListItem(
                    modifier = Modifier.fillMaxWidth().clickable { onOpenWiki() },
                    leadingContent = {
                        Icon(
                            Icons.Rounded.MenuBook,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                        )
                    },
                    headlineContent = { Text(stringResource(R.string.about_view_wiki)) },
                    supportingContent = { Text(stringResource(R.string.about_view_wiki_summary)) },

                    trailingContent = {
                        Icon(Icons.AutoMirrored.Rounded.OpenInNew, contentDescription = null)
                    },
                    colors = cardRowColors,
                )
            }
            GroupedRow(index = 1, count = 2) {
                ListItem(
                    modifier = Modifier.fillMaxWidth().clickable { onOpenPrivacy() },
                    leadingContent = {
                        Icon(
                            Icons.Rounded.Security,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                        )
                    },
                    headlineContent = { Text(stringResource(R.string.settings_privacy_policy)) },
                    supportingContent = { Text(stringResource(R.string.settings_privacy_policy_summary)) },
                    trailingContent = {
                        Icon(Icons.AutoMirrored.Rounded.OpenInNew, contentDescription = null)
                    },
                    colors = cardRowColors,
                )
            }
            }
        }

        item {
            SectionLabel(stringResource(R.string.about_section_faq))
            val faqs = faqList()
            if (!faqExpanded) {
                GroupedRow(index = 0, count = 1) {
                    ListItem(
                        modifier = Modifier.fillMaxWidth().clickable { faqExpanded = true },
                        leadingContent = { Icon(Icons.Rounded.Info, contentDescription = null) },
                        headlineContent = { Text(stringResource(R.string.about_faq_expand, faqs.size)) },
                        trailingContent = { Icon(Icons.Rounded.ExpandMore, contentDescription = null) },
                        colors = cardRowColors,
                    )
                }
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    faqs.forEachIndexed { index, faq ->
                        GroupedRow(index = index, count = faqs.size) {
                            FaqRow(faq = faq)
                        }
                    }
                }
                androidx.compose.material3.TextButton(onClick = { faqExpanded = false }) {
                    Text(stringResource(R.string.about_faq_collapse))
                }
            }
        }

        item {
            SectionLabel(stringResource(R.string.about_section_support))
            GroupedRow(index = 0, count = 1) {
                ListItem(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .clickable { onOpenDonate() },
                    leadingContent = {
                        Icon(
                            Icons.Rounded.VolunteerActivism,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                        )
                    },
                    headlineContent = { Text(stringResource(R.string.about_support_title)) },
                    supportingContent = { Text(stringResource(R.string.about_support_body)) },
                    trailingContent = {
                        Icon(Icons.AutoMirrored.Rounded.OpenInNew, contentDescription = null)
                    },
                    colors = cardRowColors,
                )
            }
        }

        item {
            Text(
                text = stringResource(R.string.about_disclaimer),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 16.dp, bottom = 24.dp),
            )
        }
    }
}

/** One FAQ: collapsed by default; tap the title to expand the answer. */
@Composable
private fun FaqRow(faq: Faq) {
    var expanded by remember { mutableStateOf(false) }
    Column(
        modifier =
            Modifier
                .fillMaxWidth()
                .clickable { expanded = !expanded }
                .padding(16.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = "Q: ${faq.question}",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.weight(1f),
            )
            Icon(
                imageVector = if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (expanded) {
            Spacer(Modifier.height(4.dp))
            Text(
                text = "A: ${faq.answer}",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** One clickable open-source license row: tap to show the full embedded license or tap the link
 * icon to open the source page. */
@Composable
private fun LicenseRow(
    title: String,
    url: String,
    onOpenUrl: (String) -> Unit,
    onOpenLicense: () -> Unit,
) {
    ListItem(
        modifier = Modifier.clickable(onClick = onOpenLicense),
        leadingContent = { Icon(Icons.Rounded.Code, contentDescription = null) },
        trailingContent = {
            Icon(
                Icons.AutoMirrored.Rounded.OpenInNew,
                contentDescription = null,
                modifier = Modifier.clickable { onOpenUrl(url) },
            )
        },
        colors = cardRowColors,
    ) { Text(title) }
}

/** Dialog showing the full embedded license (scrollable and available offline). */
@Composable
private fun LicenseDialog(
    title: String,
    text: String,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Text(
                text = text,
                style = VectorMono,
                modifier = Modifier.verticalScroll(rememberScrollState()),
            )
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.about_license_close))
            }
        },
    )
}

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
