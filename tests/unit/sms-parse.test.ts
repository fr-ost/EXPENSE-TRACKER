import { describe, expect, it } from "vitest";
import { parseSms, splitMessages } from "@/lib/sms/parse";

const today = "2026-09-28";
const parse = (text: string) => parseSms(text, { today });

describe("mobile wallets", () => {
  it("bKash: money received (no name in the message)", () => {
    const sms = parse(
      "You have received Tk 500.00 from 01712345678. Ref 12. Fee Tk 0.00. Balance Tk 1,010.14. TrxID BIR7ZX2T1B at 27/09/2026 20:03",
    );
    expect(sms).toMatchObject({
      direction: "credit",
      channel: "received",
      amount: "500.00",
      currency: "BDT",
      fee: null,
      balance: "1010.14",
      date: "2026-09-27",
      time: "20:03",
      counterparty: "01712345678",
      reference: "BIR7ZX2T1B",
      description: "Received from 01712345678",
      ignored: null,
      confidence: "high",
    });
    expect(sms.provider?.id).toBe("bkash");
  });

  it("bKash: send money with a fee", () => {
    const sms = parse(
      "Send Money Tk 1,000.00 to 01812345678 successful. Ref Rent. Fee Tk 5.00. Balance Tk 2,345.60. TrxID BIS8AB3C4D at 28/09/2026 09:15",
    );
    expect(sms).toMatchObject({
      direction: "debit",
      channel: "send_money",
      amount: "1000.00",
      fee: "5.00",
      balance: "2345.60",
      counterparty: "01812345678",
      description: "Sent to 01812345678",
      date: "2026-09-28",
      time: "09:15",
      confidence: "high",
    });
    expect(sms.categoryHints[0]).toBe("Housing");
  });

  it("bKash: cash out", () => {
    const sms = parse("Cash Out Tk 2,000.00 to 01912345678 successful. Fee Tk 37.00. Balance Tk 500.00. TrxID BIT9CD5E6F at 28/09/2026 10:05");
    expect(sms).toMatchObject({ direction: "debit", channel: "cash_out", amount: "2000.00", fee: "37.00", balance: "500.00", description: "Cash out" });
  });

  it("bKash: merchant payment", () => {
    const sms = parse("Payment Tk 350.00 to Daraz Bangladesh Ltd (01712345678) successful. Balance Tk 1,000.00. TrxID BIU1EF7G8H at 28/09/2026 12:00");
    expect(sms).toMatchObject({ direction: "debit", channel: "payment", amount: "350.00", counterparty: "Daraz Bangladesh Ltd", description: "Daraz Bangladesh Ltd" });
    expect(sms.categoryHints).toContain("Shopping");
  });

  it("bKash: cash in and add money from a bank", () => {
    expect(parse("Cash In Tk 5,000.00 from 01712345678 successful. Fee Tk 0.00. Balance Tk 6,000.00. TrxID BIV2GH9J0K at 27/09/2026 18:45")).toMatchObject({
      direction: "credit",
      channel: "cash_in",
      amount: "5000.00",
    });
    const added = parse(
      "You have received deposit from iBanking of Tk 10,000.00 from City Bank. Fee Tk 0.00. Balance Tk 12,000.00. TrxID BIW3JK1L2M at 26/09/2026 11:11",
    );
    expect(added).toMatchObject({ direction: "credit", channel: "add_money", amount: "10000.00", description: "Add money from City Bank" });
    expect(added.provider?.id).toBe("bkash");
    expect(added.otherProvider?.id).toBe("city");
  });

  it("Nagad: multi-line alert with labelled fields", () => {
    const sms = parse("Money Received.\nAmount: Tk 500.00\nSender: 01712345678\nRef: N/A\nTxnID: 71A2B3C4\nBalance: Tk 1,234.56\n28/09/2026 14:30");
    expect(sms).toMatchObject({
      direction: "credit",
      amount: "500.00",
      balance: "1234.56",
      counterparty: "01712345678",
      reference: "71A2B3C4",
      date: "2026-09-28",
      time: "14:30",
    });
    expect(sms.provider?.id).toBe("nagad");

    const cashOut = parse("Cash Out Successful.\nAmount: Tk 2,000.00\nFee: Tk 23.00\nTxnID: 72B3C4D5\nBalance: Tk 1,211.56\n28/09/2026 15:10");
    expect(cashOut).toMatchObject({ direction: "debit", channel: "cash_out", amount: "2000.00", fee: "23.00", ignored: null });
  });

  it("Rocket: amount glued to Tk, 12-hour time, sender's wallet after A/C", () => {
    const sms = parse(
      "Tk500.00 received from A/C:01712345678-9. Fee:Tk0, Your A/C Balance: Tk1,234.56 TxnId:1234567890 Date:28-SEP-26 02:30:45 pm.",
    );
    expect(sms).toMatchObject({
      direction: "credit",
      amount: "500.00",
      fee: null,
      balance: "1234.56",
      date: "2026-09-28",
      time: "14:30",
      counterparty: "01712345678",
      accountDigits: null,
    });
    expect(sms.provider?.id).toBe("rocket");
  });
});

