package com.tessytv.android.ui

import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tessytv.android.update.UpdateInfo
import com.tessytv.android.update.Updater
import kotlinx.coroutines.launch
import java.io.File

/** Stato condiviso del download dell'aggiornamento (Settings e finestra all'avvio). */
private class UpdateFlow {
    var downloading by mutableStateOf(false)
    var progress by mutableFloatStateOf(0f)
    var downloaded by mutableStateOf<File?>(null)
}

private val sharedFlow = UpdateFlow()

private suspend fun downloadAndInstall(context: Context, info: UpdateInfo) {
    val flow = sharedFlow
    if (flow.downloading) return
    // Già scaricato: apre subito l'installatore
    flow.downloaded?.takeIf { it.exists() && it.name.contains(info.version) }?.let {
        installOrAskPermission(context, it)
        return
    }
    flow.downloading = true
    flow.progress = 0f
    try {
        val apk = Updater.download(context, info) { p -> flow.progress = p }
        flow.downloaded = apk
        installOrAskPermission(context, apk)
    } catch (e: Exception) {
        Toast.makeText(context, "Download non riuscito: ${e.message}", Toast.LENGTH_LONG).show()
    } finally {
        flow.downloading = false
    }
}

private fun installOrAskPermission(context: Context, apk: File) {
    if (Updater.canInstall(context)) {
        Updater.install(context, apk)
    } else {
        Toast.makeText(
            context,
            "Consenti a TessyTV di installare app, poi torna indietro e tocca di nuovo \"Aggiorna\".",
            Toast.LENGTH_LONG
        ).show()
        Updater.openInstallPermissionSettings(context)
    }
}

/** Sezione "Aggiornamenti" nelle Settings. */
@Composable
fun UpdatesSection() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val flow = sharedFlow
    var checking by remember { mutableStateOf(false) }
    var latest by remember { mutableStateOf<UpdateInfo?>(null) }
    var status by remember { mutableStateOf("") }

    fun check() {
        checking = true
        status = "Controllo in corso..."
        scope.launch {
            val info = Updater.checkLatest()
            latest = info
            status = when {
                info == null -> "Impossibile controllare gli aggiornamenti."
                Updater.isNewer(info.version) -> "Nuova versione disponibile: ${info.version}"
                else -> "Hai già l'ultima versione."
            }
            checking = false
        }
    }

    LaunchedEffect(Unit) { check() }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Aggiornamenti", color = AccentCyan, fontSize = 16.sp, fontWeight = FontWeight.Bold)
        Text("Versione installata: ${Updater.installedVersion}", color = Color.White, fontSize = 13.sp)
        if (status.isNotEmpty()) {
            val isNew = latest?.let { Updater.isNewer(it.version) } == true
            Text(status, color = if (isNew) Color(0xFF4ADE80) else TextSecondary, fontSize = 13.sp)
        }
        if (flow.downloading) {
            LinearProgressIndicator(progress = { flow.progress }, color = AccentCyan, modifier = Modifier.fillMaxWidth())
            Text("Download ${(flow.progress * 100).toInt()}%", color = TextSecondary, fontSize = 12.sp)
        }
        val update = latest?.takeIf { Updater.isNewer(it.version) }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (update != null) {
                Button(
                    enabled = !flow.downloading,
                    onClick = { scope.launch { downloadAndInstall(context, update) } },
                    colors = ButtonDefaults.buttonColors(containerColor = AccentCyan, contentColor = Color(0xFF06101C)),
                    modifier = Modifier.weight(1f)
                ) {
                    Text("Aggiorna a ${update.version}", fontWeight = FontWeight.Bold)
                }
            }
            OutlinedButton(enabled = !checking && !flow.downloading, onClick = { check() }) {
                Text("Cerca aggiornamenti", color = Color.White)
            }
        }
    }
}

/**
 * Controllo automatico all'avvio: se c'è una versione nuova mostra una finestra
 * con "Aggiorna" (scarica e apre l'installatore) o "Più tardi".
 */
@Composable
fun StartupUpdateCheck() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val flow = sharedFlow
    var offer by remember { mutableStateOf<UpdateInfo?>(null) }

    LaunchedEffect(Unit) {
        val prefs = context.getSharedPreferences("tessytv_prefs", Context.MODE_PRIVATE)
        val info = Updater.checkLatest() ?: return@LaunchedEffect
        if (!Updater.isNewer(info.version)) return@LaunchedEffect
        // "Più tardi" vale per quella versione fino al giorno dopo
        val snoozed = prefs.getString("update_snoozed_version", "") == info.version &&
            System.currentTimeMillis() - prefs.getLong("update_snoozed_at", 0L) < 24 * 3600_000L
        if (!snoozed) offer = info
    }

    val info = offer ?: return
    AlertDialog(
        onDismissRequest = { if (!flow.downloading) offer = null },
        containerColor = Color(0xFF161D28),
        title = { Text("Aggiornamento disponibile", color = Color.White, fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("TessyTV ${info.version} è disponibile (installata: ${Updater.installedVersion}).", color = AccentIce)
                if (info.notes.isNotBlank()) {
                    Text(info.notes.lines().take(6).joinToString("\n"), color = TextSecondary, fontSize = 13.sp)
                }
                if (flow.downloading) {
                    LinearProgressIndicator(progress = { flow.progress }, color = AccentCyan, modifier = Modifier.fillMaxWidth())
                    Text("Download ${(flow.progress * 100).toInt()}%", color = TextSecondary, fontSize = 12.sp)
                }
            }
        },
        confirmButton = {
            Button(
                enabled = !flow.downloading,
                onClick = { scope.launch { downloadAndInstall(context, info) } },
                colors = ButtonDefaults.buttonColors(containerColor = AccentCyan, contentColor = Color(0xFF06101C))
            ) { Text("Aggiorna", fontWeight = FontWeight.Bold) }
        },
        dismissButton = {
            TextButton(enabled = !flow.downloading, onClick = {
                context.getSharedPreferences("tessytv_prefs", Context.MODE_PRIVATE).edit()
                    .putString("update_snoozed_version", info.version)
                    .putLong("update_snoozed_at", System.currentTimeMillis())
                    .apply()
                offer = null
            }) { Text("Più tardi", color = Color.White) }
        }
    )
}
