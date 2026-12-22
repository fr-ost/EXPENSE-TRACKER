package io.github.fr_ost.hisab.ui.about

/**
 * The app's privacy policy: what it says here and in docs/privacy-android.md
 * (what Google Play links to) is the same, word for word but for the contact;
 * PolicyTest compares them. A line beginning with "- " is an item of a list,
 * words between ** stand out. It must say exactly what the app does: a change
 * to what Hisab reads, keeps, shows or writes changes it too, with a new date.
 */
object Policy {
    const val TITLE = "Hisab for Android — privacy policy"
    const val ADDRESS = "https://github.com/fr-ost/EXPENSE-TRACKER/blob/main/docs/privacy-android.md"
    const val UPDATED = "22 December 2026"

    class Section(val title: String, vararg lines: String) {
        val lines: List<String> = lines.toList()
    }

    val OPENING = listOf(
        "Hisab is a personal ledger that works on your phone, without internet. This privacy policy says what the app keeps, where, and why. It is for the Android app Hisab (io.github.fr_ost.hisab); Hisab's website has a policy of its own.",
    )

    val SECTIONS = listOf(
        Section(
            "In short",
            "- **Everything you record stays on this phone.** The app has no permission to use the internet, so it can't send anything anywhere. There is no account, and the people who make Hisab never see your data.",
            "- **SMS are used only if you turn that on**: only ones from banks and wallets about money, and only on this phone.",
            "- **Backups and reports go only where you put them.**",
            "- No ads, no analytics, no tracking. Nothing is collected, sold or shared.",
        ),
        Section(
            "What you record",
            "What you enter is kept: your accounts and balances, your transactions with their dates, descriptions and notes, categories, budgets, recurring transactions, exchange rates, your name if you give one, and your settings. Hisab also remembers when each was last changed, small things like the account you used last, and a random number that stands for this installation.",
            "All of it is in the app's own storage on this phone, which other apps can't open. Android's own backups, and its copying to a new phone, leave it out.",
            "You can put a lock on Hisab. Of a PIN only a scrambled form is kept (a salted, slow hash), never in a backup. When the phone's own fingerprint, face or screen lock opens Hisab, Android does the checking: Hisab is only told yes or no.",
            "Text you paste into Hisab, or share with it from another app, is read on this phone. Hisab looks at the clipboard only when you tap Paste.",
        ),
        Section(
            "Bank and wallet SMS",
            "This is off until you turn it on in Hisab and allow it when Android asks. Hisab works without it: you can enter everything by hand, or paste a message.",
            "**Which messages.** Hisab checks, on this phone, who sent a message and whether it is about money. It reads on only when the message comes from a name like bKash or a short number like 16216, never from an ordinary phone number, and mentions an amount of money or a balance. Messages from people, verification codes and all other messages are left alone, and nothing of them is kept.",
            "**When.** New messages are read as they arrive, **also while Hisab is closed or not in use**. When you open Hisab, it catches up on those that came while it couldn't run or wasn't allowed to read them, at most 30 days back. The last 30 days of your inbox are read at once only when you ask for that.",
            "**What is kept:**",
            "- A message about money that has just come is kept until Hisab has read it, usually for less than a second.",
            "- A clear message becomes a transaction: the amount, the date, who it was with, a fee, and the balance the bank reports. The text of the message is kept as the transaction's note.",
            "- A message Hisab isn't sure about waits on Import SMS, with its text, sender and time, until you add or skip it. At most the newest 2,000 wait.",
            "- Of a message you skip, only a fingerprint is kept (a number worked out from its text), so that it isn't offered again.",
            "- Nothing is kept of a message that turns out to be about no transaction and no balance.",
            "- The senders you tell Hisab to ignore are remembered, and so is which bank or wallet a sender is, once you have added a message from it.",
            "Messages are read on this phone and never sent anywhere. You can turn this off at any time on Import SMS, or take the permission away in Android's settings. What was added stays until you delete it.",
        ),
        Section(
            "Notifications and the home screen",
            "If you allow notifications, Hisab can tell you which transactions it added from SMS, how many messages wait for a look, and when a budget is nearly or fully used, and remind you to record the day at a time you choose.",
            "They show amounts and names. With a lock on Hisab they only say that something was added, or that a budget is nearly used, unless you allow the details; while amounts are hidden, they never show them. If your phone hides sensitive notifications on its lock screen, the amounts aren't shown there either.",
            "The widget for the home screen shows your total balance and this month's spending, and dots instead while Hisab has a lock or amounts are hidden.",
        ),
        Section(
            "Backups and other files",
            "Hisab keeps copies by itself, in its own storage on this phone: one for each of the last 10 days on which something changed, and what was here before you restored a backup. If the phone's storage ever damages your records, what is left of them is set aside there too, until you restore a backup.",
            "When you choose a file or a folder for backups, Hisab saves your backup there after every change, until you stop it. You can also save or share a backup once, and make reports and lists (PDF, Excel, CSV) to save, share or print. They go only where you put them. If that is a storage app, such as Google Drive, or an app you share the file with, what that app does with it is covered by its own privacy policy.",
            "**These files aren't encrypted: whoever has one can read it.** A backup has in it everything you have recorded, also the text of bank and wallet SMS that is kept as notes. Reports and lists have in them what you see on the screen, amounts you have hidden included, and lists of transactions their notes too. Your PIN is never in a file.",
            "To save, share or print a file, Hisab first makes it in its own storage. It deletes it there after a day, when you next open Hisab.",
        ),
        Section(
            "If Hisab stops unexpectedly",
            "Hisab then keeps a short note about what went wrong on this phone: the kind of error, the place in the program, the version of Hisab and of Android, and the make and model of the phone. No amounts, names or messages are in it. You see it when you next open Hisab, and it is deleted when you close it. Nobody gets it unless you copy or share it yourself.",
            "Google Play tells the makers of every app how often it is installed and, from people who let Android share usage and diagnostics, when it stopped unexpectedly: what went wrong, where in the program, and on what kind of phone. That comes from Google, not from Hisab, and Google's own privacy policy covers it.",
        ),
        Section(
            "What Hisab asks Android for",
            "- **Receive SMS and read SMS**: for bank and wallet messages, as described above. Asked for only when you turn that on.",
            "- **Notifications**: for the ones described above.",
            "- **Run at startup**: only so that, after the phone restarts, the daily reminder goes on, a message or a backup Hisab hadn't finished with is taken up again, and Hisab can tell whether messages reach it late.",
            "- **Fingerprint and face unlock**: only so that Android can open Hisab's lock for you.",
            "- **Not the internet.** Without that permission no app can send or receive anything over it.",
        ),
        Section(
            "How long it is kept, and deleting it",
            "What you record stays until you delete it. What you delete is really erased; only a number that stood for it is left, so that the same SMS or recurring transaction isn't added again. The copies Hisab keeps by itself still have it until others take their place: those of the last 10 days on which something changed, and what was here before you restored a backup.",
            "**Erase everything** in Hisab's settings deletes all of it at once, the copies and the messages that wait included; only the random number that stands for this installation stays. Uninstalling Hisab, or clearing its storage in Android's settings, deletes everything Hisab has on this phone.",
            "Files you have saved or shared are yours to delete, wherever you put them.",
        ),
        Section(
            "Children",
            "Hisab is for adults who look after their own money. It isn't meant for children.",
        ),
        Section(
            "Changes",
            "When this policy changes, the new text comes with the app and is published at the same address on the web, with a new date.",
        ),
        Section(
            "Contact",
            "Questions about this policy or your data: through Hisab's page on Google Play or GitHub.",
        ),
    )

    /** The contact as the published text has it: the person who publishes the app fills it in. */
    const val CONTACT_ON_THE_WEB = "Hisab is published by [your name, as on Google Play]. Questions about this policy or your data: [your contact email], or through Hisab's page on Google Play or GitHub."
}
