package me.kavishdevar.librepods.presentation.components

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import me.kavishdevar.librepods.R
import me.kavishdevar.librepods.notifications.AnnouncementAppFilter
import me.kavishdevar.librepods.notifications.AnnouncementAppFilter.Mode
import java.text.Collator

@Composable
internal fun announcementAppSummary(filter: AnnouncementAppFilter): String = when (filter.mode) {
    Mode.ALL -> stringResource(R.string.announcement_apps_all)
    Mode.ALLOWLIST -> if (filter.selection.isEmpty()) {
        stringResource(R.string.announcement_apps_none_allowed)
    } else {
        stringResource(R.string.announcement_apps_allowed_count, filter.selection.size)
    }
    Mode.BLOCKLIST -> stringResource(R.string.announcement_apps_blocked_count, filter.selection.size)
}

private data class App(val packageName: String, val label: String)

private fun loadApps(context: Context, initial: AnnouncementAppFilter): List<App> {
    val pm = context.packageManager
    val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
    val apps = pm.queryIntentActivities(intent, PackageManager.ResolveInfoFlags.of(0))
        .map { it.activityInfo.applicationInfo }
        .filter { it.packageName != context.packageName }
        .distinctBy { it.packageName }
        .associateTo(mutableMapOf()) { it.packageName to it.loadLabel(pm).toString() }
    // Keep a saved entry removable even if its launcher activity is no longer visible.
    for (name in initial.allowedPackages + initial.blockedPackages) {
        apps.putIfAbsent(name, name)
    }
    val collator = Collator.getInstance()
    return apps.map { App(it.key, it.value) }.sortedWith { a, b -> collator.compare(a.label, b.label) }
}

@Composable
internal fun AnnouncementAppDialog(
    initial: AnnouncementAppFilter,
    onSave: (AnnouncementAppFilter) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    var filter by remember { mutableStateOf(initial) }
    var search by remember { mutableStateOf("") }
    val apps by produceState<Result<List<App>>?>(null, context) {
        value = withContext(Dispatchers.IO) { runCatching { loadApps(context, initial) } }
    }
    // Only pin previously saved entries. Moving rows while checking them makes multi-select difficult.
    val matches = remember(apps, search, filter.mode) {
        val selected = initial.copy(mode = filter.mode).selection
        val query = search.trim()
        apps?.getOrNull().orEmpty().filter {
            it.label.contains(query, ignoreCase = true) || it.packageName.contains(query, ignoreCase = true)
        }.sortedByDescending { it.packageName in selected }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.announcement_apps)) },
        text = {
            LazyColumn(Modifier.fillMaxWidth().heightIn(max = 480.dp)) {
                item {
                    Column(Modifier.selectableGroup()) {
                        for (mode in Mode.entries) {
                            val selected = filter.mode == mode
                            Row(
                                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                                    .selectable(selected, role = Role.RadioButton) {
                                        filter = filter.copy(mode = mode)
                                    },
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                RadioButton(selected, onClick = null)
                                Text(
                                    stringResource(when (mode) {
                                        Mode.ALL -> R.string.announcement_apps_all
                                        Mode.ALLOWLIST -> R.string.announcement_apps_allow
                                        Mode.BLOCKLIST -> R.string.announcement_apps_block
                                    }),
                                    modifier = Modifier.padding(start = 12.dp)
                                )
                            }
                        }
                    }
                }
                if (filter.mode != Mode.ALL) {
                    item {
                        Text(
                            announcementAppSummary(filter),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                        OutlinedTextField(
                            value = search,
                            onValueChange = { search = it },
                            modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                            singleLine = true,
                            label = { Text(stringResource(R.string.announcement_apps_search)) }
                        )
                    }
                    when {
                        apps == null -> item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
                        apps?.isFailure == true -> item { Text(stringResource(R.string.announcement_apps_unavailable)) }
                        matches.isEmpty() -> item { Text(stringResource(R.string.announcement_apps_empty)) }
                    }
                    items(matches, key = { it.packageName }) { app ->
                        val checked = app.packageName in filter.selection
                        Row(
                            modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)
                                .toggleable(checked, role = Role.Checkbox) { filter = filter.toggle(app.packageName) },
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Checkbox(checked = checked, onCheckedChange = null)
                            Column(Modifier.padding(start = 12.dp)) {
                                Text(app.label, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(
                                    app.packageName,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onSave(filter); onDismiss() }) {
                Text(stringResource(android.R.string.ok))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(android.R.string.cancel)) }
        }
    )
}
