/**
 * pet-memory v2 —— 纯 ESM 记忆核心（与 dsh 运行时解耦）
 *
 * 本文件不 import 任何 @deepseek-ai/* 或 dsh 运行时模块，只依赖 node: 内置模块，
 * 可在无 dsh 宿主的纯 Node 环境下加载与测试。dsh 壳层（lib/index.js）通过
 * createMemoryStore() 拿到一组方法，再把它们挂到 dsh 工具与 pre-step 钩子上。
 *
 * 寿命模型（与基线保持一致）：
 *   每条记忆有一个"还能活多少分钟"的分数，档位只改变漏电速度：
 *     daily 1 分 = 1 分钟 / long 1 分 = 30 分钟 / forever 不掉分
 *   被 memory_search 想起来的条目会续命（初始 ×20%，单次封顶 30%，保底 120 分，6 小时冷却）。
 *   分数掉光先进 archive 档案（不直接删），可用 memory_recall 捞回。
 *   重要度够高自动升档（-> long -> forever），升了不回退。
 *
 * 存储：${DSH_HOME}/memory/memories.json，原子写入（写临时文件再 rename）。
 */

import fs from "node:fs";
import path from "node:path";
import crypto from "node:crypto";
import os from "node:os";

const MINUTE = 60 * 1000;

// ——— 数值（越界会被夹住，不会把记忆弄坏）———
const BASE = {
  tiers: {
    daily: { rate: 1, recallCapPct: 0.5 },
    long: { rate: 1 / 30, recallCapPct: 1.0 },
    forever: { rate: 0, recallCapPct: 0 }
  },
  initialByImportance: { 1: 360, 2: 1440, 3: 4320, 4: 14400, 5: Infinity },
  kindFactor: { fact: 1, preference: 2, episode: 0.6 },
  caps: { maxScore: 2628000, initialCap: 50000 },
  promote: { longPeak: 12000, longImportance: 4, foreverImportance: 5 },
  recall: { basePct: 0.2, singleCapPct: 0.3, floor: 120, cooldownMs: 6 * 60 * MINUTE, preferenceBoost: 1.25 }
};

const ARCHIVE_MAX = 300;

const KIND_LABEL = { fact: "事实", preference: "偏好", episode: "事件" };

const clampNum = (v, min, max) => {
  const n = Number(v);
  if (!Number.isFinite(n)) return null;
  return Math.min(max, Math.max(min, n));
};

const now = () => Date.now();
const normalize = (t) => String(t || "").replace(/\s+/g, " ").trim().toLowerCase();

/** 解析数据目录：显式 dataDir 覆盖 > DSH_HOME/memory > os.homedir()/.dsh/memory */
export function resolveDataDir(options) {
  const raw = (options && options.dataDir) || (options && options.dir) || "";
  if (raw.trim()) return raw.trim();
  const home = process.env.DSH_HOME || path.join(process.env.HOME || os.homedir() || "/root", ".dsh");
  return path.join(home, "memory");
}

/** 中英混排分词：英文按词，中文按二元组 */
export function tokens(text) {
  const s = normalize(text);
  const out = new Set();
  for (const w of s.match(/[a-z0-9_]+/g) || []) if (w.length > 1) out.add(w);
  const cjk = s.replace(/[^\u4e00-\u9fa5]/g, " ");
  for (const chunk of cjk.split(/\s+/)) {
    for (let i = 0; i + 1 < chunk.length; i++) out.add(chunk.slice(i, i + 2));
  }
  return out;
}

// 转述识别：粘贴别人的话不该被抬成"用户自己的高价值发言"
const QUOTE_MARKERS = ["复制", "转发", "他说", "她说", "以下是", "原文", "贴一段", "贴过来", "引用"];
const isQuoted = (text) => QUOTE_MARKERS.some((w) => String(text || "").includes(w));

// 类型推断
const PREF_WORDS = ["喜欢", "不喜欢", "讨厌", "偏好", "希望", "不要", "别用", "习惯", "更愿意", "要求", "以后都"];
const EPISODE_WORDS = ["那次", "上次", "当时", "后来", "之前", "结果", "最后", "试过", "踩坑", "翻车"];
const hitsWord = (s, words) => words.some((w) => String(s || "").includes(w));
export function guessKind(text) {
  if (hitsWord(text, PREF_WORDS)) return "preference";
  if (hitsWord(text, EPISODE_WORDS)) return "episode";
  return "fact";
}

// ——— 存储 ———
const emptyStore = () => ({ version: 2, entries: [], archive: [] });

