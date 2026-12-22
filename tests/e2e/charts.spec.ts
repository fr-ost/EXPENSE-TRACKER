import { expect, test, type Locator } from "@playwright/test";
import { APP_ORIGIN, person, signIn } from "./auth";

/** How many pixels of a chart's amounts are hidden by a box that clips them, the chart's own edge included. */
const hiddenPixels = (chart: Locator) =>
  chart.locator(".recharts-yAxis-tick-labels text").evaluateAll((labels) =>
    Math.max(
      ...labels.map((label) => {
        const start = label.getBoundingClientRect().left;
        let edge = 0;
        for (let box = label.parentElement; box; box = box.parentElement) {
          if (getComputedStyle(box).overflowX !== "visible") edge = Math.max(edge, box.getBoundingClientRect().left);
        }
        return edge - start;
      }),
    ),
  );

test("charts write the amount of every line in full, and a phone has room for it @mobile", async ({ page }) => {
  await signIn(page, person("charts", "Chart Tester"));
  const post = async (url: string, data: unknown) => {
    const response = await page.request.post(url, { headers: { Origin: APP_ORIGIN }, data });
    expect(response.status(), url).toBe(201);
    return (await response.json()) as { id: string };
  };
  const bank = await post("/api/accounts", { name: "Bank", type: "BANK", currency: "BDT", openingBalance: "363000000", openingDate: "2025-01-01", icon: null, color: null, isActive: true });
  const { categories } = (await (await page.request.get("/api/categories")).json()) as { categories: Array<{ id: string; kind: string }> };
  const categoryId = categories.find((category) => category.kind === "EXPENSE")!.id;
  // Up to ৳3.3 crore on every chart, which puts a line at 2.55 crore: below zero "−2.55Cr" is among the longest amounts there are.
  // Every month of the year was overspent, and the account has been in debt ever since: those two charts have nothing above zero.
  for (let month = 1; month <= 12; month++) {
    const date = `2025-${String(month).padStart(2, "0")}-08`;
    await post("/api/transactions", { transaction: { type: "EXPENSE", amount: "33000000", date, accountId: bank.id, categoryId, scope: "PERSONAL", description: "", notes: null } });
  }

  const above = ["0", "85L", "1.7Cr", "2.55Cr", "3.4Cr"];
  const below = ["−3.4Cr", "−2.55Cr", "−1.7Cr", "−85L", "0"];
  const pages: Array<[url: string, charts: Record<string, string[]>]> = [
    ["/dashboard?month=2025-03", { "Income and spending by month": above, "Cumulative spending by day of month": above }],
    ["/reports?month=2025-03", { "Spending per day": above }],
    ["/reports?period=year&year=2025", { "Income and spending by month": above, "Net savings by month": below }],
    [`/accounts/${bank.id}`, { "Balance over time": below }],
  ];
  for (const [url, charts] of pages) {
    await page.goto(url);
    for (const [name, amounts] of Object.entries(charts)) {
      const chart = page.getByRole("img", { name });
      await expect(chart.locator(".recharts-yAxis-tick-labels text"), `${name} on ${url}`).toHaveText(amounts);
      // The axis is a whole number of pixels wide: up to half a pixel can be missing, and that is blank.
      expect(await hiddenPixels(chart), `${name} on ${url}`).toBeLessThanOrEqual(0.5);
    }
  }
});
