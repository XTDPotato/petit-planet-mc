import { readFile, writeFile } from "node:fs/promises";
import { join } from "node:path";
import { fileURLToPath } from "node:url";
import { linkCatalogMaterials } from "./link-catalog-materials.mjs";

const site = "https://www.bugubook.cn";
const starNotes = "https://xbgd.pid.im";
const output = process.argv[2] ?? fileURLToPath(new URL("../物品图鉴/", import.meta.url));
const pageSize = 100;
const missing = "来源未提供";
const normalized = (name) => name.normalize("NFKC").replace(/\s+/g, "").toLowerCase();
const cell = (value) => String(value ?? "").trim().replace(/\s+/g, " ").replaceAll("|", "&#124;") || missing;
const image = (row) => {
  if (!row.iconUrl) return "无可用图标";
  const url = new URL(row.iconUrl, site);
  if (url.origin !== site) throw new Error(`Unexpected image origin: ${url.origin}`);
  const name = row.name.replaceAll("&", "&amp;").replaceAll('"', "&quot;").replaceAll("<", "&lt;");
  return `<img src="${url.href}" width="48" alt="${name}">`;
};

async function fetchData(path) {
  const res = await fetch(`${site}${path}`, { signal: AbortSignal.timeout(15000) });
  if (!res.ok) throw new Error(`${path}: HTTP ${res.status}`);
  const { data } = await res.json();
  if (!data) throw new Error(`Missing data at ${path}`);
  return data;
}

async function collect(category) {
  const fetchPage = async (page) => {
    const data = await fetchData(`/api/game/${category}?page=${page}&pageSize=${pageSize}`);
    if (data?.page !== page || !Array.isArray(data.list)) throw new Error(`Unexpected page for ${category}: ${page}`);
    return data;
  };
  const first = await fetchPage(1);
  const pages = [first];
  for (let page = 2; page <= Math.ceil(first.total / first.pageSize); page++) pages.push(await fetchPage(page));
  const rows = pages.flatMap(({ list }) => list);
  if (rows.length !== first.total || new Set(rows.map(({ id }) => id)).size !== rows.length) {
    throw new Error(`Incomplete or repeated data for ${category}`);
  }
  return rows;
}

async function collectRecipeDetails(rows) {
  const details = [];
  for (let i = 0; i < rows.length; i += 8) {
    details.push(...await Promise.all(rows.slice(i, i + 8).map(async ({ id, name }) => {
      const detail = await fetchData(`/api/game/recipe/${id}`);
      if (detail.id !== id || detail.name !== name || !Array.isArray(detail.ingredients) || !Array.isArray(detail.qualityRules)) {
        throw new Error(`Unexpected recipe detail for ${name} (${id})`);
      }
      return detail;
    })));
  }
  return details;
}

async function collectSecondaryRecipes() {
  const response = await fetch(`${starNotes}/cooking/`, { signal: AbortSignal.timeout(15000) });
  if (!response.ok) throw new Error(`Star Notes cooking catalog: HTTP ${response.status}`);
  const html = await response.text();
  const recipes = new Map();
  for (const [card] of html.matchAll(/<article\b[^>]*>[\s\S]*?<\/article>/g)) {
    const name = card.match(/\bdata-name="([^"]+)"/)?.[1];
    const path = card.match(/\bhref="(\/cooking\/\d+\/)"/)?.[1];
    const materials = card.match(/<p class="compact-recipe-line"[^>]*>([^<]+)<\/p>/)?.[1];
    if (name && path && materials) recipes.set(normalized(name), { materials, url: `${starNotes}${path}` });
  }
  if (recipes.size === 0) throw new Error("No recipe cards found in Star Notes");
  return recipes;
}