describe("banks and cards", () => {
  it("DBBL: account debit with masked account number", () => {
    const sms = parse("Dear Customer, your A/C 123.***.4567 has been debited by BDT 2,500.00 on 28-09-2026 13:05. Avl Bal BDT 45,000.00. Thank you. DBBL");
    expect(sms).toMatchObject({ direction: "debit", amount: "2500.00", balance: "45000.00", accountDigits: "4567", date: "2026-09-28", time: "13:05", confidence: "high" });
    expect(sms.provider?.id).toBe("dbbl");
  });

  it("card purchase at a merchant", () => {
    const sms = parse("Your Card ending 1234 has been used for BDT 1,250.00 at DARAZ BD on 28-Sep-2026 14:22:10. Available limit BDT 98,750.00");
    expect(sms).toMatchObject({
      direction: "debit",
      channel: "payment",
      amount: "1250.00",
      // An available limit is not what the card holds: it never becomes a balance.
      balance: null,
      limit: "98750.00",
      counterparty: "Daraz BD",
      accountDigits: "1234",
      isCard: true,
      date: "2026-09-28",
      time: "14:22",
      confidence: "high",
    });
  });

  it("ATM withdrawal", () => {
    const sms = parse("Your A/C ***4567 is debited with BDT 3,000.00 on 28-09-2026 at 10:22:15 (ATM Withdrawal). Available Balance: BDT 12,345.67. BRAC Bank");
    expect(sms).toMatchObject({ direction: "debit", channel: "atm", amount: "3000.00", balance: "12345.67", accountDigits: "4567", counterparty: null, description: "ATM withdrawal" });
    expect(sms.provider?.id).toBe("brac");
  });

  it("salary credit with lakh grouping", () => {
    const sms = parse("Dear Valued Customer, BDT 50,000.00 has been credited to your A/C **5678 on 28-SEP-2026 for Salary. Current balance is BDT 1,20,000.00. City Bank");
    expect(sms).toMatchObject({ direction: "credit", channel: "salary", amount: "50000.00", balance: "120000.00", accountDigits: "5678" });
    expect(sms.categoryHints[0]).toBe("Salary");
    expect(sms.provider?.id).toBe("city");
  });

  it("foreign-currency card charge", () => {
    const sms = parse("Dear Customer, Your EBL Card ****1234 has been charged USD 12.99 at NETFLIX.COM on 28/09/26 20:15. Avl limit BDT 1,50,000.00");
    expect(sms).toMatchObject({ direction: "debit", amount: "12.99", currency: "USD", counterparty: "netflix.com", accountDigits: "1234", date: "2026-09-28", time: "20:15" });
    expect(sms).toMatchObject({ balance: null, limit: "150000.00" });
    expect(sms.categoryHints[0]).toBe("Subscriptions");
    expect(sms.provider?.id).toBe("ebl");
  });

  it("Islami Bank: debit with the account number's last digits", () => {
    const sms = parse("Your A/C No. XXX12345 Debited BDT 5,000.00 on 28-SEP-2026 ATM Cash Withdrawal. Balance BDT 20,000.00 -IBBL");
    expect(sms).toMatchObject({ direction: "debit", channel: "atm", amount: "5000.00", balance: "20000.00", accountDigits: "2345" });
    expect(sms.provider?.id).toBe("ibbl");
  });

  it("refund to a card", () => {
    const sms = parse("Refund of BDT 850.00 from FOODPANDA has been credited to your card ending 1234 on 27-09-2026.");
    expect(sms).toMatchObject({ direction: "credit", channel: "refund", amount: "850.00", counterparty: "Foodpanda", description: "Refund from Foodpanda", date: "2026-09-27" });
  });

  it("Dr/Cr style statement line with a POS merchant", () => {
    const sms = parse("A/C *4567 Dr BDT 1,200.00 on 28/09/2026 POS SHWAPNO GULSHAN. Bal BDT 9,800.00 Cr");
    expect(sms).toMatchObject({ direction: "debit", amount: "1200.00", balance: "9800.00", counterparty: "Shwapno Gulshan", accountDigits: "4567" });
    expect(sms.categoryHints).toContain("Groceries");
  });

  it("withdrawal via ATM with a 3-digit account suffix and 2-digit year", () => {
    const sms = parse("Dear Sir, BDT 1,000.00 withdrawn from your A/C 0123***789 via ATM on 28-09-26 11:45. Bal: BDT 10,000.00");
    expect(sms).toMatchObject({ direction: "debit", channel: "atm", amount: "1000.00", accountDigits: "789", date: "2026-09-28", time: "11:45" });
  });

  it("Bengali alert with Bengali digits", () => {
    const sms = parse("আপনার অ্যাকাউন্ট থেকে ৫০০ টাকা উত্তোলন করা হয়েছে। তারিখ: ২৮/০৯/২০২৬");
    expect(sms).toMatchObject({ direction: "debit", amount: "500.00", currency: "BDT", date: "2026-09-28", ignored: null });
  });

  it("a balance written without a currency still counts", () => {
    const bare = parse("Your A/C ***4567 has been debited by BDT 500.00 on 28-09-2026 10:15. Avl Bal: 12,345.67. Thank you");
    expect(bare).toMatchObject({ amount: "500.00", balance: "12345.67", balanceCurrency: "BDT" });
    const bangla = parse("আপনার অ্যাকাউন্ট থেকে ৫০০ টাকা উত্তোলন করা হয়েছে। ব্যালেন্স ১২০০.৫০। তারিখ: ২৮/০৯/২০২৬");
    expect(bangla).toMatchObject({ amount: "500.00", balance: "1200.50" });
    // Neither a date nor a limit is a balance.
    expect(parse("BDT 500.00 debited from A/C **4567 on 28-09-2026. Balance as on 28-09-2026").balance).toBeNull();
    expect(parse("Card **1234 used for BDT 500.00 at DARAZ on 28-09-2026. Available limit 9,500.00").balance).toBeNull();
  });
});

