package app.taplock.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import app.taplock.core.Engine
import app.taplock.data.KeyType
import app.taplock.data.UnlockKey
import app.taplock.nfc.NfcHelper
import app.taplock.ui.KeySlot
import app.taplock.ui.Nav
import app.taplock.ui.Route
import app.taplock.ui.ScanPurpose
import app.taplock.util.QrCodes
import java.util.UUID

/**
 * A list of paired keys with "Pair NFC tag", "Scan a code" and "Create QR code" buttons.
 * New NFC tags and scanned codes go through the scan screen into [slot]; created QR codes go
 * through [onCreate], which returns false if the key couldn't be added.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun KeyListEditor(
    keys: List<UnlockKey>,
    slot: KeySlot,
    nav: Nav,
    emptyText: String,
    qrTitle: String,
    onRemove: (UnlockKey) -> Unit,
    onCreate: (UnlockKey) -> Boolean,
) {
    val context = LocalContext.current
    val nfcAvailable = NfcHelper.isAvailable(context)
    if (keys.isEmpty()) {
        Text(emptyText, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    keys.forEach { key ->
        Row(verticalAlignment = Alignment.CenterVertically) {
            KeyIcon(key.type)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(key.name, style = MaterialTheme.typography.bodyLarge)
                Text(
                    if (key.type == KeyType.NFC) "NFC tag · ${key.value.takeLast(8)}" else "QR / barcode",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (key.type == KeyType.NFC && Engine.isRandomNfcUid(key.value)) {
                    Text(
                        "Changes its ID on every tap, so it will never work. Remove it.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
            if (key.type == KeyType.QR) {
                IconButton(onClick = { nav.push(Route.ShowQr(key.value, "$qrTitle · ${key.name}")) }) {
                    Icon(Icons.Filled.Share, contentDescription = "Show or print ${key.name}")
                }
            }
            IconButton(onClick = { onRemove(key) }) {
                Icon(Icons.Filled.Close, contentDescription = "Remove ${key.name}")
            }
        }
    }
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        if (nfcAvailable) {
            OutlinedButton(onClick = { nav.push(Route.Scan(ScanPurpose.PairNfc, slot)) }) { Text("Pair NFC tag") }
        }
        OutlinedButton(onClick = { nav.push(Route.Scan(ScanPurpose.PairQr, slot)) }) { Text("Scan a code") }
        OutlinedButton(onClick = {
            val n = keys.count { it.type == KeyType.QR } + 1
            val name = when (slot) {
                KeySlot.UNLOCK -> "QR code $n"
                KeySlot.OVERRIDE -> "Override QR code $n"
                KeySlot.UNIVERSAL -> "Universal QR code $n"
            }
            val key = UnlockKey(UUID.randomUUID().toString(), name, KeyType.QR, QrCodes.newKeyValue())
            if (onCreate(key)) nav.push(Route.ShowQr(key.value, "$qrTitle · ${key.name}"))
        }) { Text("Create QR code") }
    }
    if (!nfcAvailable) {
        Text("This phone has no NFC, so only QR codes and barcodes are available.", style = MaterialTheme.typography.bodySmall)
    }
}
