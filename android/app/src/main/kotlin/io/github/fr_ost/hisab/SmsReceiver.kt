package io.github.fr_ost.hisab

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.provider.Telephony
import io.github.fr_ost.hisab.phone.SmsReading
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * Every SMS the phone receives passes through here while automatic reading
 * is on. Bank and wallet messages about money are read into the ledger, on
 * this phone (SmsImport.receive); everything else is left alone and never
 * read any further. Nothing is sent anywhere.
 */
class SmsReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Telephony.Sms.Intents.SMS_RECEIVED_ACTION) return
        val app = context.applicationContext as HisabApplication
        if (!app.preferences.readsSms.value) return
        val parts = Telephony.Sms.Intents.getMessagesFromIntent(intent).orEmpty().mapNotNull { part ->
            val body = part?.messageBody ?: return@mapNotNull null
            val sender = part.originatingAddress ?: part.displayOriginatingAddress ?: return@mapNotNull null
            IncomingSms(sender, body, part.timestampMillis.takeIf { it > 0 } ?: System.currentTimeMillis())
        }
        val messages = SmsFilter.join(parts).filter { SmsFilter.reads(it.sender, it.body) }
        if (messages.isEmpty()) return

        // A moment's work, off the main thread.
        val pending = goAsync()
        CoroutineScope(Dispatchers.Default).launch {
            try {
                SmsReading.read(app, messages)
            } catch (_: Exception) {
                // Nothing was saved (the phone's storage is full, say). The message is still in
                // the inbox: SmsReading.catchUp reads it the next time Hisab opens.
            } finally {
                pending.finish()
            }
        }
    }
}
