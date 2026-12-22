package io.github.fr_ost.hisab.data

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import io.github.fr_ost.hisab.core.EntryType
import io.github.fr_ost.hisab.core.Ids
import io.github.fr_ost.hisab.core.sms.SmsCheck
import io.github.fr_ost.hisab.ui.theme.ThemeChoice
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** One remembered choice: read and written as a value, watched as a flow. */
class Pref<T>(initial: T, private val save: (T) -> Unit) {
    private val state = MutableStateFlow(initial)
    val flow: StateFlow<T> = state.asStateFlow()
    var value: T
        get() = state.value
        set(value) {
            state.value = value
            save(value)
        }
}

/**
 * What this phone remembers apart from the ledger: how Hisab looks and
 * behaves here. Never in a backup (the ledger's own preferences — name,
 * currency, number style — are its `Settings` record).
 */
class Preferences(context: Context) {
    private val prefs: SharedPreferences = context.applicationContext.getSharedPreferences("hisab", Context.MODE_PRIVATE)

    private fun flag(key: String, default: Boolean) = Pref(prefs.getBoolean(key, default)) { prefs.edit { putBoolean(key, it) } }

    /** This phone's id among the phones that share a ledger. */
    val device: String = prefs.getString("device", null) ?: Ids.new().take(8).also { prefs.edit { putString("device", it) } }

    val theme = Pref(ThemeChoice.entries.firstOrNull { it.name == prefs.getString("theme", null) } ?: ThemeChoice.SYSTEM) { prefs.edit { putString("theme", it.name) } }

    /** The first start isn't finished: its next step shows again when Hisab opens. */
    val welcoming = flag("welcoming", false)

    /** Amounts show as dots until the eye is tapped again. */
    val hideAmounts = flag("hideAmounts", false)

    /** Read bank and wallet messages as they arrive (the person turned it on, and Android allows it). */
    val readsSms = flag("sms.auto", false)

    /** Pasted, shared and waiting messages that are complete and certain are added without a tap. */
    val addsCertainSms = flag("sms.addCertain", true)

    /** The inbox has been read up to here (milliseconds), so Hisab can catch up on what came while it couldn't run. */
    var smsReadUntil: Long
        get() = prefs.getLong("sms.readUntil", 0)
        set(value) = prefs.edit { putLong("sms.readUntil", value) }

    /** When Android last said that the phone had started and been unlocked (milliseconds). */
    var unlockedAt: Long
        get() = prefs.getLong("unlockedAt", 0)
        set(value) = prefs.edit { putLong("unlockedAt", value) }

    /** Messages that were only added when Hisab was opened although the phone was on (`SmsReading.late`), until the person has seen to it. */
    val lateSms = Pref(prefs.getInt("sms.late", 0)) { prefs.edit { putInt("sms.late", it) } }

    /** Senders the person never wants to hear from here, as their names are written. */
    val ignoredSenders = Pref<Set<String>>(prefs.getStringSet("sms.ignored", null)?.toSet().orEmpty()) { prefs.edit { putStringSet("sms.ignored", it) } }

    fun ignores(sender: String): Boolean = SmsCheck.senderKey(sender).let { key -> ignoredSenders.value.any { SmsCheck.senderKey(it) == key } }

    /** The bank or wallet (Provider id, or SmsCheck.NO_PROVIDER) the person has added a message from this sender for. */
    fun trustedFor(sender: String): String? = recall("sms.from.${SmsCheck.senderKey(sender)}")

    fun trust(sender: String, provider: String) = remember("sms.from.${SmsCheck.senderKey(sender)}", provider)

    /** Notifications say amounts and names although Hisab has a lock. */
    val notifyDetails = flag("notifyDetails", false)

    /** Say when a month's budget reaches 80% and 100%. */
    val budgetAlerts = flag("budgetAlerts", true)

    /** The time of day ("21:00") Hisab reminds to record the day's spending, or null. */
    val reminder = Pref(prefs.getString("reminder", null)) { prefs.edit { putString("reminder", it) } }

    /** Small things to remember once: a note put away, the last account used, a budget alert given. */
    fun remember(key: String, value: String?) = prefs.edit { if (value == null) remove(key) else putString(key, value) }

    fun recall(key: String): String? = prefs.getString(key, null)

    /** The account the last new entry of a type was recorded on ("account:" is the name version 2 kept it under). */
    fun lastAccount(type: EntryType): String? = recall("lastAccount.${type.name}") ?: recall("account:${type.name}")

    fun rememberAccount(type: EntryType, accountId: String) = remember("lastAccount.${type.name}", accountId)

    /** Back to how a new installation starts (the phone's id stays). */
    fun clear() {
        prefs.edit {
            clear()
            putString("device", device)
        }
        theme.value = ThemeChoice.SYSTEM
        welcoming.value = false
        hideAmounts.value = false
        readsSms.value = false
        addsCertainSms.value = true
        lateSms.value = 0
        ignoredSenders.value = emptySet()
        notifyDetails.value = false
        budgetAlerts.value = true
        reminder.value = null
    }
}
