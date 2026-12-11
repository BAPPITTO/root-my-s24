package cn.nanoturtle.rootmys9280.manager.ui.screens.announce

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import cn.nanoturtle.rootmys9280.manager.R
import cn.nanoturtle.rootmys9280.manager.rootmy.Announcer
import cn.nanoturtle.rootmys9280.manager.ui.components.AnnouncerCard
import androidx.compose.material3.TextButton
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Announcement list page: the home page shows only the first two plus a "View all" entry;
 * open this page to see every announcement.
 *
 * Data and security constraints are handled by [Announcer] (only http/https links are allowed,
 * actions use an allowlist, and fetch failures are treated as no announcements).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AnnouncementsScreen(onNavigateBack: () -> Unit) {
    val context = LocalContext.current
    var items by remember { mutableStateOf<List<Announcer.Item>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    val scope = rememberCoroutineScope()

    // Show **all** announcements on this page, including ones dismissed on the home page.
    // This is an archive, not an unread list, so no announcement disappears permanently after
    // an accidental dismissal.
    LaunchedEffect(Unit) {
        items = withContext(Dispatchers.IO) { Announcer.feed(context).all }
        loading = false
    }

    Scaffold(
        topBar = {
            CenterAlignedTopAppBar(
                title = { Text(stringResource(R.string.announce_screen_title)) },
                actions = {
                    // Restore entry: dismissing announcements one by one on the home page is
                    // local only, so provide a way to restore them (clear local dismissal records).
                    TextButton(
                        onClick = {
                            Announcer.clearDismissed(context)
                            loading = true
                            scope.launch {
                                items = withContext(Dispatchers.IO) { Announcer.feed(context).all }
                                loading = false
                            }
                        },
                    ) { Text(stringResource(R.string.announce_restore)) }
                },
                navigationIcon = {
                    IconButton(onClick = onNavigateBack) {
                        Icon(
                            Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = stringResource(R.string.announce_back),
                        )
                    }
                },
            )
        },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState()),
        ) {
            when {
                loading -> {
                    Spacer(Modifier.height(48.dp))
                    CircularProgressIndicator(modifier = Modifier.align(Alignment.CenterHorizontally))
                }

                items.isEmpty() -> {
                    Spacer(Modifier.height(48.dp))
                    Text(
                        text = stringResource(R.string.announce_empty),
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 24.dp),
                    )
                }

                else -> AnnouncerCard(
                    items = items,
                    maxVisible = items.size,
                    onOpenItem = { /* Already on the detail page. */ },
                    // The detail page is an archive: do not offer dismissal, or dismissed items
                    // would disappear from this page.
                    onDismiss = null,
                    onOpenLink = { url ->
                        runCatching {
                            context.startActivity(
                                android.content.Intent(
                                    android.content.Intent.ACTION_VIEW,
                                    android.net.Uri.parse(url),
                                )
                            )
                        }
                    },
                    // Only executable actions are kept on the detail page (the allowlist blocks
                    // unknown actions).
                    onAction = { /* No-op: actions are not consumed on this page. */ },
                )
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}
