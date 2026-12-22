/**
 * Renders the pictures Google Play asks for that aren't screenshots: the
 * store icon and the feature graphic (docs/play). Output is committed; run
 * again only after changing the logo or the words.
 *
 *   node scripts/generate-play-graphics.mjs
 *
 * Play's rules: the icon is a full square (Play rounds it), 512 × 512, 32-bit
 * PNG; the graphic is 1024 × 500 without transparency, readable when small,
 * what matters away from the edges, no device, no other company's logo.
 * Uses Playwright's Chromium; set CHROMIUM_PATH to use an installed one.
 */
import { mkdirSync, readFileSync, writeFileSync } from "node:fs";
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
await browser.close();