describe("dates", () => {
  it("fills in the year for dates without one, never landing in the future", () => {
    expect(parse("BDT 100.00 debited from your A/C **1234 on 28 Sep at 10:15").date).toBe("2026-09-28");
    expect(parse("BDT 100.00 debited from your A/C **1234 on 30 Dec").date).toBe("2025-12-30");
  });

  it("reads month-first dates when day-first is impossible", () => {
    expect(parse("Tk 100 debited from your A/C **1234 on 09/28/2026").date).toBe("2026-09-28");
    expect(parse("Tk 100 debited from your A/C **1234 on 05/09/2026").date).toBe("2026-09-05");
  });

  it("leaves the date empty when the message has none", () => {
    expect(parse("Tk 500/- has been debited from your A/C **1234 for POS purchase.")).toMatchObject({ amount: "500.00", date: null, time: null });
  });
});

describe("messages that aren't transactions", () => {
  it("skips verification codes, adverts, failures, reminders and balance-only messages", () => {
    expect(parse("Your OTP for transaction of BDT 1,250.00 at DARAZ is 123456. Do not share it with anyone.").ignored).toBe("otp");
    expect(parse("Get 20% cashback on Daraz payment with bKash! Offer valid till 30 Sep. T&C apply. Dial *247#").ignored).toBe("promo");
    expect(parse("Your transaction of Tk 500.00 to 01712345678 has failed due to insufficient balance.").ignored).toBe("failed");
    expect(parse("Your credit card bill of BDT 12,500.00 is due on 05-Oct-2026. Minimum due BDT 1,250.00. Please pay by due date.").ignored).toBe("reminder");
    expect(parse("Your current balance is Tk 1,500.00.").ignored).toBe("no_amount");
    expect(parse("Hello! How are you?").ignored).toBe("no_amount");
  });

  it("treats a completed transaction with a cashback note as a transaction", () => {
    const sms = parse("Payment Tk 500.00 to Chaldal successful. Cashback Tk 10.00. Balance Tk 90.00. TrxID BIX4LM5N6P at 28/09/2026 16:00");
    expect(sms).toMatchObject({ ignored: null, direction: "debit", amount: "500.00", balance: "90.00" });
  });
});

