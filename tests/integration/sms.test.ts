import { beforeEach, describe, expect, it } from "vitest";
import { prisma } from "@/lib/server/db";
import { balanceAsOf, getAccount, setAccountActive } from "@/lib/server/services/accounts";
import { periodSummary } from "@/lib/server/services/analytics";
import { listBalanceUpdates } from "@/lib/server/services/balances";
import { checkSms, importSms, saveSmsBalances, smsFingerprint } from "@/lib/server/services/sms";
import { createTransaction, deleteTransaction, getTransaction, updateTransaction } from "@/lib/server/services/transactions";
import { smsImportInput, type TransactionInput } from "@/lib/validation";
import { categoryId, makeAccount, me, resetData } from "../support/fixtures";

const TODAY = "2026-09-28";
const CASH_OUT = "Cash Out Tk 2,000.00 to 01912345678 successful. Fee Tk 37.00. Balance Tk 500.00. TrxID BIT9CD5E6F at 28/09/2026 10:05";
const PAYMENT = "Payment Tk 350.00 to Daraz (01712345678) successful. Balance Tk 150.00. TrxID BIU1EF7G8H at 28/09/2026 12:00";

describe("SMS import", () => {
  let cash: string;
  let bkash: string;
  let fees: string;
  let shopping: string;

  beforeEach(async () => {
    await resetData();
    cash = await makeAccount({ name: "Cash", openingBalance: "1000", openingDate: "2025-01-01" });
    bkash = await makeAccount({ name: "bKash", type: "MOBILE_WALLET", openingBalance: "2537", openingDate: "2025-01-01" });
    fees = await categoryId("EXPENSE", "Other");
    shopping = await categoryId("EXPENSE", "Shopping");
  });

  const cashOut = (overrides: Partial<{ allowDuplicate: boolean }> = {}) =>
    smsImportInput.parse({
      items: [
        {
          text: CASH_OUT,
          transaction: { type: "TRANSFER", amount: "2000.00", date: "2026-09-28", time: "10:05", accountId: bkash, toAccountId: cash, description: "Cash out", notes: CASH_OUT },
          fee: { type: "EXPENSE", amount: "37.00", date: "2026-09-28", time: "10:05", accountId: bkash, categoryId: fees, scope: "PERSONAL", description: "Cash out fee" },
          ...overrides,
        },
      ],
    });

  it("adds a transfer and its fee together, matching the balance in the SMS", async () => {
    const [result] = await importSms(me, cashOut(), TODAY);
    expect(result.status).toBe("added");
    expect(result.status === "added" && result.ids).toHaveLength(2);
    // bKash 2,537 − 2,000 − 37 = 500, exactly what the SMS reports.
    expect((await getAccount(me, bkash, TODAY)).balance).toBe("500.00");
    expect((await getAccount(me, cash, TODAY)).balance).toBe("3000.00");

    const main = await getTransaction(me, result.status === "added" ? result.ids[0] : "");
    expect(main).toMatchObject({ type: "TRANSFER", time: "10:05", fromSms: true, notes: CASH_OUT });
  });

  it("never adds the same message twice, even with different spacing", async () => {
    const [first] = await importSms(me, cashOut(), TODAY);
    const respaced = cashOut();
    respaced.items[0].text = `  ${CASH_OUT.replace(/ /g, "  ")}\n`;
    const [second] = await importSms(me, respaced, TODAY);
    expect(second).toEqual({ status: "exists", ids: first.status === "added" ? first.ids : [], balanceSaved: false });
    expect(await prisma.transaction.count()).toBe(2);
    expect(smsFingerprint(CASH_OUT)).toBe(smsFingerprint(CASH_OUT.toUpperCase()));
  });

  it("is safe when the same message is imported concurrently", async () => {
    const results = await Promise.all([importSms(me, cashOut(), TODAY), importSms(me, cashOut(), TODAY), importSms(me, cashOut(), TODAY)]);
    expect(results.flat().filter((r) => r.status === "added")).toHaveLength(1);
    expect(await prisma.transaction.count()).toBe(2);
  });

  it("flags a transaction that is probably already recorded, unless told to add anyway", async () => {
    const typedByHand: TransactionInput = { type: "EXPENSE", amount: "350", date: "2026-09-27", accountId: bkash, categoryId: shopping, scope: "PERSONAL", description: "Daraz order", notes: null };
    await createTransaction(me, typedByHand, { today: TODAY });

    const input = smsImportInput.parse({
      items: [{ text: PAYMENT, transaction: { ...typedByHand, date: "2026-09-28", time: "12:00", description: "Daraz" } }],
    });
    const [flagged] = await importSms(me, input, TODAY);
    expect(flagged).toMatchObject({ status: "possible_duplicate", similar: { description: "Daraz order", amount: "350.00", account: "bKash", date: "2026-09-27" } });
    expect(await prisma.transaction.count()).toBe(1);

    input.items[0].allowDuplicate = true;
    const [added] = await importSms(me, input, TODAY);
    expect(added.status).toBe("added");
  });

  it("recognises a transfer already imported from the other account's SMS", async () => {
    const bank = await makeAccount({ name: "City Bank", type: "BANK", openingBalance: "50000", openingDate: "2025-01-01" });
    const transfer = { type: "TRANSFER", amount: "2500", date: "2026-09-28", accountId: bank, toAccountId: bkash, description: "Add money" } as const;
    const bankSide = smsImportInput.parse({ items: [{ text: "Tk 2,500.00 transferred from your A/C **4567 to bKash", transaction: transfer }] });
    expect((await importSms(me, bankSide, TODAY))[0].status).toBe("added");

    const walletSide = smsImportInput.parse({
      items: [{ text: "You have received deposit from iBanking of Tk 2,500.00 from City Bank. TrxID X1 at 28/09/2026 12:11", transaction: transfer }],
    });
    expect((await importSms(me, walletSide, TODAY))[0].status).toBe("possible_duplicate");
  });

  it("reports entry-rule errors per message without blocking the others", async () => {
    const input = smsImportInput.parse({
      items: [
        { text: "too far ahead", transaction: { type: "EXPENSE", amount: "10", date: "2028-01-01", accountId: bkash, categoryId: shopping, scope: "PERSONAL" } },
        { text: PAYMENT, transaction: { type: "EXPENSE", amount: "350", date: "2026-09-28", accountId: bkash, categoryId: shopping, scope: "PERSONAL" } },
      ],
    });
    const [bad, good] = await importSms(me, input, TODAY);
    expect(bad.status).toBe("error");
    expect(bad.status === "error" && bad.fieldErrors?.date).toMatch(/too far ahead|a year ahead/i);
    expect(good.status).toBe("added");
  });

  it("reports what was already added and how similar messages were recorded before", async () => {
    await importSms(me, cashOut(), TODAY);
    const earlier = await createTransaction(me, 
      { type: "EXPENSE", amount: "120", date: "2026-09-20", accountId: bkash, categoryId: shopping, scope: "FAMILY", description: "Sent to 01812345678", notes: null },
      { today: TODAY },
    );
    await updateTransaction(me, earlier.id, { type: "EXPENSE", amount: "120", date: "2026-09-20", accountId: bkash, categoryId: shopping, scope: "FAMILY", description: "Sent to 01812345678", notes: null }, TODAY);

    const [known, fresh] = await checkSms(me, [
      { text: CASH_OUT, description: "Cash out" },
      { text: "Send Money Tk 500.00 to 01812345678 successful.", description: "sent to 01812345678" },
    ]);
    expect(known.existing).toHaveLength(2);
    expect(fresh.existing).toEqual([]);
    expect(fresh.learned).toMatchObject({ type: "EXPENSE", categoryId: shopping, scope: "FAMILY", accountId: bkash });
  });

  it("keeps a transaction's time when an edit doesn't mention it", async () => {
    const [result] = await importSms(me, cashOut(), TODAY);
    const id = result.status === "added" ? result.ids[1] : "";
    await updateTransaction(me, id, { type: "EXPENSE", amount: "40", date: "2026-09-28", accountId: bkash, categoryId: fees, scope: "PERSONAL", description: "Fee", notes: null }, TODAY);
    expect((await getTransaction(me, id)).time).toBe("10:05");
    await updateTransaction(me, id, { type: "EXPENSE", amount: "40", date: "2026-09-28", time: null, accountId: bkash, categoryId: fees, scope: "PERSONAL", description: "Fee", notes: null }, TODAY);
    expect((await getTransaction(me, id)).time).toBeNull();
  });

  it("sets the account balance from the balance in the message, once", async () => {
    // Hisab thinks bKash has 3,000; the SMS says 500 after the cash out.
    await prisma.account.update({ where: { id: bkash }, data: { openingBalance: "3000" } });
    const input = cashOut();
    input.items[0].balance = { accountId: bkash, amount: "500.00" };
    const [result] = await importSms(me, input, TODAY);
    expect(result.status).toBe("added");
    expect((await getAccount(me, bkash, TODAY)).balance).toBe("500.00");
    const [update] = await listBalanceUpdates(me, bkash);
    expect(update).toMatchObject({ date: "2026-09-28", time: "10:05", balance: "500.00", source: "SMS", correction: "-463.00" });

    // Importing it again adds nothing, and older entries added later don't move today's balance.
    await importSms(me, input, TODAY);
    expect(await prisma.balanceCheckpoint.count()).toBe(1);
    await createTransaction(me, 
      { type: "EXPENSE", amount: "100", date: "2026-09-20", accountId: bkash, categoryId: shopping, scope: "PERSONAL", description: "Older", notes: null },
      { today: TODAY },
    );
    expect((await getAccount(me, bkash, TODAY)).balance).toBe("500.00");
  });

  it("records the reported balance only with its transaction", async () => {
    // A different ৳350 payment that morning, typed by hand.
    await createTransaction(me, 
      { type: "EXPENSE", amount: "350", date: "2026-09-28", time: "09:00", accountId: bkash, categoryId: shopping, scope: "PERSONAL", description: "Daraz", notes: null },
      { today: TODAY },
    );
    const input = smsImportInput.parse({
      items: [
        {
          text: PAYMENT,
          transaction: { type: "EXPENSE", amount: "350", date: "2026-09-28", time: "12:00", accountId: bkash, categoryId: shopping, scope: "PERSONAL", description: "Daraz" },
          balance: { accountId: bkash, amount: "150.00" },
        },
      ],
    });
    expect((await importSms(me, input, TODAY))[0].status).toBe("possible_duplicate");
    expect(await prisma.balanceCheckpoint.count()).toBe(0);
    expect((await getAccount(me, bkash, TODAY)).balance).toBe("2187.00");

    input.items[0].allowDuplicate = true;
    expect((await importSms(me, input, TODAY))[0].status).toBe("added");
    expect((await getAccount(me, bkash, TODAY)).balance).toBe("150.00");
  });

  it("undoing the import removes the balance it set, but deleting the fee doesn't", async () => {
    await prisma.account.update({ where: { id: bkash }, data: { openingBalance: "3000" } });
    const input = cashOut();
    input.items[0].balance = { accountId: bkash, amount: "500.00" };
    const [result] = await importSms(me, input, TODAY);
    const [main, fee] = result.status === "added" ? result.ids : [];

    await deleteTransaction(me, fee);
    expect(await prisma.balanceCheckpoint.count()).toBe(1);
    expect((await getAccount(me, bkash, TODAY)).balance).toBe("500.00");

    await deleteTransaction(me, main);
    expect(await prisma.balanceCheckpoint.count()).toBe(0);
    expect((await getAccount(me, bkash, TODAY)).balance).toBe("3000.00");
  });

  it("records the balance of a message added before, when it comes again", async () => {
    await prisma.account.update({ where: { id: bkash }, data: { openingBalance: "3000" } });
    // Added without its balance (as before balances were read from SMS).
    await importSms(me, cashOut(), TODAY);
    expect((await getAccount(me, bkash, TODAY)).balance).toBe("963.00");
    expect((await checkSms(me, [{ text: CASH_OUT, description: "" }]))[0]).toMatchObject({ balanceSaved: false });

    const again = cashOut();
    again.items[0].balance = { accountId: bkash, amount: "500.00" };
    expect((await importSms(me, again, TODAY))[0]).toMatchObject({ status: "exists", balanceSaved: true });
    expect((await getAccount(me, bkash, TODAY)).balance).toBe("500.00");
    expect((await checkSms(me, [{ text: CASH_OUT, description: "" }]))[0]).toMatchObject({ balanceSaved: true });
    // Saving it again, or for a message never added, changes nothing.
    expect(await saveSmsBalances(me, [{ text: CASH_OUT, balance: { accountId: bkash, amount: "500.00" }, reportedAt: null }, { text: PAYMENT, balance: { accountId: bkash, amount: "1.00" }, reportedAt: null }], { today: TODAY })).toEqual([
      { saved: true },
      { saved: false },
    ]);
    expect(await prisma.balanceCheckpoint.count()).toBe(1);
  });

  it("a flagged message confirmed as the same transaction takes over its time and sets the balance", async () => {
    // Paid at 12:00, typed in by hand at 12:05 without a time.
    const typed = await createTransaction(me, 
      { type: "EXPENSE", amount: "350", date: TODAY, accountId: bkash, categoryId: shopping, scope: "PERSONAL", description: "Daraz", notes: null },
      { today: TODAY, time: "12:05:00" },
    );
    const input = smsImportInput.parse({
      items: [
        {
          text: PAYMENT,
          transaction: { type: "EXPENSE", amount: "350", date: TODAY, time: "12:00", accountId: bkash, categoryId: shopping, scope: "PERSONAL", description: "Daraz" },
          balance: { accountId: bkash, amount: "150.00" },
        },
      ],
    });
    const [flagged] = await importSms(me, input, TODAY, "18:00:00");
    expect(flagged).toMatchObject({ status: "possible_duplicate", similar: { id: typed.id } });

    input.items[0].sameAs = typed.id;
    expect((await importSms(me, input, TODAY, "18:00:00"))[0]).toEqual({ status: "exists", ids: [typed.id], balanceSaved: true });
    // Counted once: the balance is what the SMS says, not 150 − 350.
    expect((await getAccount(me, bkash, TODAY)).balance).toBe("150.00");
    expect(await getTransaction(me, typed.id)).toMatchObject({ time: "12:00", fromSms: true });
    expect(await prisma.transaction.count()).toBe(1);

    // The message is now linked to it.
    input.items[0].sameAs = null;
    expect((await importSms(me, input, TODAY))[0]).toMatchObject({ status: "exists", ids: [typed.id] });
  });

  it("ignores a reported balance for an account the transaction doesn't touch", async () => {
    const input = cashOut();
    input.items[0].balance = { accountId: await makeAccount({ name: "Elsewhere" }), amount: "1.00" };
    await importSms(me, input, TODAY);
    expect(await prisma.balanceCheckpoint.count()).toBe(0);
  });
});