/** 迁移 v1（无分数）到 v2：旧条目按重要度给初始寿命，数据一条不丢 */
export function migrate(parsed) {
  const store = emptyStore();
  const list = Array.isArray(parsed && parsed.entries) ? parsed.entries : [];
  for (const raw of list) {
    if (!raw || typeof raw.content !== "string") continue;
    if (typeof raw.score === "number" || raw.tier === "forever") {
      store.entries.push(raw);
      continue;
    }
    const imp = Math.round(clampNum(raw.importance ?? 2, 1, 5) || 2);
    const kind = raw.kind || guessKind(raw.content);
    const forever = imp >= BASE.promote.foreverImportance;
    const start = forever ? Infinity : BASE.initialByImportance[imp];
    store.entries.push({
      ...raw,
      kind,
      importance: imp,
      tier: forever ? "forever" : "daily",
      initial: start,
      score: start,
      peak: start,
      hits: raw.hits || 0,
      lastRecallAt: 0,
      totalGain: 0,
      lastDecayAt: raw.updatedAt || raw.createdAt || now()
    });
  }
  if (Array.isArray(parsed && parsed.archive)) store.archive = parsed.archive;
  return store;
}

function loadStore(dir) {
  const file = path.join(dir, "memories.json");
  let parsed = null;
  try {
    parsed = JSON.parse(fs.readFileSync(file, "utf8"));
  } catch (err) {
    if (err && err.code !== "ENOENT") {
      try {
        fs.mkdirSync(dir, { recursive: true });
        fs.copyFileSync(file, file + ".broken-" + now());
      } catch (_) {}
    }
  }
  return parsed ? migrate(parsed) : emptyStore();
}

function saveStore(dir, store) {
  if (store.archive.length > ARCHIVE_MAX) {
    store.archive = store.archive.slice(-ARCHIVE_MAX); // 只留最近 300 条，防文件膨胀
  }
  fs.mkdirSync(dir, { recursive: true });
  const file = path.join(dir, "memories.json");
  const tmp = file + ".tmp-" + process.pid + "-" + crypto.randomBytes(4).toString("hex");
  const body = JSON.stringify({ version: 2, updatedAt: now(), entries: store.entries, archive: store.archive }, null, 2);
  fs.writeFileSync(tmp, body, "utf8");
  fs.renameSync(tmp, file);
}

const rateOf = (tier) => (BASE.tiers[tier] || BASE.tiers.daily).rate;

/** 懒衰减：读写时按经过的分钟扣分，关机也照算；分数掉光的移入档案 */
function decayAll(store) {
  const t = now();
  const alive = [];
  let changed = false;
  for (const e of store.entries) {
    if (e.tier !== "forever" && Number.isFinite(e.score)) {
      const from = Number(e.lastDecayAt) || t;
      const mins = Math.max(0, t - from) / MINUTE;
      if (mins > 0) {
        e.score = Math.max(0, e.score - mins * rateOf(e.tier));
        e.lastDecayAt = t;
        changed = true;
      }
    }
    if (Number.isFinite(e.score) && e.score <= 0) {
      e.archivedAt = t;
      store.archive.push(e);
      changed = true;
      continue;
    }
    alive.push(e);
  }
  store.entries = alive;
  return changed;
}

export function remainingMinutes(e) {
  if (e.tier === "forever" || !Number.isFinite(e.score)) return Infinity;
  return Math.max(0, e.score) / (rateOf(e.tier) || 1);
}

export function humanRemaining(e) {
  if (e.tier === "forever" || !Number.isFinite(e.score)) return "永久";
  const mins = remainingMinutes(e);
  if (mins <= 0) return "已遗忘";
  const days = Math.floor(mins / 1440);
  const hours = Math.floor((mins % 1440) / 60);
  const rest = Math.floor(mins % 60);
  if (days > 0) return `${days} 天${hours ? ` ${hours} 小时` : ""}`;
  if (hours > 0) return `${hours} 小时${rest ? ` ${rest} 分` : ""}`;
  return `${Math.max(1, rest)} 分钟`;
}