describe("verification codes, and warnings about them", () => {
  it("a warning under an alert doesn't hide the transaction", () => {
    expect(
      parse("BDT 1,250.00 spent at SHWAPNO with your City Bank card ***4567 on 20-DEC-26. Avl Bal BDT 48,750.00. Never share your OTP, PIN or CVV with anyone."),
    ).toMatchObject({
      ignored: null,
      direction: "debit",
      channel: "payment",
      amount: "1250.00",
      balance: "48750.00",
      counterparty: "Shwapno",
      accountDigits: "4567",
      isCard: true,
      date: "2026-12-20",
      confidence: "high",
    });
    expect(
      parse("You have received Tk 500.00 from 01712345678. Fee Tk 0.00. Balance Tk 1,010.14. TrxID BIR7ZX2T1B at 27/09/2026 20:03. bKash never asks for your PIN or OTP."),
    ).toMatchObject({ ignored: null, direction: "credit", amount: "500.00", balance: "1010.14", counterparty: "01712345678", confidence: "high" });
    expect(parse("আপনার অ্যাকাউন্ট থেকে ৫০০ টাকা উত্তোলন করা হয়েছে। ব্যালেন্স ১,২০০ টাকা। তারিখ: ২৮/০৯/২০২৬। আপনার পিন, পাসওয়ার্ড বা ওটিপি কাউকে বলবেন না।")).toMatchObject({
      ignored: null,
      direction: "debit",
      amount: "500.00",
      balance: "1200.00",
      date: "2026-09-28",
    });
  });

  it("nor does a warning say anything about the transaction", () => {
    // "To anyone" isn't who was paid, and an "ATM PIN" makes it no cash withdrawal.
    expect(parse("BDT 500.00 debited from your A/C ***4567 on 28-09-2026. Never disclose your PIN/OTP to anyone.")).toMatchObject({ ignored: null, counterparty: null, description: "Debit" });
    expect(parse("Tk 850.00 paid at SHWAPNO from your A/C ***4567 on 28-09-2026. Don't share your ATM card PIN, OTP or internet banking password.")).toMatchObject({
      ignored: null,
      channel: "payment",
      isCard: false,
      description: "Shwapno",
    });
    // Above or below the alert, with or without a full stop between them: it reads as it does alone.
    const alert = "BRAC Bank: BDT 500.00 debited from your A/C ***4567 on 28-09-2026 13:05. Avl Bal BDT 45,000.00.";
    const alone = parse(alert);
    expect(alone).toMatchObject({ ignored: null, amount: "500.00", balance: "45000.00", confidence: "high" });
    for (const warning of [
      "Never share your OTP, PIN or password with anyone.",
      "Please do not disclose your card number, 3 digit CVV or OTP to anyone, even to bank officials.",
      "Keep your OTP and ATM PIN secret.",
      "BRAC Bank will never call you for OTP, PIN or password.",
      "Beware of calls from fraudsters asking for OTP!",
      "No one from the bank asks for your verification code",
      "আপনার পিন ও ওটিপি গোপন রাখুন।",
      "পিন/ওটিপি কাউকে বলবেন না।",
      "কার্ডের পিন বা পাসওয়ার্ড কারো সাথে শেয়ার করবেন না",
      "Protect your card and OTP.",
      "ওটিপি দেবেন না।",
    ]) {
      for (const text of [`${alert} ${warning}`, `${alert.slice(0, -1)} ${warning}`, `${warning}\n${alert}`]) {
        expect({ ...parse(text), text: alert }, text).toEqual(alone);
      }
    }
    expect(parse("Never share your bKash PIN or OTP with anyone.").ignored).toBe("no_amount");
    // What went wrong is no warning.
    expect(parse("Payment of Tk 500.00 to DARAZ on 28-09-2026. Not successful due to wrong PIN.").ignored).toBe("failed");
  });

  it("a message that gives a code is ignored, whatever amount it names", () => {
    for (const text of [
      "Your OTP for the transaction of BDT 500.00 is 482913",
      "Your OTP is 482913. Amount BDT 1,250.00 at DARAZ, card ending 1234. Never share your OTP with anyone.",
      "482913 is your verification code for BDT 1,250.00 at DARAZ with City Bank Card ***1234. Valid for 3 minutes.",
      "482913 is your City Bank Ltd. one-time password. BDT 1,250.00 will be spent at DARAZ on 28-09-2026.",
      "Do not share OTP 482913 with anyone. Purchase of BDT 1,250.00 at DARAZ with City Bank card ending 1234.",
      "Use code 482913 to complete your payment of BDT 1,250.00 at DARAZ with card ending 1234. Valid for 3 min.",
      "Enter the 6-digit code 482913 to confirm your payment of BDT 1,250.00 to DARAZ.",
      "482913 is your authorization code for BDT 1,250.00 at DARAZ on card 1234.",
      "Your TAC is 482913 for fund transfer of BDT 5,000.00 from A/C ***4567.",
      "Your one-time password (OTP) for BDT 1,250.00 at DARAZ on 28-SEP-26 14:30 is: 482913.",
      "Your OTP for payment of Tk. 500.00 to STAR TECH LTD. from A/C No. 1234 is 482913",
      "Your OTP is valid for 3 minutes: 482913. Payment of BDT 1,250.00 to DARAZ.",
      "One-time password for your Tk 5,000 transfer: 77812",
      "Tk 500 payment to Daraz: your code 482913. Do not share it.",
      "Your OTP is:\n482 913\nTk 500 payment to Daraz",
      "Confirm your Tk 500 payment to Daraz with 482913. Do not share this code with anyone.",
      "আপনার ওটিপি ৪৮২৯১৩, ৳৫০০ পেমেন্টের জন্য। ওটিপি কাউকে বলবেন না।",
      "৪৮২৯১৩ আপনার বিকাশ ভেরিফিকেশন কোড। DARAZ-এ ৳১,২৫০ পেমেন্ট করতে ব্যবহার করুন।",
      "আপনার বিকাশ কোড 482913। DARAZ-এ ৳1,250.00 পেমেন্ট করতে কোডটি ব্যবহার করুন। কাউকে বলবেন না।",
      "আপনার কার্ড থেকে ১,২৫০ টাকা পেমেন্টের পাসওয়ার্ড হলো: ৪৮২৯১৩",
      "Cash withdrawal code 482913 for BDT 5,000.00. PIN 1234. Valid 24 hours",
      "Dear customer, your new ATM PIN is 4829. BDT 57.50 has been debited from your A/C ***4567",
      // Whatever the wording: it speaks of a code, and there is a number that is nothing else (no money has moved yet).
      "482913 | City Bank OTP | BDT 1,250.00 | DARAZ",
      "City Bank OTP for BDT 1,250.00 at DARAZ with card ending 4567\n482913",
      "Your OTP has been generated: please type 482913 on the page to pay BDT 1,250.00 to DARAZ",
      "482913 Never share your OTP. BDT 1,250.00 at DARAZ on 28-09-2026",
      "ওটিপি - DARAZ - ৳১,২৫০ - ৪৮২৯১৩",
      "৳১,২৫০ পেমেন্ট করতে ৪৮২৯১৩ লিখুন। ওটিপি কাউকে দেবেন না।",
    ]) {
      expect(parse(text).ignored, text).toBe("otp");
    }
  });

  it("one that only speaks of a code isn't, but it is never certain", () => {
    for (const text of [
      // No money has moved yet: a linked phone must not add these by itself.
      "Dear Customer, an OTP has been sent to your registered mobile for BDT 5,000.00 fund transfer from your A/C ***4567 on 28-09-2026.",
      "City Bank: a one-time password has been sent to your email for the card payment of BDT 1,250.00 at DARAZ on 28-09-2026.",
      // Here it has, and the number is no code.
      "BDT 1,250.00 purchased at DARAZ with your City Bank Card ***1234 on 28-SEP-26, verified by OTP. Ref No: 482913",
      "BDT 1,250.00 purchased at DARAZ with your City Bank Card ***1234 on 28-SEP-26 using OTP for online payment, Trace No: 482913",
      "BDT 1,250.00 paid with OTP at DARAZ from your A/C 12345678 on 28 Sep 2026 14:05. Bal: 48750. Not you? Call 16234",
      "BDT 1,250.00 purchased at SHWAPNO 4829 on 28-09-2026 with your card ***4567, verified by OTP. Avl Bal BDT 48,750.00",
    ]) {
      expect(parse(text), text).toMatchObject({ ignored: null, direction: "debit", confidence: "medium" });
    }
  });

  it("a number that is something else is no code", () => {
    for (const text of [
      "BDT 1,250.00 purchased at DARAZ with your City Bank Card ***1234 on 28-SEP-26. Approval code 482913.",
      "BDT 1,250.00 purchased at DARAZ with your City Bank Card ***1234 on 28-SEP-26. Never share your PIN/OTP with anyone, helpline: 16234",
      "BDT 1,250.00 purchased at DARAZ with your City Bank Card ***1234 on 28-SEP-26. For help call 16234\nYour OTP is only for you, never share it.",
    ]) {
      expect(parse(text), text).toMatchObject({ ignored: null, direction: "debit", amount: "1250.00", counterparty: "Daraz", confidence: "high" });
    }
    // A number of the shop's own under a warning, a year, a QR code; a PIN or some code that is spoken of but not given.
    for (const text of [
      "Tk 500.00 spent at SHOP 4829 with your card ***4567 on 28-09-2026. Not you? Change your PIN at once or call 16234.",
      "Tk 500.00 debited from your A/C ***4567 at BRANCH 1234 on 28-09-2026. Reset your password at citytouch.com.bd",
      "Tk 500.00 debited from your A/C ***4567 on 28-09-2026 by cheque 1234567. Use code SAVE50 on your next order.",
      "Tk 500.00 paid to SHOP 4829 on 28-09-2026 from your A/C ***4567. Never share your OTP with anyone.",
      "Tk 500.00 paid to Daraz on 28 Sep 2026 from your A/C ***4567. Never share this OTP with anyone.",
      "Payment of Tk 500.00 to SHOP 4829 by scanning the QR code is successful. Balance Tk 100.00. TrxID BIR7ZX2T1B at 28/09/2026 14:30",
    ]) {
      expect(parse(text), text).toMatchObject({ ignored: null, direction: "debit", amount: "500.00", confidence: "high" });
    }
    const fee = "আপনার একাউন্ট ***৪৫৬৭ থেকে কার্ড ফি বাবদ ৫০০ টাকা ডেবিট হয়েছে ২৮-০৯-২০২৬। শাখা ৪৮২৯ থেকে পিন নিন";
    expect(parse(fee)).toMatchObject({ ignored: null, direction: "debit", amount: "500.00" });
    expect(parse("Your remittance of BDT 25,000.00 (PIN 48291300) has been credited to your A/C ***4567 on 28-SEP-26.")).toMatchObject({
      ignored: null,
      direction: "credit",
      amount: "25000.00",
      confidence: "high",
    });
    expect(parse("২৮ সেপ্টেম্বর ২০২৬ আপনার অ্যাকাউন্ট থেকে ৫০০ টাকা উত্তোলন করা হয়েছে। প্রয়োজনে কল করুন ১৬২৩৪ আপনার পিন কাউকে বলবেন না।")).toMatchObject({
      ignored: null,
      direction: "debit",
      amount: "500.00",
    });
  });
});

