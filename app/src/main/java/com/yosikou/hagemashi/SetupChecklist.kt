package com.yosikou.hagemashi

import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.HealthConnectFeatures
import androidx.health.connect.client.PermissionController
import androidx.health.connect.client.permission.HealthPermission
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

// Health Connect grants are never restored with a backup: Android removes them on uninstall and only the person can grant them again.
internal data class HealthAccess(val checking: Boolean = true, val available: Boolean = false, val readGranted: Boolean = false,
    val backgroundSupported: Boolean = false, val backgroundGranted: Boolean = false) {
    // Automatic encouragement reads without the app on screen, which needs the separate background grant.
    val backgroundMissing: Boolean get() = !checking && available && backgroundSupported && !backgroundGranted
}

internal fun healthAccessOf(granted: Set<String>, backgroundSupported: Boolean): HealthAccess = HealthAccess(checking = false, available = true,
    readGranted = granted.containsAll(healthReadPermissions.values), backgroundSupported = backgroundSupported,
    backgroundGranted = backgroundSupported && HealthPermission.PERMISSION_READ_HEALTH_DATA_IN_BACKGROUND in granted)

// The read grants, plus the background grant when automatic encouragement is on and the device offers it.
internal fun healthRequest(access: HealthAccess, includeBackground: Boolean): Set<String> = healthReadPermissions.values.toSet() +
    if (includeBackground && access.backgroundSupported) setOf(HealthPermission.PERMISSION_READ_HEALTH_DATA_IN_BACKGROUND) else emptySet()

private suspend fun readHealthAccess(context: Context): HealthAccess = withContext(Dispatchers.IO) { runCatching {
    if (Build.VERSION.SDK_INT < 28 || HealthConnectClient.getSdkStatus(context) != HealthConnectClient.SDK_AVAILABLE) HealthAccess(checking = false)
    else {
        val client = HealthConnectClient.getOrCreate(context)
        val supported = client.features.getFeatureStatus(HealthConnectFeatures.FEATURE_READ_HEALTH_DATA_IN_BACKGROUND) == HealthConnectFeatures.FEATURE_STATUS_AVAILABLE
        healthAccessOf(client.permissionController.getGrantedPermissions(), supported)
    }
}.getOrDefault(HealthAccess(checking = false)) }

internal class HealthAccessState(val access: HealthAccess, val request: (Set<String>) -> Unit)

// Re-reads the grants whenever the screen comes back, for example from the Health Connect or notification settings.
@Composable internal fun rememberHealthAccess(): HealthAccessState {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    var refresh by remember { mutableIntStateOf(0) }
    var access by remember { mutableStateOf(HealthAccess()) }
    val launcher = rememberLauncherForActivityResult(PermissionController.createRequestPermissionResultContract()) { refresh++ }
    DisposableEffect(owner) {
        val observer = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_RESUME) refresh++ }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer) }
    }
    LaunchedEffect(refresh) { access = readHealthAccess(context) }
    return HealthAccessState(access) { permissions -> runCatching { launcher.launch(permissions) }.onFailure { refresh++ } }
}

internal enum class ChecklistMode { RESTORE, TROUBLESHOOT }

