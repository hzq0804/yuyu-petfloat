/**
 * pet-draw —— 让原生 dsh 也能真的画图（免费通道，不需要密钥）
 * 工具 draw_image(prompt, size)：出图存到工作区 draw/ 下，
 * 返回一段带本地绝对路径的 markdown，App 端会把它渲染成真图片。
 */
import z from "@deepseek-ai/schemastery";
import { defineTool } from "@deepseek-ai/dsh-tools";
import fs from "node:fs";
import path from "node:path";
import https from "node:https";

const name = "pet-draw";
const inject = ["tools"];

const LOOK = "同一个动漫少女角色：蓝发蓝眼，白色荷叶边女仆装，鲸鱼尾巴形状的发饰";

function getBinary(url, timeoutMs) {
  return new Promise((resolve, reject) => {
    const timer = setTimeout(() => reject(new Error("timeout")), timeoutMs || 180000);
    const req = https.get(url, { headers: { "User-Agent": "Mozilla/5.0 PetFloat" } }, (res) => {
      if (res.statusCode && res.statusCode >= 400) {
        clearTimeout(timer);
        res.resume();
        reject(new Error("HTTP " + res.statusCode));
        return;
      }
      const chunks = [];
      res.on("data", (c) => chunks.push(c));
      res.on("end", () => { clearTimeout(timer); resolve(Buffer.concat(chunks)); });
      res.on("error", (e) => { clearTimeout(timer); reject(e); });
    });
    req.on("error", (e) => { clearTimeout(timer); reject(e); });
  });
}

async function draw(prompt, w, h, outDir) {
  const url = "https://image.pollinations.ai/prompt/" + encodeURIComponent(prompt)
    + "?width=" + w + "&height=" + h + "&nologo=true&seed=" + (Date.now() % 999999);
  const buf = await getBinary(url, 180000);
  if (!buf || buf.length < 5000) throw new Error("图片没下载下来");
  fs.mkdirSync(outDir, { recursive: true });
  const file = path.join(outDir, "draw_" + Date.now() + ".png");
  fs.writeFileSync(file, buf);
  return file;
}

const tool = defineTool({
  name: "draw_image",
  description: "真的画一张图（免费通道，不用密钥）。用户要画图、要立绘、要形象、要“再来一版”时调用。",
  parameters: z.object({
    prompt: z.string(),
    size: z.string()
  }),
  execute(args) {
    return (async () => {
      const p = String((args && args.prompt) || "").trim();
      if (!p) return "缺少画面描述。";
      let w = 1024, h = 1024;
      const m = /([0-9]{2,4})\s*x\s*([0-9]{2,4})/.exec(String((args && args.size) || ""));
      if (m) {
        w = Math.min(1440, Math.max(256, parseInt(m[1], 10)));
        h = Math.min(1440, Math.max(256, parseInt(m[2], 10)));
      }
      const full = LOOK + "。画面：" + p;
      const outDir = path.join(process.cwd(), "draw");
      try {
        const file = await draw(full, w, h, outDir);
        return "画好了。\n\n![" + p.slice(0, 20) + "](" + file + ")";
      } catch (e) {
        return "这次没画出来（免费通道不通），过一会儿再试一次。";
      }
    })();
  }
});

async function apply(ctx) {
  ctx.tools.register(tool);
}

export default { name, inject, apply };