describe("balances that aren't what the account holds", () => {
  it("one it should hold, or another one, is not its balance", () => {
    expect(parse("BDT 500.00 debited from your City Bank A/C ***4567 on 20-DEC-26. Please maintain minimum balance Tk 1,000.00.")).toMatchObject({
      ignored: null,
      direction: "debit",
      amount: "500.00",
      balance: null,
      balanceCurrency: null,
      accountDigits: "4567",
      confidence: "high",
    });
    for (const text of [
      "BDT 500.00 debited from your A/C ***4567 on 28-SEP-26. Min. balance required: BDT 1,000.00",
      "BDT 500.00 debited from your A/C ***4567 on 28-SEP-26. Min. monthly avg. A/C bal 1,000.00",
      "BDT 500.00 debited from your A/C ***4567 on 28-SEP-26. Please keep your account balance above BDT 1,000.00",
      "BDT 500.00 debited from your A/C ***4567 on 28-SEP-26. A balance of BDT 1,000.00 is required to avoid charges.",
      "BDT 500.00 debited from your A/C ***4567 on 28-SEP-26.\nMinimum Balance:\n1,000.00",
      "BDT 500.00 debited from your A/C ***4567 for loan EMI on 28-SEP-26. Outstanding balance BDT 4,50,000.00",
      "BDT 500.00 debited from your A/C ***4567 on 28-SEP-26. Your loan A/C balance is now BDT 4,50,000.00.",
      "BDT 500.00 debited from your A/C ***4567 on 28-SEP-26. DPS balance: 60,000.00",
      "BDT 500.00 debited from your A/C ***4567 on 28-SEP-26. BDT 50.00 added to bonus balance BDT 150.00",
      "আপনার অ্যাকাউন্ট থেকে ৫০০ টাকা উত্তোলন করা হয়েছে। তারিখ: ২৮/০৯/২০২৬। ন্যূনতম ব্যালেন্স ১,০০০ টাকা।",
      "আপনার অ্যাকাউন্ট থেকে ৫০০ টাকা উত্তোলন করা হয়েছে। তারিখ: ২৮/০৯/২০২৬। অ্যাকাউন্টে ব্যালেন্স ১,০০০ টাকা রাখুন।",
      "আপনার অ্যাকাউন্ট থেকে ৫০০ টাকা কর্তন করা হয়েছে। তারিখ: ২৮/০৯/২০২৬। আপনার লোনের ব্যালেন্স: ৪৫০০০",
    ]) {
      expect(parse(text), text).toMatchObject({ ignored: null, direction: "debit", amount: "500.00", balance: null, balanceCurrency: null });
    }
  });

  it("what the account holds is still read beside it", () => {
    for (const [text, balance] of [
      ["BDT 230.00 debited from A/C ***4567 on 28-SEP-26 for not maintaining minimum balance of BDT 5,000.00. Avl Bal BDT 9,770.00", "9770.00"],
      ["BDT 230.00 debited from A/C ***4567 on 28-SEP-26 as minimum balance charge Avl Bal BDT 9,770.00", "9770.00"],
      ["Payment of Tk 500.00 to DARAZ is successful. Bonus balance Tk 50.00. Balance Tk 19,500.00. TrxID BJC1AB2CD3 at 28/09/2026 14:30", "19500.00"],
      ["BDT 5,000.00 debited from your A/C ***4567 on 28-SEP-26. Previous balance BDT 3,00,000.00, current balance BDT 2,95,000.00", "295000.00"],
      ["BDT 5,000.00 debited from your A/C ***4567 on 28-SEP-26. Prev. Bal: 3,00,000.00, Avl Bal: 2,95,000.00", "295000.00"],
      ["আপনার অ্যাকাউন্ট থেকে ৫০০ টাকা উত্তোলন করা হয়েছে। আগের ব্যালেন্স ৳১,৭০০, বর্তমান ব্যালেন্স ৳১,২০০। তারিখ: ২৮/০৯/২০২৬", "1200.00"],
      // The loan and the minutes belong to what was said before.
      ["BDT 10,000.00 debited from your A/C ***4567 on 28-SEP-26 for loan. Balance BDT 90,000.00", "90000.00"],
      ["Cash Out Tk 500.00 successful at 28/09/2026 10:05. It took 5 min. Balance Tk 100.00.", "100.00"],
      ["Tk 500.00 debited from your A/C ***4567 on 28-09-2026. Keep shopping with us! Balance Tk 100.00", "100.00"],
      ["Purchase Tk 500.00 at MAX FASHION DHAKA on 28-09-2026 Bal Tk 100.00", "100.00"],
      ["Tk 500.00 debited from your A/C ***4567 on 28-09-2026 for loan EMI Bal Tk 100.00", "100.00"],
      ["Tk 500.00 withdrawn from your A/C ***4567 on 28-09-2026. Balance Tk 100.00 প্রয়োজনে কল করুন ১৬২৩৪", "100.00"],
    ]) {
      expect(parse(text), text).toMatchObject({ ignored: null, balance });
    }
    // Here the figure is what was taken, not the minimum.
    expect(parse("For not maintaining minimum balance BDT 230.00 has been debited from your A/C ***4567 on 28-SEP-26.")).toMatchObject({ ignored: null, direction: "debit", amount: "230.00", balance: null });
  });

  it("a message about nothing else has no balance to set", () => {
    for (const text of [
      "Dear customer, please maintain minimum balance of BDT 5,000 in your City Bank A/C ***4567 to avoid charges.",
      "Your City Bank A/C ***4567 is below the required balance of BDT 5,000.",
      "City Bank: an average balance BDT 25,000 is required in A/C ***4567.",
      "Please keep balance Tk 500 in your bKash account for auto pay.",
      "Your loan balance is BDT 4,50,000.00 as on 28-09-2026.",
      "আপনার বোনাস ব্যালেন্স ৳৫০।",
      "অনুগ্রহ করে অ্যাকাউন্টে সর্বনিম্ন গড় ব্যালেন্স ৫,০০০ টাকা রাখুন।",
    ]) {
      expect(parse(text), text).toMatchObject({ amount: null, balance: null, ignored: "no_amount" });
    }
  });
});

