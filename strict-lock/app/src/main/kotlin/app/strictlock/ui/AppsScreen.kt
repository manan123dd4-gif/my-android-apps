package app.strictlock.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import app.strictlock.AppItem
import app.strictlock.InstalledApps
import app.strictlock.hub
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
fun AppsScreen(onDone: () -> Unit) {
    val context = LocalContext.current
    val hub = context.hub
    val apps by produceState<List<AppItem>?>(null) {
        hub.deviceRoles(refresh = true)
        value = withContext(Dispatchers.Default) { InstalledApps.all(context) }
    }
    var chosen by remember { mutableStateOf(hub.allowedApps.chosen()) }
    var search by rememberSaveable { mutableStateOf("") }

    Column(Modifier.fillMaxSize().safeDrawingPadding().padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Allowed apps", style = MaterialTheme.typography.headlineMedium)
        Text(
            "Each change is saved at once. Settings and the uninstaller stay blocked, so they are not listed.",
            style = MaterialTheme.typography.bodyMedium,
        )
        OutlinedTextField(search, { search = it }, Modifier.fillMaxWidth(), label = { Text("Search") }, singleLine = true)
        val shown = apps?.filter { it.label.contains(search.trim(), ignoreCase = true) }
        if (shown == null) {
            Text("Loading your apps", Modifier.weight(1f))
        } else {
            LazyColumn(Modifier.weight(1f)) {
                items(shown, key = { it.pkg }) { app ->
                    AppRow(app, checked = app.fixed || app.pkg in chosen) { on ->
                        hub.allowedApps.set(app.pkg, on)
                        chosen = hub.allowedApps.chosen()
                    }
                }
            }
        }
        Button(onClick = onDone, modifier = Modifier.fillMaxWidth()) { Text("Done") }
    }
}

@Composable
private fun AppRow(app: AppItem, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth()
            .toggleable(value = checked, enabled = !app.fixed, role = Role.Checkbox, onValueChange = onChange)
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Image(app.icon, contentDescription = null, Modifier.size(40.dp))
        Column(Modifier.weight(1f)) {
            Text(app.label, style = MaterialTheme.typography.bodyLarge)
            if (app.fixed) Text("Always allowed", style = MaterialTheme.typography.bodySmall)
            if (app.risky) {
                Text(
                    "Can uninstall StrictLock during a lock",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }
        }
        Checkbox(checked = checked, onCheckedChange = null, enabled = !app.fixed)
    }
}
