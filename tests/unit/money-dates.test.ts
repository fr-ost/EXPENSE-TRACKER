import { getNiceTickValues } from "recharts";
import { describe, expect, it } from "vitest";
import { addMonths, describeSchedule, formatDate, isValidISODate, timeInTimeZone, todayInTimeZone } from "@/lib/dates";
import {
  addMoney,
  convertMoney,
  isRate,
  normalizeRate,
  formatCompactNumber,
  formatMoney,
  fromMinor,
  groupAmountInput,
  normalizeMoney,
  percentOf,
  sanitizeAmountInput,
  subtractMoney,
  toMinor,
  type GroupingStyle,
} from "@/lib/money";
import { parseTransactionFilters, positiveAmount, transactionInput } from "@/lib/validation";

describe("money", () => {
  it("round-trips through minor units exactly", () => {
    expect(toMinor("1234.5")).toBe(123450n);
    expect(toMinor("-0.07")).toBe(-7n);
    expect(fromMinor(123450n)).toBe("1234.50");
    expect(fromMinor(-7n)).toBe("-0.07");
    expect(normalizeMoney("12")).toBe("12.00");
    expect(() => toMinor("1.234")).toThrow();
    expect(() => toMinor("1e3")).toThrow();
  });

  it("adds without floating-point drift", () => {
    expect(addMoney("0.1", "0.2")).toBe("0.30");
    expect(addMoney(...Array(1000).fill("0.01"))).toBe("10.00");
    expect(subtractMoney("100", "0.01")).toBe("99.99");
  });

  it("computes percentages on integers", () => {
    expect(percentOf("45000", "80000")).toBe(56.25);
    expect(percentOf("1", "3")).toBe(33.33);
    expect(percentOf("5", "0")).toBeNull();
  });

  it("formats with South Asian or international grouping", () => {
    expect(formatMoney("1250000", { grouping: "SOUTH_ASIAN" })).toBe("৳12,50,000");
    expect(formatMoney("1250000", { grouping: "INTERNATIONAL" })).toBe("৳1,250,000");
    expect(formatMoney("-2000.5")).toBe("−৳2,000.50");
    expect(formatMoney("2000", { sign: "always" })).toBe("+৳2,000");
    expect(formatMoney("99", { currency: "USD", decimals: "always" })).toBe("$99.00");
    expect(formatMoney("0.00")).toBe("৳0");
  });

  it("writes axis labels in full, not rounded to one decimal", () => {
    expect([125_000, 130_000, 1_250, 1_300].map((value) => formatCompactNumber(value))).toEqual(["1.25L", "1.3L", "1.25K", "1.3K"]);
    expect([0, 0.5, 1, 1.5, 2].map((value) => formatCompactNumber(value))).toEqual(["0", "0.5", "1", "1.5", "2"]);
  });

  it("shortens axis labels with South Asian or international units", () => {
    const labels = (grouping: GroupingStyle, values: number[]) => values.map((value) => formatCompactNumber(value, grouping));
    expect(labels("SOUTH_ASIAN", [950, 1_000, 22_500, 100_000, 1_050_000, 10_000_000, 12_000_000, 13_500_000, 1_125_000_000])).toEqual([
      "950", "1K", "22.5K", "1L", "10.5L", "1Cr", "1.2Cr", "1.35Cr", "112.5Cr",
    ]);
    expect(labels("INTERNATIONAL", [950, 1_000, 112_500, 1_000_000, 1_250_000, 1_500_000, 22_500_000, 1_000_000_000, 1_350_000_000])).toEqual([
      "950", "1K", "112.5K", "1M", "1.25M", "1.5M", "22.5M", "1B", "1.35B",
    ]);
  });

  it("writes axis labels below zero with a minus sign", () => {
    expect([-1_250, -125_000, -13_500_000, -0.5].map((value) => formatCompactNumber(value))).toEqual(["−1.25K", "−1.25L", "−1.35Cr", "−0.5"]);
    expect([-112_500, -1_250_000, -1_350_000_000].map((value) => formatCompactNumber(value, "INTERNATIONAL"))).toEqual(["−112.5K", "−1.25M", "−1.35B"]);
    expect(formatCompactNumber(-0)).toBe("0");
  });

  it("gives every line of an axis its own value as label", () => {
    const zeros: Record<string, number> = { K: 3, L: 5, Cr: 7, M: 6, B: 9 };
    /** What a label says: "−1.25L" is -125000. */
    const read = (label: string) => {
      const [, minus, digits, unit] = /^(−)?(\d+(?:\.\d+)?)(K|L|Cr|M|B)?$/.exec(label) ?? [];
      return Number(`${minus ? "-" : ""}${digits}e${unit ? zeros[unit] : 0}`);
    };
    // The highest amount of a chart: every paisa up to ৳1, then every first two digits up to the largest amount Hisab keeps.
    const highest = Array.from({ length: 100 }, (_, i) => (i + 1) / 100);
    for (let size = 1; size < 1e12; size *= 10) for (let digits = 10; digits < 100; digits++) highest.push((digits * size) / 10);

    for (const high of highest) {
      // Zero is on every axis: spending goes up from it, overspent months go down, or some of each.
      const ranges: Array<[number, number]> = [[0, high], [-high, 0], [-high / 3, high]];
      for (const [low, top] of ranges) {
        // The lines the charts draw: Recharts' own, five to an axis.
        const lines = getNiceTickValues([low, top], 5);
        for (const grouping of ["SOUTH_ASIAN", "INTERNATIONAL"] as const) {
          const labels = lines.map((line) => formatCompactNumber(line, grouping));
          expect(labels.map(read), `${low} to ${top}: ${labels.join(" ")}`).toEqual(lines);
          expect(new Set(labels).size, `${low} to ${top}: ${labels.join(" ")}`).toBe(lines.length);
        }
      }
    }
  });

  it("sanitises amount keystrokes", () => {
    expect(sanitizeAmountInput("1,200.555")).toBe("1200.55");
    expect(sanitizeAmountInput("00012")).toBe("12");
    expect(sanitizeAmountInput(".5")).toBe("0.5");
    expect(sanitizeAmountInput("1.2.3")).toBe("1.23");
    expect(sanitizeAmountInput("abc")).toBe("");
    expect(groupAmountInput("1234567.5", "SOUTH_ASIAN")).toBe("12,34,567.5");
  });

  it("reads an amount typed up to its decimal point", () => {
    // What an amount field holds between typing "12." and "12.5".
    expect(sanitizeAmountInput("12.")).toBe("12.");
    expect(toMinor("12.")).toBe(1200n);
    expect(formatMoney("12.")).toBe("৳12");
    expect(positiveAmount.safeParse("12.").success).toBe(true);
    expect(() => toMinor(".")).toThrow();
    // Showing an amount never throws, whatever the field holds.
    expect(["", ".", "-", "-.", "0.", ".5", "1,200.", "abc"].map((v) => formatMoney(v))).toEqual(["৳0", "৳0", "৳0", "৳0", "৳0", "৳0.50", "৳1,200", "৳abc"]);
  });

  it("converts between currencies exactly, rounding halves away from zero", () => {
    expect(convertMoney("1000.50", "122.45")).toBe("122511.23"); // 122,511.225
    expect(convertMoney("10.25", "122.45")).toBe("1255.11"); // 1,255.1125
    expect(convertMoney("-0.01", "0.5")).toBe("-0.01"); // −0.005
    expect(convertMoney("490.25", "1")).toBe("490.25");
    expect(convertMoney("100", "0.008163")).toBe("0.82");
    expect(() => convertMoney("1", "-2")).toThrow();
    expect(["122.45", "1", "0.000001", "999999999.999999"].map(isRate)).toEqual([true, true, true, true]);
    expect(["0", "0.00", "", ".5", "1.1234567", "-1", "1,000"].map(isRate)).toEqual([false, false, false, false, false, false, false]);
    expect(normalizeRate("0122.450000")).toBe("122.45");
    expect(normalizeRate("120.000000")).toBe("120");
  });

  it("follows 5543.51 typed one key at a time", () => {
    // The amount that used to crash the app at its "." (on Sep 28's version).
    let field = "";
    for (const key of "5543.51") {
      field = sanitizeAmountInput(field + key);
      expect(() => formatMoney(field)).not.toThrow();
      expect(() => toMinor(field) - toMinor("1000.00")).not.toThrow(); // the update-balance difference
    }
    expect(field).toBe("5543.51");
    expect(toMinor("5543.")).toBe(554300n);
    expect(formatMoney("5543.")).toBe("৳5,543");
    expect(formatMoney(field)).toBe("৳5,543.51");
  });
});

