package io.github.fr_ost.hisab.ui.about

import io.github.fr_ost.hisab.core.AccountType
import io.github.fr_ost.hisab.core.sms.Providers
import io.github.fr_ost.hisab.data.Backups
import io.github.fr_ost.hisab.data.Store
import io.github.fr_ost.hisab.phone.SmsReading
import io.github.fr_ost.hisab.ui.CURRENCIES
import java.io.File
import java.util.Locale
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/**
 * The policy in the app and docs/privacy-android.md, the page Google Play
 * links to, say the same. Only the contact differs: who publishes the app
 * writes a name and an address into the document.
 */
class PolicyTest {
    private val document = File("../../docs/privacy-android.md")

    @Test
    fun theDocumentSaysWhatTheAppSays() {
        val wanted = written()
        val there = document.takeIf { it.exists() }?.readText().orEmpty()
        if (words(there) == words(wanted)) return
        val made = File("build/privacy-android.md").apply { parentFile?.mkdirs() }
        made.writeText(wanted)
        fail("docs/privacy-android.md isn't what the app says (Policy.kt). What it should be is in ${made.absolutePath}; keep the contact that is there.")
    }

    @Test
    fun theDocumentSaysWhomToAsk() {
        val contact = document.readText().substringAfter("## Contact", "").substringBefore("*Last updated")
        assertTrue("Nobody to ask", contact.isNotBlank() && "Hisab is published by" in contact)
    }

    /** What it says in numbers is what the app goes by. */
    @Test
    fun itsNumbersAreTheOnesOfTheApp() {
        val said = Policy.SECTIONS.flatMap { it.lines }.joinToString("\n")
        for (sentence in listOf(
            "At most the newest ${"%,d".format(Locale.US, Store.MAX_WAITING)} wait.",
            "at most ${SmsReading.RECENT_DAYS} days back.",
            "The last ${SmsReading.RECENT_DAYS} days of your inbox are read",
            "one for each of the last ${Backups.KEEP} days",
            "those of the last ${Backups.KEEP} days",
        )) assertTrue("It doesn't say “$sentence”", sentence in said)
    }

    /** And so is what the store's page promises in numbers. */
    @Test
    fun theStorePageCountsRight() {
        val page = File("../../docs/play/listing.md").readText()
        assertTrue("The currencies", "in taka and ${CURRENCIES.size - 1} other currencies" in page)
        assertTrue("The banks", "more than 40 banks" in page && Providers.ALL.count { it.kind == AccountType.BANK } > 40)
        assertTrue("The days", "the last ${SmsReading.RECENT_DAYS} days when you ask" in page)
    }

    /** The words without their line breaks, and without the contact. */
    private fun words(text: String): List<String> {
        val contact = text.substringAfter("## Contact", "").substringBefore("*Last updated")
        return text.replace(contact, " ").split(Regex("\\s+")).filter { it.isNotEmpty() }
    }

    /** The policy as a document, its lines broken as in the others of docs/. */
    private fun written(): String = buildString {
        append("# ${Policy.TITLE}\n\n")
        append(paragraphs(Policy.OPENING))
        for (section in Policy.SECTIONS) {
            append("## ${section.title}\n\n")
            append(paragraphs(if (section.title == "Contact") listOf(Policy.CONTACT_ON_THE_WEB) else section.lines))
        }
        append("*Last updated: ${Policy.UPDATED}.*\n")
    }

    /** The items of a list stand together, everything else has an empty line after it. */
    private fun paragraphs(lines: List<String>): String = buildString {
        lines.forEachIndexed { index, line ->
            val item = line.startsWith("- ")
            append(broken(line, if (item) "  " else ""))
            append(if (item && lines.getOrNull(index + 1)?.startsWith("- ") == true) "\n" else "\n\n")
        }
    }

    private fun broken(text: String, indent: String): String {
        val lines = mutableListOf(StringBuilder())
        for (word in text.split(' ')) {
            if (lines.last().length + 1 + word.length > 76 && lines.last().isNotBlank()) lines += StringBuilder(indent)
            if (lines.last().isNotBlank()) lines.last().append(' ')
            lines.last().append(word)
        }
        return lines.joinToString("\n")
    }
}
