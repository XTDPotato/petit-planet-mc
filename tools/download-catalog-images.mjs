import { mkdir, readFile, readdir, writeFile } from "node:fs/promises";
import { basename, dirname, join, resolve } from "node:path";
import { setTimeout as delay } from "node:timers/promises";
import { fileURLToPath } from "node:url";

const sources = new Map([
  ["www.bugubook.cn", "bugubook"],
  ["xbgd.pid.im", "star-notes"],
  ["patchwiki.biligame.com", "bwiki"],
]);
const defaultCatalog = fileURLToPath(new URL("../\u7269\u54c1\u56fe\u9274/", import.meta.url));
const catalog = resolve(process.argv[2] ?? defaultCatalog);
const imageDir = "images";
const manifestFile = join(catalog, imageDir, "index.json");
const catalogFiles = (await readdir(catalog, { withFileTypes: true }))
  .filter((entry) => entry.isFile() && entry.name.endsWith(".md"))
  .map((entry) => ({ file: join(catalog, entry.name), prefix: `${imageDir}/` }));
if (!process.argv[2]) {
  for (const name of [
    "12-\u8d76\u6d77\u52a8\u4f5c\u673a\u5236.md",
    "13-\u5de5\u5177\u64cd\u4f5c\u4e0e\u83b7\u53d6.md",
    "14-\u6b63\u76f4\u7231\u6d01\u87f9.md",
  ]) {
    catalogFiles.push({ file: join(dirname(catalog), name), prefix: `../${basename(catalog)}/${imageDir}/` });
  }
}

function walkImages(text, visit) {
  return text.replace(/<img\b[^>\r\n]*>|!\[[^\]\r\n]*\]\([^)\r\n]+\)/gi, (tag) => {
    const src = tag.match(/(\bsrc\s*=\s*")([^"]+)(")/i);
    if (src) {
      const label = tag.match(/\balt\s*=\s*"([^"]*)"/i)?.[1] ?? "";
      return tag.replace(src[0], () => `${src[1]}${visit(src[2], label)}${src[3]}`);
    }
    return tag.replace(/^(!\[([^\]]*)\]\()(\S+?)(\s+"[^"]*")?\)$/, (_, start, label, src, title) =>
      `${start}${visit(src, label)}${title ?? ""})`);
  });
}

function pathFor(url) {
  if (url.protocol !== "https:" || !sources.has(url.hostname) || url.search || url.hash) {
    throw new Error(`Unexpected image URL: ${url.href}`);
  }
  const pathname = url.pathname.slice(1);
  if (!/^(?:[A-Za-z0-9_.%~-]+\/)*[A-Za-z0-9_.%~-]+\.(?:png|webp)$/i.test(pathname)) {
    throw new Error(`Unexpected image path: ${url.href}`);
  }
  return `${sources.get(url.hostname)}/${pathname}`;
}

function localPath(path) {
  return join(catalog, imageDir, ...path.split("/").map((segment) => {
    const decoded = decodeURIComponent(segment);
    if (decoded === "." || decoded === ".." || /[<>:"/\\|?*\x00-\x1f]/.test(decoded)) {
      throw new Error(`Invalid image filename: ${decoded}`);
    }
    return decoded;
  }));
}

function isImage(data, path) {
  if (path.endsWith(".webp")) {
    return data.length >= 20 && data.toString("ascii", 0, 4) === "RIFF" &&
      data.toString("ascii", 8, 12) === "WEBP" && data.readUInt32LE(4) + 8 === data.length;
  }
  return data.length >= 45 && data.subarray(0, 8).toString("hex") === "89504e470d0a1a0a" &&
    data.toString("ascii", 12, 16) === "IHDR" && data.subarray(-8, -4).toString("ascii") === "IEND";
}

const previous = new Map();
try {
  for (const entry of JSON.parse(await readFile(manifestFile, "utf8")).images) {
    previous.set(entry.path, entry.url);
  }
} catch (error) {
  if (error.code !== "ENOENT") throw error;
}

const records = new Map();
const docs = await Promise.all(catalogFiles.map(async (doc) => ({ ...doc, text: await readFile(doc.file, "utf8") })));
for (const { text, prefix } of docs) {
  walkImages(text, (src, label) => {
    const knownUrl = src.startsWith(prefix) ? previous.get(src.slice(prefix.length)) : undefined;
    if (!knownUrl && !/^https:\/\//i.test(src)) return src;
    const url = new URL(knownUrl ?? src);
    const path = pathFor(url);
    const record = records.get(path) ?? { path, url: url.href, names: new Set(), ready: false };
    if (label) record.names.add(label);
    records.set(path, record);
    return src;
  });
}

let downloaded = 0;
let reused = 0;
const failures = [];
async function saveImage(record) {
  const target = localPath(record.path);
  let existing;
  try {
    existing = await readFile(target);
  } catch (error) {
    if (error.code !== "ENOENT") throw error;
  }
  if (existing && isImage(existing, record.path)) {
    reused++;
    record.ready = true;
    return;
  }
  let lastError;
  for (let attempt = 0; attempt < 3; attempt++) {
    try {
      const response = await fetch(record.url, { signal: AbortSignal.timeout(20000) });
      if (!response.ok) {
        await response.body?.cancel();
        if (response.status === 404 || response.status === 410) {
          failures.push({ url: record.url, error: `HTTP ${response.status}` });
          return;
        }
        throw new Error(`HTTP ${response.status}`);
      }
      const data = Buffer.from(await response.arrayBuffer());
      if (!isImage(data, record.path)) throw new Error("Invalid or incomplete image");
      await mkdir(dirname(target), { recursive: true });
      await writeFile(target, data);
      downloaded++;
      record.ready = true;
      return;
    } catch (error) {
      lastError = error;
      if (attempt < 2) await delay(1000 * 2 ** attempt);
    }
  }
  failures.push({ url: record.url, error: lastError.message });
}

console.log(`Checking ${records.size} image URLs in ${docs.length} Markdown files`);
for (const source of sources.values()) {
  const queue = [...records.values()].filter(({ path }) => path.startsWith(`${source}/`));
  let next = 0;
  await Promise.all(Array.from({ length: Math.min(8, queue.length) }, async () => {
    while (next < queue.length) {
      await saveImage(queue[next++]);
      const done = downloaded + reused + failures.length;
      if (done % 250 === 0) console.log(`${done}/${records.size} images checked`);
    }
  }));
}

const entries = [...records.values()].filter(({ ready, path }) => ready || previous.has(path))
  .map(({ path, url, names }) => ({ path, url, names: [...names].sort() }))
  .sort((a, b) => a.path.localeCompare(b.path));
// Write the source index before changing references so a rerun can resolve local URLs.
await mkdir(dirname(manifestFile), { recursive: true });
await writeFile(manifestFile, `${JSON.stringify({ images: entries, failures }, null, 2)}\n`);

let references = 0;
for (const { file, text, prefix } of docs) {
  const updated = walkImages(text, (src) => {
    const original = src.startsWith(prefix) ? previous.get(src.slice(prefix.length)) : undefined;
    if (!original && !/^https:\/\//i.test(src)) return src;
    const record = records.get(pathFor(new URL(original ?? src)));
    if (!record.ready) return original ?? src;
    references++;
    return `${prefix}${record.path}`;
  });
  if (text !== updated) await writeFile(file, updated);
}
console.log(`Images: ${downloaded} downloaded, ${reused} reused, ${failures.length} failed. Local references: ${references}.`);
if (failures.length) {
  for (const failure of failures) console.error(`${failure.error}: ${failure.url}`);
  process.exitCode = 1;
}
