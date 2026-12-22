/**
 * Writes the Android app's icon set (android/app/.../ui/icons/Lucide.kt) from
 * the same Lucide icons the website uses, so both apps draw exactly the same
 * pictures. Output is committed; run again only after changing the list or
 * updating lucide-react.
 *
 *   node scripts/generate-android-icons.mjs
 */
import { readFileSync, writeFileSync } from "node:fs";
import path from "node:path";

const root = path.resolve(import.meta.dirname, "..");
const from = path.join(root, "node_modules/lucide-react/dist/esm/icons");
const target = path.join(root, "android/app/src/main/kotlin/io/github/fr_ost/hisab/ui/icons/Lucide.kt");

/** Icons an account or category can have: the keys saved in the ledger (ICON_KEYS in src/lib/domain.ts). */
const LEDGER = {
  users: "users", user: "user", baby: "baby", utensils: "utensils", coffee: "coffee", "shopping-cart": "shopping-cart", bus: "bus", car: "car",
  fuel: "fuel", plane: "plane", house: "house", lightbulb: "lightbulb", wifi: "wifi", phone: "phone", receipt: "receipt",
  "graduation-cap": "graduation-cap", "book-open": "book-open", "heart-pulse": "heart-pulse", pill: "pill", "shopping-bag": "shopping-bag",
  shirt: "shirt", repeat: "repeat", laptop: "laptop", clapperboard: "clapperboard", gamepad: "gamepad-2", dumbbell: "dumbbell", gift: "gift",
  "hand-heart": "hand-heart", "paw-print": "paw-print", wrench: "wrench", "circle-dashed": "circle-dashed", briefcase: "briefcase", store: "store",
  "pen-tool": "pen-tool", "trending-up": "trending-up", "piggy-bank": "piggy-bank", coins: "coins", banknote: "banknote", landmark: "landmark",
  smartphone: "smartphone", "credit-card": "credit-card", "arrow-left-right": "arrow-left-right", wallet: "wallet", vault: "vault", scale: "scale",
};

/** Icons the screens themselves use. */
const SCREENS = [
  "archive", "archive-restore", "arrow-down", "arrow-down-right", "arrow-left", "arrow-right", "arrow-up", "arrow-up-down", "arrow-up-right", "bell",
  "calculator", "calendar", "calendar-days", "chart-column", "check", "chevron-down", "chevron-left", "chevron-right", "chevron-up", "circle-alert",
  "circle-check", "circle-help", "circle-x", "clipboard-paste", "clock", "cloud", "copy", "database", "delete", "download", "ellipsis",
  "ellipsis-vertical", "external-link", "eye", "eye-off", "file-spreadsheet", "file-text", "fingerprint-pattern", "folder", "gauge", "grip-vertical", "hard-drive",
  "history", "inbox", "info", "list", "list-plus", "lock-keyhole", "lock-keyhole-open", "message-square-text", "minus", "moon", "palette", "pause", "pencil", "play",
  "plus", "rotate-ccw", "save", "scroll-text", "search", "search-x", "settings-2", "share-2", "shield-check", "skip-forward", "sliders-horizontal", "sparkles",
  "sticky-note", "sun", "tag", "target", "trash-2", "trending-down", "triangle-alert", "undo-2", "upload", "x",
  "app-window", "bell-off", "bell-ring", "calendar-clock", "chart-line", "circle-plus", "diff", "divide", "equal", "file-down", "file-up", "filter-x",
  "folder-open", "hard-drive-download", "hard-drive-upload", "key-round", "languages", "layout-grid", "list-checks", "mail", "message-square-plus", "printer",
  "refresh-cw", "shield", "sun-moon", "zap",
];

const pascal = (name) => name.replace(/(^|-)([a-z0-9])/g, (_, __, c) => c.toUpperCase());
const n = (value) => String(Number(Number(value).toFixed(3)));