describe("splitting pasted text", () => {
  it("splits on blank lines and on lines that are complete alerts", () => {
    const text = [
      "Cash Out Tk 2,000.00 to 01912345678 successful. Fee Tk 37.00. Balance Tk 500.00. TrxID BIT9CD5E6F at 28/09/2026 10:05",
      "Payment Tk 350.00 to Daraz (01712345678) successful. Balance Tk 150.00. TrxID BIU1EF7G8H at 28/09/2026 12:00",
      "",
      "Money Received.\nAmount: Tk 500.00\nSender: 01712345678\nTxnID: 71A2B3C4\nBalance: Tk 650.00\n28/09/2026 14:30",
    ].join("\n");
    const messages = splitMessages(text);
    expect(messages).toHaveLength(3);
    expect(messages[2]).toContain("Sender: 01712345678");
  });

  it("keeps a wrapped bank alert together", () => {
    const text = "Dear Customer,\nYour A/C ***4567 has been debited BDT 500.00\non 28-09-2026.\nAvl Bal BDT 1,000.00";
    expect(splitMessages(text)).toEqual([text]);
  });
});

describe("more formats", () => {
  it("mobile recharge isn't mistaken for a fee", () => {
    expect(parse("Mobile Recharge Tk 50.00 to 01712345678 successful. Balance Tk 450.00. TrxID BIY5NP6Q7R at 28/09/2026 08:00")).toMatchObject({
      direction: "debit",
      channel: "recharge",
      amount: "50.00",
      fee: null,
      balance: "450.00",
    });
  });

  it("wallet bill payment: the biller's customer number isn't your account", () => {
    const sms = parse(
      "Bill payment successful. Biller: DESCO Postpaid, Account: 12345678, Amount: Tk 1,245.00, Fee: Tk 0.00, TrxID: BIZ6PQ7R8S at 28/09/2026 19:30. Balance Tk 2,000.00",
    );
    expect(sms).toMatchObject({ direction: "debit", channel: "bill", amount: "1245.00", accountDigits: null, counterparty: "DESCO Postpaid", confidence: "high" });
    expect(sms.categoryHints[0]).toBe("Bills");
  });

  it("bank to wallet transfer names both sides", () => {
    const sms = parse(
      "Tk 2,500.00 has been transferred from your A/C **4567 to bKash A/C 01712345678 on 28-09-2026 12:10. Avl Bal BDT 7,500.00. City Bank",
    );
    expect(sms).toMatchObject({ direction: "debit", channel: "transfer", amount: "2500.00", accountDigits: "4567" });
    expect(sms.provider?.id).toBe("city");
    expect(sms.otherProvider?.id).toBe("bkash");
  });

  it("fund transfer between two masked accounts", () => {
    expect(parse("Fund Transfer of BDT 5,000.00 from your A/C ***4567 to A/C ***8910 is successful on 28/09/2026.")).toMatchObject({
      direction: "debit",
      accountDigits: "4567",
      counterpartyDigits: "8910",
    });
  });

  it("cashback received", () => {
    expect(parse("Congratulations! You got Tk 25.00 cashback for your payment at Shwapno. TrxID BJB8ST9U0V at 28/09/2026 18:02. Balance Tk 525.00")).toMatchObject({
      direction: "credit",
      channel: "cashback",
      amount: "25.00",
      description: "Cashback",
    });
  });

  it("merchant inside (POS/…) and own account after 'debited from'", () => {
    expect(parse("Your a/c 1234 debited for Tk 1500 on 28-Sep-2026 (POS/DARAZ). Current Bal Tk 3,500")).toMatchObject({ counterparty: "Daraz", accountDigits: "1234" });
    expect(parse("INR 1,500.00 debited from A/c XX1234 on 28-09-26 for UPI txn to swiggy@icici. Avl bal INR 10,000.00")).toMatchObject({
      currency: "INR",
      accountDigits: "1234",
    });
  });
});

