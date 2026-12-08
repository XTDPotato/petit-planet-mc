import { readFile, writeFile } from "node:fs/promises";
import { join } from "node:path";
import { fileURLToPath } from "node:url";
import { linkCatalogMaterials } from "./link-catalog-materials.mjs";

const site = "https://xbgd.pid.im";
const output = process.argv[2] ?? fileURLToPath(new URL("../物品图鉴/", import.meta.url));
const paths = {
  "家具与装饰": "/furniture/page/all/",
  "创想卡": "/design-cards/",
  "建筑图纸": "/building-blueprints/",
  "路面与印花": "/ground-designs/",
  "星球装饰": "/planet-decorations/",
  "礼包": "/gift-boxes/",
  "商店商品": "/shop/",
  "街市商品": "/bazaar-shop/",
  "动作": "/actions/",
  "服饰与工具外观": "/appearance/page/all/",
  "作物": "/gardening/crops/",
  "花卉": "/gardening/flowers/",
  "采集与材料": "/gathering/",
};

const entities = { amp: "&", quot: '"', apos: "'", lt: "<", gt: ">", nbsp: " " };
const decode = (text) => text.replace(/&(#x[\da-f]+|#\d+|\w+);/gi, (entity, key) => {
  if (key.startsWith("#")) return String.fromCodePoint(Number(key.replace(/^#x/i, "0x").replace(/^#/, "")));
  return entities[key] ?? entity;
});
const plain = (html = "") => decode(html.replace(/<[^>]+>/g, "")).replace(/\s+/g, " ").trim();
const cell = (text) => text.replaceAll("|", "&#124;");
const attr = (tag, field) => decode(tag?.match(new RegExp(`(?:^|\\s)${field}="([^"]*)"`))?.[1] ?? "");
const named = (markup, element, token) => markup.match(new RegExp(
  `<(${element})\\b[^>]*\\bclass="(?:[^"]* )?${token}(?: [^"]*)?"[^>]*>[\\s\\S]*?<\\/\\1>`,
))?.[0];
const unknown = (value) => !value || /^(?:来源[：:]?\s*未提供|获取方式待确认|未找到|暂无|待补录)/.test(value);
const noIcon = (value) => /^(?:来源未提供图标|无可用图标|\[原卡仅有文字占位\])/.test(value);
const link = (label, url) => `[${label}](${url})`;

async function readCards(path) {
  const response = await fetch(`${site}${path}`, { signal: AbortSignal.timeout(20000) });
  if (!response.ok) throw new Error(`${path}: HTTP ${response.status}`);
  const html = await response.text();
  const cards = [...html.matchAll(/(<article\b[^>]*>)([\s\S]*?)<\/article>/g)].flatMap(([, tag, body]) => {
    const name = attr(tag, "data-name");
    if (!name || !attr(tag, "class").split(" ").includes("wiki-card")) return [];
    const id = attr(tag, "id");
    const sourceTag = named(body, "(?:a|span)", "catalog-source-tag");
    const sourcePath = attr(sourceTag?.split(">")[0], "href");
    const titleTag = named(body, "a", "card-heading")?.split(">")[0];
    const thumb = body.match(/<span\b[^>]*\bclass="[^"]*\bthumb-box\b[^"]*"[^>]*>\s*(<img\b[^>]*>)/)?.[1];
    const priceTag = named(body, "span", "bazaar-price");
    const currency = attr(priceTag?.match(/<img\b[^>]*>/)?.[0], "alt");
    const materials = [...body.matchAll(/<(span|li)\b[^>]*\bclass="mat-pill(?: [^"]*)?"[^>]*>([\s\S]*?)<\/\1>/g)]
      .map(([, , content]) => plain(content));
    const hasRewards = /\bclass="catalog-rewards"/.test(body);
    return [{
      id,
      itemId: attr(tag, "data-id"),
      name,
      english: attr(tag, "data-en"),
      url: new URL(`${path}${id ? `#${encodeURIComponent(id)}` : ""}`, site).href,
      icon: attr(thumb, "src"),
      source: plain(sourceTag || named(body, "p", "card-source-line") || attr(tag, "data-source")),
      sourceUrl: sourcePath ? new URL(sourcePath, site).href : "",
      description: plain(named(body, "p", "catalog-description")),
      related: attr(titleTag, "href"),
      shelves: attr(tag, "data-shelf"),
      shopPrice: attr(tag, "data-price"),
      bazaarPrice: [plain(priceTag), currency].filter(Boolean).join(" "),
      rewards: hasRewards ? materials : [],
      materials: attr(tag, "data-craftable") === "true" ? materials : [],
      mutation: attr(tag, "data-mutation"),
    }];
  });
  if (!cards.length) throw new Error(`No named catalog cards at ${path}`);
  return cards;
}

const sourceEntries = await Promise.all(Object.entries(paths).map(async ([title, path]) => [title, await readCards(path)]));
const furnitureById = new Map(sourceEntries[0][1].map((card) => [card.itemId, card]));
const imageTag = (card) => `<img src="${new URL(card.icon, site).href}" width="48" alt="${card.name.replaceAll("&", "&amp;").replaceAll('"', "&quot;").replaceAll("<", "&lt;")}">`;
const updates = [];
const gaps = [];
const notes = {
  "创想卡": "关联制作栏为该创想卡对应物品的制作材料。获取栏记录原卡的来源标注。",
  "礼包": "开盒内容栏记录图鉴列出的可能内容及数量。具体抽取规则按公开图鉴所载。",
  "街市商品": "兑换价格和货币取自商品原卡。",
  "商店商品": "货架和价格是当前公开图鉴的记录。",
};

for (const [title, cards] of sourceEntries) {
  const file = join(output, `${title}.md`);
  const original = await readFile(file, "utf8");
  const names = Object.groupBy(cards, (card) => card.name);
  const totals = { matched: 0, source: 0, contents: 0, details: 0, icons: 0 };
  let updated = original.replace(/^\|[^\r\n]+\|$/gm, (line) => {
    const fields = line.slice(1, -1).split("|");
    if (fields.length !== 7) return line;
    const [icon, name, english, , description, recipe, acquisition] = fields.map((value) => value.trim());
    if (!icon.startsWith("<img") && !noIcon(icon)) return line;
    const matches = names[name] ?? [];
    const exact = matches.filter((card) => card.english && card.english === english);
    const shopMatch = title === "商店商品" && matches.filter((card) =>
      card.shelves && card.shopPrice && description.startsWith(`${card.shelves} ${card.shopPrice} 碎钱`));
    const candidates = shopMatch?.length === 1 ? shopMatch : exact.length ? exact : matches;
    const card = candidates.length === 1 ? candidates[0] : null;
    const set = (field, value, stat) => {
      if (!value || fields[field].trim() === value) return;
      fields[field] = ` ${cell(value)} `;
      totals[stat]++;
    };
    if (card) {
      totals.matched++;
      if (noIcon(icon) && card.icon) set(0, imageTag(card), "icons");
      const originalCard = link("原卡", card.url);
      if (card.source && !unknown(card.source) && unknown(acquisition) &&
          !(title === "创想卡" && card.source === "手工图桌制作")) {
        set(6, card.sourceUrl ? link(card.source, card.sourceUrl) : `${card.source} · ${originalCard}`, "source");
      }
      if (card.materials.length && unknown(recipe)) {
        set(5, `${card.materials.join(" + ")} · ${originalCard}`, "contents");
      }
      if (card.description && /未找到独立/.test(description)) {
        const villager = title === "建筑图纸" && card.description.match(/描绘了(.+?)喜欢的家/)?.[1];
        const detail = villager ? `图纸对应友邻 ${villager} · ${originalCard}` : link("原卡说明", card.url);
        set(4, `${description.split("；未找到独立")[0]}<br>${detail}`, "details");
      }
      if (title === "创想卡" && card.related) {
        const target = furnitureById.get(new URL(card.related, site).searchParams.get("q"));
        if (target) {
          const product = link(target.name, target.url);
          const parts = [`制作 ${product}`];
          if (target.materials.length) parts.push(target.materials.join(" + "));
          set(5, parts.join("<br>"), "contents");
        }
      }
      if (title === "礼包" && card.rewards.length) {
        set(5, `${card.rewards.join("、")} · ${originalCard}`, "contents");
      }
      if (title === "商店商品" && card.shopPrice && unknown(acquisition)) {
        const shelf = card.shelves ? `${card.shelves}货架，` : "";
        set(6, `格连商店${shelf}${card.shopPrice} 碎钱购买 · ${originalCard}`, "source");
      }
      if (title === "街市商品" && card.bazaarPrice && unknown(acquisition)) {
        set(6, `街市商店兑换，${card.bazaarPrice} · ${originalCard}`, "source");
      }
      if (title === "动作" && card.sourceUrl && /街市商店兑换/.test(acquisition)) {
        set(6, link("街市商店兑换", card.sourceUrl), "source");
      }
      if (title === "作物" && card.mutation && !description.includes("图鉴变异色")) {
        set(4, `${description}<br>图鉴变异色 ${card.mutation} · ${originalCard}`, "details");
      }
    }
    if (noIcon(fields[0].trim())) {
      const status = candidates.length && candidates.every(({ icon }) => !icon) ? "原卡未列图" : "缺少可核对的图标";
      gaps.push({ title, name, english, candidates, status });
    }
    return `|${fields.join("|")}|`;
  });
  if (title === "创想卡") updated = updated.replace(/(^\|.*?)(配方 \/ 材料)(\s*\|.*$)/m, "$1关联制作$3");
  if (title === "礼包") updated = updated.replace(/(^\|.*?)(配方 \/ 材料)(\s*\|.*$)/m, "$1开盒内容$3");
  if (notes[title] && !updated.includes(notes[title])) {
    updated = updated.replace(/^(> 数据源：[^\r\n]+)/m, `$1\n> ${notes[title]}`);
  }
  updates.push({ title, file, original, updated, totals });
}

const byTitle = Object.groupBy(gaps, (gap) => gap.title);
const gapLines = [
  "# 待核实图标",
  "",
  "按图鉴行计数。同一中文名的不同记录可能对应多个原卡。",
  "",
  `共 ${gaps.length} 行。`,
  "",
];
for (const [title, rows] of Object.entries(byTitle)) {
  gapLines.push(`## ${title}（${rows.length} 行）`, "", "| 名称 | 英文名 | 图标状态 | 原图鉴 |", "|---|---|---|---|");
  for (const { name, english, status, candidates } of rows) {
    const refs = candidates.map((card) => link(card.id || "原卡", card.url)).join("、");
    gapLines.push(`| ${cell(name)} | ${cell(english)} | ${status} | ${refs || link("分类页", `${site}${paths[title]}`)} |`);
  }
  gapLines.push("");
}
for (const { title, file, original, updated, totals } of updates) {
  if (updated !== original) await writeFile(file, updated);
  console.log(title, totals);
}
await writeFile(join(output, "待核实图标.md"), gapLines.join("\n"));
await linkCatalogMaterials(output);
