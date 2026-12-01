# 长期记忆

给 Praxis 增加一条跨会话的「项目知识」通道：用户手动沉淀，对话中由模型用工具即时写入，或在对话历史被压缩时自动提炼，之后每轮请求作为当轮现场的一部分发送给模型。

## 1. 目标与边界

- **目标**：让「项目约定、架构决策、踩过的坑、稳定环境事实」不随会话消失，也不用每轮重新解释。
- **不做**：不做向量检索、不做跨项目共享（除显式标为全局），不做逐条引用。记忆是提示词里的一小段固定文本，条数与字符都有硬上限。
- **不是设置**：记忆是数据，读写频率和生命周期都与模型 / 提示词设置不同，所以单独存储。

## 2. 数据模型

```kotlin
data class MemoryItem(
    val id: String,
    val title: String,
    val content: String,
    val keywords: List<String>,
    val projectBasePath: String, // 空串 = 全局记忆
    val updatedAt: Long,
)
```

`MemoryItem.appliesTo(basePath)` 是唯一的归属判定：

| 记忆归属 | 注入到哪个项目 |
| --- | --- |
| `projectBasePath` 为空 | 所有项目（全局） |
| `projectBasePath` 等于当前项目根路径 | 仅该项目 |

注入时用 `MemorySettings.itemsFor(project?.basePath)` 过滤，换项目不会串味；设置页列表仍显示全部条目，范围列用「全局 / 项目」徽标区分。

## 3. 存储

- `MemorySettings`（`@Service(APP)` + `@State(storages = [Storage("praxis-memory.xml")])`），落在 `praxis-memory.xml`。
- `State`：`enabled`（启用长期记忆）、`autoExtract`（自动提炼）、`entries`。
- `entries` 是可变 bean，读取时统一转成不可变 `MemoryItem`（按 `updatedAt` 倒序）。

### 3.1 并发约定

同一份 state 会被四类线程访问：设置页（EDT）、自动提炼（后台池）、请求组装（线程池，读）、平台自动保存（序列化线程）。因此：

- 所有读写都在 `MemorySettings` 内部的一把锁里完成；
- 日常改动一律「按 id / 字段」就地修改（`setEnabled` / `setAutoExtract` / `upsert` / `upsertAll` / `update` / `remove` / `clearAll`），**不做「读整表快照 → 写回整表」**——那份快照会抹掉期间由提炼写入的条目；整表覆写接口已删除，避免误用；
- `update` 带乐观锁：页面传入打开编辑时的 `updatedAt`，若条目在此期间被提炼合并过就返回 `Conflict` 而不覆盖，条目被删则返回 `Missing`；
- `getState()` 交给平台的是深拷贝，序列化遍历期间提炼可以继续追加，不会触发 `ConcurrentModificationException`。

## 4. 注入位置：`turn_context`，不放 system

记忆作为 `<turn_context>` 的最后一个字段发送：

```
<turn_context>
- Mode: craft
...
- Mentioned Files:
  - ide/src/main/kotlin/...
- Long-term Memory:
  - 上下文预算：预留回复 token 固定 1024，超预算时按整轮折叠最老的历史
</turn_context>
```

三条硬约束：

1. **不进静态 SystemMessage**：记忆可能在对话中途被写入，放进 system 会让整段前缀逐字节变化，此后每轮都从断点重新计费。放进当轮快照后，改动只影响新增的那条用户消息。
2. **随消息入历史**：历史只追加不重写，旧轮次里的记忆快照保持原样（和 Active File / Dirty Files 一样属于「本轮现场」）。
3. **为空整段省略**：未启用、没有记忆、或该项目没有匹配项时，字段不出现。

调用链：

```text
ChatComposePanel.send()
  → ConversationContextBuilder.assemble()
      → TurnContextBuilder.render(..., memory = LongTermMemory.lines(project?.basePath))
```

`TurnContextBuilder.build(project)` 的默认值同样取当前项目的记忆，因此设置页的「本轮上下文」预览与真实请求一致。

## 5. 注入上限

`LongTermMemory` 里两个常量：`MAX_ITEMS = 20`、`MAX_CHARS = 4000`。

- 每行 `标题：内容`，正文压成单行（跨行会被模型当成多条记忆）；
- 超出上限时按列表顺序截断，剩余条目本轮不发送；
- 这些 token 计入用户消息预算，超预算时由 `ContextPolicy` 按整轮折叠，不会额外占用预留回复额度。

## 6. 写入路径一：设置页

「设置 → Praxis → 记忆」：

