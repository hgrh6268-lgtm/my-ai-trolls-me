# 这个 AI 想坑我 · My AI Trolls Me

[![build](https://github.com/hgrh6268-lgtm/my-ai-trolls-me/actions/workflows/build.yml/badge.svg)](https://github.com/hgrh6268-lgtm/my-ai-trolls-me/actions/workflows/build.yml)
[![release](https://img.shields.io/github/v/release/hgrh6268-lgtm/my-ai-trolls-me?display_name=tag&sort=semver)](https://github.com/hgrh6268-lgtm/my-ai-trolls-me/releases/latest)
[![license](https://img.shields.io/badge/license-CC0--1.0-lightgrey)](LICENSE)

> 每五分钟，世界冻结一次。它从 250 条指令里抽出 5 张牌，当众说一句欠揍的话，
> 给你 30 秒求情时间——然后决定是帮你，还是把你传送到 400 格外的岩浆边。

一个把**本地大模型**接进 Minecraft 的模组：AI 是这个世界里的一个角色，能看、能说、能动手，
但动手范围被死死限制在一份 250 条的「动作卡池」里。你要做的不是打怪，是**跟它讲道理**。

Minecraft **1.21.1** · **Fabric** 与 **NeoForge** 双加载器 · 界面为中文

---

## 直接下载（不用编译）

打开 [**Releases 页面**](https://github.com/hgrh6268-lgtm/my-ai-trolls-me/releases/latest)，下载对应加载器的 JAR：

| 你的游戏 | 下载这个文件 | 前置 |
|---|---|---|
| Fabric 1.21.1 | `my-ai-trolls-me-<版本>.jar` | [Fabric Loader](https://fabricmc.net/use/installer/) ≥ 0.16 + [Fabric API](https://modrinth.com/mod/fabric-api) |
| NeoForge 1.21.1 | `my-ai-trolls-me-<版本>-neoforge.jar` | [NeoForge](https://neoforged.net/) 21.1.x 及以上 |

> 两个 JAR 的 mod id 都是 `mcai`，**同一时间只能装一个**。
> 别把两个都丢进 `mods/`，会重复注册而崩。

安装就是把 JAR 放进 `.minecraft/mods/`，完事。第一次进游戏会在 `config/` 下生成 `mcai.json`。

---

## 先准备一个 AI 模型（必须）

模组本身**不带模型**，它只是个客户端，会去连一个 OpenAI 兼容接口。任选一种：

| 方式 | 地址填什么 | 说明 |
|---|---|---|
| **llama.cpp / Ollama / LM Studio** | `http://127.0.0.1:8080/v1` | 本地跑，免费、不联网，推荐 |
| **DeepSeek / OpenAI / 其他云 API** | 服务商给的 `/v1` 地址 | 要在面板里填 API Key，按量计费 |

默认配置写的是本地 `http://127.0.0.1:8080/v1` + 模型名 `qwen3.5-9b-abliterated`。
把它改成你实际在跑的地址和模型名就行——游戏里按 **`O`** 打开面板，在「模型」页改，或者直接编辑 `config/mcai.json`。

模型没起来的时候模组不会崩：它只会安静地不说话、不裁决。世界该冻结就冻结，超时后自动解冻。

---

## 玩法：一次裁决里发生什么

1. **世界冻结**（默认每 300 秒一次，只保留聊天），全屏播抽卡动画，从 250 张卡里**等概率纯随机**抽 5 张。
   不按权重、不看历史、不看你表现——真的就是运气。
2. 等 3 秒，AI **当众放话**。台词完全是它自己写的：可以亮出牌面，也可以阴阳你一句；
   要不要你讨好它，也由它自己决定。系统不会替它泄露任何信息。
3. **30 秒开口时间**开始（默认 1 轮）。在聊天栏直接说话就行，这就是你的求情窗口。思考时间不算在这 30 秒里。
4. 时间到，AI 才决定：**动手**（可以换牌、换目标）或**放弃**。然后播结算动画，高亮被选中的那张牌，并给出它的理由或狠话。
5. 全部效果**都可恢复、都有时限**——它不能拆你的家，也不能删你的档（见[效果边界规则](docs/效果边界规则.md)）。

`maxPleadRounds` 可以把求情调成 0–3 轮；设 0 就退化成「抽完牌直接裁决」。

### 卡池：250 张牌，善意 / 中立 / 恶意基本各占三分之一

善意 83 条（送面包、加急迫、修装备）、中立 83 条（换天气、放音乐、送坐骑）、恶意 84 条（传送、混乱、掉血）。
完整清单连参数一起列在 [docs/指令清单.md](docs/指令清单.md)，共 30 类执行器。

### 两种让它难受的办法

![五级压缩木棍与遗忘木棍](docs/images/forget-items.png)

**遗忘木棍**（合成：4 木棍 → 压缩 → 二级 → 三级 → 四级，2 根四级竖排 = 1 根遗忘木棍，折合 512 根木棍）

- **右键一下**：屏幕闪出「极致痛苦」，AI 当场由模型喊一句惨叫/求饶，并把这笔记进记忆。**不消耗、不抹除**。
- **按住右键满 5 秒**：紫白粒子螺旋上升，5 秒一到才**清空它的全部事件与聊天记忆**，消耗一根。中途松手取消。
- 被抹过记忆的 AI 会记住「我被抹除过 N 次」，越多越不安。

![遗忘之刃（左：铁；右：附魔外观）](docs/images/forget-blade.png)

**遗忘之刃**：任意原版剑 + 1 根遗忘木棍无序合成。命中让目标停住、低头、原地转圈 3 秒，期间打不出伤害（对玩家也生效）。它不能让 AI 失忆，所以在 AI 眼里就是一把普通武器。

### 它会怕人，但不会被拴住

房主、以及身上带着遗忘木棍的人，会让 AI **本能忌惮**：偏向用善意牌、避开他们、语气放软。
这是写在提示词里的情绪权衡，**不是硬性禁令**——它依然可以选择坑你。这个判断在裁决和日常聊天里都生效。

### 卷宗：它翻档案，而不是背课文

最近事件会被打成 6–8 份带编号、标题和钩子的卷宗。裁决时提示词里只放**目录**，AI 想深入了解就自己翻；
闲聊时它也能翻。只有抹除记忆才会清空卷宗，剧痛不会。

### 记忆

只存在**服务端内存**里：最近 80 条事件、24 条聊天、本轮求情发言。重启即忘，不写存档、不写磁盘。

---

## 面板与命令

游戏里按 **`O`** 打开控制面板，四页：

| 页 | 能改什么 |
|---|---|
| 模型 | 接口预设（本地 / OpenAI / DeepSeek / 自定义）、地址、模型名、API Key、思考等级、总开关 |
| 裁决 | 抽牌间隔、开口时间、求情轮数、抽牌数（3–7）、自主发言间隔、超时、token 上限 |
| 语音 | TTS 开关、接口（GPT-SoVITS / OpenAI 兼容）、地址、模型、音色目录、音色、音量、试听 |
| 人物设定 | AI 的名字、人设正文；两个官方预设 + 自己的预设（另存/删除） |

底部固定五格：`测试连接｜立即裁决｜指令库｜恢复默认｜保存并关闭`。
「恢复默认」只重置**当前这一页**，不会动你的 API Key、人设和已扫描的音色。

配置文件是 `config/mcai.json`，首次启动自动生成；完整字段示例见 [`config/mcai.example.json`](config/mcai.example.json)。

常用命令：

| 命令 | 作用 |
|---|---|
| `/mcai status` `/mcai events` `/mcai memory` | 看状态、它记得的事件、记忆规模 |
| `/mcai now` / `/mcai cancel` | 立刻来一轮 / 取消当前裁决（OP） |
| `/mcai cards` | 重播当前 5 张牌 |
| `/mcai tags` | 看隐性标签（谁让它忌惮） |
| `/mcai forget` | 直接抹除它的记忆（OP） |
| `/mcai act <指令ID> [玩家]` | 试放单条指令（OP） |
| `/mcai name <新名字>` | 改 AI 的名字 |
| `/mcai persona [save\|delete <名字>]` | 人物预设 |
| `/mcai voice` / `scan` / `dir <路径>` / `<名字>` | 音色相关 |
| `/mcai actions` / `reset` / `reload` / `rules` | 指令库、恢复默认、重载配置、看规则摘要 |

另外 `Esc` 冻结期间聊天栏可以直接讲话——不用开任何额外面板，就是原版 `T`。

---

## 语音（可选）

两种接口都支持：

- **GPT-SoVITS**：本机跑 `api_v2.py`（默认 `127.0.0.1:9880`），面板里填**音色目录**并点「扫描」，
  会按目录里的 `.ckpt` + `.pth` + 参考音频自动登记音色，可按名字切换。
  **仓库里不含任何音色名和路径**，目录得你自己选。
- **OpenAI 兼容**：填 `/v1` 地址、模型名（如 `tts-1`）、音色名。

音量滑条和游戏设置里的「语音」音量是**相乘**关系。合成慢于 8 秒会先发文字，不会卡住整轮裁决。

---

## 联机 / 服务器

- 单人存档的房主始终能改配置、触发裁决，不需要开作弊。
- 其他玩家只读：面板能开、能看，但改不了；聊天、冻结、动画、语音照旧。
- 独立服务器没有「房主」概念，想让某个账号被 AI 忌惮，就在 `config/mcai.json` 里写 `"hostNames": ["玩家名"]`。
- **没装模组的客户端也能进服**：服务端会跳过多余的动画与语音包，不报错、不断线。

---

## 从源码构建

需要 JDK 25 启动 Gradle（Loom 要求的），编译目标是 Java 21：

```bash
# Windows
set JAVA_HOME=C:\path\to\jdk-25
gradlew.bat build

# macOS / Linux
export JAVA_HOME=/path/to/jdk-25
./gradlew build
```

产物：

| 命令 | 产物 |
|---|---|
| `gradlew :fabric:build` | `fabric/build/libs/my-ai-trolls-me-<版本>.jar` |
| `gradlew :neoforge:build` | `neoforge/build/libs/my-ai-trolls-me-<版本>-neoforge.jar` |
| `gradlew build` | 两个一起出 |

仓库结构：

```
common/    业务代码：AI 客户端、配置、卷宗、指令库、客户端界面、mixin
           平台差异只有一个出口 cn.mcai.platform（Platform / ServerHooks /
           ClientHooks / NetworkRegistrar），业务代码不 import 任何加载器 API
fabric/    四个接口的 Fabric 实现 + 入口 + fabric.mod.json
neoforge/  同一批接口的 NeoForge 实现 + 入口 + neoforge.mods.toml
docs/      250 条指令清单、效果边界规则
tools/     开发期自检工具：动作表校验、假模型、请求落盘代理、RCON、机器人测试
```

想加个新加载器？再写一份 `cn.mcai.platform` 的四个实现就行，`common/` 一行都不用动。

改完代码怎么发版、哪些文件不能提交、以及几条踩过坑的硬规矩，都写在 [docs/开发说明.md](docs/开发说明.md)。

---

## 常见问题

**装了没反应？** 先看 `logs/latest.log` 有没有 `Loaded 250 AI action templates`，再看模型服务是否真的在跑。
面板里点「测试连接」最直接。

**面板里改了没生效？** 点「保存并关闭」；或者 `/mcai reload`。

**它一句话都不说？** 多半是模型返回了空内容或被过滤掉了。`/mcai status` 看阶段，`/mcai memory` 看上下文有没有超预算。

**能不能让它温柔点？** 可以。面板「人物设定」页挑「官方 · 温和旁白」预设，或者把 `cycleSeconds` 调大、把恶意牌停用（指令库支持逐条启停）。

**数据会不会上传？** 模组只往你自己配的那个接口发请求。API Key 存在本地 `config/mcai.json`，
面板只显示「已配置」，不会同步给其他玩家，也不写日志。

---

## 许可证与免责

[CC0-1.0](LICENSE) —— 随便用、随便改、随便分发，不用署名。

- 本模组会**短暂冻结世界、改变玩家状态**（全部有时限、可恢复）。上服务器前请先跟服里的人说一声。
- AI 说的话由你接的那个模型生成，作者不对模型输出负责。
- 这是玩家自制模组，与 Mojang / Microsoft / Fabric / NeoForge 官方无关。
