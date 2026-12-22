package app.strictlock.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import app.strictlock.ChecklistItem
import app.strictlock.Readiness
import app.strictlock.Texts
import app.strictlock.hub
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

private const val STEP_MIN = 5

@Composable
fun SetupScreen(
    readiness: Readiness?,
    message: String?,
    onFix: (ChecklistItem) -> Unit,
    onOpenAppInfo: () -> Unit,
    onStart: (Long) -> Unit,
) {
    var choosingApps by rememberSaveable { mutableStateOf(false) }
    val hub = LocalContext.current.hub

    Surface(color = MaterialTheme.colorScheme.background) {
        if (choosingApps) {
            BackHandler { choosingApps = false }
            AppsScreen(onDone = { choosingApps = false })
            return@Surface
        }
        Column(
            Modifier.safeDrawingPadding().verticalScroll(rememberScrollState()).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text("StrictLock", style = MaterialTheme.typography.headlineLarge)
            if (message != null) Text(message, style = MaterialTheme.typography.bodyMedium)

            Checklist(readiness, onFix, onOpenAppInfo)

            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Allowed apps", style = MaterialTheme.typography.titleLarge)
                    val chosen = hub.allowedApps.chosen().size
                    Text("$chosen chosen, plus phone, contacts and messages, which are always allowed.")
                    OutlinedButton(onClick = { choosingApps = true }) { Text("Choose apps") }
                }
            }

            TimerCard(ready = readiness?.all == true, onStart = onStart)
        }
    }
}

@Composable
private fun Checklist(readiness: Readiness?, onFix: (ChecklistItem) -> Unit, onOpenAppInfo: () -> Unit) {
    val r = readiness ?: return
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Checklist", style = MaterialTheme.typography.titleLarge)
            Text(
                if (r.all) "Everything is ready." else "A lock can start once all four are done.",
                style = MaterialTheme.typography.bodyMedium,
            )
            Line("Usage Access", "Shows StrictLock which app is open.", r.usageAccess) { onFix(ChecklistItem.USAGE) }
            Line("Display over other apps", "Covers a blocked app.", r.overlay) { onFix(ChecklistItem.OVERLAY) }
            Line("Notifications", "Shows the time left.", r.notifications) { onFix(ChecklistItem.NOTIFICATIONS) }
            Line("Battery: Unrestricted", "Stops Samsung from closing the lock.", r.batteryUnrestricted) { onFix(ChecklistItem.BATTERY) }

            if (!r.usageAccess || !r.overlay) {
                Text("A switch is greyed out?", style = MaterialTheme.typography.titleMedium)
                Text(
                    "Android holds back these permissions for apps installed from a file.\n" +
                        "1. Try the greyed-out switch once and close the message.\n" +
                        "2. Open App info with the button below.\n" +
                        "3. Tap the three dots at the top right.\n" +
                        "4. Tap Allow restricted settings and confirm with your fingerprint or PIN.\n" +
                        "5. Come back here and switch it on.",
                    style = MaterialTheme.typography.bodyMedium,
                )
                OutlinedButton(onClick = onOpenAppInfo) { Text("Open App info") }
            }
        }
    }
}

@Composable
private fun Line(title: String, why: String, done: Boolean, onFix: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().semantics { stateDescription = if (done) "Done" else "Not done" },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(why, style = MaterialTheme.typography.bodySmall)
        }
        if (done) Text("Done", color = MaterialTheme.colorScheme.primary) else Button(onClick = onFix) { Text("Set up") }
    }
}

@Composable
private fun TimerCard(ready: Boolean, onStart: (Long) -> Unit) {
    val context = LocalContext.current
    var minutes by rememberSaveable { mutableIntStateOf(30) }
    var confirming by rememberSaveable { mutableStateOf(false) }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            now = System.currentTimeMillis()
            delay(1_000)
        }
    }
    val durationMs = minutes * 60_000L
    val end = Texts.clock(context, now + durationMs)

    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Timer", style = MaterialTheme.typography.titleLarge)
            Text(Texts.minutes(durationMs), style = MaterialTheme.typography.displaySmall)
            Slider(
                value = minutes.toFloat(),
                onValueChange = { minutes = (it / STEP_MIN).roundToInt() * STEP_MIN },
                valueRange = 5f..180f,
                steps = 180 / STEP_MIN - 2,
                modifier = Modifier.semantics { stateDescription = Texts.minutes(durationMs) },
            )
            Text("Ends at $end", style = MaterialTheme.typography.headlineSmall)
            Button(onClick = { confirming = true }, enabled = ready, modifier = Modifier.fillMaxWidth()) { Text("Start lock") }
            if (!ready) Text("Finish the checklist first.", style = MaterialTheme.typography.bodySmall)
        }
    }

    if (confirming) {
        AlertDialog(
            onDismissRequest = { confirming = false },
            title = { Text("Lock until $end?") },
            text = {
                Text(
                    "For ${Texts.minutes(durationMs)} only your allowed apps will open. You can make the lock " +
                        "longer but not shorter, and the allowed list cannot change until it ends.",
                )
            },
            confirmButton = {
                Button(onClick = {
                    confirming = false
                    onStart(durationMs)
                }) { Text("Lock now") }
            },
            dismissButton = { TextButton(onClick = { confirming = false }) { Text("Not now") } },
        )
    }
}
