package io.github.fr_ost.hisab

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SmsFilterTest {
    @Test
    fun banksAndWalletsSendFromNamesAndShortCodesPeopleFromNumbers() {
        for (sender in listOf("bKash", "NAGAD", "16216", "DBBL", "City Bank", "BRAC-BANK", "16247")) {
            assertTrue(sender, SmsFilter.isBusinessSender(sender))
        }
        for (sender in listOf("+8801712345678", "01712345678", "880 1712-345678", "(017) 1234 5678", "", "  ")) {
            assertFalse(sender, SmsFilter.isBusinessSender(sender))
        }
    }

    @Test
    fun messagesAboutMoneyFromBanksAndWalletsAreRead() {
        val read = listOf(
            "bKash" to "Cash Out Tk 2,000.00 to 01912345678 successful. Fee Tk 37.00. Balance Tk 500.00. TrxID BIT9CD5E6F at 28/09/2026 10:05",
            "CityBank" to "Tk 500.00 spent at SHWAPNO on your A/C **4567. Avl Bal Tk 9,500.00",
            "DBBL" to "Your A/C 1234 is debited with BDT500.00 on 28-SEP-26.",
            "NAGAD" to "Money Received.\nAmount: Tk 1,000.00\nSender: 01712345678\nTxnID: 7A1B2C3D\nBalance: Tk 1,500.00",
            "bKash" to "আপনার অ্যাকাউন্টে ৫০০ টাকা জমা হয়েছে। ব্যালেন্স ১,২০০ টাকা",
            "bKash" to "Your bKash account balance is Tk 8,000.00.",
            "16216" to "Avl Bal: 12,345.67 on 03-Oct-2026",
            "HSBC" to "INR 1,500.00 debited from A/c XX1234. Avl bal INR 10,000.00",
            // The bank's own warning below a payment isn't a code; nor is a card's approval code.
            "CityBank" to "BDT 5,000.00 has been debited from your City Bank A/C ***4567. Never share your OTP, PIN or password with anyone.",
            "EBL" to "BDT 850.00 paid at SHWAPNO with card ***1234. Approval code 123456",
        )
        for ((sender, text) in read) assertTrue(text, SmsFilter.reads(sender, text))
    }

    @Test
    fun peoplesMessagesCodesAndChatterAreLeftAlone() {
        val kept = listOf(
            // A person, however much money they mention.
            "+8801712345678" to "Send me Tk 500 for lunch please",
            "01712345678" to "Balance Tk 200 left, will pay tomorrow",
            // Verification codes, even with an amount in them.
            "bKash" to "Your bKash verification code is 123456. Never share it.",
            "Daraz" to "Use OTP 482913 to pay Tk 1,250 at Daraz. Valid for 5 minutes.",
            "CityBank" to "One-time password for your Tk 5,000 transfer: 77812",
            "bKash" to "আপনার ওটিপি 123456, ৳500 পেমেন্টের জন্য",
            "CityBank" to "Your PIN is 1234 for Tk 500 transaction",
            "Nagad" to "Tk 500 payment to Daraz: your code 482913. Do not share it.",
            // From a business, but not about money.
            "bKash" to "Eid Mubarak from bKash!",
            "GP" to "Your internet pack expires on 30 Sep. Dial *121# for offers.",
            "Global" to "Global offer: 50% off this weekend",
            // Nothing there.
            "bKash" to "   ",
        )
        for ((sender, text) in kept) assertFalse("$sender: $text", SmsFilter.reads(sender, text))
        assertFalse(SmsFilter.reads("bKash", "Tk 500.00 received. " + "x".repeat(SmsFilter.MAX_TEXT)))
    }

    @Test
    fun aWarningAboutCodesIsNoCodeInAnyWords() {
        for (text in listOf(
            "BDT 1,250.00 has been debited from your A/C ***4567 on 22-DEC-26. Do not disclose your PIN, OTP or CVV to anyone.",
            "Your card ***1234 was charged BDT 500.00 at DARAZ. The bank never asks for your OTP or password.",
            "Tk 500.00 sent to 01811112222. TrxID CLM1AB2CD3. বিকাশ কখনো আপনার পিন বা ওটিপি জানতে চায় না।",
            "Payment of BDT 900.00 verified with OTP was successful at DARAZ on 22-DEC-26. Card ***1234.",
        )) assertTrue(text, SmsFilter.reads("CityBank", text))
        for (text in listOf(
            "482913 is your OTP for BDT 1,250.00 at DARAZ. Do not share it with anyone.",
            "Dear Customer, use 482913 to authorise your transaction of BDT 5,000.00.",
            "Your OTP for adding BDT 2,000.00 to bKash is: 482913",
        )) assertFalse(text, SmsFilter.reads("CityBank", text))
    }

    @Test
    fun moneyWithASignIsMoney() {
        for (text in listOf("Your card ***1234 was used for \$12.99 at NETFLIX.COM on 22-DEC-26.", "You spent €45.00 at BOOKING.COM with card ***1234.", "£20 charged to your card ***1234 at STEAM")) assertTrue(text, SmsFilter.reads("EBL", text))
    }

    @Test
    fun bengaliDigitsReadAsAsciiOnes() {
        assertEquals("Tk 1,250.50", SmsFilter.asciiDigits("Tk ১,২৫০.৫০"))
        assertEquals("plain", SmsFilter.asciiDigits("plain"))
    }

    @Test
    fun aLongSmsIsPutBackTogetherFromItsParts() {
        val parts = listOf(
            IncomingSms("bKash", "Cash Out Tk 2,000.00 to 01912345678 successful. ", 1000),
            IncomingSms("NAGAD", "Money Received. Amount: Tk 50.00", 1001),
            IncomingSms("bKash", "Fee Tk 37.00. Balance Tk 500.00.", 1002),
        )
        assertEquals(
            listOf(
                IncomingSms("bKash", "Cash Out Tk 2,000.00 to 01912345678 successful. Fee Tk 37.00. Balance Tk 500.00.", 1000),
                IncomingSms("NAGAD", "Money Received. Amount: Tk 50.00", 1001),
            ),
            SmsFilter.join(parts),
        )
        assertEquals(emptyList<IncomingSms>(), SmsFilter.join(emptyList()))
    }
}
