package app.taplock.ui

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.taplock.core.Actions
import app.taplock.core.AppCatalog
import app.taplock.core.Engine
import app.taplock.core.Urges
import app.taplock.data.Repository
import app.taplock.data.UnlockMethod
import app.taplock.nfc.NfcBus
import app.taplock.nfc.NfcHelper
import app.taplock.ui.screens.AppIcon
import app.taplock.ui.theme.TapLockTheme
import app.taplock.util.Fmt
import kotlinx.coroutines.delay
import java.time.ZoneId

/** Full-screen cover shown over a blocked app or website. */
class BlockActivity : ComponentActivity() {
    private var pkg by mutableStateOf("")
    private var profileId by mutableStateOf("")
    private var domain by mutableStateOf<String?>(null)
    /** True for website blocks: leaving the block screen goes back to the browser. */
    private var returnToApp by mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        Repository.init(applicationContext)
        read(intent)
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() = leave()
        })
        setContent {
            TapLockTheme(darkTheme = true) {
                BlockContent()
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        read(intent)
    }

    override fun onResume() {
        super.onResume()
        // Tapping a paired tag right on the block screen unlocks without opening TapLock.
        NfcHelper.enableReader(this) { tag ->
            NfcBus.dispatch(tag, notify = { Toast.makeText(this, it, Toast.LENGTH_LONG).show() }, allowOverride = false)
        }
    }

    override fun onPause() {
        NfcHelper.disableReader(this)
        super.onPause()
    }

    private fun read(intent: Intent) {
        pkg = intent.getStringExtra(EXTRA_PKG).orEmpty()
        profileId = intent.getStringExtra(EXTRA_PROFILE).orEmpty()
        domain = intent.getStringExtra(EXTRA_DOMAIN)
        returnToApp = intent.getBooleanExtra(EXTRA_RETURN, false)
    }

    /** Back to the browser (its blocked tab was already blanked) or to the home screen. */
    private fun leave() {
        if (returnToApp) finish() else goHome()
    }

    private fun goHome() {
        startActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        finish()
    }

    private fun reopenTarget() {
        packageManager.getLaunchIntentForPackage(pkg)?.let {
            startActivity(it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
        finish()
    }

    @Composable
    private fun BlockContent() {
        val data by Repository.state.collectAsStateWithLifecycle()
        var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
        LaunchedEffect(Unit) {
            while (true) {
                Actions.tick()
                now = System.currentTimeMillis()
                delay(1000)
            }
        }
        val profile = data.profile(profileId)
        val session = data.session(profileId)
        val stillBlocked = profile != null && session != null && !session.onBreak &&
            !(session.tempPackage == pkg && now < session.tempUntil)
        LaunchedEffect(stillBlocked) {
            if (!stillBlocked) { if (returnToApp) finish() else reopenTarget() }
        }
        val label = remember(pkg) { AppCatalog.label(this, pkg) }
        val what = domain ?: label
        val urgesToday = Urges.count(
            data, Urges.day(now, ZoneId.systemDefault()), profileId, domain?.let(Urges::webTarget) ?: pkg,
        )

        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Column(
                Modifier
                    .fillMaxSize()
                    .systemBarsPadding()
                    .padding(32.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(14.dp, Alignment.CenterVertically),
            ) {
                if (domain == null && pkg.isNotEmpty()) AppIcon(pkg, 72.dp)
                else Icon(Icons.Filled.Lock, contentDescription = null, modifier = Modifier.size(72.dp))
                Text("$what is blocked", style = MaterialTheme.typography.headlineMedium, textAlign = TextAlign.Center, fontWeight = FontWeight.Bold)
                if (profile != null && session != null) {
                    Text("by ${profile.name}", style = MaterialTheme.typography.titleMedium)
                    if (urgesToday > 0) {
                        Text(
                            "Urge #$urgesToday for $what today",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                    Text(
                        when {
                            session.endsAt != null -> "${Fmt.countdown(session.endsAt - now)} left"
                            profile.unlockMethod == UnlockMethod.MANUAL -> "Until you stop it in TapLock"
                            else -> "Until you unlock with your ${Fmt.unlock(profile.unlockMethod)}"
                        },
                        style = MaterialTheme.typography.bodyLarge,
                        textAlign = TextAlign.Center,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (profile.unlockMethod == UnlockMethod.NFC || profile.unlockMethod == UnlockMethod.NFC_OR_QR) {
                        Text(
                            "Tap your NFC tag on the back of the phone to unlock",
                            style = MaterialTheme.typography.bodyMedium,
                            textAlign = TextAlign.Center,
                        )
                    }
                    Spacer(Modifier.height(16.dp))

                    val opensLeft = Engine.tempOpensLeft(profile, session)
                    if (opensLeft > 0) {
                        FilledTonalButton(
                            onClick = { if (Actions.tempOpen(profile.id, pkg).ok) reopenTarget() },
                            modifier = Modifier.fillMaxWidth(),
                        ) { Text("Open for ${Fmt.minutes(profile.tempOpenMinutes)} ($opensLeft left)") }
                    }
                    if (Engine.canStartBreak(profile, session, now)) {
                        FilledTonalButton(
                            onClick = { if (Actions.startBreak(profile.id).ok) reopenTarget() },
                            modifier = Modifier.fillMaxWidth(),
                        ) { Text("Take a break (${Fmt.duration(Engine.breakRemainingMs(profile, session, now))} left)") }
                    }
                    if (profile.unlockMethod != UnlockMethod.NONE) {
                        OutlinedButton(
                            onClick = {
                                MainActivity.openScanner(this@BlockActivity)
                                finish()
                            },
                            modifier = Modifier.fillMaxWidth(),
                        ) { Text("Unlock in TapLock") }
                    }
                }
                Button(onClick = { leave() }, modifier = Modifier.fillMaxWidth()) {
                    Text(if (returnToApp) "Back to $label" else "Close $what")
                }
            }
        }
    }

    companion object {
        private const val EXTRA_PKG = "pkg"
        private const val EXTRA_PROFILE = "profile"
        private const val EXTRA_DOMAIN = "domain"
        private const val EXTRA_RETURN = "return_to_app"

        fun intent(context: Context, pkg: String, profileId: String, domain: String?, returnToApp: Boolean = false): Intent =
            Intent(context, BlockActivity::class.java)
                .putExtra(EXTRA_PKG, pkg)
                .putExtra(EXTRA_PROFILE, profileId)
                .putExtra(EXTRA_DOMAIN, domain)
                .putExtra(EXTRA_RETURN, returnToApp)
                .addFlags(
                    Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or
                        Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS or Intent.FLAG_ACTIVITY_NO_ANIMATION,
                )
    }
}
