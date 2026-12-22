/**
 * Renders the pictures for Google Play (docs/play): the store icon, the
 * feature graphic and, from pictures of the app, the screenshots with a line
 * above each. Output is committed; run again after changing the logo, the
 * words or the app's looks.
 *
 *   node scripts/generate-play-graphics.mjs [folder with the app's pictures]
 *
 * The app's pictures ("store-overview.png", 1080 × 1920) are taken by
 * android/tools/walkthrough.py on an emulated phone, with invented data.
 *
 * Play's rules: the icon is a full square (Play rounds it), 512 × 512, 32-bit
 * PNG; the graphic is 1024 × 500 without transparency, readable when small,
 * what matters away from the edges; screenshots are 1080 × 1920, show the app
 * itself, and words take up less than a fifth of them. No phone around them,
 * no other company's logo, no "best". Uses Playwright's Chromium; set
 * CHROMIUM_PATH to use an installed one.
 */
import { existsSync, mkdirSync, readFileSync, writeFileSync } from "node:fs";
import path from "node:path";
import { chromium } from "@playwright/test";

const root = path.resolve(import.meta.dirname, "..");
const INK = "#0e0e12";
const EMERALD = "#2fbf71";

/** The logo as in scripts/generate-icons.mjs. */
const MARK = `<g fill="none" stroke="#fff" stroke-width="54" stroke-linecap="round" stroke-linejoin="round"><path d="M144 118V390"/><path d="M144 292c0-52 32-82 76-82s74 30 74 82v98"/></g><circle cx="374" cy="372" r="32" fill="${EMERALD}"/>`;
const tile = (size, rounding, colour = INK) =>
  `<svg width="${size}" height="${size}" viewBox="0 0 512 512" style="display:block"><rect width="512" height="512" rx="${rounding}" fill="${colour}"/>${MARK}</svg>`;

const glyph = (size, colour, paths) =>
  `<svg width="${size}" height="${size}" viewBox="0 0 24 24" fill="none" stroke="${colour}" stroke-width="2" stroke-linecap="round" stroke-linejoin="round">${paths}</svg>`;
const UTENSILS = '<path d="M3 2v7c0 1.1.9 2 2 2h4a2 2 0 0 0 2-2V2"/><path d="M7 2v20"/><path d="M21 15V2a5 5 0 0 0-5 5v6c0 1.1.9 2 2 2h3Zm0 0v7"/>';
const DOWN = '<path d="M12 5v14"/><path d="m19 12-7 7-7-7"/>';

const fonts = [[400, "Regular"], [500, "Medium"], [600, "SemiBold"]]
  .map(([weight, name]) => {
    const file = readFileSync(path.join(root, `node_modules/geist/dist/fonts/geist-sans/Geist-${name}.woff2`)).toString("base64");
    return `@font-face{font-family:Geist;font-weight:${weight};src:url(data:font/woff2;base64,${file}) format("woff2")}`;
  })
  .join("");

/** The logo and what Hisab does: an SMS becomes a transaction. The big circle is the logo's full stop. */
const featureGraphic = (t) => `<style>${fonts}
*{box-sizing:border-box;margin:0}
body{width:1024px;height:500px;overflow:hidden;position:relative;font-family:Geist,sans-serif;background:${t.back};color:${t.text}}
.stop{position:absolute;left:520px;top:-26px;width:620px;height:620px;border-radius:50%;background:${t.stop}}
.all{position:absolute;inset:0;padding:0 64px 0 68px;display:flex;align-items:center;justify-content:space-between}
.name{font-weight:600;font-size:96px;letter-spacing:-.048em;line-height:1;margin:26px 0 0 -5px}
.line{font-size:31px;line-height:1.28;letter-spacing:-.02em;color:${t.soft};margin-top:16px}
.right{width:452px}
.sms{width:416px;padding:22px 26px 24px;border-radius:28px 28px 28px 10px;background:${t.sms};color:#cfd0d9;font-size:23px;line-height:1.42;letter-spacing:-.012em}
.sms b{color:#fff;font-weight:600}
.from{font-size:17px;font-weight:500;letter-spacing:0;color:#9a9aa7;margin-bottom:7px}
.arrow{position:relative;z-index:1;width:50px;height:50px;margin:-8px 0 -8px 30px;border-radius:50%;background:${t.arrow};box-shadow:0 0 0 6px ${t.arrowRing};display:grid;place-items:center}
.row{display:flex;align-items:center;gap:18px;padding:22px 26px 22px 22px;border-radius:28px;background:#fff;color:${INK};box-shadow:0 26px 60px ${t.shadow}}
.badge{width:66px;height:66px;border-radius:19px;background:#fdf0e3;display:grid;place-items:center;flex:none}
.what{font-weight:600;font-size:25px;letter-spacing:-.022em}
.kind{font-size:18px;color:#6c6c79;margin-top:2px}
.amount{margin-left:auto;font-weight:600;font-size:28px;letter-spacing:-.025em;white-space:nowrap}
.amount i{font-style:normal;margin-right:3px}
.amount u{text-decoration:none;font-size:1.2em;line-height:0;margin-right:1px;position:relative;top:.02em}
</style>
<div class="stop"></div>
<div class="all">
<div>${tile(108, 116, t.tile)}<div class="name">Hisab</div><div class="line">Your spending, recorded<br>from your bank SMS.</div></div>
<div class="right">
<div class="sms"><div class="from">Your bank</div>Purchase of <b>BDT 1,250.00</b> at Fresh Bazar. Balance <b>BDT 48,310.50</b></div>
<div class="arrow">${glyph(26, t.arrowIcon, DOWN)}</div>
<div class="row"><div class="badge">${glyph(34, "#e07a1f", UTENSILS)}</div><div><div class="what">Fresh Bazar</div><div class="kind">Food</div></div><div class="amount"><i>−</i><u>৳</u>1,250</div></div>
</div></div>`;