/** One drawn shape as path data (Android's vectors only know paths). */
function toPath([tag, a]) {
  switch (tag) {
    case "path":
      return a.d;
    case "line":
      return `M${n(a.x1)} ${n(a.y1)}L${n(a.x2)} ${n(a.y2)}`;
    case "polyline":
    case "polygon": {
      const points = a.points.trim().split(/[\s,]+/).map(Number);
      const pairs = [];
      for (let i = 0; i < points.length; i += 2) pairs.push(`${n(points[i])} ${n(points[i + 1])}`);
      return `M${pairs.join("L")}${tag === "polygon" ? "Z" : ""}`;
    }
    case "circle":
    case "ellipse": {
      const rx = Number(a.r ?? a.rx);
      const ry = Number(a.r ?? a.ry);
      return `M${n(Number(a.cx) - rx)} ${n(a.cy)}a${n(rx)} ${n(ry)} 0 1 0 ${n(2 * rx)} 0a${n(rx)} ${n(ry)} 0 1 0 ${n(-2 * rx)} 0Z`;
    }
    case "rect": {
      const [x, y, w, h] = [a.x ?? 0, a.y ?? 0, a.width, a.height].map(Number);
      const r = Math.min(Number(a.rx ?? a.ry ?? 0), w / 2, h / 2);
      if (!r) return `M${n(x)} ${n(y)}h${n(w)}v${n(h)}h${n(-w)}Z`;
      return `M${n(x + r)} ${n(y)}h${n(w - 2 * r)}a${n(r)} ${n(r)} 0 0 1 ${n(r)} ${n(r)}v${n(h - 2 * r)}a${n(r)} ${n(r)} 0 0 1 ${n(-r)} ${n(r)}h${n(2 * r - w)}a${n(r)} ${n(r)} 0 0 1 ${n(-r)} ${n(-r)}v${n(2 * r - h)}a${n(r)} ${n(r)} 0 0 1 ${n(r)} ${n(-r)}Z`;
    }
    default:
      throw new Error(`Unknown shape <${tag}>`);
  }
}

async function shapes(name) {
  // An old name (circle-help) re-exports the current one: follow it.
  let file = `${name}.mjs`;
  for (let i = 0; i < 3; i++) {
    const text = readFileSync(path.join(from, file), "utf8");
    if (text.includes("__iconData = {")) break;
    const next = /from ['"]\.\/([a-z0-9-]+\.mjs)['"]/.exec(text)?.[1];
    if (!next) throw new Error(`No icon in ${file}`);
    file = next;
  }
  const { __iconData } = await import(path.join(from, file));
  return __iconData.node.map(toPath);
}

const names = [...new Set([...Object.values(LEDGER), ...SCREENS])].sort();
const lines = [];
for (const name of names) {
  const paths = await shapes(name);
  lines.push(`    val ${pascal(name)}: ImageVector by lazy { lucide("${pascal(name)}", ${paths.map((d) => JSON.stringify(d)).join(", ")}) }`);
}
const version = JSON.parse(readFileSync(path.join(root, "node_modules/lucide-react/package.json"), "utf8")).version;

writeFileSync(
  target,
  `package io.github.fr_ost.hisab.ui.icons

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp

// Written by scripts/generate-android-icons.mjs from Lucide ${version} (lucide.dev, ISC licence):
// change the list there, not here.

/** A 24 by 24 outline icon; \`tint\` colours it where it is drawn. */
private fun lucide(name: String, vararg paths: String): ImageVector =
    ImageVector.Builder(name, defaultWidth = 24.dp, defaultHeight = 24.dp, viewportWidth = 24f, viewportHeight = 24f).apply {
        paths.forEach { data ->
            addPath(
                pathData = addPathNodes(data),
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 1.9f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            )
        }
    }.build()

/** The icons Hisab uses, the same as on the website. */
object Lucide {
${lines.join("\n")}

    /** The icon saved with an account or category; one this version doesn't know shows as a dashed circle. */
    fun ledger(key: String?): ImageVector = when (key) {
${Object.entries(LEDGER).filter(([key]) => key !== "circle-dashed").map(([key, name]) => `        "${key}" -> ${pascal(name)}`).join("\n")}
        else -> CircleDashed
    }

    /** The keys a person can choose from, in the website's order. */
    val LEDGER_KEYS: List<String> = listOf(
${Object.keys(LEDGER).map((key) => `        "${key}",`).join("\n")}
    )
}
`,
);
console.log(`${names.length} icons written to ${path.relative(root, target)}`);