- 增删改即时落盘（`isModified() = false`），没有「应用 / 取消」；删除与「清空全部」都有确认框。
- 页面不再持有权威数据：每次写入都调用 `MemorySettings` 的细粒度方法（开关 → `setEnabled` / `setAutoExtract`，删除 → `remove`，清空 → `clearAll`），写完用 `syncFromStore` 重读列表，因此期间自动提炼新增的条目不会被页面快照覆盖。
- **新增走 `upsert`**：同一归属下标题归一化相同即视为同一条，正文合并、关键词并集，避免手滑加出重复项。
- **编辑走 `update`（乐观锁）**：按 id 原地替换，但只在「条目自我打开编辑后没被改过」时才写：
  - 期间被提炼合并 → `Conflict`，刷新列表并提示重新编辑，绝不把合并结果写回旧内容；
  - 条目已被删除 → `Missing`，按新增存回，不丢用户写的内容。
- 归属默认带出当前打开的项目（设置页是应用级 Configurable，取第一个 open project），可在编辑器里改成全局。

## 7. 写入路径二：摘要后自动提炼

### 7.1 触发点

`ReActAgent.summarizeIfNearLimit` 在实测上下文超过窗口 90% 时压缩较早轮次，并发出 `AgentStreamEvent.HistorySummarized`。这是**信息即将永久离开上下文**的唯一时刻，能活到这一步的信息才值得跨会话保留。

`ChatComposePanel` 在写回摘要文件之后调用：

```kotlin
MemoryExtractor.extractAsync(project.basePath, event.summary)
```

### 7.2 输入只用摘要正文

- 不重发被折叠的原文：摘要在生成时已被要求保留「目标与约束、已确认结论、改过的文件与关键符号、失败原因」，提炼粒度与之匹配；
- 输入规模（≤ 800 字）与产出规模（≤ 3 条）相称，旁路请求 `maxTokens = 400` 封顶；
- 独立请求、独立线程（`executeOnPooledThread`），不占用主对话 token，也不改主对话历史，因此不影响前缀缓存。

### 7.3 输出与解析

模型按 `标题|关键词|内容` 每行一条输出，无内容时输出 `无`。`MemoryExtractor.parse` 容忍项目符号、编号与中英文竖线，缺字段的行直接丢弃；标题 ≤ 24 字、关键词 ≤ 4 个、内容 ≤ 120 字。

两类输出会被显式拒绝：

- **表头回显**：首字段为「标题 / title」或第二字段为「关键词 / keywords」的行不是记忆；
- **纯标点标题**：`normalizeTitle` 后为空串的标题会与所有同类条目碰撞，直接丢弃。

写入走 `MemorySettings.upsertAll(..., projectBasePath = 当前项目)`：一批结果在同一个锁里写完，设置页读到的永远是全有或全无；单批内的标题去重交给 `upsert`。

### 7.4 失败静默与前置校验

异常、无 API Key、开关关闭、上一次提炼仍在进行，都直接跳过；提炼是增益功能，不能影响当轮回答与后续工具步骤。另外两种输入校验：

- **项目根路径为空直接放弃**：没有 `projectBasePath` 就写不成项目记忆，落到「全局」会把一个项目的结论带给所有项目；
- **写入前复查开关**：请求在飞的过程中用户可能关掉「自动提炼记忆」，响应回来后先再查一次 `enabled()` / `autoExtract()` 才落库。

## 8. 写入路径三：工具调用

模型在对话中判断「这条结论下一轮还需要」时，直接调 `memory_write`：

| 参数 | 说明 |
| --- | --- |
| `title` | 主题名（≤ 24 字），同主题复用同一个标题，`upsert` 靠它判重合并 |
| `content` | 结论本身（≤ 300 字），只写是什么 / 为什么 |
| `keywords` | 空格分隔，≤ 6 个，单个 ≤ 16 字 |
| `scope` | `project`（默认，写当前项目）或 `global`（所有项目生效，需显式给）|

- **默认落到当前项目**：模型并不知道这条结论是否跨项目成立，`scope=global` 必须显式说明；`project.basePath` 为空时直接不写——宁可不记，也不造一条全局污染。
- **判重、合并、更新全部复用 `upsert`**：工具自己不维护列表，因此与设置页、提炼共用同一份并发约定（见 3.1）。
- **关闭时正常返回**：总开关关闭时返回一句「未写入，请不要重试」，而不是 `ok=false`——失败会诱发模型重试或向用户解释一通无关的报错。
- **新记忆从下一轮生效**：`turn_context` 在请求发出前就已生成，本轮看不到刚刚写入的条目；工具结果里已写明这一点，模型不会重复写。
- **Chat（只读）模式下不暴露**：`AgentPoolService` 在只读实例里 `unregister` 掉它，模型连工具都看不到；其余写工具仍由 `ReActAgent` 拦截。
- 同标题在另一个归属已有条目时，工具结果会提示「两条都会生效」，需要人工合并。

