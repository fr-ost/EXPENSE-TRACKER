/**
 * What the Android app's port of the reader is tested against
 * (android/core/src/test/resources/sms-*.json): what this reader and
 * `suggestFromSms` make of every message in the website's own tests.
 *
 * Fails when the reader, the suggestions or those messages have changed since
 * the fixtures were written. Then write them anew and bring the port
 * (android/core/…/sms/SmsParser.kt, SmsSuggest.kt) in line with them:
 *
 *     npx vitest run tests/unit/sms-fixtures.test.ts -u
 */
import { readFileSync } from "node:fs";
import path from "node:path";
import { expect, it } from "vitest";
import { suggestFromSms, type LearnedEntry, type SuggestContext } from "@/components/sms/sms-suggest";
import type { AccountType, CategoryKind, ExpenseScope } from "@/lib/domain";
import { parseSms, splitMessages } from "@/lib/sms/parse";
import { smsFingerprint } from "@/lib/server/services/sms";
import type { AccountSummary, CategoryRef } from "@/lib/types";

const today = "2026-09-28";
/** Each message is read as pasted, and as received by a phone. */
const arrivals = [null, { date: "2026-09-27", time: "21:40" }];

const SOURCES = ["unit/sms-parse.test.ts", "unit/sms-suggest.test.ts", "integration/sms.test.ts", "integration/sms-inbox.test.ts", "e2e/app.spec.ts"];

/** Every string of 20 characters or more with a figure in it: the messages, and a few that are none. */
const messages = [
  ...new Set(
    SOURCES.flatMap((file) => [...readFileSync(path.join(process.cwd(), "tests", file), "utf8").matchAll(/"((?:[^"\\\n]|\\.){20,})"/g)])
      .map(([literal]) => JSON.parse(literal) as string)
      .filter((text) => /[\d০-৯]/.test(text)),
  ),
];

// The accounts, categories and earlier entries of SmsSuggestTest.kt.
const account = (id: string, name: string, type: AccountType, currency = "BDT", isActive = true): AccountSummary => ({
  id,
  name,
  type,
  currency,
  icon: null,
  color: null,
  isActive,
  openingBalance: "0.00",
  openingDate: "2025-01-01",
  sortOrder: 0,
  balance: "0.00",
  inflow: "0.00",
  outflow: "0.00",
  corrections: "0.00",
  transactionCount: 0,
  lastActivity: null,
  scheduledNet: "0.00",
  lastUpdate: null,
});
const category = (id: string, name: string, kind: CategoryKind, defaultScope: ExpenseScope | null = null, isArchived = false): CategoryRef => ({
  id,
  name,
  kind,
  icon: "circle-dashed",
  color: "gray",
  defaultScope,
  isArchived,
});

const setups: Record<"full" | "sparse", Pick<SuggestContext, "accounts" | "categories" | "remembered">> = {
  full: {
    accounts: [
      account("a-cash", "Cash", "CASH"),
      account("a-bkash", "bKash", "MOBILE_WALLET"),
      account("a-nagad", "Nagad", "MOBILE_WALLET"),
      account("a-city", "City Bank ••4567", "BANK"),
      account("a-dbbl", "DBBL 1234", "BANK"),
      account("a-ebl", "EBL Card 9876", "CARD"),
      account("a-usd", "Payoneer", "OTHER", "USD"),
      account("a-old", "Old bank 4321", "BANK", "BDT", false),
    ],
    categories: [
      category("c-family", "Family", "EXPENSE", "FAMILY"),
      category("c-shopping", "Shopping", "EXPENSE", "PERSONAL"),
      category("c-bills", "Bills", "EXPENSE", "PERSONAL"),
      category("c-food", "Food", "EXPENSE", "PERSONAL"),
      category("c-fees", "Fees & charges", "EXPENSE", "PERSONAL"),
      category("c-transport", "Transport", "EXPENSE", "FAMILY", true),
      category("c-other", "Other", "EXPENSE", "PERSONAL"),
      category("c-salary", "Salary", "INCOME"),
      category("c-other-in", "Other", "INCOME"),
    ],
    remembered: {},
  },
  sparse: {
    accounts: [account("a-wallet", "My wallet", "MOBILE_WALLET"), account("a-bank", "Savings", "BANK")],
    categories: [category("c-misc", "Misc", "EXPENSE"), category("c-in", "Income", "INCOME")],
    remembered: { "bkash:": "a-wallet", "?:4567": "a-bank" },
  },
};

const learned: LearnedEntry[] = [
  { type: "EXPENSE", accountId: "a-nagad", toAccountId: null, categoryId: "c-food", scope: "FAMILY", countAsExpense: false },
  { type: "TRANSFER", accountId: "a-city", toAccountId: "a-ebl", categoryId: "c-bills", scope: "PERSONAL", countAsExpense: true },
];

const matches = (fixture: unknown, name: string) =>
  expect(JSON.stringify(fixture, null, 1)).toMatchFileSnapshot(path.join(process.cwd(), "android/core/src/test/resources", name));

it("the port is tested against what the reader makes of every message", async () => {
  const cases = messages.flatMap((text) =>
    arrivals.map((receivedAt) => {
      const { provider, otherProvider, ...read } = parseSms(text, { today, receivedAt });
      const { direction, channel, amount, currency, fee, balance, balanceCurrency, limit, ...rest } = read;
      return {
        text,
        receivedAt,
        expected: {
          ...{ direction, channel, amount, currency, fee, balance, balanceCurrency, limit },
          provider: provider?.id ?? null,
          otherProvider: otherProvider?.id ?? null,
          ...rest,
          text: undefined, // It stands above.
        },
      };
    }),
  );
  // Blank lines separate messages, and so do lines that are alerts of their own.
  const pasted = [
    ...messages,
    "Cash Out Tk 500.00 to 01912345678 successful. Fee Tk 9.25. Balance Tk 100.00. TrxID A at 28/09/2026 10:05\n" +
      "Payment Tk 20.00 to Daraz successful. Balance Tk 80.00. TrxID B at 28/09/2026 11:00",
  ].join("\n\n");
  await matches({ today, cases, split: { text: pasted, expected: splitMessages(pasted, 500) } }, "sms-corpus.json");
});

it("and against what the website suggests for them", async () => {
  const contexts = [
    { setup: "full", learned: -1 },
    { setup: "full", learned: 0 },
    { setup: "full", learned: 1 },
    { setup: "sparse", learned: -1 },
  ] as const;
  const cases = messages.flatMap((text) =>
    arrivals.flatMap((receivedAt) =>
      contexts.map((context) => ({
        ...{ text, receivedAt, ...context },
        ...suggestFromSms(parseSms(text, { today, receivedAt }), { ...setups[context.setup], today, learned: learned[context.learned] ?? null }),
      })),
    ),
  );
  // The last one has odd spaces, Bengali digits and capitals, which make no difference.
  const fingerprints = [...messages, "  Cash  OUT tk ১,০০০ \u00a0done "].map((text) => ({ text, fingerprint: smsFingerprint(text) }));
  await matches({ today, cases, fingerprints }, "sms-suggest.json");
});
