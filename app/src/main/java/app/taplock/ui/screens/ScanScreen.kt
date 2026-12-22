package app.taplock.ui.screens

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.nfc.Tag
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Tab
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import app.taplock.core.Actions
import app.taplock.data.KeyType
import app.taplock.data.UnlockKey
import app.taplock.nfc.NfcBus
import app.taplock.nfc.NfcHelper
import app.taplock.ui.Nav
import app.taplock.ui.ScanPurpose
import app.taplock.ui.UiEvents
import com.google.zxing.BarcodeFormat
import com.google.zxing.ResultPoint
import com.journeyapps.barcodescanner.BarcodeCallback
import com.journeyapps.barcodescanner.BarcodeResult
import com.journeyapps.barcodescanner.DecoratedBarcodeView
import com.journeyapps.barcodescanner.DefaultDecoderFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ScanScreen(nav: Nav, purpose: ScanPurpose) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val nfcAvailable = NfcHelper.isAvailable(context)
    var tab by remember { mutableIntStateOf(if (purpose == ScanPurpose.PairNfc) 1 else 0) }
    var writeLink by remember { mutableStateOf(true) }
    var busy by remember { mutableStateOf(false) }

    fun handle(type: KeyType, value: String, tag: Tag?) {
        if (busy) return
        when (purpose) {
            ScanPurpose.Toggle -> {
                busy = true
                UiEvents.post(Actions.scan(type, value).message)
                nav.pop()
            }
            ScanPurpose.PairNfc, ScanPurpose.PairQr -> {
                val d = nav.draft ?: return
                if (d.keys.any { it.type == type && it.value == value }) {
                    UiEvents.post("That one is already paired")
                    nav.pop()
                    return
                }
                busy = true
                val n = d.keys.count { it.type == type } + 1
                val key = UnlockKey(
                    UUID.randomUUID().toString(),
                    if (type == KeyType.NFC) "NFC tag $n" else "Code $n",
                    type,
                    value,
                )
                nav.updateDraft { it.copy(keys = it.keys + key) }
                if (type == KeyType.NFC && writeLink && tag != null) {
                    scope.launch {
                        val ok = withContext(Dispatchers.IO) { NfcHelper.writeLink(tag) }
                        UiEvents.post(
                            if (ok) "${key.name} paired — tapping it now opens TapLock"
                            else "${key.name} paired (couldn't write to it, so open TapLock before tapping)",
                        )
                        nav.pop()
                    }
                } else {
                    UiEvents.post("${key.name} paired")
                    nav.pop()
                }
            }
        }
    }

    val latestHandle by rememberUpdatedState(::handle)
    DisposableEffect(Unit) {
        NfcBus.override = { tag -> latestHandle(KeyType.NFC, NfcHelper.uid(tag), tag) }
        onDispose { NfcBus.override = null }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        when (purpose) {
                            ScanPurpose.Toggle -> "Scan to lock or unlock"
                            ScanPurpose.PairNfc -> "Pair an NFC tag"
                            ScanPurpose.PairQr -> "Pair a QR code or barcode"
                        },
                    )
                },
                navigationIcon = { BackButton { nav.pop() } },
            )
        },
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding),
        ) {
            if (purpose == ScanPurpose.Toggle && nfcAvailable) {
                PrimaryTabRow(selectedTabIndex = tab) {
                    Tab(selected = tab == 0, onClick = { tab = 0 }, text = { Text("QR / barcode") })
                    Tab(selected = tab == 1, onClick = { tab = 1 }, text = { Text("NFC tag") })
                }
            }
            val showCamera = purpose == ScanPurpose.PairQr || (purpose == ScanPurpose.Toggle && (tab == 0 || !nfcAvailable))
            if (showCamera) {
                QrScanner { text -> latestHandle(KeyType.QR, text.trim(), null) }
            } else {
                NfcPanel(showWriteOption = purpose == ScanPurpose.PairNfc, writeLink = writeLink) { writeLink = it }
            }
        }
    }
}

@Composable
private fun NfcPanel(showWriteOption: Boolean, writeLink: Boolean, onWriteLinkChange: (Boolean) -> Unit) {
    val context = LocalContext.current
    val enabled = NfcHelper.isEnabled(context)
    Column(
        Modifier
            .fillMaxSize()
            .padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(20.dp, Alignment.CenterVertically),
    ) {
        KeyIcon(KeyType.NFC, size = 120.dp)
        Text(
            "Hold your phone's back against the tag",
            style = MaterialTheme.typography.headlineSmall,
            textAlign = TextAlign.Center,
        )
        Text(
            "Cheap NTAG213/215/216 stickers or key fobs work great.",
            style = MaterialTheme.typography.bodyMedium,
            textAlign = TextAlign.Center,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (!enabled) {
            Text("NFC is turned off", color = MaterialTheme.colorScheme.error)
            Button(onClick = { context.startActivity(Intent(Settings.ACTION_NFC_SETTINGS)) }) { Text("Turn on NFC") }
        }
        if (showWriteOption) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                Checkbox(checked = writeLink, onCheckedChange = onWriteLinkChange)
                Text(
                    "Also write a TapLock link to the tag, so tapping it works even when TapLock is closed (erases what's on the tag)",
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }
    }
}

@Composable
private fun QrScanner(onResult: (String) -> Unit) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var hasPermission by remember {
        mutableStateOf(ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED)
    }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { hasPermission = it }
    DisposableEffect(Unit) {
        if (!hasPermission) launcher.launch(Manifest.permission.CAMERA)
        onDispose { }
    }
    if (!hasPermission) {
        Column(
            Modifier
                .fillMaxSize()
                .padding(32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
        ) {
            Text("TapLock needs the camera to scan codes.", textAlign = TextAlign.Center)
            Button(onClick = { launcher.launch(Manifest.permission.CAMERA) }) { Text("Allow camera") }
        }
        return
    }

    val latestOnResult by rememberUpdatedState(onResult)
    val barcodeView = remember {
        DecoratedBarcodeView(context).apply {
            barcodeView.decoderFactory = DefaultDecoderFactory(
                listOf(
                    BarcodeFormat.QR_CODE, BarcodeFormat.DATA_MATRIX, BarcodeFormat.AZTEC,
                    BarcodeFormat.EAN_13, BarcodeFormat.EAN_8, BarcodeFormat.UPC_A, BarcodeFormat.UPC_E,
                    BarcodeFormat.CODE_128, BarcodeFormat.CODE_39, BarcodeFormat.ITF,
                ),
            )
            setStatusText("Point the camera at your code")
            decodeContinuous(object : BarcodeCallback {
                override fun barcodeResult(result: BarcodeResult) {
                    result.text?.takeIf { it.isNotBlank() }?.let { latestOnResult(it) }
                }

                override fun possibleResultPoints(resultPoints: MutableList<ResultPoint>) {}
            })
        }
    }
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> barcodeView.resume()
                Lifecycle.Event.ON_PAUSE -> barcodeView.pause()
                else -> {}
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            barcodeView.pause()
        }
    }
    Box(Modifier.fillMaxSize()) {
        AndroidView(factory = { barcodeView }, modifier = Modifier.fillMaxSize())
    }
}
