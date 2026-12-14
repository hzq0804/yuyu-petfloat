/**
 * pet-memory v2 —— dsh 插件壳层（薄封装）
 *
 * 记忆存储/检索/寿命/归档等与 dsh 无关的逻辑全部在 ./memory-core.js；
 * 本文件只保留基线已验证可工作的 dsh 插件注册契约：
 *   - 7 个工具：memory_save / memory_search / memory_list / memory_pin /
 *     memory_unpin / memory_forget / memory_recall
 *   - agent/pre-step 首轮注入钩子
 * 注册方式、工具名、参数 schema、注入消息结构与基线保持一致，execute 仅委托给核心。
 *
 * v1.0.1：兼容 dsh 0.2.2-rc.1 的 JSON Schema 校验——参数里不得出现 required: false，
 * 可选参数直接省略 required 字段（原写法会导致插件挂载失败：
 * JsonSchemaError: parameters.kind.required must be true when present）。
 */

import z from "@deepseek-ai/schemastery";
import { defineTool } from "@deepseek-ai/dsh-tools";
import { createUserMessage } from "@deepseek-ai/dsh-llm";
import { createMemoryStore, KIND_LABEL } from "./memory-core.js";

const name = "pet-memory";
const inject = ["tools"];

const Config = z.object({
  dir: z.string().default(""),
  injectLimit: z.number().default(8),
  injectChars: z.number().default(1200),
  injectEnabled: z.boolean().default(true),
  decayEnabled: z.boolean().default(true)
});

