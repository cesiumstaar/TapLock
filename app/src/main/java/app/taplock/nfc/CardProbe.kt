package app.taplock.nfc

import android.nfc.Tag
import android.nfc.tech.IsoDep
import android.nfc.tech.NfcA
import android.util.Log

/**
 * Collects what a card exposes without any keys: type info and its answers to a few standard,
 * read-only queries. Used to find something stable on cards whose UID changes every tap
 * (campus IDs, bank cards). Nothing here writes to the card or authenticates.
 */
object CardProbe {
    private const val LOG_TAG = "TapLockProbe"

    private fun hex(bytes: ByteArray?): String = bytes?.joinToString("") { "%02X".format(it) } ?: "-"
    private fun bytes(hex: String): ByteArray = hex.chunked(2).map { it.toInt(16).toByte() }.toByteArray()

    /** Read-only commands, in an order that doesn't disturb later ones. */
    private val queries = listOf(
        "desfireVersion1" to "9060000000",
        "desfireVersion2" to "90AF000000",
        "desfireVersion3" to "90AF000000",
        "desfireAppIds" to "906A000000",
        "seosSelect" to "00A404000AA000000440000101000100",
        "ppseSelect" to "00A404000E325041592E5359532E444446303100",
        "selectMF" to "00A40000023F0000",
    )

    fun probe(tag: Tag): String {
        val sb = StringBuilder()
        sb.append("uid=").append(hex(tag.id))
        sb.append(" techs=").append(tag.techList.joinToString(",") { it.substringAfterLast('.') })
        NfcA.get(tag)?.let { sb.append(" atqa=").append(hex(it.atqa)).append(" sak=").append("%02X".format(it.sak)) }
        val iso = IsoDep.get(tag) ?: return sb.toString()
        sb.append(" hist=").append(hex(iso.historicalBytes)).append(" hiLayer=").append(hex(iso.hiLayerResponse))
        try {
            iso.connect()
            iso.timeout = 1500
            for ((name, apdu) in queries) {
                val answer = try {
                    hex(iso.transceive(bytes(apdu)))
                } catch (e: Exception) {
                    "ERR:${e.javaClass.simpleName}"
                }
                sb.append(' ').append(name).append('=').append(answer)
            }
        } catch (e: Exception) {
            sb.append(" connectError=").append(e.javaClass.simpleName)
        } finally {
            try {
                iso.close()
            } catch (_: Exception) {
            }
        }
        return sb.toString()
    }

    /** Probes on a background thread (card I/O blocks) and writes the result to logcat. */
    fun logAsync(tag: Tag) {
        Thread {
            Log.i(LOG_TAG, probe(tag))
        }.start()
    }
}
