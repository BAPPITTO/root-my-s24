package cn.nanoturtle.rootmys9280.manager.ui.screens.onboarding

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CloudUpload
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import cn.nanoturtle.rootmys9280.manager.R
import cn.nanoturtle.rootmys9280.manager.rootmy.LogSharing
import cn.nanoturtle.rootmys9280.manager.rootmy.OnboardingPrefs
import cn.nanoturtle.rootmys9280.manager.ui.screens.wiki.WikiContent

/**
 * First-launch onboarding: required guide -> notification permission -> run-log sharing preference.
 *
 * Appears only on the first app launch ([OnboardingPrefs.isDone] is false); once all three steps
 * are complete, persist the flag and do not show it again.
 * Each setting can be changed elsewhere: reread the guide from About, change log sharing under
 * Settings -> Privacy, and manage notification permission in system settings. Onboarding ensures
 * these are seen once, without creating choices that can only be made here.
 */
@Composable
fun OnboardingScreen(onFinished: () -> Unit) {
    val context = LocalContext.current
    var step by remember { mutableIntStateOf(0) }
    var logSharing by remember { mutableStateOf(OnboardingPrefs.logSharing(context)) }

    // Android 13 and lower have no runtime notification permission; if already granted, do not
    // ask again. Skip this page in either case.
    val needsNotification =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
                PackageManager.PERMISSION_GRANTED

    val notificationLauncher =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { _ ->
            OnboardingPrefs.markNotificationAsked(context)
            step = 2
        }

    Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        // Onboarding is rendered outside NavigationSuiteScaffold, so it must handle system bars:
        // the app is edge-to-edge, and the three-button navigation bar can cover the bottom button,
        // consuming taps (with gesture navigation, the gesture bar also visually overlaps it).
        Box(
            Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing)
        ) {
            when (step) {
                // Step 1: required guide. Continue only after the user reads it, so they understand
                // the nature of temporary root before installing an LKM.
                0 -> {
                    Column(Modifier.fillMaxSize()) {
                        Column(
                            modifier =
                                Modifier.weight(1f).verticalScroll(rememberScrollState())
                                    .padding(horizontal = 16.dp),
                        ) {
                            WikiContent()
                            Spacer(Modifier.height(16.dp))
                        }
                        OnboardingFooter(
                            primary = stringResource(R.string.onboarding_wiki_agree),
                            onPrimary = {
                                OnboardingPrefs.markWikiAccepted(context)
                                step = if (needsNotification) 1 else 2
                            },
                        )
                    }
                }
                // Step 2: notification permission. The screen turns off automatically during root,
                // so notifications are the only way to report the result.
                1 -> {
                    OnboardingPage(
                        icon = { Icon(Icons.Rounded.Notifications, contentDescription = null) },
                        title = stringResource(R.string.onboarding_notif_title),
                        body = stringResource(R.string.onboarding_notif_body),
                        footer = {
                            Column(Modifier.fillMaxWidth()) {
                                Button(
                                    onClick = {
                                        OnboardingPrefs.markNotificationAsked(context)
                                        notificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                    },
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Text(stringResource(R.string.onboarding_notif_grant))
                                }
                                Spacer(Modifier.height(4.dp))
                                TextButton(
                                    onClick = {
                                        OnboardingPrefs.markNotificationAsked(context)
                                        step = 2
                                    },
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Text(stringResource(R.string.onboarding_notif_skip))
                                }
                            }
                        },
                    )
                }
                // Step 3: log-sharing preference. Default to "Ask every time"; uploads are automatic
                // only if the user explicitly chooses "Always".
                else -> {
                    OnboardingPage(
                        icon = { Icon(Icons.Rounded.CloudUpload, contentDescription = null) },
                        title = stringResource(R.string.onboarding_log_title),
                        body = stringResource(R.string.onboarding_log_body),
                        footer = {
                            Column(Modifier.fillMaxWidth()) {
                                Button(
                                    onClick = {
                                        OnboardingPrefs.setLogSharing(context, logSharing)
                                        OnboardingPrefs.markDone(context)
                                        onFinished()
                                    },
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Text(stringResource(R.string.onboarding_finish))
                                }
                            }
                        },
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            LogSharing.entries.forEach { mode ->
                                LogSharingRow(
                                    mode = mode,
                                    selected = logSharing == mode,
                                    onSelect = { logSharing = mode },
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/** Shared page skeleton: icon + title + body + bottom button area (body can be custom content). */
@Composable
private fun OnboardingPage(
    icon: @Composable () -> Unit,
    title: String,
    body: String,
    footer: @Composable () -> Unit,
    content: (@Composable () -> Unit)? = null,
) {
    Column(Modifier.fillMaxSize()) {
        Column(
            modifier =
                Modifier.weight(1f).verticalScroll(rememberScrollState())
                    .padding(horizontal = 24.dp, vertical = 32.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Surface(
                shape = androidx.compose.foundation.shape.CircleShape,
                color = MaterialTheme.colorScheme.primaryContainer,
            ) {
                Box(Modifier.padding(16.dp)) {
                    androidx.compose.runtime.CompositionLocalProvider(
                        androidx.compose.material3.LocalContentColor provides
                            MaterialTheme.colorScheme.onPrimaryContainer
                    ) { icon() }
                }
            }
            Text(
                text = title,
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.SemiBold,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            )
            Text(
                text = body,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            )
            if (content != null) {
                Spacer(Modifier.height(4.dp))
                content()
            }
        }
        OnboardingFooter { footer() }
    }
}

/** Fixed bottom button area: stays at the bottom of the screen regardless of body length. */
@Composable
private fun OnboardingFooter(
    primary: String? = null,
    onPrimary: (() -> Unit)? = null,
    content: (@Composable () -> Unit)? = null,
) {
    Surface(color = MaterialTheme.colorScheme.surfaceContainer) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 16.dp)) {
            if (content != null) {
                content()
            } else if (primary != null && onPrimary != null) {
                Button(onClick = onPrimary, modifier = Modifier.fillMaxWidth()) { Text(primary) }
            }
        }
    }
}

/** One log-sharing radio option: title + description + radio button. */
@Composable
private fun LogSharingRow(
    mode: LogSharing,
    selected: Boolean,
    onSelect: () -> Unit,
) {
    Surface(
        modifier = Modifier.fillMaxWidth().selectable(selected = selected, onClick = onSelect),
        shape = MaterialTheme.shapes.medium,
        color =
            if (selected) MaterialTheme.colorScheme.primaryContainer
            else MaterialTheme.colorScheme.surfaceContainer,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            RadioButton(selected = selected, onClick = null)
            Spacer(Modifier.padding(4.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    text = stringResource(logSharingLabel(mode)),
                    style = MaterialTheme.typography.bodyLarge,
                )
                Text(
                    text = stringResource(logSharingDescription(mode)),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

/** String resource ID for an option title (shared by onboarding and Settings to keep wording consistent). */
fun logSharingLabel(mode: LogSharing): Int =
    when (mode) {
        LogSharing.ALWAYS -> R.string.log_sharing_always
        LogSharing.MANUAL -> R.string.log_sharing_manual
        LogSharing.NEVER -> R.string.log_sharing_never
    }

/** String resource ID for an option description. */
fun logSharingDescription(mode: LogSharing): Int =
    when (mode) {
        LogSharing.ALWAYS -> R.string.log_sharing_always_desc
        LogSharing.MANUAL -> R.string.log_sharing_manual_desc
        LogSharing.NEVER -> R.string.log_sharing_never_desc
    }
