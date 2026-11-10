package com.android_explorer.ui.drive

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.android_explorer.data.VolumeStat
import com.android_explorer.data.drive.DriveAuth
import com.android_explorer.data.drive.DriveRepository
import com.android_explorer.ui.components.PlaceRow
import com.android_explorer.util.Formatting
import com.google.android.gms.auth.api.identity.Identity
import kotlinx.coroutines.launch

private fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

/**
 * Returns a lambda that runs the interactive Drive authorization: it asks the Authorization API for
 * the Drive scope, launches the consent UI if required, and on success records the connected account.
 * Once consent is granted, subsequent token fetches (in [DriveRepository]/[DriveAuth]) are silent.
 */
@Composable
fun rememberDriveConnector(): () -> Unit {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val launcher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartIntentSenderForResult(),
    ) { res ->
        val data = res.data
        if (res.resultCode == Activity.RESULT_OK && data != null) {
            runCatching { DriveAuth.resultFromIntent(context, data) }
            scope.launch { DriveAuth.setConnected(DriveRepository().accountEmail(context) ?: "Google Drive") }
        }
    }
    return connect@{
        val activity = context.findActivity() ?: return@connect
        Identity.getAuthorizationClient(activity)
            .authorize(DriveAuth.authorizationRequest())
            .addOnSuccessListener { result ->
                val pending = result.pendingIntent
                if (result.hasResolution() && pending != null) {
                    launcher.launch(IntentSenderRequest.Builder(pending.intentSender).build())
                } else {
                    scope.launch { DriveAuth.setConnected(DriveRepository().accountEmail(context) ?: "Google Drive") }
                }
            }
            .addOnFailureListener { /* user can retry; a transient failure is non-fatal */ }
    }
}

/**
 * Home's Google Drive row, one line in Places. Four states:
 * - **Unsupported** (uncertified Google Play services): disabled, with the reason underneath — the
 *   Authorization API can't run, so sign-in is not offered.
 * - **Disconnected**: tapping connects.
 * - **Connected**: tapping browses Drive; the quota sits on the right, Disconnect in the ⋮ menu.
 * - **Failed** (token revoked/expired): tapping reconnects, so a dead session is never a dead end.
 */
@Composable
fun DrivePlaceRow(onOpenDrive: () -> Unit, modifier: Modifier = Modifier) {
    val account by DriveAuth.account.collectAsStateWithLifecycle()
    val connect = rememberDriveConnector()
    val context = LocalContext.current
    // Certification is a property of the device/GMS install, so probe once per composition.
    val supported = remember { DriveAuth.isSupported(context) }
    val accent = MaterialTheme.colorScheme.primary

    when {
        !supported -> PlaceRow(
            title = "Google Drive",
            subtitle = "Needs certified Google Play services",
            leading = { DriveIcon(Icons.Rounded.CloudOff, MaterialTheme.colorScheme.onSurfaceVariant) },
            enabled = false,
            modifier = modifier,
        )
        account == null -> PlaceRow(
            title = "Connect Google Drive",
            subtitle = "Browse and upload to your Drive",
            leading = { DriveIcon(Icons.Rounded.Cloud, accent) },
            onClick = connect,
            modifier = modifier,
        )
        else -> {
            // Tri-state: null quota + !failed = still loading; quota set = OK; failed = the fetch
            // completed but errored.
            var quota by remember { mutableStateOf<VolumeStat?>(null) }
            var failed by remember { mutableStateOf(false) }
            var menu by remember { mutableStateOf(false) }
            LaunchedEffect(account) {
                quota = null
                failed = false
                val q = runCatching { DriveRepository().storageQuota(context) }.getOrNull()
                if (q != null) quota = q else failed = true
            }
            // Reconnect clears the session (null→email) then relaunches sign-in, so the quota
            // LaunchedEffect re-runs on success even if the same account returns.
            val reconnect = { DriveAuth.disconnect(); connect() }
            val q = quota
            PlaceRow(
                title = "Google Drive",
                subtitle = if (failed) "Access expired — tap to reconnect" else account,
                meta = when {
                    q != null -> "${Formatting.bytes(q.usedBytes)} / ${Formatting.bytes(q.totalBytes)}"
                    failed -> null
                    else -> "…"
                },
                leading = {
                    DriveIcon(
                        if (failed) Icons.Rounded.CloudOff else Icons.Rounded.Cloud,
                        if (failed) MaterialTheme.colorScheme.error else accent,
                    )
                },
                onClick = if (failed) reconnect else onOpenDrive,
                modifier = modifier,
            ) {
                Box {
                    IconButton(onClick = { menu = true }) {
                        Icon(Icons.Rounded.MoreVert, contentDescription = "Drive options")
                    }
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        if (failed) {
                            DropdownMenuItem(text = { Text("Reconnect") }, onClick = { menu = false; reconnect() })
                        }
                        DropdownMenuItem(text = { Text("Disconnect") }, onClick = { menu = false; DriveAuth.disconnect() })
                    }
                }
            }
        }
    }
}

@Composable
private fun DriveIcon(icon: androidx.compose.ui.graphics.vector.ImageVector, tint: androidx.compose.ui.graphics.Color) {
    Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(24.dp))
}