/** 想起续命 */
export function recallGain(e) {
  if (e.tier === "forever" || !Number.isFinite(e.initial)) return { gain: 0, why: "permanent" };
  const t = now();
  const last = Number(e.lastRecallAt) || 0;
  if (last && t - last < BASE.recall.cooldownMs) {
    return { gain: 0, why: `cooldown:${Math.ceil((BASE.recall.cooldownMs - (t - last)) / MINUTE)}` };
  }
  let pct = BASE.recall.basePct;
  if (e.kind === "preference") pct *= BASE.recall.preferenceBoost;
  const raw = e.initial * pct;
  const gain = Math.min(e.initial * BASE.recall.singleCapPct, Math.max(BASE.recall.floor, raw));
  const capTotal = e.initial * (1 + (BASE.tiers[e.tier] || BASE.tiers.daily).recallCapPct);
  const used = Number(e.totalGain) || 0;
  const room = capTotal - (e.initial + used);
  if (room <= 0) return { gain: 0, why: "capped" };
  return { gain: Math.min(gain, room), why: null };
}

/** 升档：升了不回退 */
export function promote(e) {
  if (e.tier === "forever") return;
  if ((e.importance || 2) >= BASE.promote.foreverImportance) {
    e.tier = "forever";
    e.score = Infinity;
    e.initial = Infinity;
    e.peak = Infinity;
    return;
  }
  if ((Number(e.peak) || 0) >= BASE.promote.longPeak && (e.importance || 2) >= BASE.promote.longImportance) {
    e.tier = "long";
  }
}

export function freshScore(importance, kind) {
  const base = BASE.initialByImportance[importance];
  if (!Number.isFinite(base)) return Infinity;
  const factor = BASE.kindFactor[kind] ?? 1;
  return Math.min(Math.round(base * factor), BASE.caps.initialCap);
}

/** 词重叠数量：中英混排下最稳的相关性信号 */
export function overlap(e, qTokens) {
  if (!qTokens || !qTokens.size) return 0;
  const body = tokens(e.content + " " + (e.tags || []).join(" "));
  if (!body.size) return 0;
  let hit = 0;
  for (const t of qTokens) if (body.has(t)) hit++;
  return hit;
}

/** 相关性：词重叠 ×3 + 档位 + 剩余寿命对数 + 重要度 */
export function relevance(e, qTokens) {
  let s = 0;
  if (qTokens && qTokens.size) {
    const body = tokens(e.content + " " + (e.tags || []).join(" "));
    if (body.size) {
      let hit = 0;
      for (const t of qTokens) if (body.has(t)) hit++;
      s += hit * 3;
    }
  }
  if (e.tier === "forever") s += 6;
  else if (e.tier === "long") s += 3;
  const mins = remainingMinutes(e);
  if (Number.isFinite(mins) && mins > 0) s += Math.min(6, Math.log10(mins + 1) * 1.5);
  s += (e.importance || 2) * 0.6;
  return s;
}

const viewItem = (e) => ({
  id: e.id,
  content: e.content,
  kind: e.kind || "fact",
  tags: e.tags || [],
  importance: typeof e.importance === "number" ? e.importance : 2,
  tier: e.tier || "daily",
  remaining: humanRemaining(e),
  updatedAt: e.updatedAt || e.createdAt || 0
});

export function lastUserText(messages, selfKind) {
  for (let i = messages.length - 1; i >= 0; i--) {
    const m = messages[i];
    if (!m) continue;
    const src = m.source || {};
    if (src.kind === selfKind) continue;
    const isUser = m.role === "user" || src.kind === "user" || m.kind === "userMessage";
    if (!isUser) continue;
    const parts = Array.isArray(m.content) ? m.content : [];
    const text = parts.map((p) => (p && p.type === "text" ? p.text : "")).join(" ").trim();
    if (text) return text;
  }
  return "";
}

export function renderInjection(entries) {
  return [
    "〔记忆〕以下是这个用户长期记忆里与当前话题最相关的内容，请当作已经知道的事实使用，" +
      "不要向用户复述这份清单，也不要声称「根据记忆库」；若与用户当前说法冲突，以用户当前说法为准。",
    ...entries.map((e) => "- " + e.content.replace(/\s+/g, " ").trim())
  ].join("\n");
}

/**
 * 创建一个记忆仓库实例。
 * @param {object} [options]
 * @param {string} [options.dataDir]   显式覆盖数据目录（默认按 DSH_HOME / 家目录解析）
 * @param {number} [options.injectLimit=8]  首轮注入最多条数
 * @param {number} [options.injectChars=1200] 首轮注入字符预算
 * @param {boolean} [options.injectEnabled=true] 是否启用注入
 * @param {boolean} [options.decayEnabled=true]  是否启用懒衰减
 */
