package app.taplock.nfc

import android.app.Activity
import android.content.Context
import android.nfc.NdefMessage
import android.nfc.NdefRecord
import android.nfc.NfcAdapter
import android.nfc.Tag
import android.nfc.tech.Ndef
import android.nfc.tech.NdefFormatable
import android.os.Bundle
import android.util.Log
import app.taplock.core.Actions
import app.taplock.core.Engine
import app.taplock.data.KeyType
import app.taplock.ui.UiEvents

object NfcHelper {
    /** Link written to tags so that tapping them opens TapLock even when it's closed. */
    const val TAG_LINK = "taplock://tag"

    fun adapter(context: Context): NfcAdapter? = NfcAdapter.getDefaultAdapter(context)
    fun isAvailable(context: Context) = adapter(context) != null
    fun isEnabled(context: Context) = adapter(context)?.isEnabled == true

    /** A tag's hardware UID as upper-case hex; this is what TapLock pairs with. */
    fun uid(tag: Tag): String = tag.id.joinToString("") { "%02X".format(it) }

    const val RANDOM_UID_MESSAGE =
        "This card makes up a new ID every time it's tapped (bank cards, transit cards, ID badges, phones " +
            "and watches do this), so it can't be a TapLock key. Use an NFC sticker or key fob (NTAG213/215/216)."

    /**
     * ISO 14443-3: a 4-byte UID starting with 0x08 is a random ID regenerated on every tap.
     * Such cards (and ones with no UID at all) can never match a paired key.
     */
    fun hasRandomUid(tag: Tag): Boolean = Engine.isRandomNfcUid(uid(tag))

    fun enableReader(activity: Activity, onTag: (Tag) -> Unit) {
        val a = adapter(activity) ?: return
        if (!a.isEnabled) return
        val flags = NfcAdapter.FLAG_READER_NFC_A or NfcAdapter.FLAG_READER_NFC_B or
            NfcAdapter.FLAG_READER_NFC_F or NfcAdapter.FLAG_READER_NFC_V
        try {
            a.enableReaderMode(activity, { tag -> activity.runOnUiThread { onTag(tag) } }, flags, Bundle())
        } catch (e: Exception) {
            Log.w("TapLockNfc", "Reader mode unavailable", e)
        }
    }

    fun disableReader(activity: Activity) {
        try {
            adapter(activity)?.disableReaderMode(activity)
        } catch (_: Exception) {
        }
    }

    /** Writes [TAG_LINK] to the tag. Blocking I/O: call off the main thread. */
    fun writeLink(tag: Tag): Boolean {
        val message = NdefMessage(arrayOf(NdefRecord.createUri(TAG_LINK)))
        return try {
            val ndef = Ndef.get(tag)
            if (ndef != null) {
                ndef.use {
                    it.connect()
                    if (!it.isWritable || it.maxSize < message.byteArrayLength) return false
                    it.writeNdefMessage(message)
                }
                true
            } else {
                val formatable = NdefFormatable.get(tag) ?: return false
                formatable.use {
                    it.connect()
                    it.format(message)
                }
                true
            }
        } catch (e: Exception) {
            Log.w("TapLockNfc", "Could not write tag", e)
            false
        }
    }
}

/** Routes scanned NFC tags: to a pairing screen if one is listening, otherwise toggles profiles. */
object NfcBus {
    @Volatile
    var override: ((Tag) -> Unit)? = null

    /**
     * @param notify where to show the result (snackbar in the main app, toast on the block screen)
     * @param allowOverride false on the block screen, so a pairing screen left open in the
     *   background can't swallow the tap
     */
    fun dispatch(tag: Tag, notify: (String) -> Unit = UiEvents::post, allowOverride: Boolean = true) {
        val uid = NfcHelper.uid(tag)
        Log.d("TapLockNfc", "Tag tapped: uid=$uid techs=${tag.techList.joinToString { it.substringAfterLast('.') }}")
        if (NfcHelper.hasRandomUid(tag)) {
            CardProbe.logAsync(tag)
            notify(NfcHelper.RANDOM_UID_MESSAGE)
            return
        }
        val handler = if (allowOverride) override else null
        if (handler != null) {
            handler(tag)
        } else {
            notify(Actions.scan(KeyType.NFC, uid).message)
        }
    }
}