// One list for the restore screen and for troubleshooting, so both show the same steps.
@Composable internal fun SetupChecklist(cfg: AppSettings, connection: ConnectionUi, health: HealthAccessState, mode: ChecklistMode, enabled: Boolean, open: (String) -> Unit) {
    val context = LocalContext.current
    val access = health.access
    val notificationSettings = {
        runCatching { context.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)) }
            .onFailure { open("notice") }
        Unit
    }
    if (mode == ChecklistMode.TROUBLESHOOT) {
        ChecklistRow(R.string.setup_item_automatic, cfg.automaticGeneration, R.string.setup_status_on, R.string.setup_status_off, enabled) { open("notice") }
        ChecklistRow(R.string.setup_item_slots, cfg.morning.enabled || cfg.evening.enabled, R.string.setup_status_on, R.string.setup_status_off, enabled) { open("notice") }
        ChecklistRow(R.string.setup_item_consent, hasDataConsent(cfg), R.string.setup_status_done, R.string.setup_status_todo, enabled) { open("consent") }
    }
    ChecklistRow(R.string.setup_item_ai, aiReady(connection, cfg), R.string.setup_status_done, R.string.setup_status_todo, enabled) {
        open(if (cfg.provider == AiProvider.CHATGPT || !API_PROVIDERS_ENABLED) "connection" else "ai-provider")
    }
    ChecklistRow(R.string.setup_item_model, activeModel(cfg) != null && !aiModelUnavailable(connection, cfg), R.string.setup_status_done, R.string.setup_status_todo, enabled) { open("agent") }
    ChecklistRow(R.string.setup_item_goal, cfg.goal != null, R.string.setup_status_done, R.string.setup_status_todo, enabled) { open("goal") }
    if (access.checking) {
        ChecklistStatus(R.string.setup_item_health, R.string.setup_status_checking, null)
        ChecklistStatus(R.string.setup_item_background, R.string.setup_status_checking, null)
    } else if (!access.available) {
        ChecklistStatus(R.string.setup_item_health, R.string.setup_status_unsupported, null)
    } else {
        ChecklistRow(R.string.setup_item_health, access.readGranted, R.string.setup_status_granted, R.string.setup_status_missing, enabled, R.string.setup_action_allow) {
            health.request(healthRequest(access, cfg.automaticGeneration || mode == ChecklistMode.RESTORE))
        }
        if (!access.backgroundSupported) ChecklistStatus(R.string.setup_item_background, R.string.setup_status_unsupported, null)
        else ChecklistRow(R.string.setup_item_background, access.backgroundGranted, R.string.setup_status_granted, R.string.setup_status_missing, enabled, R.string.setup_action_allow) {
            // Health Connect only offers the background grant to an app that may already read something.
            health.request(if (access.readGranted) setOf(HealthPermission.PERMISSION_READ_HEALTH_DATA_IN_BACKGROUND) else healthRequest(access, true))
        }
    }
    ChecklistRow(R.string.setup_item_notifications, AnswerNotifications(context).allowed(), R.string.setup_status_granted, R.string.setup_status_missing, enabled, R.string.setup_action_allow, notificationSettings)
}

@Composable private fun ChecklistRow(label: Int, ok: Boolean, okText: Int, todoText: Int, enabled: Boolean, action: Int = R.string.setup_action_open, onClick: () -> Unit) =
    ChecklistStatus(label, if (ok) okText else todoText, if (ok) null else ({ OutlinedButton(onClick = onClick, enabled = enabled) { Text(stringResource(action)) } }), ok)

@Composable private fun ChecklistStatus(label: Int, status: Int, button: (@Composable () -> Unit)?, ok: Boolean = false) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(Modifier.weight(1f)) {
            Text(stringResource(label), style = MaterialTheme.typography.bodyLarge)
            Text(stringResource(status), style = MaterialTheme.typography.bodyMedium,
                color = if (ok) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
        }
        button?.invoke()
    }
}

@Composable internal fun TroubleshootingScreen(app: AppViewModel, cfg: AppSettings, connection: ConnectionViewModel, open: (String) -> Unit, back: () -> Unit) {
    val health = rememberHealthAccess()
    Page(R.string.troubleshoot_title, back) {
        Text(stringResource(R.string.troubleshoot_intro))
        SectionCard {
            Text(stringResource(R.string.setup_check_title), style = MaterialTheme.typography.titleMedium)
            SetupChecklist(cfg, connection.ui, health, ChecklistMode.TROUBLESHOOT, !app.saving, open)
        }
        SectionCard {
            Text(stringResource(R.string.troubleshoot_more_title), style = MaterialTheme.typography.titleMedium)
            Text(stringResource(R.string.troubleshoot_battery), style = MaterialTheme.typography.bodyMedium)
        }
    }
}
