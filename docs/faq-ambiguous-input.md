# 答疑解惑：用户只回了 `1)`，助手为什么突然连调四个工具

## 1. 现象

用户输入一个几乎不含语义的 `1)`，助手**没有输出任何文字**（`AiMessage.content` 为空），直接开始批量调用工具：

```
HumanMessage: 1)
AiMessage(content="", toolCalls=[
    list_directory("."),
    glob_files("**/pom.xml"),
])
→ 读 demo-api/pom.xml + test_assistant.iml
```

用户视角是"莫名其妙连读四个文件"，实际是模型替用户补全了一个它自己拟想的请求。

## 2. 直接原因：`1)` 被解析成了"选项 1"

上一轮助手末尾说："我可以帮你排查 **Maven 模块结构**、**source root 配置**"——一个隐式列表，但**没有编号**。

`1)` 没有动词、没有对象，唯一可用的线索就是这个隐式列表。模型于是把它映射成"选项 1 = 排查模块结构"，并把这条假设当成了既定事实。

问题不在"猜"，而在**猜完之后不吭声**：`content=""` + 直接开工具，用户失去了纠偏的窗口。

## 3. 深层原因：提示词把模型推向了"先查再说"

三段规则各贡献一点，叠加后"空文本 + 工具调用"成了这个 prompt 下的最优解：

| 位置 | 原文 | 副作用 |
| --- | --- | --- |
| `mode_policy.craft` | "**Inspect relevant files first**, apply focused edits…" | 无条件祈使句：先查文件，不管请求是否成立 |
| `communication_rules` | 只约束语言与表达 | 完全没有"输入不可解析时怎么办"的条款 |
| `coding_and_tool_rules` | `Read Before Edit`：不许猜 → 去读 | 只要求"别猜内容"，**没要求"先说明你在干什么"** |

也就是说：模型并没有违反规则，它精确执行了规则。缺的那条规则是**"调工具前必须让用户看见你的理解"**。

## 4. 解决方案

分两层：提示词降低概率，代码兜底给确定性。

### 4.1 提示词层（`ide/src/main/kotlin/com/example/ide/settings/LlmSettings.kt`）

新增/修改三条规则：

- `DEFAULT_COMMUNICATION_RULES` → **`Ambiguous Input`**：显式点名 `1)`、`?`、`继续`，规定"要么问一句，要么先用一句话声明假设再行动"，把两个正确选项写成二选一，堵住第三条路（静默猜）。
- `DEFAULT_CODING_AND_TOOL_RULES` → **`Narrate Before the First Tool Batch`**：`Never open a turn with tool calls and empty text`，直接对症那条空 `AiMessage`。
- `DEFAULT_MODE_POLICY` → craft 段改为 "**Once the request is understood**, inspect relevant files first"，并补一句：`"Inspect first" is about not editing blind - it never authorizes investigating a request the user did not actually make.`，剥夺"先查再说"的免责解释。

> 注意：`LlmSettings.State` 会把七段 prompt 持久化。老配置**不会**自动拿到新默认值，只有全新安装或手动点「恢复默认」才会生效。若要覆盖存量用户，需要一个 `promptSchemaVersion` 做一次性迁移（目前尚未实现）。

### 4.2 代码兜底（确定性）

新增 `core/src/main/kotlin/com/example/core/context/InputGuard.kt`：对"字面上不构成请求"的输入强制注入一段 `<input_note>` 提示。

判定只做形态匹配（不做语义理解），命中即提示：

- 纯编号：`1`、`1)`、`(3)`、`1、`、`A)`、`第一项`、`选2`
- 纯标点：`?`、`？`、`...`、`。。。`
- 少数续接词：`继续`、`重来`、`重试`、`go on`、`continue`、`next`

提示内容（要点）：

1. 不许静默假设，不许以"空文本 + 工具调用"开始本轮；
2. 第一句必须写明理解，例如「按上一条第 1 项：先看模块结构。」，之后才可以调工具；
3. 判断不了就只用一句话反问，本轮不调工具。

注入位置在 `ConversationContextBuilder.assemble`：

```
<turn_context>…</turn_context>     ← 头部，IDE 现场
用户原文 1)
<input_note>…</input_note>         ← 尾部，仅命中时出现
```

三个约束：

- **只挂尾部**：`<turn_context>` 必须始终是用户消息第一块。
- **随消息入历史**：历史只追加不重写，前缀缓存才能逐轮命中；若做成"仅本次请求可见"，下一轮前缀会在此断开。
- **展示时剔除**：`stripTurnContext` 同时剥掉头部的 `<turn_context>` 与尾部的 `<input_note>`，用户气泡里只看到自己输入的 `1)`。

调用点在 `ChatComposePanel.send()`，与 `turn_context` 采集同处：

```kotlin
val inputNote = InputGuard.noteIfAmbiguous(text)
…
ConversationContextBuilder.assemble(…, inputNote = inputNote)
```

## 5. 为什么"两处都要"

| 手段 | 性质 | 作用 |
| --- | --- | --- |
| 提示词 | 概率性 | 让模型在**所有**歧义场景（包括没被守卫识别的语义歧义）都倾向先声明理解 |
| `InputGuard` | 确定性 | 对**已知形态**的可疑输入保证注入，不受模型当轮"心情"影响 |

只做提示词，模型仍可能漏掉；只做守卫，未命中形态的歧义（如"那个再弄一下"）就没人管。

## 6. 验证

- 单元测试：`core/src/test/kotlin/com/example/core/context/InputGuardTest.kt`，覆盖编号/标点/续接词命中，以及正常请求与空输入的漏判。
- `./gradlew :core:test :ide:compileKotlin` 通过。
- 手工：发送 `1)`，期望助手第一句是理解声明（或直接反问），而不是空白 + 工具列表。

## 7. 已知边界

- 编号体系与用户认知不一致时，守卫只能强制"说出来"，不能保证猜对——这正是设计目标（把隐式假设变成可打断的显式动作）。
- `第一项`、`选2` 可识别；`头一个`、`就那个` 之类口语不覆盖，靠提示词层的概率约束兜。
- 阈值 `MAX_SHORT_LENGTH = 12` 是经验值：放宽会误伤短请求（"修一下测试"8 字仍正常通过），收紧会漏掉带前缀的编号。
- 建议补一个埋点：首轮 `content.isBlank() && toolCalls.size >= 2` 的比率，作为本改动是否生效的客观指标。

## 8. 相关文件

- `ide/src/main/kotlin/com/example/ide/settings/LlmSettings.kt` — 七段默认提示词
- `core/src/main/kotlin/com/example/core/context/InputGuard.kt` — 形态判定 + 提示生成
- `core/src/test/kotlin/com/example/core/context/InputGuardTest.kt` — 单元测试
- `ide/src/main/kotlin/com/example/ide/context/ConversationContextBuilder.kt` — 提示注入与展示剥离
- `ide/src/main/kotlin/com/example/ide/chat/ChatComposePanel.kt` — 发送流程接线
- `core/src/main/kotlin/com/example/core/agent/ReActAgent.kt` — 首轮即调工具的执行位置