async function apply(ctx, config) {
  // config 直接透传给核心：dir -> dataDir，其余注入/衰减开关原样保留
  const store = createMemoryStore(config || {});

  // ——— memory_save ———
  ctx.tools.register(
    defineTool({
      name: "memory_save",
      description:
        "把这个用户值得长期记住的东西写入记忆库（跨会话、跨重启都在）。适合：称呼/身份、长期偏好、" +
        "设备与项目背景、已经定下的决定、踩过的坑与约定。不适合：一次性临时上下文、公开知识、" +
        "密码密钥等敏感信息。重复内容会合并并刷新寿命，不会产生两条。",
      parameters: {
        content: { type: "string", required: true, description: "一句话写下事实本身，脱离上下文也能读懂，含关键主体。" },
        kind: {
          type: "string",
          enum: ["fact", "preference", "episode"],
          description: "fact=客观事实（默认）；preference=长期偏好/要求，寿命更长；episode=一次事件/经过，衰减更快。不填按内容自动判断。"
        },
        tags: { type: "array", description: "可选标签，如 project:petfloat、device:iqoo-neo7。", items: { type: "string" } },
        importance: { type: "integer", description: "重要度 1-5，默认 2；长期有效或用户反复强调给 4，铁律给 5（5=永久不掉分）。" }
      },
      output: {
        schema: {
          type: "object",
          additionalProperties: false,
          properties: {
            id: { type: "string", required: true },
            merged: { type: "boolean", required: true },
            kind: { type: "string", required: true },
            tier: { type: "string", required: true },
            remaining: { type: "string", required: true },
            total: { type: "integer", required: true }
          }
        },
        render: (_a, v) => [
          {
            type: "text",
            text: `${v.merged ? `已更新既有记忆（${v.id}）` : `已记住（${v.id}）`}｜${KIND_LABEL[v.kind] || v.kind}·${v.tier}·还能记 ${v.remaining}｜共 ${v.total} 条。`
          }
        ]
      },
      execute(args) {
        return store.save(args);
      },
      presentCall: (a) => ({ card: "generic", title: "Save memory", kind: "other", rawInput: a.content })
    })
  );

  // ——— memory_search（命中即续命）———
  ctx.tools.register(
    defineTool({
      name: "memory_search",
      description:
        "按关键词检索长期记忆，返回最相关的若干条（含 id、类型、档位、还能记多久）。" +
        "想确认以前和用户定过什么、踩过什么坑时用它。命中的条目会续命（这是记忆固化的唯一途径）。",
      parameters: {
        query: { type: "string", required: true, description: "关键词或一句话描述要找什么。" },
        limit: { type: "integer", description: "最多返回几条，默认 5。" }
      },
      output: {
        schema: {
          type: "object",
          additionalProperties: false,
          properties: {
            total: { type: "integer", required: true },
            items: { type: "array", required: true, items: { type: "object", additionalProperties: true } }
          }
        },
        render: (_a, v) => [
          {
            type: "text",
            text: v.items.length
              ? v.items.map((e) => `[${e.id}] (${KIND_LABEL[e.kind] || e.kind}·${e.tier}·${e.remaining}) ${e.content}`).join("\n")
              : "记忆库里没有匹配的内容。"
          }
        ]
      },
      execute(args) {
        return store.search(args);
      },
      presentCall: (a) => ({ card: "generic", title: "Search memory", kind: "search", rawInput: a.query })
    })
  );

  // ——— memory_list ———
  ctx.tools.register(
    defineTool({
      name: "memory_list",
      description: "列出记忆库内容（按最近更新排序，附类型/档位/还能记多久），用于通览或整理。",
      parameters: {
        limit: { type: "integer", description: "最多返回几条，默认 20。" },
        tag: { type: "string", description: "只看某个标签。" },
        kind: { type: "string", enum: ["fact", "preference", "episode"], description: "只看某类。" }
      },
      output: {
        schema: {
          type: "object",
          additionalProperties: false,
          properties: {
            total: { type: "integer", required: true },
            items: { type: "array", required: true, items: { type: "object", additionalProperties: true } }
          }
        },
        render: (_a, v) => [
          {
            type: "text",
            text: v.items.length
              ? v.items.map((e) => `[${e.id}] ${e.content}（${KIND_LABEL[e.kind] || e.kind}·${e.tier}·${e.remaining}）`).join("\n")
              : "记忆库还是空的。"
          }
        ]
      },
      execute(args) {
        return store.list(args);
      },
      presentCall: () => ({ card: "generic", title: "List memories", kind: "other" })
    })
  );

  // ——— memory_pin：钉成永久 ———
  ctx.tools.register(
    defineTool({
      name: "memory_pin",
      description: "把一条记忆钉成永久（永不衰减、热区优先）。用户说「这条一定要记住」时用，可用 memory_search 找 id。",
      parameters: { id: { type: "string", required: true, description: "记忆 id 或内容片段。" } },
      output: {
        schema: {
          type: "object",
          additionalProperties: false,
          properties: { ok: { type: "boolean", required: true }, id: { type: "string", required: true } }
        },
        render: (_a, v) => [{ type: "text", text: v.ok ? `已钉为永久（${v.id}）。` : "没找到这条记忆。" }]
      },
      execute(args) {
        return store.pin(args);
      },
      presentCall: (a) => ({ card: "generic", title: "Pin memory", kind: "other", rawInput: a.id })
    })
  );

  // ——— memory_unpin ———
  ctx.tools.register(
    defineTool({
      name: "memory_unpin",
      description: "取消永久：把某条从永久降回有寿命的档位（按当前重要度重算）。",
      parameters: { id: { type: "string", required: true, description: "记忆 id 或内容片段。" } },
      output: {
        schema: {
          type: "object",
          additionalProperties: false,
          properties: { ok: { type: "boolean", required: true }, remaining: { type: "string", required: true } }
        },
        render: (_a, v) => [{ type: "text", text: v.ok ? `已取消永久，还能记 ${v.remaining}。` : "没找到这条记忆。" }]
      },
      execute(args) {
        return store.unpin(args);
      },
      presentCall: (a) => ({ card: "generic", title: "Unpin memory", kind: "other", rawInput: a.id })
    })
  );

  // ——— memory_forget：移入档案，可捞回 ———
  ctx.tools.register(
    defineTool({
      name: "memory_forget",
      description:
        "让一条记忆退场：从记忆库移入档案（不是销毁），之后可用 memory_recall 捞回。" +
        "用户明确要求忘掉、或信息已过时失效时用。",
      parameters: { id: { type: "string", required: true, description: "记忆 id 或内容片段。" } },
      output: {
        schema: {
          type: "object",
          additionalProperties: false,
          properties: {
            removed: { type: "integer", required: true },
            total: { type: "integer", required: true },
            archived: { type: "integer", required: true }
          }
        },
        render: (_a, v) => [
          { type: "text", text: v.removed ? `已移入档案 ${v.removed} 条（可用 memory_recall 捞回），库里剩 ${v.total} 条。` : "没找到要处理的记忆。" }
        ]
      },
      execute(args) {
        return store.forget(args);
      },
      presentCall: (a) => ({ card: "generic", title: "Forget memory", kind: "other", rawInput: a.id })
    })
  );

  // ——— memory_recall：从档案捞回 ———
  ctx.tools.register(
    defineTool({
      name: "memory_recall",
      description: "从档案里把已经淡出/被忘掉的记忆捞回来（按关键词或 id 找），捞回后按原重要度重新获得寿命。",
      parameters: {
        query: { type: "string", required: true, description: "关键词或 id。" },
        limit: { type: "integer", description: "最多捞回几条，默认 2。" }
      },
      output: {
        schema: {
          type: "object",
          additionalProperties: false,
          properties: {
            matched: { type: "integer", required: true },
            items: { type: "array", required: true, items: { type: "object", additionalProperties: true } }
          }
        },
        render: (_a, v) => [
          {
            type: "text",
            text: v.items.length
              ? "已捞回：\n" + v.items.map((e) => `[${e.id}] ${e.content}（还能记 ${e.remaining}）`).join("\n")
              : "档案里没有匹配的内容。"
          }
        ]
      },
      execute(args) {
        return store.recall(args);
      },
      presentCall: (a) => ({ card: "generic", title: "Recall from archive", kind: "search", rawInput: a.query })
    })
  );

  // ——— 每轮第一步注入相关记忆（注入只展示，不续命）———
  if (store.injectEnabled && store.injectLimit > 0) {
    ctx.on(
      "agent/pre-step",
      async ({ step }, next) => {
        const decision = await next();
        if (!decision || decision.kind === "reject" || step !== 1) return decision;
        const picked = store.selectInjectEntries(decision.messages || [], name);
        if (!picked.length) return decision;
        const text = store.renderInjection(picked);
        return {
          ...decision,
          messages: [
            ...(decision.messages || []),
            createUserMessage({
              content: [{ type: "text", text }],
              source: { kind: name, form: "snapshot", sections: [{ name, text }] }
            })
          ]
        };
      },
      { prepend: true }
    );
  }
}

export { Config, apply, inject, name };
