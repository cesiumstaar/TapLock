package app.taplock.ui

import android.content.Context
import android.content.Intent
import android.nfc.NfcAdapter
import android.nfc.Tag
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.IntentCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import app.taplock.core.Actions
import app.taplock.data.KeyType
import app.taplock.data.Repository
import app.taplock.nfc.NfcBus
import app.taplock.nfc.NfcHelper
import app.taplock.service.BlockerService
import app.taplock.ui.screens.AppPickerScreen
import app.taplock.ui.screens.EmergencyScreen
import app.taplock.ui.screens.InsightsScreen
import app.taplock.ui.screens.SettingsScreen
import app.taplock.ui.screens.HomeScreen
import app.taplock.ui.screens.ProfileEditScreen
import app.taplock.ui.screens.QrScreen
import app.taplock.ui.screens.ScanScreen
import app.taplock.ui.theme.TapLockTheme
import app.taplock.util.QrCodes
import kotlinx.coroutines.delay

class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        Repository.init(applicationContext)
        setContent {
            val data by Repository.state.collectAsStateWithLifecycle()
            TapLockTheme(mode = data.settings.theme, wallpaperColors = data.settings.wallpaperColors) {
                TapLockRoot()
            }
        }
        if (savedInstanceState == null) handleIntent(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIntent(intent)
    }

    override fun onResume() {
        super.onResume()
        // While TapLock is open, any tapped tag is handled here (pairing or toggling).
        NfcHelper.enableReader(this) { tag -> NfcBus.dispatch(tag) }
    }

    override fun onPause() {
        NfcHelper.disableReader(this)
        super.onPause()
    }

    private fun handleIntent(intent: Intent?) {
        intent ?: return
        when (intent.action) {
            NfcAdapter.ACTION_NDEF_DISCOVERED, NfcAdapter.ACTION_TAG_DISCOVERED, NfcAdapter.ACTION_TECH_DISCOVERED -> {
                IntentCompat.getParcelableExtra(intent, NfcAdapter.EXTRA_TAG, Tag::class.java)?.let { NfcBus.dispatch(it) }
            }
            Intent.ACTION_VIEW -> {
                val data = intent.data
                if (data?.scheme == "taplock" && data.host == "key") {
                    // A TapLock QR code scanned with the phone's own camera app.
                    UiEvents.post(Actions.scan(KeyType.QR, data.toString()).message)
                }
            }
        }
        if (intent.getBooleanExtra(EXTRA_OPEN_SCAN, false)) {
            UiEvents.navigate(Route.Scan(ScanPurpose.Toggle))
        }
        // Consume so a configuration change doesn't replay it.
        setIntent(Intent(this, MainActivity::class.java))
    }

    companion object {
        const val EXTRA_OPEN_SCAN = "open_scan"

        fun openScanner(context: Context) {
            context.startActivity(
                Intent(context, MainActivity::class.java)
                    .putExtra(EXTRA_OPEN_SCAN, true)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            )
        }
    }
}

@Composable
private fun TapLockRoot() {
    val context = LocalContext.current
    val nav = remember { Nav() }
    val snackbar = remember { SnackbarHostState() }
    val data by Repository.state.collectAsStateWithLifecycle()
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var accessibilityOn by remember { mutableStateOf(BlockerService.isEnabled(context)) }
    val lifecycleOwner = LocalLifecycleOwner.current

    LaunchedEffect(Unit) { UiEvents.messageFlow.collect { snackbar.showSnackbar(it) } }
    LaunchedEffect(Unit) { UiEvents.routeFlow.collect { if (nav.current != it) nav.push(it) } }
    LaunchedEffect(lifecycleOwner) {
        lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                Actions.tick()
                now = System.currentTimeMillis()
                accessibilityOn = BlockerService.isEnabled(context)
                delay(1000)
            }
        }
    }

    BackHandler(enabled = nav.stack.size > 1) { nav.pop() }

    Box(Modifier.fillMaxSize()) {
        when (val route = nav.current) {
            Route.Home -> HomeScreen(data, now, accessibilityOn, nav)
            is Route.Edit -> ProfileEditScreen(nav, route.isNew, data)
            Route.PickApps -> AppPickerScreen(nav, data)
            is Route.Scan -> ScanScreen(nav, route.purpose)
            is Route.ShowQr -> QrScreen(nav, route.value, route.title)
            Route.Insights -> InsightsScreen(nav, data, now)
            Route.Emergency -> EmergencyScreen(nav, data)
            Route.Settings -> SettingsScreen(nav, data)
        }
        SnackbarHost(
            snackbar,
            Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(bottom = 80.dp),
        )
    }
}

/** True if [value] is a TapLock-generated QR payload. */
fun isTapLockCode(value: String) = value.startsWith(QrCodes.PREFIX)