describe("an SMS balance replaces the balance", () => {
  const DAY = "2026-10-03";
  let bkash: string;
  let income: string;
  let food: string;

  beforeEach(async () => {
    await resetData();
    // Hisab shows ৳5,000.
    bkash = await makeAccount({ name: "bKash", type: "MOBILE_WALLET", openingBalance: "5000", openingDate: "2026-09-01" });
    income = await categoryId("INCOME", "Other");
    food = await categoryId("EXPENSE", "Food");
  });

  const received = (amount: string, balance: string, time: string | null, date = DAY) => {
    const text = `You have received Tk ${amount} from 01711111111. Balance Tk ${balance}. TrxID R${date}${time ?? ""}${amount} at ${date}`;
    return smsImportInput.parse({
      items: [
        {
          text,
          allowDuplicate: true,
          balance: { accountId: bkash, amount: balance },
          transaction: { type: "INCOME", amount, date, time, accountId: bkash, categoryId: income, description: "Received", notes: text },
        },
      ],
    });
  };
  const spend = (amount: string, clockTime: string, date = DAY) =>
    createTransaction(me, 
      { type: "EXPENSE", amount, date, time: null, accountId: bkash, categoryId: food, scope: "PERSONAL", description: "", notes: null },
      { today: DAY, time: clockTime },
    );
  const balance = async () => (await getAccount(me, bkash, DAY)).balance;

  it("sets the balance to what the newest SMS says — nothing added on top", async () => {
    await importSms(me, received("500", "8000", "10:05"), DAY, "15:00:00");
    expect(await balance()).toBe("8000.00");
    const [update] = await listBalanceUpdates(me, bkash);
    // Shown as the message: sent at 10:05, replacing ৳5,500.
    expect(update).toMatchObject({ date: DAY, time: "10:05", balance: "8000.00", source: "SMS", previous: "5500.00" });
  });

  it("takes what was recorded before it was read as included, and counts what comes after", async () => {
    await spend("700", "12:00:00"); // typed in at noon, after the 10:05 message
    await importSms(me, received("500", "8000", "10:05"), DAY, "15:00:00");
    expect(await balance()).toBe("8000.00");
    await spend("100", "16:00:00"); // after the SMS was read
    expect(await balance()).toBe("7900.00");
  });

  it("a message from an earlier day still sets today's balance when it's the newest", async () => {
    await spend("700", "09:00:00", "2026-10-02");
    await importSms(me, received("500", "8000", "10:05", "2026-10-01"), DAY, "15:00:00");
    expect(await balance()).toBe("8000.00");
  });

  it("an older message is kept as history and never overrides a newer one", async () => {
    await importSms(me, received("100", "7000", "12:00"), DAY, "15:00:00");
    await importSms(me, received("200", "6500", "10:00"), DAY, "15:05:00");
    expect(await balance()).toBe("7000.00");
  });

  it("a balance you entered for a later moment wins over an older message", async () => {
    await prisma.balanceCheckpoint.create({ data: { userId: me, accountId: bkash, date: new Date(`${DAY}T00:00:00Z`), time: "18:00", balance: "4000", source: "MANUAL" } });
    await importSms(me, received("500", "8000", "10:05"), DAY, "20:00:00");
    expect(await balance()).toBe("4000.00");
  });

  it("a message from before the opening date never sets today's balance", async () => {
    // The account was opened in Hisab with what it held on 1 September; last month's message is pasted after that.
    await importSms(me, received("500", "800", "10:05", "2026-08-31"), DAY, "15:00:00");
    expect(await balance()).toBe("5000.00");
    // It is history: what the account held back then.
    const [update] = await listBalanceUpdates(me, bkash);
    expect(update).toMatchObject({ date: "2026-08-31", time: "10:05", balance: "800.00", source: "SMS" });
    expect(await balanceAsOf(me, bkash, "2026-08-31")).toBe("800.00");
    expect(await balanceAsOf(me, bkash, "2026-09-01")).toBe("5000.00");

    // The same for a message that only reports a balance, with or without a time.
    const reported = (text: string, amount: string, time: string | null) => ({ text, balance: { accountId: bkash, amount }, reportedAt: { date: "2026-08-20", time } });
    expect(
      await saveSmsBalances(me, [reported("Your bKash account balance is Tk 300.00.", "300.00", "09:00"), reported("Balance: Tk 310.00", "310.00", null)], { today: DAY, time: "15:05:00" }),
    ).toEqual([{ saved: true }, { saved: true }]);
    expect(await balance()).toBe("5000.00");
    expect(await balanceAsOf(me, bkash, "2026-08-20")).toBe("310.00");

    // A message sent since then still does, from the opening date on.
    await importSms(me, received("200", "5200", "08:00", "2026-09-01"), DAY, "15:10:00");
    expect(await balance()).toBe("5200.00");
  });

  it("a message that only reports a balance sets it, once", async () => {
    const text = "Your bKash account balance is Tk 8,000.00.";
    const item = { text, balance: { accountId: bkash, amount: "8000.00" }, reportedAt: { date: DAY, time: null } };
    expect(await saveSmsBalances(me, [item], { today: DAY, time: "15:00:00" })).toEqual([{ saved: true }]);
    expect(await balance()).toBe("8000.00");
    expect(await saveSmsBalances(me, [item], { today: DAY, time: "16:00:00" })).toEqual([{ saved: true }]);
    expect(await prisma.balanceCheckpoint.count()).toBe(1);
    expect(await prisma.transaction.count()).toBe(0);
    const [check] = await checkSms(me, [{ text, description: "" }]);
    expect(check.balanceSaved).toBe(true);
    // Never for a card, never from the future.
    const card = await makeAccount({ name: "Card", type: "CARD", openingDate: "2026-09-01" });
    await expect(saveSmsBalances(me, [{ ...item, text: "Card balance BDT 1.00", balance: { accountId: card, amount: "1.00" } }], { today: DAY })).rejects.toThrow();
    await expect(saveSmsBalances(me, [{ ...item, text: "Balance Tk 2.00", reportedAt: { date: "2026-10-04", time: null } }], { today: DAY })).rejects.toThrow();
  });
});

