package cn.nanoturtle.rootmys9280.manager.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Campaign
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Error
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import cn.nanoturtle.rootmys9280.manager.R
import cn.nanoturtle.rootmys9280.manager.rootmy.Announcer

/**
 * Announcement card.
 *
 * Only three responsibilities: show announcement text, open http/https links, and execute
 * allowlisted actions. **Never accept arbitrary server-provided behavior**; see the constraints
 * at the top of [Announcer].
 */
@Composable
fun AnnouncerCard(
    items: List<Announcer.Item>,
    onOpenItem: (Announcer.Item) -> Unit,
    /** Pass null to omit the dismiss button (e.g. all announcements must remain visible on the detail page). */
    onDismiss: ((Announcer.Item) -> Unit)? = null,
    onOpenLink: (String) -> Unit,
    onAction: (Announcer.Item) -> Unit,
    modifier: Modifier = Modifier,
    maxVisible: Int = 2,
    onOpenAll: (() -> Unit)? = null,
) {
    // Do not return early when there are no new items but the caller requests a "View all" entry;
    // otherwise, dismissing every announcement would also hide the entry and make them impossible
    // to find again.
    if (items.isEmpty() && onOpenAll == null) return

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 16.dp, top = 16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (onOpenAll != null) {
            // Show "View all" only when some entries are truncated; otherwise it would show the same items.
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(R.string.announce_section_title),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.weight(1f))
                TextButton(onClick = onOpenAll) {
                    Text(stringResource(R.string.announce_view_all))
                }
            }
        }
        items.take(maxVisible).forEach { item ->
            val (icon, container, content) = styleOf(item.level)
            Card(
                // The whole card is clickable: announcements persist on the home page and open
                // the detail page when tapped. There is no dismiss action here; dismissing would
                // also hide the entry, making them impossible to find again.
                modifier = Modifier.fillMaxWidth().clickable { onOpenItem(item) },
                shape = MaterialTheme.shapes.medium,
                colors = CardDefaults.cardColors(containerColor = container),
            ) {
                Row(
                    modifier = Modifier.padding(start = 14.dp, top = 12.dp, end = 6.dp, bottom = 8.dp),
                    verticalAlignment = Alignment.Top,
                ) {
                    Icon(imageVector = icon, contentDescription = null, tint = content, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.size(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = item.title.replace(Regex("[\\p{Han}]"), ""),
                            style = MaterialTheme.typography.titleSmall,
                            color = content,
                        )
                        if (item.body.isNotBlank()) {
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = item.body.replace(Regex("[\\p{Han}]"), ""),
                                style = MaterialTheme.typography.bodySmall,
                                color = content,
                                // Clamp long announcements to 6 lines; the home page is an entry
                                // point, not a reader.
                                maxLines = 6,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        val hasLink = item.link != null
                        val hasAction = item.action != Announcer.Action.NONE &&
                            !(item.action == Announcer.Action.DISMISS)
                        if (hasLink || hasAction) {
                            Spacer(Modifier.height(2.dp))
                            Row {
                                if (hasLink) {
                                    TextButton(onClick = { onOpenLink(item.link!!) }) {
                                        Text(item.linkText.replace(Regex("[\\p{Han}]"), ""))
                                    }
                                }
                                if (hasAction) {
                                    TextButton(onClick = { onAction(item) }) {
                                        Text(item.actionText)
                                    }
                                }
                            }
                        }
                    }
                    // Dismiss only this home-page item; the entry remains visible because the
                    // Home section depends on whether the server has any announcements.
                    if (onDismiss != null) {
                        IconButton(onClick = { onDismiss(item) }) {
                            Icon(Icons.Rounded.Close, contentDescription = null, tint = content)
                        }
                    }
                }
            }
        }
    }
}

/** Map level to icon/background/foreground colors. Keep it subtle; announcements should not
 * distract from the home page. */
private fun styleOf(level: Announcer.Level): Triple<ImageVector, Color, Color> = when (level) {
    Announcer.Level.WARN -> Triple(
        Icons.Rounded.Error,
        Color(0xFFFFF3E0),
        Color(0xFF8A4B00),
    )
    Announcer.Level.CRITICAL -> Triple(
        Icons.Rounded.Error,
        Color(0xFFFFEBEE),
        Color(0xFF9B1C1C),
    )
    Announcer.Level.UPDATE -> Triple(
        Icons.Rounded.SystemUpdate,
        Color(0xFFE8F0FE),
        Color(0xFF1B3A6B),
    )
    Announcer.Level.INFO -> Triple(
        Icons.Rounded.Info,
        Color(0xFFF1F3F6),
        Color(0xFF33383D),
    )
}
