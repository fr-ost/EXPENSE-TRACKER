package io.github.fr_ost.hisab

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.provider.Telephony
import io.github.fr_ost.hisab.phone.SmsReading
import io.github.fr_ost.hisab.phone.work
import io.github.fr_ost.hisab.ui.lock.missesScreenLock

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
        runCatching { missesScreenLock(app) }
        if (!app.preferences.readsSms.value) return
        val now = System.currentTimeMillis()
        // A message in several parts comes with all of them at once.
        val parts = runCatching { Telephony.Sms.Intents.getMessagesFromIntent(intent) }.getOrNull().orEmpty().mapNotNull { part ->
            val body = part?.messageBody ?: return@mapNotNull null
            val sender = part.originatingAddress ?: part.displayOriginatingAddress ?: return@mapNotNull null
            IncomingSms(sender, body, SmsReading.moment(app, part.timestampMillis, now))
        }
        val messages = SmsFilter.join(parts).filter { SmsFilter.reads(it.sender, it.body) }
        if (messages.isNotEmpty()) work(app) { SmsReading.arrived(app, messages) }
    }
}
