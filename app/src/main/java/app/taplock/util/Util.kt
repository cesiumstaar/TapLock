package app.taplock.util

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.text.format.DateUtils
import androidx.core.content.FileProvider
import app.taplock.data.UnlockMethod
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import java.io.File
import java.util.Date
import java.util.UUID

object QrCodes {
    const val PREFIX = "taplock://key/"

    fun newKeyValue(): String = PREFIX + UUID.randomUUID().toString().replace("-", "").take(20)

    fun bitmap(text: String, size: Int = 768): Bitmap {
        val matrix = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, size, size, mapOf(EncodeHintType.MARGIN to 2))
        val pixels = IntArray(size * size) { i -> if (matrix[i % size, i / size]) Color.BLACK else Color.WHITE }
        return Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888).apply {
            setPixels(pixels, 0, size, 0, 0, size, size)
        }
    }

    /** Opens the share sheet with the QR code as a PNG (to print, save or send). */
    fun share(context: Context, text: String, title: String) {
        val dir = File(context.cacheDir, "qr").apply { mkdirs() }
        val file = File(dir, "taplock-code.png")
        file.outputStream().use { bitmap(text, 1024).compress(Bitmap.CompressFormat.PNG, 100, it) }
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file)
        val send = Intent(Intent.ACTION_SEND)
            .setType("image/png")
            .putExtra(Intent.EXTRA_STREAM, uri)
            .putExtra(Intent.EXTRA_TITLE, title)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        context.startActivity(Intent.createChooser(send, "Share $title"))
    }
}

object Fmt {
    fun countdown(ms: Long): String {
        val total = (ms.coerceAtLeast(0) + 999) / 1000
        val h = total / 3600
        val m = (total % 3600) / 60
        val s = total % 60
        return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
    }

    fun duration(ms: Long): String {
        val mins = ms.coerceAtLeast(0) / 60_000
        val h = mins / 60
        val m = mins % 60
        return if (h > 0) "${h}h ${m}m" else "${m}m"
    }

    fun minutes(min: Int): String = when {
        min < 60 -> "$min min"
        min % 60 == 0 -> "${min / 60} h"
        else -> "${min / 60}h ${min % 60}m"
    }

    fun clock(context: Context, epochMs: Long): String =
        android.text.format.DateFormat.getTimeFormat(context).format(Date(epochMs))

    fun dateTime(context: Context, epochMs: Long): String = DateUtils.formatDateTime(
        context, epochMs,
        DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_TIME or DateUtils.FORMAT_ABBREV_MONTH,
    )

    fun date(context: Context, epochMs: Long): String = DateUtils.formatDateTime(
        context, epochMs, DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_ABBREV_MONTH,
    )

    fun unlock(method: UnlockMethod): String = when (method) {
        UnlockMethod.MANUAL -> "Stop button"
        UnlockMethod.NFC -> "NFC tag"
        UnlockMethod.QR -> "QR / barcode"
        UnlockMethod.NFC_OR_QR -> "NFC tag or QR"
        UnlockMethod.NONE -> "No early unlock"
    }
}
