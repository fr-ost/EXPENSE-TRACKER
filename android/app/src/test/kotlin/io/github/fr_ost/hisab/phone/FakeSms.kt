package io.github.fr_ost.hisab.phone

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.ProviderInfo
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.provider.Telephony
import io.github.fr_ost.hisab.IncomingSms
import java.io.ByteArrayOutputStream
import java.time.Instant
import java.time.ZoneOffset
import org.robolectric.Robolectric
import org.robolectric.shadows.ShadowContentResolver

/** Text messages as a phone hands them out: the broadcast when one comes, and the inbox. */
object FakeSms {
    /** The broadcast for one message, in as many parts as the network needs for it. */
    fun arrives(sender: String, text: String, sentAt: Long = System.currentTimeMillis()): Intent {
        val pieces = text.chunked(if (text.length > 70) 67 else 70)
        val pdus = pieces.mapIndexed { index, piece -> pdu(sender, piece, sentAt, if (pieces.size > 1) byteArrayOf(5, 0, 3, 42, pieces.size.toByte(), (index + 1).toByte()) else null) }
        return Intent(Telephony.Sms.Intents.SMS_RECEIVED_ACTION).putExtra("pdus", pdus.toTypedArray<Any>()).putExtra("format", "3gpp")
    }

    /** An SMS-DELIVER as the network sends it (3GPP TS 23.040), its text in 16-bit letters. */
    private fun pdu(sender: String, text: String, sentAt: Long, header: ByteArray?): ByteArray {
        val out = ByteArrayOutputStream()
        out.write(0)
        out.write(if (header == null) 0x04 else 0x44)
        if (sender.startsWith("+")) {
            val digits = sender.drop(1)
            out.write(digits.length)
            out.write(0x91)
            digits.padEnd(digits.length + digits.length % 2, 'F').chunked(2).forEach { out.write(it.reversed().toInt(16)) }
        } else {
            // A name: seven bits a letter, packed.
            val bits = sender.flatMap { letter -> (0..6).map { letter.code shr it and 1 } }
            out.write((bits.size + 3) / 4)
            out.write(0xD0)
            bits.chunked(8).forEach { byte -> out.write(byte.withIndex().sumOf { (place, bit) -> bit shl place }) }
        }
        out.write(0)
        out.write(0x08)
        val time = Instant.ofEpochMilli(sentAt).atOffset(ZoneOffset.UTC)
        for (value in listOf(time.year % 100, time.monthValue, time.dayOfMonth, time.hour, time.minute, time.second, 0)) out.write(value % 10 shl 4 or value / 10)
        val body = (header ?: ByteArray(0)) + text.toByteArray(Charsets.UTF_16BE)
        out.write(body.size)
        out.write(body)
        return out.toByteArray()
    }

    /** The phone's inbox. */
    class Inbox : ContentProvider() {
        /** In it since, in the order they came. */
        val messages = mutableListOf<IncomingSms>()
        /** When each was sent, where that differs. */
        val sent = HashMap<IncomingSms, Long>()
        var fails = false
        /** Android's own answer when the program that keeps the messages has just fallen over: nothing, and no error. */
        var silent = false
        var queries = 0

        override fun onCreate() = true

        override fun query(uri: Uri, projection: Array<String>?, selection: String?, selectionArgs: Array<String>?, sortOrder: String?): Cursor? {
            queries++
            check(uri == Telephony.Sms.Inbox.CONTENT_URI && selection == "date >= ?" && sortOrder == "date DESC")
            if (fails) throw IllegalStateException("The inbox can't be read")
            if (silent) return null
            return MatrixCursor(projection!!).apply {
                messages.filter { it.receivedAt >= selectionArgs!![0].toLong() }.sortedByDescending { it.receivedAt }
                    .forEach { addRow(arrayOf<Any>(it.sender, it.body, it.receivedAt, sent[it] ?: 0L)) }
            }
        }

        override fun getType(uri: Uri): String? = null
        override fun insert(uri: Uri, values: ContentValues?): Uri? = null
        override fun delete(uri: Uri, selection: String?, selectionArgs: Array<String>?) = 0
        override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<String>?) = 0
    }

    fun inbox(context: Context): Inbox = Robolectric.buildContentProvider(Inbox::class.java).get().also {
        it.attachInfo(context, ProviderInfo().apply { authority = "sms" })
        ShadowContentResolver.registerProviderInternal("sms", it)
    }
}
