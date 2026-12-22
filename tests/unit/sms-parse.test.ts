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

describe("codes, and warnings about them", () => {
  it("a safety footer doesn't hide the transaction above it", () => {
    expect(parse("BDT 1,250.00 spent at SHWAPNO with card 4567. Never share your PIN or OTP with anyone.")).toMatchObject({
      direction: "debit",
      channel: "payment",
      amount: "1250.00",
      counterparty: "Shwapno",
      accountDigits: "4567",
      ignored: null,
    });
    expect(parse("Tk 700 paid to DESCO. Do not share your OTP/PIN. For any query call 16247.")).toMatchObject({
      direction: "debit",
      channel: "bill",
      amount: "700.00",
      counterparty: "Desco",
      ignored: null,
    });
  });

  it("the transaction reads as if the footer weren't there", () => {
    const alerts = [
      "Payment Tk 350.00 to Daraz Bangladesh Ltd (01712345678) successful. Balance Tk 1,000.00. TrxID BIU1EF7G8H at 28/09/2026 12:00.",
      "You have received Tk 500.00 from 01712345678. Ref 12. Fee Tk 0.00. Balance Tk 1,010.14. TrxID BIR7ZX2T1B at 27/09/2026 20:03.",
      "Dear Customer, your A/C 123.***.4567 has been debited by BDT 2,500.00 on 28-09-2026 13:05. Avl Bal BDT 45,000.00.",
      "Your Card ending 1234 has been used for BDT 1,250.00 at DARAZ BD on 28-Sep-2026 14:22:10. Available limit BDT 98,750.00.",
      "Tk 900.00 debited from A/C **4567.",
      "আপনার অ্যাকাউন্ট থেকে ৫০০ টাকা উত্তোলন করা হয়েছে। তারিখ: ২৮/০৯/২০২৬।",
    ];
    const footers = [
      "Never share your PIN or OTP with anyone.",
      "Do not share your OTP/PIN. Call 16247.",
      "Please don't share your OTP, PIN, CVV or password with anyone. Helpline: 16234",
      "Never disclose your ATM PIN, card number or OTP to anyone.",
      "We never ask for your OTP or PIN.",
      "The bank will never call you for OTP, PIN or password.",
      "Keep your OTP and PIN secret.",
      "Beware of fraudsters asking for OTP.",
      "PIN/OTP কাউকে বলবেন না।",
      "আপনার পিন ও OTP গোপন রাখুন।",
      "ওটিপি বা পিন কারো সাথে শেয়ার করবেন না।",
    ];
    const read = (text: string) => ({ ...parse(text), text: "" });
    for (const alert of alerts) {
      expect(read(alert).ignored, alert).toBeNull();
      for (const footer of footers) {
        expect(read(`${alert} ${footer}`), footer).toEqual(read(alert));
        expect(read(`${alert}\n${footer}`), footer).toEqual(read(alert));
        expect(read(`${footer} ${alert}`), footer).toEqual(read(alert));
      }
    }
    // Without a full stop anywhere, too.
    expect(parse("Tk 700 paid to DESCO Do not share your OTP/PIN Call 16247")).toMatchObject({ amount: "700.00", counterparty: "Desco", ignored: null });
    expect(parse("Keep your PIN and OTP secret Purchase BDT 1,250.00 at DARAZ on 28-SEP-26 card 4567")).toMatchObject({ amount: "1250.00", counterparty: "Daraz", ignored: null });
  });

  it("a payment made with a code, or that has an approval code, is a payment", () => {
    const paid = "BDT 1,250.00 purchased at DARAZ with your City Bank Card ***1234 on 22-SEP-26";
    for (const text of [`${paid}, verified by OTP.`, `${paid}. Approval code 482913.`, `${paid}. Approval code 482913. Never share your OTP.`]) {
      expect(parse(text), text).toMatchObject({ direction: "debit", amount: "1250.00", counterparty: "Daraz", accountDigits: "1234", ignored: null });
    }
    // And a balance is a balance.
    expect(parse("Your bKash account balance is Tk 8,000.00. Never share your PIN or OTP.")).toMatchObject({ amount: null, balance: "8000.00", ignored: "no_amount" });
  });

  it("a message that carries a code is one, whatever it says beside it", () => {
    for (const text of [
      "Your bKash verification code is 123456. Never share your code and PIN with anyone.",
      "Your OTP is 482913 for BDT 500.00 at Daraz. Never share your OTP with anyone.",
      "Your OTP is 482913, do not share it with anyone. Amount BDT 1,250.00 at DARAZ, card ending 1234.",
      "Do not share OTP 482913 with anyone. Purchase of BDT 1,250.00 at DARAZ with City Bank card ending 1234.",
      "482913 is your OTP for BDT 1,250.00 at DARAZ with City Bank Card ***1234. Valid for 3 minutes. Do not share with anyone.",
      "482913 is your One-Time Password (OTP) for BDT 1,250.00 at DARAZ. Do not share OTP with anyone.",
      "Use 482913 as your OTP for a transaction of BDT 1,250.00 at DARAZ.",
      "Your one-time password for BDT 1,250.00 at DARAZ on 22-SEP-26 is 482913.",
      "OTP for your payment of Tk. 500 to DARAZ.COM: 482913. Valid for 2 min.",
      "Your One Time Password (OTP) is: 482 913. Txn BDT 1,250.00 at DARAZ.",
      "OTP to access your account is 4829.",
      "Money once transferred can't be returned. Your OTP to send Tk 500.00 to 01712345678 is 482913.",
      // The code is called something else, or nothing at all; only the warning says what it is.
      "Your TAC is 482913 for a transfer of BDT 500.00 to 01712345678. Do not share your OTP/PIN with anyone.",
      "Enter 482913 to confirm your payment of BDT 1,250.00 to DARAZ. Never share your OTP with anyone.",
      "482913. BDT 1,250.00 at DARAZ. Do not share this OTP with anyone.",
      "Your OTP is 482913 BDT 1,250.00 at DARAZ never share your OTP with anyone",
      // Bengali.
      "DARAZ-এ ১,২৫০ টাকা পেমেন্টের জন্য আপনার ওটিপি ৪৮২৯১৩। কাউকে বলবেন না।",
      "আপনার OTP ৪৮২৯১৩। পরিমাণ ৳১,২৫০।",
    ]) {
      expect(parse(text), text).toMatchObject({ ignored: "otp", confidence: "low" });
    }
  });

  it("asking for a code isn't a payment yet", () => {
    for (const text of [
      "Enter the OTP sent to your mobile to complete your payment of BDT 1,250.00 at DARAZ with card ending 1234.",
      "Dear Customer, an OTP has been sent successfully to your registered mobile for the purchase of BDT 1,250.00 at DARAZ on 28-SEP-26. City Bank",
      "BDT 1,250.00 is to be paid to DARAZ from A/C **4567. OTP has been emailed to you.",
    ]) {
      expect(parse(text), text).toMatchObject({ ignored: "reminder", confidence: "low" });
    }
    // A warning alone says nothing about money at all.
    expect(parse("Never share your PIN or OTP with anyone. Call 16247.").ignored).toBe("no_amount");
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

describe("a balance the bank asks for", () => {
  it("is never the account's balance", () => {
    expect(parse("Tk 500.00 debited from A/C 1234 at SHWAPNO. Please maintain minimum balance Tk 1,000.00")).toMatchObject({
      direction: "debit",
      amount: "500.00",
      balance: null,
      balanceCurrency: null,
      counterparty: "Shwapno",
      accountDigits: "1234",
      ignored: null,
    });
    // Nothing to add, and no balance to save either.
    expect(parse("Dear Customer, minimum balance of BDT 5,000.00 is required in A/C 4567.")).toMatchObject({
      amount: null,
      balance: null,
      accountDigits: "4567",
      ignored: "no_amount",
    });
  });

  it("whatever it is called, and with or without a currency", () => {
    for (const asked of [
      "Please maintain minimum balance Tk 1,000.00",
      "Min. balance Tk 1,000.00 applies",
      "Min Bal: Tk1,000.00",
      "Min. Bal. BDT 1,000",
      "Keep minimum-balance of BDT 1,000.00 to avoid charges",
      "Required balance BDT 1,000.00",
      "Required minimum balance is BDT 1,000.00",
      "Minimum required monthly average balance: BDT 1,000.00",
      "The minimum balance requirement is BDT 1,000.00",
      "Minimum savings account balance BDT 1,000.00",
      "Your account is below the minimum of BDT 1,000.00",
      "An average balance BDT 1,000.00 is required",
      "A balance of BDT 1,000.00 is required in your account",
      "Balance BDT 1,000.00 must be maintained",
      "Please maintain a balance of BDT 1,000.00",
      "Please keep balance Tk 1,000.00 for auto debit",
      "Please keep your account balance above BDT 1,000.00",
      "Please ensure a balance of BDT 1,000.00 for your next EMI",
      "Your balance must be BDT 1,000.00 or more",
      "Minimum balance (MAB) of BDT 1,000.00 applies",
      "Please maintain minimum\nbalance Tk 1,000.00",
      // Written without a currency, or with it behind.
      "Please maintain minimum balance 1,000.00",
      "Minimum balance of 1,000 BDT is required",
      "Balance 1,000.00 is required",
      // Bengali.
      "অ্যাকাউন্টে ন্যূনতম ব্যালেন্স ১,০০০ টাকা রাখুন",
      "অ্যাকাউন্টে ন্যূনতম ১,০০০ টাকা ব্যালেন্স রাখুন",
      "সর্বনিম্ন ব্যালেন্স ৳১,০০০.০০",
      "মিনিমাম ব্যালেন্স: ১,০০০ টাকা",
      "প্রয়োজনীয় ব্যালেন্স ১,০০০ টাকা",
      "ন্যূনতম গড় ব্যালেন্স ১,০০০",
      "অ্যাকাউন্টে ব্যালেন্স ১,০০০ টাকা রাখুন",
    ]) {
      expect(parse(`${asked}.`), asked).toMatchObject({ amount: null, balance: null, ignored: "no_amount" });
      // Beside a transaction it changes nothing about it…
      const paid = "BDT 230.00 debited from A/C ***4567 on 28-SEP-26";
      expect(parse(`${paid}. ${asked}.`), asked).toMatchObject({ amount: "230.00", balance: null, ignored: null });
      // …nor about the balance the account does hold, on either side of it.
      expect(parse(`${paid}. Avl Bal BDT 9,770.00. ${asked}.`), asked).toMatchObject({ amount: "230.00", balance: "9770.00" });
      expect(parse(`${asked}. ${paid}. Avl Bal: 9,770.00`), asked).toMatchObject({ amount: "230.00", balance: "9770.00" });
    }
  });

  it("leaves the balance it is compared with", () => {
    expect(
      parse("BDT 230.00 debited from A/C ***4567 on 28-SEP-26 for not maintaining minimum balance of BDT 5,000.00. Avl Bal BDT 9,770.00"),
    ).toMatchObject({ amount: "230.00", balance: "9770.00" });
    expect(parse("Minimum balance alert: your balance is Tk 800.00")).toMatchObject({ amount: null, balance: "800.00" });
    expect(parse("Your A/C **4567 is below the minimum balance. Your current balance is BDT 800.00")).toMatchObject({ amount: null, balance: "800.00" });
    expect(parse("A/C **4567: balance BDT 800.00 is below the required minimum balance BDT 1,000.00")).toMatchObject({ amount: null, balance: "800.00" });
    // Ten minutes are no minimum, and what another sentence or line asks for is something else.
    expect(parse("Call charged Tk 6.50 for 10 min. Balance Tk 23.50")).toMatchObject({ amount: "6.50", balance: "23.50" });
    for (const other of ["No action required.", "No action required\n", "Please keep your card safe.", "Please keep this SMS for reference.", "Thank you for keeping your account active,"]) {
      expect(parse(`Tk 500.00 debited from A/C **4567. ${other} Balance: Tk 9,500.00`), other).toMatchObject({ amount: "500.00", balance: "9500.00" });
    }
  });

  it("doesn't hide what falling below it cost", () => {
    for (const text of [
      "Your A/C ***4567 fell below the minimum balance. BDT 230.00 has been debited on 28-SEP-26. Balance BDT 4,770.00",
      "Your A/C ***4567 fell below the minimum balance\nBDT 230.00 debited on 28-SEP-26. Balance BDT 4,770.00",
      "For not maintaining minimum balance BDT 230.00 has been debited from A/C ***4567 on 28-SEP-26. Balance BDT 4,770.00",
    ]) {
      expect(parse(text), text).toMatchObject({ direction: "debit", amount: "230.00", balance: "4770.00", accountDigits: "4567", ignored: null });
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
