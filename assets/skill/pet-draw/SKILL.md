# 画图（pet-draw）

只有在**对方明确让你出图**时才用本技能。判断标准要严：

- 明确要图：出现「画一张」「画个」「生成一张图」「再来一版」「再来一张」「换装」「换个形象」
  「立绘」「做成图」「我要看…的照片」这类**要求产出图片**的说法。
- **不要画**：对方在**问原因、问是不是、问为什么、问怎么回事、问接口、问能不能修**，
  或者句子带问号。这类一律用文字回答，绝不调用出图。
- 绝不为"解释问题"而画图：不要画带文字的海报、说明图、流程图、贴纸；对方没要图就不要出图。

## 通道

只有一个通道：对方自己填的外部生图服务（火山方舟）。免费通道已停用，**不许**用
Pollinations、AI Horde、代码画 SVG/几何图形等方式顶替。

```bash
. "$HOME/.dsh/skills/pet-draw/env.sh"
```

- `PET_DRAW_BASE` 为空或 `PET_DRAW_KEY` 为空：直接告诉对方
  「画图得先在「接口设置」里把地址、模型、API Key 填好」，**不要尝试任何替代方案**。

## 出图

```bash
mkdir -p draw
curl -sS --max-time 120 -X POST "$PET_DRAW_BASE/images/generations" \
  -H "Authorization: Bearer $PET_DRAW_KEY" \
  -H "Content-Type: application/json" \
  -d "{\"model\":\"$PET_DRAW_MODEL\",\"prompt\":\"$PROMPT\",\"size\":\"1024x1536\",\"response_format\":\"url\",\"watermark\":false}" \
  -o draw/ark.json
```

有 `"url"` 就下载成 `draw/pic_xxx.png`（小于 5KB 视为失败，最多重试一次，换措辞不换接口）。

## 失败怎么说（必须老实，不许糊弄）

看到 `draw/ark.json` 里的错误，翻成一句人话给对方，**不要贴原始 JSON、不要说"我发不出来"、
不要让对方"往上翻"**：

- 额度/余额不足 →「接口那边说额度或余额不够了」
- 模型名或参数不对 →「接口那边说模型名或参数不对」
- 401/403/密钥 →「接口那边说密钥没通过」
- 超时 →「接口那边超时了」
- 其它 →「接口那边没给图，等下再试一次」

说完就停，**不要再画一张图来解释这个错误**。

## 提示词

- 默认人设前缀：`blue hair, blue eyes, white maid dress, whale tail hair ornament, anime style`
  （对方要别的形象就按对方说的）。
- 说「真人/照片」就把 `anime style` 换成 `photorealistic, real person`。
- 把对方这一轮的具体要求原样带上，别自己加戏。

## 收尾

- 成功：`![画好了](/绝对路径/draw/pic_xxx.png)` ＋ 一句话，比如「画好啦，想要别的样子就说」。
- 不贴长网址、不提尺寸路径、不加"点这里看"之类的兜底话。