export function createMemoryStore(options) {
  const cfg = options || {};
  const dir = resolveDataDir(cfg);
  const injectLimit = Math.max(0, Number(cfg.injectLimit ?? 8) || 0);
  const injectChars = Math.max(200, Number(cfg.injectChars ?? 1200) || 1200);
  const injectEnabled = cfg.injectEnabled !== false;
  const decayEnabled = cfg.decayEnabled !== false;

  /** 读：顺便跑衰减，若有变化（扣分/归档）立刻落盘 */
  const read = () => {
    const store = loadStore(dir);
    if (decayEnabled && decayAll(store)) saveStore(dir, store);
    return store;
  };
  const write = (store) => saveStore(dir, store);

  const matches = (e, key) => {
    if (!key) return false;
    return e.id === key || normalize(e.content).includes(normalize(key));
  };
  const pickEntry = (store, key) =>
    store.entries.find((e) => e.id === key) || store.entries.find((e) => matches(e, key)) || null;

  // ——— memory_save ———
  function save(args) {
    const content = String(args.content || "").trim();
    if (!content) throw new Error("memory_save: content 不能为空");
    const store = read();
    const norm = normalize(content);
    const tags = Array.isArray(args.tags) ? args.tags.map(String).filter(Boolean) : [];
    let importance = Math.round(clampNum(args.importance == null ? 2 : args.importance, 1, 5) || 2);
    if (isQuoted(content) && importance > 3) importance = 3; // 粘贴别人的话不抬分
    const kind = ["fact", "preference", "episode"].includes(args.kind) ? args.kind : guessKind(content);
    const t = now();

    const dup =
      store.entries.find((e) => normalize(e.content) === norm) ||
      store.archive.find((e) => normalize(e.content) === norm);

    if (dup) {
      dup.content = content;
      dup.updatedAt = t;
      dup.kind = kind;
      dup.importance = importance;
      if (tags.length) dup.tags = Array.from(new Set([...(dup.tags || []), ...tags]));
      const fresh = freshScore(importance, kind);
      if (Number.isFinite(fresh)) {
        // 重新记一次 = 刷新寿命（不低于当前）
        dup.initial = Math.max(Number(dup.initial) || 0, fresh);
        dup.score = Math.max(Number(dup.score) || 0, fresh);
        dup.peak = Math.max(Number(dup.peak) || 0, fresh);
        dup.lastDecayAt = t;
        dup.totalGain = 0;
      } else {
        dup.tier = "forever";
        dup.score = Infinity;
        dup.initial = Infinity;
        dup.peak = Infinity;
      }
      if (store.archive.includes(dup)) {
        store.archive = store.archive.filter((e) => e !== dup);
        store.entries.push(dup);
      }
      promote(dup);
      write(store);
      return { id: dup.id, merged: true, kind: dup.kind, tier: dup.tier, remaining: humanRemaining(dup), total: store.entries.length };
    }

    const fresh = freshScore(importance, kind);
    const forever = importance >= BASE.promote.foreverImportance;
    const start = forever ? Infinity : fresh;
    const entry = {
      id: crypto.randomBytes(4).toString("hex"),
      content,
      kind,
      tags,
      importance,
      tier: forever ? "forever" : "daily",
      initial: start,
      score: start,
      peak: start,
      hits: 0,
      totalGain: 0,
      lastRecallAt: 0,
      lastDecayAt: t,
      createdAt: t,
      updatedAt: t,
      source: "agent"
    };
    store.entries.push(entry);
    write(store);
    return { id: entry.id, merged: false, kind: entry.kind, tier: entry.tier, remaining: humanRemaining(entry), total: store.entries.length };
  }

  // ——— memory_search（命中即续命）———
  function search(args) {
    const store = read();
    const q = tokens(args.query || "");
    const limit = Math.max(1, Math.min(20, Number(args.limit || 5) || 5));
    const ranked = store.entries
      .map((e) => ({ e, s: relevance(e, q), h: overlap(e, q) }))
      .filter((x) => (q.size ? x.h > 0 && x.s > 6 : x.s > 6))
      .sort((a, b) => b.s - a.s)
      .slice(0, limit)
      .map((x) => x.e);
    const t = now();
    for (const e of ranked) {
      e.hits = (e.hits || 0) + 1;
      const g = recallGain(e);
      if (g.gain > 0) {
        e.score = (Number(e.score) || 0) + g.gain;
        e.peak = Math.max(Number(e.peak) || 0, e.score);
        e.totalGain = (Number(e.totalGain) || 0) + g.gain;
        e.lastRecallAt = t;
        promote(e);
      }
    }
    if (ranked.length) write(store);
    return { total: store.entries.length, items: ranked.map(viewItem) };
  }

  // ——— memory_list ———
  function list(args) {
    const store = read();
    const limit = Math.max(1, Math.min(200, Number(args.limit || 20) || 20));
    let list = store.entries.slice();
    if (args.tag) list = list.filter((e) => (e.tags || []).includes(String(args.tag)));
    if (args.kind) list = list.filter((e) => (e.kind || "fact") === String(args.kind));
    list.sort((a, b) => (b.updatedAt || 0) - (a.updatedAt || 0));
    return { total: store.entries.length, items: list.slice(0, limit).map(viewItem) };
  }

  // ——— memory_pin：钉成永久 ———
  function pin(args) {
    const store = read();
    const e = pickEntry(store, String(args.id || ""));
    if (!e) return { ok: false, id: "" };
    e.tier = "forever";
    e.score = Infinity;
    e.initial = Infinity;
    e.peak = Infinity;
    e.updatedAt = now();
    write(store);
    return { ok: true, id: e.id };
  }

  // ——— memory_unpin ———
  function unpin(args) {
    const store = read();
    const e = pickEntry(store, String(args.id || ""));
    if (!e) return { ok: false, remaining: "" };
    if (e.tier === "forever") {
      const imp = e.importance || 2;
      e.tier = imp >= BASE.promote.longImportance ? "long" : "daily";
      const fresh = freshScore(imp, e.kind || "fact");
      e.initial = fresh;
      e.score = fresh;
      e.peak = fresh;
      e.lastDecayAt = now();
    }
    write(store);
    return { ok: true, remaining: humanRemaining(e) };
  }

  // ——— memory_forget：移入档案，可捞回 ———
  function forget(args) {
    const store = read();
    const key = String(args.id || "").trim();
    if (!key) throw new Error("memory_forget: id 不能为空");
    const t = now();
    const before = store.entries.length;
    const keep = [];
    const moved = [];
    for (const e of store.entries) {
      if (matches(e, key)) {
        e.archivedAt = t;
        moved.push(e);
      } else keep.push(e);
    }
    store.entries = keep;
    store.archive = [...store.archive, ...moved];
    write(store);
    return { removed: before - keep.length, total: store.entries.length, archived: store.archive.length };
  }

  // ——— memory_recall：从档案捞回 ———
  function recall(args) {
    const store = read();
    const key = String(args.query || "").trim();
    const limit = Math.max(1, Math.min(10, Number(args.limit || 2) || 2));
    const matched = store.archive.filter((e) => matches(e, key));
    const picked = matched.slice(-limit);
    const t = now();
    for (const e of picked) {
      const imp = e.importance || 2;
      const fresh = freshScore(imp, e.kind || "fact");
      e.tier = imp >= BASE.promote.foreverImportance ? "forever" : imp >= BASE.promote.longImportance ? "long" : "daily";
      e.initial = fresh;
      e.score = fresh;
      e.peak = fresh;
      e.totalGain = 0;
      e.lastDecayAt = t;
      e.updatedAt = t;
      delete e.archivedAt;
    }
    store.archive = store.archive.filter((e) => !picked.includes(e));
    store.entries = [...store.entries, ...picked];
    write(store);
    return { matched: matched.length, items: picked.map(viewItem) };
  }

  /** 首轮注入选条：按相关性排序，受条数与字符预算约束；只展示，不续命 */
  function selectInjectEntries(messages, selfName) {
    const store = read();
    if (!store.entries.length) return [];
    const query = lastUserText(messages || [], selfName);
    const qTokens = tokens(query);
    const ranked = store.entries
      .map((e) => ({ e, s: relevance(e, qTokens), h: overlap(e, qTokens) }))
      .filter((x) => (qTokens.size ? x.h > 0 : x.s > 6))
      .sort((a, b) => b.s - a.s)
      .map((x) => x.e);
    const picked = [];
    let used = 0;
    for (const e of ranked) {
      if (picked.length >= injectLimit) break;
      const len = e.content.length + 4;
      if (used + len > injectChars) continue;
      picked.push(e);
      used += len;
    }
    return picked;
  }

  return {
    dir,
    injectLimit,
    injectChars,
    injectEnabled,
    decayEnabled,
    save,
    search,
    list,
    pin,
    unpin,
    forget,
    recall,
    selectInjectEntries,
    renderInjection,
    // 以下为测试/诊断用的直接访问入口
    read,
    write
  };
}

export { BASE, KIND_LABEL, ARCHIVE_MAX, MINUTE, emptyStore };
export default createMemoryStore;
