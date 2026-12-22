package app.taplock.util

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast

/** Where TapLock lives online. Leave [REPO] blank to hide the GitHub links. */
object Links {
    const val REPO = "https://github.com/cesiumstaar/TapLock"

    val hasRepo: Boolean get() = REPO.isNotBlank()

    fun newIssue(): String = "$REPO/issues/new"

    fun open(context: Context, url: String) {
        try {
            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(context, "No browser found to open $url", Toast.LENGTH_LONG).show()
        }
    }

    fun shareApp(context: Context) {
        val text = "TapLock blocks distracting apps until you tap an NFC tag or scan a QR code. It's free and open source: $REPO"
        val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
        context.startActivity(Intent.createChooser(send, "Share TapLock").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}