const MINT = {
  back: "linear-gradient(112deg,#e4f9ed,#b4efcd)", text: INK, soft: "#2c4a3b", stop: "linear-gradient(160deg,#5fd596,#2fbf71)",
  tile: INK, sms: INK, arrow: INK, arrowIcon: "#fff", arrowRing: "#4fcd8a", shadow: "rgba(12,80,48,.24)",
};
const DARK = {
  back: INK, text: "#fff", soft: "#a9b8b0", stop: "linear-gradient(160deg,#1d7a4b,#0f4a2e)",
  tile: "#26262d", sms: "#22232a", arrow: EMERALD, arrowIcon: INK, arrowRing: "#196b42", shadow: "rgba(0,0,0,.45)",
};

/** The screenshots in the order of the store page: what people read first comes first. */
const SCREENS = [
  ["sms", "Your bank SMS,<br>written down for you"],
  ["overview", "The whole month<br>at a glance"],
  ["entry", "Everything it knew<br>from one message"],
  ["accounts", "Every card, wallet<br>and note of cash"],
  ["reports", "See where<br>it really goes"],
  ["budgets", "A budget for you,<br>and one for the family"],
  ["activity", "Find any payment<br>in seconds"],
  ["private", "Locked, offline,<br>only on your phone"],
];

/** One picture of the app under its line. The circle moves along from one to the next. */
const screenshot = (index, words, picture) => `<style>${fonts}
*{box-sizing:border-box;margin:0}
body{width:1080px;height:1920px;overflow:hidden;position:relative;font-family:Geist,sans-serif;background:${MINT.back};color:${INK}}
.stop{position:absolute;left:${[420, -180, 260, -320][index % 4]}px;top:${[520, 760, 980, 600][index % 4]}px;width:1180px;height:1180px;border-radius:50%;background:${MINT.stop}}
.words{position:absolute;left:76px;top:92px;font-weight:600;font-size:88px;line-height:1.08;letter-spacing:-.045em}
.screen{position:absolute;left:90px;top:348px;width:900px;border-radius:60px 60px 0 0;box-shadow:0 0 0 2px rgba(14,14,18,.07),0 40px 120px rgba(8,58,35,.4);overflow:hidden}
.screen img{display:block;width:900px}
</style><div class="stop"></div><div class="words">${words}</div><div class="screen"><img src="data:image/png;base64,${picture}"></div>`;

const browser = await chromium.launch(process.env.CHROMIUM_PATH ? { executablePath: process.env.CHROMIUM_PATH } : {});
const page = await browser.newPage({ deviceScaleFactor: 1 });

function write(file, data) {
  const target = path.join(root, file);
  mkdirSync(path.dirname(target), { recursive: true });
  writeFileSync(target, data);
  console.log(`  ${file}`);
}

/** A page as a picture without transparency. */
async function picture(html, width, height) {
  await page.setViewportSize({ width, height });
  await page.setContent(`<!doctype html><html><head><meta charset="utf-8"></head><body style="margin:0">${html}</body></html>`);
  await page.evaluate(() => document.fonts.ready);
  return page.screenshot();
}

/** A drawing as a 32-bit PNG: a canvas keeps the fourth channel, a screenshot drops it when nothing is see-through. */
async function drawing(svg, size) {
  const data = await page.evaluate(
    async ([source, side]) => {
      const image = new Image();
      image.src = `data:image/svg+xml,${encodeURIComponent(source)}`;
      await image.decode();
      const canvas = Object.assign(document.createElement("canvas"), { width: side, height: side });
      canvas.getContext("2d").drawImage(image, 0, 0, side, side);
      return canvas.toDataURL("image/png").split(",")[1];
    },
    [svg.replace("<svg ", '<svg xmlns="http://www.w3.org/2000/svg" '), size],
  );
  return Buffer.from(data, "base64");
}

console.log("Writing Play graphics:");
write("docs/play/icon-512.png", await drawing(tile(512, 0), 512));
write("docs/play/feature-graphic.png", await picture(featureGraphic(MINT), 1024, 500));
write("docs/play/feature-graphic-dark.png", await picture(featureGraphic(DARK), 1024, 500));
const taken = process.argv[2];
if (taken) {
  for (const [index, [name, words]] of SCREENS.entries()) {
    const file = path.join(taken, `store-${name}.png`);
    if (!existsSync(file)) console.log(`  (no ${file})`);
    else write(`docs/play/screenshots/${index + 1}-${name}.png`, await picture(screenshot(index, words, readFileSync(file).toString("base64")), 1080, 1920));
  }
}
await browser.close();
