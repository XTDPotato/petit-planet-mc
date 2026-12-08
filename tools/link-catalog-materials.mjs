import { readFile, writeFile } from "node:fs/promises";
import { join } from "node:path";
import { fileURLToPath, pathToFileURL } from "node:url";

const star = "https://xbgd.pid.im";
const bugu = "https://www.bugubook.cn";
const indexFile = "材料索引.md";
const recipeFiles = ["家具与装饰", "创想卡", "菜肴与烹饪", "礼包"];
const paths = {
  materials: "/gathering/",
  crops: "/gardening/crops/",
  flowers: "/gardening/flowers/",
  furniture: "/furniture/page/all/",
  design: "/design-cards/",
  outfit: "/appearance/page/all/",
  creature: "/creatures/",
  recipes: "/cooking/",
  gifts: "/gift-boxes/",
  blueprints: "/building-blueprints/",
  decorations: "/planet-decorations/",
  actions: "/actions/",
};

const unescape = (text) => text.replace(/&(?:amp|quot|apos|#39|nbsp);/g, (entity) => ({
  "&amp;": "&", "&quot;": '"', "&apos;": "'", "&#39;": "'", "&nbsp;": " ",
})[entity]);
const attr = (tag, key) => unescape(tag?.match(new RegExp(`\\s${key}="([^"]*)"`))?.[1] ?? "");
const escape = (text) => text.replaceAll("&", "&amp;").replaceAll('"', "&quot;").replaceAll("<", "&lt;");
const md = (text) => text.replaceAll("|", "&#124;").replaceAll("[", "&#91;").replaceAll("]", "&#93;");
const url = (path, origin) => new URL(path, origin).href.replaceAll("(", "%28").replaceAll(")", "%29");
const normalize = (name) => name.normalize("NFKC").trim();
const anchorId = (prefix, key) => `${prefix}-${Buffer.from(key).toString("hex")}`;
const materialPattern = /([^+、；<]+?)(\s*×\d+)/g;
const linkedIconPattern = /\[(?:<img[^>]+>\s*)?([^\]]+)\]\([^)\r\n]+\)<!--材料-->/g;
const aliases = new Map([
  ["水果", "水果类"], ["蔬菜", "蔬菜类"], ["谷物", "谷物类"], ["鱼", "鱼类"],
  ["鲜虾", "虾类"], ["螃蟹", "蟹类"], ["素菜", "素食"],
]);
// Match both the label and the source because some catalog entries share icons.
const verifiedHighResIcons = new Map([
  ["拾穗黄昏秋千", { original: "55885.png", path: "/img/furniture/725.webp" }],
  ["奇异小麦", { original: "84298.png", path: "/img/plant/3.webp" }],
  ["杉木", { original: "55575.png", path: "/img/mineral/5.webp" }],
]);

async function get(resource) {
  const response = await fetch(resource, { signal: AbortSignal.timeout(20000) });
  if (!response.ok) throw new Error(`${response.status} ${resource}`);
  return response;
}

async function collectCards(kind, path) {
  const html = await (await get(`${star}${path}`)).text();
  const entries = [];
  const pills = [];
  for (const [, tag, body] of html.matchAll(/(<article\b[^>]*>)([\s\S]*?)<\/article>/g)) {
    const name = attr(tag, "data-name");
    if (!name || !attr(tag, "class").split(" ").includes("wiki-card")) continue;
    const id = attr(tag, "id");
    const recipePath = kind === "recipes" ? body.match(/href="(\/cooking\/\d+\/)"/)?.[1] : "";
    const href = url(recipePath || `${path}${id ? `#${encodeURIComponent(id)}` : ""}`, star);
    const thumb = /<span\b[^>]*\bclass="[^"]*\bthumb-box\b[^"]*"[^>]*>\s*(<img\b[^>]*>)/.exec(body)?.[1];
    const icon = attr(thumb, "src");
    entries.push({
      name: kind === "crops" ? name.split(/\s+/)[0] : name,
      icon: icon ? url(icon, star) : "",
      href,
      kind,
    });
    if (kind !== "furniture" && kind !== "gifts") continue;
    for (const [, , pill] of body.matchAll(/<(span|li)\b[^>]*\bclass="mat-pill(?: [^"]*)?"[^>]*>([\s\S]*?)<\/\1>/g)) {
      const label = unescape(pill.replace(/<[^>]+>/g, "")).match(/^\s*(.+?)\s*×\d+\s*$/)?.[1];
      const src = attr(pill.match(/<img\b[^>]*>/)?.[0], "src");
      if (label) pills.push({ name: label, icon: src ? url(src, star) : "", href, usedBy: name });
    }
  }
  if (!entries.length) throw new Error(`No catalog cards at ${path}`);
  return { entries, pills };
}

