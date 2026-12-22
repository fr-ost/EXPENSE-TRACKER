package io.github.fr_ost.hisab.phone

import android.content.BroadcastReceiver
import android.util.Log
import io.github.fr_ost.hisab.HisabApplication
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** How long Android lets a receiver work, with some time to spare: 10 seconds for an SMS, which comes with priority, longer for the others. */
private const val LIMIT = 8_000L

/**
 * What a receiver does away from the main thread. Android is told in time
 * that the receiver is done (it stops an app that takes longer); what isn't
 * finished by then goes on for as long as Hisab runs.
 */
fun BroadcastReceiver.work(app: HisabApplication, what: suspend () -> Unit) {
    val pending = goAsync()
    val job = app.scope.launch { runCatching { what() }.onFailure { Log.e("Hisab", "Not finished in the background", it) } }
    app.scope.launch {
        withTimeoutOrNull(LIMIT) { job.join() }
        pending?.finish()
    }
}
