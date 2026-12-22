package app.strictlock.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.strictlock.AppItem
import app.strictlock.InstalledApps
import app.strictlock.Readiness
import app.strictlock.Texts
import app.strictlock.core.LockView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private val EXTEND_MINUTES = listOf(5, 15, 30, 60)

@Composable
fun FocusScreen(
    lock: LockView,
    readiness: Readiness?,
    onPhone: () -> Unit,
    onOpen: (String) -> Unit,
    onExtend: (Long) -> Unit,
    onTestEnd: () -> Unit,
) {
    val context = LocalContext.current
    var extending by rememberSaveable { mutableStateOf(false) }
    val apps by produceState(emptyList<AppItem>(), lock.allowed) {
        value = withContext(Dispatchers.Default) { InstalledApps.openable(context, lock.allowed) }
    }

    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(
            Modifier.safeDrawingPadding().padding(horizontal = 20.dp, vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text("Focus", style = MaterialTheme.typography.titleLarge)
            Text(Texts.countdown(lock.remainingMs), fontSize = 64.sp)
            Text(Texts.until(context, lock.endWallMs), style = MaterialTheme.typography.titleLarge)
            if (readiness != null && !(readiness.notifications && readiness.batteryUnrestricted)) {
                Text(
                    "Notifications or the battery setting changed. The lock goes on, but Samsung may close it.",
                    style = MaterialTheme.typography.bodySmall,
                    textAlign = TextAlign.Center,
                )
            }
            Button(onClick = onPhone, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)) {
                Text("Phone", style = MaterialTheme.typography.titleMedium)
            }
            LazyVerticalGrid(
                GridCells.Adaptive(88.dp),
                Modifier.weight(1f).fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                items(apps, key = { it.pkg }) { AppTile(it) { onOpen(it.pkg) } }
            }
            OutlinedButton(
                onClick = { extending = true },
                enabled = lock.canExtendMs >= EXTEND_MINUTES.first() * 60_000L,
                modifier = Modifier.fillMaxWidth(),
            ) { Text("Make it longer") }
            TextButton(onClick = onTestEnd) { Text(Texts.testEndButton(lock.testEndInMs)) }
        }
    }

    if (extending) ExtendDialog(lock, onExtend) { extending = false }
}

@Composable
private fun AppTile(app: AppItem, onClick: () -> Unit) {
    Column(
        Modifier.clickable(role = Role.Button, onClick = onClick).padding(8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Image(app.icon, contentDescription = null, Modifier.size(52.dp))
        Text(
            app.label,
            style = MaterialTheme.typography.labelMedium,
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun ExtendDialog(lock: LockView, onExtend: (Long) -> Unit, onClose: () -> Unit) {
    val context = LocalContext.current
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("Make the lock longer") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("This cannot be undone. You can add up to ${Texts.minutes(lock.canExtendMs)}.")
                EXTEND_MINUTES.map { it * 60_000L }.filter { it <= lock.canExtendMs }.forEach { add ->
                    Button(
                        onClick = {
                            onExtend(add)
                            onClose()
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text("Add ${Texts.minutes(add)}, until ${Texts.clock(context, lock.endWallMs + add)}") }
                }
            }
        },
        confirmButton = { TextButton(onClick = onClose) { Text("Cancel") } },
    )
}