## 9. 去重与合并规则

- `normalizeTitle`：小写化 + 去空白与标点后比较，「前缀缓存」与「前缀缓存。」视为同一条；归一化后为空（纯标点标题）时退回原文比对，不会把所有同类条目合并成一条。
- 只在与**相同归属**（同项目或同为全局）的条目之间判重。
- `mergeContent`：同一标题视为「同一件事的当前状态」，只保留最新 2 条子句——先按 `；` 切分、去重，再 `takeLast(2)` 后拼接。这样新结论不会被截断掉，也不会无限累积矛盾结论。
- 关键词取并集，最多 6 个。
- 合并后的差异对模型可见：`memory_write` 命中已有条目时，工具结果会把合并后的正文一并回显。旧子句被挤掉、或粗标题把两个事实混在一起，模型当轮就能发现并换更细的标题重写。

## 10. 开关

| 设置项 | 作用 |
| --- | --- |
| 启用长期记忆 | 关闭后既不注入提示词，也不执行自动提炼，`memory_write` 直接返回未写入；列表内容保留 |
| 自动提炼记忆 | 只控制摘要后的提炼，关闭后仍保留手动新增与工具写入 |

## 11. 已知边界

- 自动提炼只看摘要，摘要没写进去的细节不会成为记忆；这是有意的取舍（成本与噪声）。
- 记忆是纯文本前缀，没有检索：20 条 / 4000 字符之后只能靠淘汰或人工整理；存储侧目前也没有总量上限。
- 设置页编辑改标题时不会与另一条同名记忆自动合并（只有新增走 `upsert`），需要手动整理。
- 提炼用单个 `running` 标志串行化：提炼尚未结束时再次触发摘要会被跳过，那一批信息不补写。
- 项目归属依赖项目根路径：项目移动目录后，原项目记忆不再匹配，需要手动改成全局或删掉。
- 工具写入取决于模型自己的判断：该记的没记、或把一次性的进度写成记忆，都只能靠在设置页里人工增删；提示词里已列出「该记 / 不该记」的判据。
- 尚未实现：记忆之间的相似度合并（目前只按标题）；记忆命中情况的可观测指标。

## 12. 相关文件

- `ide/src/main/kotlin/com/example/ide/settings/MemorySettings.kt` — 数据模型、归属过滤、`upsert`
- `ide/src/main/kotlin/com/example/ide/settings/MemoryConfigurable.kt` — 设置页（列表 / 编辑 / 开关）
- `ide/src/main/kotlin/com/example/ide/context/LongTermMemory.kt` — 注入行渲染与上限
- `ide/src/main/kotlin/com/example/ide/context/MemoryExtractor.kt` — 摘要后的提炼请求与解析
- `ide/src/main/kotlin/com/example/ide/tools/MemoryWriteTool.kt` — `memory_write` 工具（对话中即时写入）
- `ide/src/main/kotlin/com/example/ide/tools/PsiTools.kt` — 工具注册入口
- `ide/src/main/kotlin/com/example/ide/context/TurnContextBuilder.kt` — `Long-term Memory` 字段
- `ide/src/main/kotlin/com/example/ide/context/ConversationContextBuilder.kt` — 组装入口（按项目取记忆）
- `ide/src/main/kotlin/com/example/ide/chat/ChatComposePanel.kt` — 摘要事件的接线
- `core/src/main/kotlin/com/example/core/context/HistorySummarizer.kt` — 摘要触发口径

## 13. 验证

- `./gradlew :ide:compileKotlin`、`./gradlew :ide:buildPlugin` 通过。
- 手工：新增一条项目记忆 → 在该项目发问，`设置 → 提示词 → 本轮上下文` 中出现 `Long-term Memory` 字段；切到另一个项目，该字段不含这条记忆。
- 手工：长对话触发摘要后，等待一次提炼请求完成，设置页出现该项目的记忆；关闭「自动提炼记忆」后不再产生新条目。
- 手工：对模型说「记住：本项目用 corretto-17」→ 出现 `memory_write` 调用卡片，设置页新增一条归属当前项目的记忆；下一轮对话的 `Long-term Memory` 里出现它。关闭总开关后再试，工具返回「已关闭，本次未写入」。
