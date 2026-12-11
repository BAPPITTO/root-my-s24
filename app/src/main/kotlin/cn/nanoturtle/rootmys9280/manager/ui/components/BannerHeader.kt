package cn.nanoturtle.rootmys9280.manager.ui.components

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cn.nanoturtle.rootmys9280.manager.di.ServiceLocator
import cn.nanoturtle.rootmys9280.ui.ambience.AmbienceKind
import cn.nanoturtle.rootmys9280.ui.ambience.AmbientHeader

/**
 * Animated banner at the top of the page (matching Vector ambience):
 * large title + subtitle over the currently selected animated background (maze/circuit/matrix/snowflakes).
 */
@Composable
fun BannerHeader(
    title: String,
    subtitle: String,
    modifier: Modifier = Modifier,
) {
    val ambienceKey by ServiceLocator.settings.headerAmbience.collectAsStateWithLifecycle()

    AmbientHeader(
        kind = AmbienceKind.from(ambienceKey),
        tint = MaterialTheme.colorScheme.primary,
        settings = VectorAmbienceSettings,
        modifier = modifier,
    ) {
        Column(Modifier.padding(vertical = 20.dp, horizontal = 4.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold,
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