describe("messages that only report a balance", () => {
  it("read the balance, with no transaction to add", () => {
    for (const text of [
      "Your bKash account balance is Tk 8,000.00. Thank you.",
      "Dear Customer, your A/C 1234***5678 available balance is BDT 8,000.00 as on 03-10-2026 10:15.",
      "Avl Bal: BDT 8,000.00 in A/C **5678 on 03-Oct-2026",
      "Nagad: Your account balance is Tk. 8,000.00",
    ]) {
      expect(parse(text), text).toMatchObject({ amount: null, balance: "8000.00", ignored: "no_amount" });
    }
  });
});

describe("messages a phone hands in, with when it received them", () => {
  const received = (text: string, date: string, time: string | null, on = today) => parseSms(text, { today: on, receivedAt: { date, time } });
  const DATELESS = "Tk 500.00 spent at SHWAPNO on your A/C **4567. Avl Bal Tk 9,500.00";

  it("a message that states no date is dated and timed by when it arrived", () => {
    // Pasted, there is no telling when it was: not certain.
    expect(parse(DATELESS)).toMatchObject({ date: null, time: null, confidence: "medium" });
    expect(received(DATELESS, "2026-09-27", "21:40")).toMatchObject({ date: "2026-09-27", time: "21:40", confidence: "high" });
    expect(received(DATELESS, "2026-09-27", null)).toMatchObject({ date: "2026-09-27", time: null });
  });

  it("what the message says about its own date and time wins", () => {
    const stated = "You have received Tk 500.00 from 01712345678. Balance Tk 1,010.14. TrxID BIR7ZX2T1B at 27/09/2026 20:03";
    // Delivered late: the next morning.
    expect(received(stated, "2026-09-28", "07:15")).toMatchObject({ date: "2026-09-27", time: "20:03" });
    // A date but no time: the arrival time counts only on that same day.
    const dated = "Your a/c 1234 debited for Tk 1500 on 28-Sep-2026 (POS/DARAZ). Current Bal Tk 3,500";
    expect(received(dated, "2026-09-28", "16:20")).toMatchObject({ date: "2026-09-28", time: "16:20" });
    expect(received(dated, "2026-09-29", "00:05")).toMatchObject({ date: "2026-09-28", time: null });
  });

  it("a date without a year belongs to the year the message arrived in", () => {
    const text = "Your a/c 1234 debited for Tk 1500 on 15 Jan (POS/DARAZ). Current Bal Tk 3,500";
    // Read today, "15 Jan" is this year's…
    expect(parse(text).date).toBe("2026-01-15");
    // …but a message that arrived in January 2025 (found on the phone much later) means that one.
    expect(received(text, "2025-01-15", "10:00").date).toBe("2025-01-15");
    expect(received("Tk 80.00 debited from A/C **1234 on 30 Dec. Avl Bal Tk 20.00", "2025-01-02", "09:00").date).toBe("2024-12-30");
  });

  it("reading a pasted message is unchanged", () => {
    const text = "Cash Out Tk 2,000.00 to 01912345678 successful. Fee Tk 37.00. Balance Tk 500.00. TrxID BIT9CD5E6F at 28/09/2026 10:05";
    expect(parseSms(text, { today, receivedAt: null })).toEqual(parse(text));
    expect(parseSms(text, { today, receivedAt: { date: "2026-09-28", time: "10:06" } })).toEqual(parse(text));
  });
});