function recipeMaterials(row) {
  if (!row.ingredients.length) return "";
  const materials = row.ingredients.map(({ name, options, qty }) => {
    const alternatives = options?.length > 1 ? `（${options.join(" / ")}任选）` : "";
    return `${alternatives || name} ×${qty}`;
  });
  const quality = row.qualityRules.flatMap((rule) => {
    if (rule.qualityApplicable === false || rule.note === "ALL 分解") return [];
    const label = rule.usableQualityLabels?.join("/") || rule.requiredQualityLabel;
    if (!label) return [];
    const subject = rule.ruleType === "ALL" ? "适用品质的材料" : rule.token;
    const count = rule.ruleType !== "ALL" && rule.quantity ? ` ×${rule.quantity}` : "";
    return [`${subject}${count}（${label}${rule.status === "CONFIRMED" ? "" : "，待核实"}）`];
  });
  const parts = [materials.join(" + ")];
  if (quality.length) parts.push(`品质条件：${[...new Set(quality)].join("、")}`);
  if (row.complete === false) parts.push("手册标记为未完整核实");
  return `${parts.map(cell).join("；")} · [配方记录](${site}/api/game/recipe/${row.id})`;
}

const sources = {
  creature: await collect("creature"),
  plant: await collect("plant"),
  furniture: await collect("furniture"),
  outfit: await collect("outfit"),
  recipe: await collectRecipeDetails(await collect("recipe")),
  mineral: await collect("mineral"),
};
const secondaryRecipes = await collectSecondaryRecipes();
const habitat = { COASTAL: "海岸生物", AQUATIC: "水域生物", TERRESTRIAL: "陆生生物" };
const intro = [
  "# 动物与生物",
  "",
  `> 数据与图标来自[杏鲍菇手册 · 生物图鉴](${site}/bio)。来源未提供的字段留待核实。`,
  "",
  `条目数：${sources.creature.length}`,
  "",
  "正直爱洁蟹的尺寸、捕获纪录和 Mod 动作见[独立条目](../14-正直爱洁蟹.md)。",
  "",
];
for (const [key, label] of Object.entries(habitat)) {
  const creatures = sources.creature.filter((row) => row.habitat === key);
  intro.push(`## ${label}（${creatures.length}）`, "",
    "| 图标 | 名称 | 类别 / 系列 | 地区 / 出没地 | 季节 / 时段 / 天气 | 获取方式 | 描述 |",
    "|---|---|---|---|---|---|---|");
  for (const row of creatures) {
    const name = row.name === "正直爱洁蟹" ? `[${row.name}](../14-正直爱洁蟹.md)` : row.name;
    intro.push(`| ${[
      image(row), name, `${cell(row.creatureType)} / ${cell(row.seriesName)}`,
      `${cell(row.region)} / ${cell(row.location)}`,
      `${cell(row.activeSeason)} / ${cell(row.activeTime)} / ${cell(row.activeWeather)}`,
      cell(row.acquireMethod), cell(row.description),
    ].join(" | ")} |`);
  }
  intro.push("");
}
await writeFile(join(output, "动物与生物.md"), intro.join("\n"));