describe("dates", () => {
  it("validates calendar dates", () => {
    expect(isValidISODate("2024-02-29")).toBe(true);
    expect(isValidISODate("2025-02-29")).toBe(false);
    expect(isValidISODate("2025-13-01")).toBe(false);
    expect(isValidISODate("25-01-01")).toBe(false);
  });

  it("clamps month arithmetic to month ends", () => {
    expect(addMonths("2026-01-31", 1)).toBe("2026-02-28");
    expect(addMonths("2026-03-31", -1)).toBe("2026-02-28");
    expect(addMonths("2026-11-15", 3)).toBe("2027-02-15");
  });

  it("resolves today in the user's timezone, not the server's", () => {
    const instant = new Date("2026-09-27T20:30:00Z"); // 02:30 on the 28th in Dhaka
    expect(todayInTimeZone("Asia/Dhaka", instant)).toBe("2026-09-28");
    expect(todayInTimeZone("UTC", instant)).toBe("2026-09-27");
    expect(timeInTimeZone("Asia/Dhaka", instant)).toBe("02:30");
    expect(timeInTimeZone("Asia/Dhaka", new Date("2026-09-27T18:00:05Z"), true)).toBe("00:00:05");
    expect(timeInTimeZone("Not/AZone", instant, true)).toBe("20:30:00");
  });

  it("formats deterministically", () => {
    expect(formatDate("2026-09-28", "long")).toBe("Monday, 28 September 2026");
    expect(formatDate("2026-09-28", "weekdayShort")).toBe("Mon, 28 Sep");
    expect(describeSchedule("MONTHLY", "2026-01-31")).toBe("Monthly on the 31st (or the month's last day)");
    expect(describeSchedule("MONTHLY", "2026-01-12")).toBe("Monthly on the 12th");
    expect(describeSchedule("WEEKLY", "2026-10-02")).toBe("Weekly on Friday");
  });
});