describe("an SMS stamped a minute ahead of the clock", () => {
  it("still sets the balance after its own transaction", async () => {
    await resetData();
    const bkash = await makeAccount({ name: "bKash", type: "MOBILE_WALLET", openingBalance: "650", openingDate: "2026-09-01" });
    const shopping = await categoryId("EXPENSE", "Shopping");
    const text = "Payment Tk 50.00 to Daraz (01712345678) successful. Balance Tk 600.00. TrxID AHEAD0001 at 03/10/2026 15:01";
    await importSms(me, 
      smsImportInput.parse({
        items: [
          {
            text,
            balance: { accountId: bkash, amount: "600.00" },
            transaction: { type: "EXPENSE", amount: "50", date: "2026-10-03", time: "15:01", accountId: bkash, categoryId: shopping, scope: "PERSONAL", description: "Daraz", notes: text },
          },
        ],
      }),
      "2026-10-03",
      "15:00:20",
    );
    expect((await getAccount(me, bkash, "2026-10-03")).balance).toBe("600.00");
  });
});

describe("a message that is the other half of a transfer between your own accounts", () => {
  const DAY = "2026-10-03";
  const SENT = "Dear Customer, BDT 5,000.00 has been debited from your A/C ***4567 on 03/10/2026 10:00. Avl Bal BDT 45,000.00. City Bank";
  const RECEIVED = "You have received deposit from iBanking of Tk 5,000.00 from City Bank. Fee Tk 0.00. Balance Tk 5,100.00. TrxID BJ31ABCDEF at 03/10/2026 10:02";
  let bank: string;
  let bkash: string;
  let cash: string;
  let food: string;
  let gifts: string;

  beforeEach(async () => {
    await resetData();
    bank = await makeAccount({ name: "City Bank 4567", type: "BANK", openingBalance: "50000", openingDate: "2026-09-01" });
    bkash = await makeAccount({ name: "bKash", type: "MOBILE_WALLET", openingBalance: "100", openingDate: "2026-09-01" });
    cash = await makeAccount({ name: "Cash", openingBalance: "1000", openingDate: "2026-09-01" });
    food = await categoryId("EXPENSE", "Food");
    gifts = await categoryId("INCOME", "Other");
  });

  /** A message as it is handed in: what it was read as, and the balance it reports. */
  const sms = (text: string, transaction: object, balance: { accountId: string; amount: string } | null = null, sameAs: string | null = null) =>
    smsImportInput.parse({ items: [{ text, transaction: { amount: "5000.00", date: DAY, notes: text, ...transaction }, balance, sameAs }] });

  /** The bank's message, read as spending. */
  const sent = (sameAs?: string, time: string | null = "10:00") =>
    sms(SENT, { type: "EXPENSE", accountId: bank, categoryId: food, scope: "FAMILY", time, description: "City Bank debit" }, { accountId: bank, amount: "45000.00" }, sameAs);
  /** bKash's message, read as income. */
  const received = (sameAs?: string) =>
    sms(RECEIVED, { type: "INCOME", accountId: bkash, categoryId: gifts, time: "10:02", description: "Money received" }, { accountId: bkash, amount: "5100.00" }, sameAs);
  /** Either message, read as the transfer it is. */
  const moved = (text: string, balance: { accountId: string; amount: string } | null, sameAs?: string, overrides: object = {}) =>
    sms(text, { type: "TRANSFER", accountId: bank, toAccountId: bkash, time: text === SENT ? "10:00" : "10:02", description: "Add money", ...overrides }, balance, sameAs);

  /** Hand a message in at a moment, and get the transaction it is recorded as. */
  const add = async (input: ReturnType<typeof sms>, clockTime: string) => {
    const [result] = await importSms(me, input, DAY, clockTime);
    expect(result.status).toBe(input.items[0].sameAs ? "exists" : "added");
    return result.status === "added" || result.status === "exists" ? result.ids[0] : "";
  };
  const balances = async () => [(await getAccount(me, bank, DAY)).balance, (await getAccount(me, bkash, DAY)).balance];
  const typed = (transaction: object): TransactionInput =>
    smsImportInput.parse({ items: [{ text: "typed", transaction: { amount: "5000", date: DAY, description: "Typed", ...transaction } }] }).items[0].transaction;

  it("turns the recorded spending into a transfer, and each account holds what its message says", async () => {
    // Read as it arrived, before bKash's own message.
    const id = await add(sent(), "10:00:30");
    expect(await balances()).toEqual(["45000.00", "100.00"]);

    // bKash names the bank, so its message reads as the transfer — which looks like the recorded expense.
    const other = moved(RECEIVED, { accountId: bkash, amount: "5100.00" });
    expect((await importSms(me, other, DAY, "10:02:30"))[0]).toMatchObject({ status: "possible_duplicate", similar: { id } });
    other.items[0].sameAs = id;
    expect((await importSms(me, other, DAY, "10:02:40"))[0]).toEqual({ status: "exists", ids: [id], balanceSaved: true });

    expect(await prisma.transaction.count()).toBe(1);
    expect(await getTransaction(me, id)).toMatchObject({
      type: "TRANSFER",
      amount: "5000.00",
      toAmount: null,
      account: { id: bank },
      toAccount: { id: bkash },
      category: null,
      scope: null,
      countAsExpense: false,
      // Still the record of the bank's message, but called what it is.
      fromSms: true,
      description: "Add money",
      notes: SENT,
    });
    expect(await balances()).toEqual(["45000.00", "5100.00"]);
    expect(await periodSummary(me, DAY, DAY, "BDT")).toMatchObject({ income: "0.00", expenses: "0.00", transfers: "5000.00", transferCount: 1 });

    // The bank's message is still found when it comes again.
    expect((await importSms(me, sent(), DAY, "11:00:00"))[0]).toMatchObject({ status: "exists", ids: [id] });
  });

  it("the same when the other message was read as income", async () => {
    const id = await add(sent(), "10:00:30");
    expect(await add(received(id), "10:02:30")).toBe(id);
    expect(await getTransaction(me, id)).toMatchObject({ type: "TRANSFER", account: { id: bank }, toAccount: { id: bkash }, category: null, scope: null });
    expect(await balances()).toEqual(["45000.00", "5100.00"]);
    expect(await prisma.transaction.count()).toBe(1);
  });

  it("and when the income was recorded first, and the bank's message comes after", async () => {
    for (const second of [sent, (id: string) => moved(SENT, { accountId: bank, amount: "45000.00" }, id)]) {
      const id = await add(received(), "10:02:30");
      expect(await balances()).toEqual(["50000.00", "5100.00"]);
      expect(await add(second(id), "10:03:00")).toBe(id);
      expect(await getTransaction(me, id)).toMatchObject({ type: "TRANSFER", account: { id: bank }, toAccount: { id: bkash }, category: null, description: "Money received", notes: RECEIVED });
      expect(await balances()).toEqual(["45000.00", "5100.00"]);
      expect(await periodSummary(me, DAY, DAY, "BDT")).toMatchObject({ income: "0.00", expenses: "0.00", transfers: "5000.00" });
      await deleteTransaction(me, id);
      await prisma.balanceCheckpoint.deleteMany();
    }
  });

  it("keeps a name you gave it", async () => {
    const mine = sent();
    mine.items[0].transaction.description = "To bKash for the rent";
    const id = await add(mine, "10:00:30");
    await add(moved(RECEIVED, { accountId: bkash, amount: "5100.00" }, id), "10:02:30");
    expect(await getTransaction(me, id)).toMatchObject({ type: "TRANSFER", description: "To bKash for the rent", notes: SENT });
  });

  it("the money arrives without any reported balance too, and a typed entry takes the message's moment", async () => {
    const { id } = await createTransaction(me, typed({ type: "EXPENSE", accountId: bank, categoryId: food, scope: "PERSONAL", date: "2026-10-02", notes: "to bKash" }), { today: DAY });
    const other = received(id);
    other.items[0].balance = null;
    expect((await importSms(me, other, DAY, "10:02:30"))[0]).toEqual({ status: "exists", ids: [id], balanceSaved: false });
    expect(await getTransaction(me, id)).toMatchObject({ type: "TRANSFER", date: DAY, time: "10:02", description: "Typed", notes: "to bKash", fromSms: true });
    expect(await balances()).toEqual(["45000.00", "5100.00"]);
    // The message is linked to it now.
    expect((await importSms(me, received(), DAY, "10:05:00"))[0]).toMatchObject({ status: "exists", ids: [id] });
  });

  it("counts from the earlier of two messages, so neither reported balance is moved", async () => {
    // Each balance is recorded when its message is read; the money left before both.
    const recorded = await add(moved(SENT, { accountId: bank, amount: "45000.00" }), "10:00:30");
    await add(moved(RECEIVED, { accountId: bkash, amount: "5100.00" }, recorded), "10:02:30");
    expect(await balances()).toEqual(["45000.00", "5100.00"]);
    expect((await getTransaction(me, recorded)).time).toBe("10:00");
    await deleteTransaction(me, recorded);
    await prisma.balanceCheckpoint.deleteMany();

    // A bank that states no time was read at 10:00:30; bKash says 10:02.
    const untimed = await add(sent(undefined, null), "10:00:30");
    await add(received(untimed), "10:02:30");
    expect(await getTransaction(me, untimed)).toMatchObject({ type: "TRANSFER", time: null });
    expect(await balances()).toEqual(["45000.00", "5100.00"]);
  });

  it("a transfer you count as spending stays spending", async () => {
    const id = await add(sent(), "10:00:30");
    await add(moved(RECEIVED, { accountId: bkash, amount: "5100.00" }, id, { countAsExpense: true, categoryId: food, scope: "FAMILY" }), "10:02:30");
    expect(await getTransaction(me, id)).toMatchObject({ type: "TRANSFER", toAccount: { id: bkash }, countAsExpense: true, category: { id: food }, scope: "FAMILY" });
    expect(await periodSummary(me, DAY, DAY, "BDT")).toMatchObject({ income: "0.00", expenses: "5000.00" });
  });

  it("leaves an entry alone that isn't the other half", async () => {
    const expense = { type: "EXPENSE", accountId: bank, categoryId: food, scope: "PERSONAL" };
    const usd = await makeAccount({ name: "Dollars", currency: "USD", openingBalance: "9000", openingDate: "2026-09-01" });
    const CASH_OUT = "Cash Out Tk 5,000.00 to 01912345678 successful. Fee Tk 92.50. Balance Tk 7.50. TrxID BJ32ABCDEF at 03/10/2026 10:02";
    const cases: Array<[string, object, ReturnType<typeof sms>]> = [
      ["another amount", { ...expense, amount: "5000.01" }, received()],
      ["another currency", { ...expense, accountId: usd }, received()],
      ["another currency, read as a conversion", { ...expense, accountId: usd }, moved(RECEIVED, null, undefined, { accountId: usd, toAmount: "5000.00" })],
      ["the same side", expense, sent()],
      ["the same account", { type: "INCOME", accountId: bank, categoryId: gifts }, sent()],
      ["two incomes", { type: "INCOME", accountId: bank, categoryId: gifts }, received()],
      ["another account of the transfer", { ...expense, accountId: cash }, moved(RECEIVED, null)],
      // bKash's own message: what you recorded as spending from bKash is what it tells of.
      ["its own cash out", { ...expense, accountId: bkash }, moved(CASH_OUT, null, undefined, { accountId: bkash, toAccountId: cash })],
      ["its own deposit", { type: "INCOME", accountId: bkash, categoryId: gifts }, moved(RECEIVED, null)],
    ];
    for (const [name, recorded, message] of cases) {
      const { id } = await createTransaction(me, typed(recorded), { today: DAY });
      const before = await getTransaction(me, id);
      message.items[0].sameAs = id;
      expect((await importSms(me, message, DAY, "10:05:00"))[0], name).toMatchObject({ status: "exists", ids: [id] });
      // Only linked to the message, as before.
      expect(await getTransaction(me, id), name).toEqual({ ...before, time: message.items[0].transaction.time, fromSms: true });
      await deleteTransaction(me, id);
      await prisma.balanceCheckpoint.deleteMany();
    }
  });

  it("follows the entry rules: an account that can't take it leaves everything as it was", async () => {
    const id = await add(sent(), "10:00:30");
    const before = [await getTransaction(me, id), await listBalanceUpdates(me, bank)];

    await setAccountActive(me, bkash, false);
    expect((await importSms(me, received(id), DAY, "10:02:30"))[0]).toMatchObject({ status: "error", fieldErrors: { toAccountId: expect.stringContaining("bKash is inactive") } });
    const gone = received(id);
    gone.items[0].transaction.accountId = "no-such-account";
    expect((await importSms(me, gone, DAY, "10:02:30"))[0]).toMatchObject({ status: "error", fieldErrors: { toAccountId: "This account no longer exists." } });
    expect([await getTransaction(me, id), await listBalanceUpdates(me, bank)]).toEqual(before);
    expect(await prisma.balanceCheckpoint.count({ where: { accountId: bkash } })).toBe(0);

    // The account it is recorded on already may be inactive, as when editing.
    await setAccountActive(me, bkash, true);
    await setAccountActive(me, bank, false);
    await add(received(id), "10:03:00");
    expect(await getTransaction(me, id)).toMatchObject({ type: "TRANSFER", account: { id: bank }, toAccount: { id: bkash } });
  });
});