async function collectBugubook(category) {
  const fetchPage = async (page) => {
    const response = await get(`${bugu}/api/game/${category}?page=${page}&pageSize=100`);
    return (await response.json()).data;
  };
  const first = await fetchPage(1);
  const rest = await Promise.all(Array.from({ length: Math.ceil(first.total / 100) - 1 },
    (_, i) => fetchPage(i + 2)));
  return [first, ...rest].flatMap(({ list }) => list.map((row) => ({
    name: row.name,
    icon: row.iconUrl ? url(row.iconUrl, bugu) : "",
    href: `${bugu}/api/game/${category}/${row.id}`,
  })));
}

function byName(entries) {
  const index = new Map();
  for (const entry of entries) {
    const key = normalize(entry.name);
    if (!index.has(key)) index.set(key, []);
    index.get(key).push(entry);
  }
  return index;
}

function exactEntry(index, name, preferredIcon) {
  const entries = index.get(normalize(name)) ?? [];
  const withIcon = entries.filter((entry) => entry.icon);
  if (preferredIcon) {
    const match = withIcon.find((entry) => entry.icon === preferredIcon);
    if (match) return match;
  }
  if (withIcon.length === 1) return withIcon[0];
  if (withIcon.length > 1 && withIcon.every((entry) => entry.icon === withIcon[0].icon)) return withIcon[0];
  return entries.length === 1 ? entries[0] : null;
}