describe("validation", () => {
  it("accepts only positive amounts with at most two decimals", () => {
    expect(positiveAmount.safeParse("10.50").success).toBe(true);
    for (const bad of ["0", "-5", "1.234", "1e5", "", "abc", "1234567890123"]) {
      expect(positiveAmount.safeParse(bad).success, bad).toBe(false);
    }
  });

  it("rejects transfers to the same account and incomplete expense transfers", () => {
    const base = { type: "TRANSFER", amount: "10", date: "2026-09-01", description: "", notes: null, accountId: "a", toAmount: null, categoryId: null, scope: null };
    expect(transactionInput.safeParse({ ...base, toAccountId: "a", countAsExpense: false }).success).toBe(false);
    expect(transactionInput.safeParse({ ...base, toAccountId: "b", countAsExpense: true }).success).toBe(false);
    expect(transactionInput.safeParse({ ...base, toAccountId: "b", countAsExpense: false }).success).toBe(true);
  });

  it("drops invalid URL filters instead of failing", () => {
    const filters = parseTransactionFilters(new URLSearchParams("type=BOGUS&month=2026-13&min=abc&sort=newest&page=0&q=food"));
    expect(filters).toEqual({ sort: "newest", q: "food" });
  });
});

describe("greeting and times", () => {
  it("greets by the time of day in the owner's timezone", async () => {
    const { dayPart, greeting } = await import("@/lib/greeting");
    expect([4, 5, 11, 12, 16, 17, 23].map(dayPart)).toEqual(["evening", "morning", "morning", "afternoon", "afternoon", "evening", "evening"]);
    // 03:30 UTC is 09:30 in Dhaka (UTC+6) and 23:30 the day before in New York.
    const instant = new Date("2026-09-28T03:30:00Z");
    expect(greeting("Asia/Dhaka", instant)).toBe("Good morning");
    expect(greeting("America/New_York", instant)).toBe("Good evening");
    expect(greeting("Not/AZone", new Date("2026-09-28T13:00:00Z"))).toBe("Good afternoon");
  });

  it("formats times of day on a 12-hour clock", async () => {
    const { formatTime } = await import("@/lib/dates");
    expect(["00:05", "09:30", "12:00", "13:45", "23:59"].map(formatTime)).toEqual(["12:05 am", "9:30 am", "12:00 pm", "1:45 pm", "11:59 pm"]);
  });
});

describe("PDF text runs", () => {
  it("splits Bengali from Western text and replaces what neither font can show", async () => {
    const { textRuns } = await import("@/lib/server/export/pdf-text");
    expect(textRuns("bKash বিকাশ", true)).toEqual([
      { text: "bKash ", bengali: false },
      { text: "বিকাশ", bengali: true },
    ]);
    expect(textRuns("Café – 🍔 中", true)).toEqual([{ text: "Café – ? ?", bengali: false }]);
    // Without the font, Bengali degrades to "?" rather than corrupting the PDF.
    expect(textRuns("বাজার", false)).toEqual([{ text: "?????", bengali: false }]);
    expect(textRuns("−5.00", true)).toEqual([{ text: "-5.00", bengali: false }]);
  });

  it("accepts Bengali digits typed into amount fields", async () => {
    const { sanitizeAmountInput } = await import("@/lib/money");
    expect(sanitizeAmountInput("১,২৫০.৫০")).toBe("1250.50");
  });
});
