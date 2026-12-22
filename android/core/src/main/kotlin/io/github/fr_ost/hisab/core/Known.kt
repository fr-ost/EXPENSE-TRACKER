package io.github.fr_ost.hisab.core

/**
 * Where an entry lands against an account's latest known balance, to explain
 * it before saving ("already includes this date"). The ledger decides; this
 * mirrors its order within a day (the website's src/lib/known-balance.ts).
 */
data class KnownBalance(
    val date: String,
    /** "HH:MM" when known; to the second for one recorded as it was seen ("HH:MM:SS"), so what follows in the same minute comes after it. */
    val time: String?,
    /** The opening balance (the start of its day) rather than a balance update. */
    val opening: Boolean,
) {
    /**
     * Whether something dated `date` (at `time`, null when none) lands before
     * this known balance, which then already includes it. Without a time, an
     * entry recorded today counts from now, and one for an earlier day from
     * the end of that day.
     */
    fun includes(date: String, time: String?, today: String): Boolean {
        if (date != this.date) return date < this.date
        if (opening) return false
        if (time != null) return if (this.time != null) time <= this.time else this.date != today
        return date != today && this.time == null
    }

    companion object {
        fun latest(account: Account, lastUpdate: Checkpoint?): KnownBalance =
            if (lastUpdate == null || lastUpdate.date < account.openingDate) {
                KnownBalance(account.openingDate, "00:00", opening = true)
            } else {
                KnownBalance(lastUpdate.date, lastUpdate.time ?: lastUpdate.loggedTime, opening = false)
            }

        /**
         * The latest moment a balance is known to have been true — for one
         * from an SMS, when the message was sent. An older message doesn't
         * become the account's balance.
         */
        fun reported(account: Account, lastUpdate: Checkpoint?): KnownBalance {
            val date = lastUpdate?.let { it.messageDate ?: it.date }
            if (lastUpdate == null || date == null || date < account.openingDate) return KnownBalance(account.openingDate, "00:00", opening = true)
            val time = if (lastUpdate.messageDate != null) lastUpdate.messageTime else lastUpdate.time ?: lastUpdate.loggedTime?.take(5)
            return KnownBalance(date, time, opening = false)
        }
    }
}
