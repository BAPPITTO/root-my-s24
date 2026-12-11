package cn.nanoturtle.rootmys9280.manager.ui.screens.wiki

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Checklist
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import cn.nanoturtle.rootmys9280.manager.R

/**
 * Required guide: how temporary root works, how reboot restores the device, and mistakes that
 * could brick it.
 *
 * The same content has two entry points: shown once during first-launch onboarding and available
 * anytime from the About page. The body is therefore split into [WikiContent] (content only,
 * embeddable in any container), while [WikiScreen] adds a page shell with a Back button.
 */
@Composable
fun WikiScreen(onNavigateBack: () -> Unit) {
    // As with detail pages such as Donate, create a Scaffold and use its innerPadding; otherwise,
    // edge-to-edge layout lets the status bar cover the title and the three-button navigation
    // bar cover the final content.
    Scaffold(
        topBar = {
            CenterAlignedTopAppBar(
                title = { Text(stringResource(R.string.wiki_screen_title)) },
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
            // The title is already in the TopAppBar, so do not repeat it in the body.
            item { WikiContent(showHeader = false) }
        }
    }
}

/** Guide content without the page shell, shared by onboarding and the standalone page. */
@Composable
fun WikiContent(modifier: Modifier = Modifier, showHeader: Boolean = true) {
    Column(modifier = modifier.fillMaxWidth()) {
        if (showHeader) {
            cn.nanoturtle.rootmys9280.manager.ui.components.BannerHeader(
                title = stringResource(R.string.wiki_screen_title),
                subtitle = stringResource(R.string.wiki_subtitle),
                modifier = Modifier.padding(top = 8.dp),
            )
        }

        // 1. Temporary root is not the same as unlocking the bootloader—the most common
        // misunderstanding, so put it first.
        WikiCard(
            icon = Icons.Rounded.LockOpen,
            title = stringResource(R.string.wiki_temp_title),
            body = stringResource(R.string.wiki_temp_body),
            container = MaterialTheme.colorScheme.primaryContainer,
            onContainer = MaterialTheme.colorScheme.onPrimaryContainer,
        )

        Spacer(Modifier.height(8.dp))

        // 2. Reboot restores the device, making this reversible.
        WikiCard(
            icon = Icons.Rounded.RestartAlt,
            title = stringResource(R.string.wiki_reboot_title),
            body = stringResource(R.string.wiki_reboot_body),
            container = MaterialTheme.colorScheme.surfaceContainer,
            onContainer = MaterialTheme.colorScheme.onSurface,
        )

        Spacer(Modifier.height(8.dp))

        // 3. Warning: permanently installing KSU into the system can brick the device on reboot.
        WikiCard(
            icon = Icons.Rounded.Warning,
            title = stringResource(R.string.wiki_warn_title),
            body = stringResource(R.string.wiki_warn_body),
            container = MaterialTheme.colorScheme.errorContainer,
            onContainer = MaterialTheme.colorScheme.onErrorContainer,
        )

        Spacer(Modifier.height(8.dp))

        // 4. Usage steps.
        WikiCard(
            icon = Icons.Rounded.Checklist,
            title = stringResource(R.string.wiki_steps_title),
            body = stringResource(R.string.wiki_steps_body),
            container = MaterialTheme.colorScheme.surfaceContainer,
            onContainer = MaterialTheme.colorScheme.onSurface,
        )

        Spacer(Modifier.height(12.dp))

        Text(
            text = stringResource(R.string.wiki_footer),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 4.dp, vertical = 8.dp),
        )
    }
}

/** One guide section: icon + title + body, all in one rounded container. */
@Composable
private fun WikiCard(
    icon: ImageVector,
    title: String,
    body: String,
    container: androidx.compose.ui.graphics.Color,
    onContainer: androidx.compose.ui.graphics.Color,
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = container,
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(icon, contentDescription = null, tint = onContainer, modifier = Modifier.size(20.dp))
                Spacer(Modifier.size(8.dp))
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    color = onContainer,
                    fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold,
                )
            }
            Text(
                text = body,
                style = MaterialTheme.typography.bodyMedium,
                color = onContainer,
            )
        }
    }
}