const catalogs = new Map([
  ["家具与装饰", sources.furniture], ["服饰与工具外观", sources.outfit], ["作物", sources.plant],
  ["花卉", sources.plant.filter(({ subCategory }) => subCategory === "FLOWER")],
  ["种植培育物品", sources.plant],
  ["采集与材料", [...sources.mineral, ...sources.plant.filter(({ subCategory }) => subCategory === "ENVIRONMENT")]],
  ["菜肴与烹饪", sources.recipe], ["建筑图纸", sources.furniture], ["路面与印花", sources.furniture],
  ["星球装饰", sources.furniture], ["商店商品", [...sources.furniture, ...sources.outfit, ...sources.mineral]],
  ["街市商品", [...sources.furniture, ...sources.outfit, ...sources.mineral]],
]);
const note = `> 图标按名称匹配[杏鲍菇手册](${site}/)；未匹配条目保留已有来源。`;
const recipeNote = `> 配方优先引用[杏鲍菇手册 · 烹饪](${site}/recipe)。[星布谷星笺](${starNotes}/cooking/)补充缺项及有分歧的记录。重复食材表示占用多个槽位，获取栏记录菜品来源。`;
const fruitBranchCard = `${starNotes}/gathering/#gather-30023`;
const missingField = (value) => !value || /^来源[：:]?\s*未提供|^获取方式待确认/.test(value);
const plans = [];
for (const [title, rows] of catalogs) {
  const byName = new Map();
  for (const row of rows) {
    const name = normalized(row.name);
    byName.set(name, byName.has(name) ? null : row);
  }
  const path = join(output, `${title}.md`);
  const original = await readFile(path, "utf8");
  const stats = { newIcons: 0, changedIcons: 0, recipes: 0, acquire: 0, added: 0 };
  const seen = new Set();
  let entryCount = 0;
  let updated = original.replace(/^\|[^\r\n]+\|$/gm, (line) => {
    const fields = line.slice(1, -1).split("|");
    if (fields.length !== 7) return line;
    const [previous, label] = fields.map((field) => field.trim());
    const lackedIcon = /无.*图标|缺.*图|未.*图标|^\[原卡仅有文字占位\]/.test(previous);
    if (!previous.startsWith("<img") && !lackedIcon) return line;
    entryCount++;
    const name = title === "作物" ? label.split(/\s+/)[0] : label;
    const row = byName.get(normalized(name));
    const iconRow = row ?? (title === "花卉" ? byName.get(normalized(label.replace(/株$/, ""))) : null);
    const set = (index, value) => {
      if (fields[index].trim() === value) return false;
      fields[index] = ` ${value} `;
      return true;
    };
    if (iconRow?.iconUrl && set(0, image(iconRow))) {
      stats[lackedIcon ? "newIcons" : "changedIcons"]++;
    }
    if (row) {
      seen.add(row.id);
      const obtain = row.acquireMethod || row.sourceType || row.source;
      if (obtain && !["商店商品", "街市商品"].includes(title) &&
          missingField(fields[6].trim()) && set(6, cell(obtain))) stats.acquire++;
    }
    if (title === "菜肴与烹饪") {
      const primary = row ? recipeMaterials(row) : "";
      const secondary = secondaryRecipes.get(normalized(label));
      const hasVariant = label === "和煦花果茶";
      const extra = secondary && (!primary || row?.complete === false || hasVariant) ?
        `${cell(secondary.materials)} · [星布谷星笺](${secondary.url})` : "";
      const recipe = primary && extra ? `${primary}<br>星布谷星笺另录 ${extra}` : primary || extra;
      if (recipe && set(5, recipe)) stats.recipes++;
    }
    if (title === "采集与材料" && label === "果树树枝") {
      if (!iconRow?.iconUrl) set(0, `[原卡仅有文字占位](${fruitBranchCard})`);
      if (missingField(fields[5].trim())) set(5, "公开条目未收录制作配方");
      if (missingField(fields[6].trim())) set(6, "公开条目未注明采集或掉落条件");
    }
    return `|${fields.join("|")}|`;
  });
  if (title === "菜肴与烹饪") {
    const additional = rows.filter(({ id }) => !seen.has(id));
    const newline = updated.includes("\r\n") ? "\r\n" : "\n";
    for (const row of additional) {
      const fields = [
        image(row), cell(row.name), "未提供", cell(`${row.category} / ${row.quality} 级`),
        [row.cookwareRequired, row.difficulty, row.staminaRecover != null && `恢复 ${row.staminaRecover} 力气`, row.effect].filter(Boolean).map(cell).join("；"),
        recipeMaterials(row) || "杏鲍菇手册未列食材", cell(row.acquireMethod),
      ];
      updated = `${updated.trimEnd()}${newline}| ${fields.join(" | ")} |${newline}`;
      stats.added++;
    }
    updated = updated.replace(/^条目数：\d+/m, `条目数：${entryCount + additional.length}`);
    if (!updated.includes(recipeNote)) {
      if (!updated.includes(note)) updated = updated.replace(/^(> 数据源：[^\r\n]*)/m, `$1${newline}${note}`);
      updated = updated.replace(note, `${note}${newline}${recipeNote}`);
    }
  }
  if (updated === original) continue;
  if (!updated.includes(note)) updated = updated.replace(/^(> 数据源：[^\r\n]*)/m, `$1\n${note}`);
  plans.push({ title, path, updated, stats });
}
for (const { title, path, updated, stats } of plans) {
  await writeFile(path, updated);
  console.log(title, stats);
}
console.log(`Creatures: ${sources.creature.length}; recipe details: ${sources.recipe.length}`);
await linkCatalogMaterials(output);