function insideMaterials(value, callback) {
  return value.split("<br>").map((line) => {
    if (line.startsWith("制作 ")) return line;
    const boundary = line.search(/；品质条件：|；手册标记| · \[/);
    const end = boundary < 0 ? line.length : boundary;
    return line.slice(0, end).replace(materialPattern, (match, raw, quantity) => {
      const prefix = raw.match(/^\s*(?:星布谷星笺另录 )?/)?.[0] ?? "";
      const label = raw.slice(prefix.length).trim();
      return `${prefix}${callback(label)}${quantity.startsWith(" ") ? quantity : ` ${quantity}`}`;
    }) + line.slice(end);
  }).join("<br>");
}

function forOptions(label, callback) {
  const alternative = label.match(/^（(.+)任选）$/);
  if (alternative) return `（${alternative[1].split(/\s*\/\s*/).map(callback).join(" / ")}任选）`;
  return label.includes(" / ") ? label.split(" / ").map(callback).join(" / ") : callback(label);
}

function renderLink(name, entry, marker = "<!--材料-->") {
  const highRes = verifiedHighResIcons.get(normalize(name));
  const icon = highRes && entry.icon === `${star}/assets/standalone/${highRes.original}`
    ? url(highRes.path, bugu)
    : entry.icon;
  const image = icon ? `<img src="${icon}" width="24" height="24" alt="${escape(name)}"> ` : "";
  return `[${image}${md(name)}](${entry.href})${marker}`;
}

function rows(text, callback) {
  return text.replace(/^\|[^\r\n]+\|$/gm, (line) => {
    const fields = line.slice(1, -1).split("|");
    if (fields.length !== 7 || !fields[0].trim().startsWith("<img")) return line;
    const before = fields[5].trim();
    const after = callback(before, fields[1].trim(), attr(fields[0], "src"));
    if (before === after) return line;
    fields[5] = ` ${after} `;
    return `|${fields.join("|")}|`;
  });
}

export async function linkCatalogMaterials(output) {
  const documents = new Map(await Promise.all(recipeFiles.map(async (name) =>
    [name, await readFile(join(output, `${name}.md`), "utf8")])));
  const [catalogs, supplemental] = await Promise.all([
    Promise.all(Object.entries(paths).map(([kind, path]) => collectCards(kind, path))),
    Promise.all(["creature", "plant", "mineral", "outfit"].map(collectBugubook)),
  ]);
  const entries = byName(catalogs.flatMap((catalog) => catalog.entries));
  const pills = byName(catalogs.flatMap((catalog) => catalog.pills));
  const supplement = byName(supplemental.flat());

  const ingredients = new Set();
  rows(documents.get("菜肴与烹饪").replace(linkedIconPattern, "$1"), (value) =>
    insideMaterials(value, (label) => forOptions(label, (name) => {
      const base = name.replace(/^(?:白色|蓝色|紫色|金色)(?=.+)/, "");
      ingredients.add(aliases.get(base) ?? base);
      return name;
    })));
  const ingredientData = new Map();
  const all = [...ingredients];
  for (let i = 0; i < all.length; i += 8) {
    await Promise.all(all.slice(i, i + 8).map(async (name) => {
      const query = new URLSearchParams({ name, page: "1", pageSize: "100", expandAll: "true" });
      const href = `${bugu}/api/game/ingredient/members?${query}`;
      const response = await fetch(href, { signal: AbortSignal.timeout(15000) });
      if (response.status === 404) return;
      if (!response.ok) throw new Error(`${response.status} ${href}`);
      const { data } = await response.json();
      if (Array.isArray(data?.groups)) ingredientData.set(name, { ...data, href });
    }));
  }

  const groups = new Map();
  const unresolved = new Map();
  let references = 0;
  let icons = 0;
  function getReference(name, title, context) {
    const key = normalize(name);
    const sourcePills = pills.get(key) ?? [];
    const iconsFound = [...new Set(sourcePills.map((pill) => pill.icon).filter(Boolean))];
    const pillIcon = iconsFound.length === 1 ? iconsFound[0] : "";
    const exact = exactEntry(entries, key, pillIcon) ?? exactEntry(supplement, key);
    if (title === "菜肴与烹饪") {
      const quality = key.match(/^(白色|蓝色|紫色|金色)(.+)$/);
      const raw = key.match(/^(?:白色|蓝色|紫色|金色)(.+)$/)?.[1] ?? key;
      const data = ingredientData.get(aliases.get(raw) ?? raw);
      const allMembers = data?.groups.flatMap(({ members }) => members) ?? [];
      const members = quality ? allMembers.filter(({ qualityLabel }) => qualityLabel === quality[1]) : allMembers;
      if (members.length > 1 || (members.length && data.tagType !== "ITEM")) {
        const id = anchorId("ingredient", key);
        const representative = members.find((member) => member.name === raw && member.iconUrl) ??
          members.find((member) => member.iconUrl);
        const icon = representative ? url(representative.iconUrl, bugu) : "";
        groups.set(key, { id, name, members, data });
        return { href: `${indexFile}#${id}`, icon };
      }
      if (!exact?.icon && members.length === 1) return memberEntry(members[0]);
    }
    if (exact?.icon) return exact;
    if (exact && pillIcon) return { ...exact, icon: pillIcon };
    const flower = entries.get(`${key}株`)?.find((entry) => entry.kind === "flowers");
    if (flower && pillIcon) return { href: flower.href, icon: pillIcon };
    if (key.startsWith("菜谱:") && pillIcon) {
      const recipe = entries.get(key.slice(3))?.find((entry) => entry.kind === "recipes");
      if (recipe) return { href: recipe.href, icon: pillIcon };
    }

    const id = anchorId("material", key);
    if (!unresolved.has(key)) unresolved.set(key, { id, name, exact, sourcePills, context: new Set(), icon: pillIcon });
    unresolved.get(key).context.add(context);
    return { href: `${indexFile}#${id}`, icon: pillIcon };
  }

  function memberEntry(member) {
    const icon = member.iconUrl ? url(member.iconUrl, bugu) : "";
    const exact = exactEntry(entries, member.name) ?? exactEntry(entries, `${member.name}株`);
    return {
      icon: icon || exact?.icon || "",
      href: exact?.href || `${bugu}/api/game/${member.itemTable}/${member.itemId}`,
    };
  }

  for (const [title, text] of documents) {
    const updated = rows(text, (stored, context, productIcon) => {
      let value = stored.replace(linkedIconPattern, "$1");
      value = insideMaterials(value, (label) => forOptions(label, (name) => {
        const entry = getReference(name, title, context);
        references++;
        if (entry.icon) icons++;
        return renderLink(name, entry);
      }));
      if (title === "创想卡") {
        value = value.replace(/^制作 \[(?:<img[^>]+>\s*)?([^\]]+)\]\(([^)]+)\)/, (whole, name, href) => {
          const entry = entries.get(normalize(name))?.find((entry) => entry.href === href);
          return `制作 ${renderLink(name, { href, icon: entry?.icon || productIcon }, "")}`;
        });
      }
      return value;
    });
    if (text !== updated) await writeFile(join(output, `${title}.md`), updated);
  }

  const index = [
    "# 配方材料索引",
    "",
    "可替代食材旁的小图标显示该组的一个示例。选材范围和品质条件以对应料理的配方为准。",
    "",
    "## 料理食材组",
    "",
  ];
  for (const { id, name, members, data } of groups.values()) {
    index.push(`<a id="${id}"></a>`, `### ${name}`, "",
      members.map((member) => renderLink(member.name, memberEntry(member), "")).join("、"),
      "", `[杏鲍菇手册候选记录](${data.href})`, "");
  }
  if (unresolved.size) index.push("## 待核实的材料条目", "");
  for (const { id, name, exact, sourcePills, context, icon } of unresolved.values()) {
    const sources = [...new Map(sourcePills.map((pill) => [pill.href, pill])).values()];
    index.push(`<a id="${id}"></a>`, `### ${name}`, "");
    if (icon) index.push(`<img src="${icon}" width="32" alt="${escape(name)}">`, "");
    index.push(`图标${icon ? "取自原卡材料栏" : "待核实"}。${exact ? ` [同名条目](${exact.href})` : " 独立图鉴条目待核实。"}`,
      "", sources.length ? sources.map(({ usedBy, href }) => `[${md(usedBy)}](${href})`).join("、") :
        `使用此材料的条目有 ${[...context].join("、")}。`, "");
  }
  await writeFile(join(output, indexFile), index.join("\n"));
  console.log(`Material links: ${references}, with images: ${icons}, ingredient groups: ${groups.size}, unresolved entries: ${unresolved.size}`);
}

if (process.argv[1] && import.meta.url === pathToFileURL(process.argv[1]).href) {
  const output = process.argv[2] ?? fileURLToPath(new URL("../物品图鉴/", import.meta.url));
  await linkCatalogMaterials(output);
}
