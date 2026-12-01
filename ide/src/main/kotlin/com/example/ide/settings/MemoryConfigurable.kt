package com.example.ide.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ide.settings.ui.HGap
import com.example.ide.settings.ui.HintText
import com.example.ide.settings.ui.IconAction
import com.example.ide.settings.ui.PageDescription
import com.example.ide.settings.ui.PrimaryButton
import com.example.ide.settings.ui.SecondaryButton
import com.example.ide.settings.ui.SectionHeader
import com.example.ide.settings.ui.Separator
import com.example.ide.settings.ui.SettingsGlyph
import com.example.ide.settings.ui.SettingsIcons
import com.example.ide.settings.ui.SettingsPage
import com.example.ide.settings.ui.SettingsTextArea
import com.example.ide.settings.ui.SettingsTextField
import com.example.ide.settings.ui.jewelSettingsPanel
import com.example.ide.settings.ui.settingsBorder
import com.example.ide.settings.ui.settingsFieldBackground
import com.example.ide.settings.ui.settingsMuted
import com.example.ide.settings.ui.settingsSelection
import com.example.ide.settings.ui.settingsText
import com.intellij.openapi.options.Configurable
import com.intellij.openapi.project.ProjectManager
import com.intellij.openapi.ui.Messages
import com.example.ide.ui.themeColor
import java.io.File
import javax.swing.JComponent
import org.jetbrains.jewel.ui.component.Checkbox

/** 一页显示的记忆条数：与参考页一致，超出后靠底部分页切换。 */
private const val PAGE_SIZE = 10

/** 一条记忆最多保留的关键词数：再多会挤掉标题，检索收益也很小。 */
private const val MAX_KEYWORDS = 6

/** 关键词分隔符：中英文逗号、顿号、分号与空白都认。 */
private val KEYWORD_SEPARATOR = Regex("[\\s,，、;；]+")

private val scopeColumnWidth = 76.dp
private val actionColumnWidth = 64.dp

/** 适用范围徽标的底色 / 文字色，浅色主题用实心绿，深色主题降低亮度以免刺眼。 */
private val scopeBadgeBackground: Color
    get() = themeColor(0xFF3F9E5B, 0xFF37794D)
private val scopeBadgeForeground: Color
    get() = themeColor(0xFFFFFFFF, 0xFFDDF3E3)
private val keywordChipBackground: Color
    get() = themeColor(0xFFF1F3F5, 0xFF36393D)
private val tableHeaderBackground: Color
    get() = themeColor(0xFFF6F7F8, 0xFF323539)

/** 新增 / 编辑弹层的编辑态：只在页面里存在，点「保存」才写回 [MemorySettings]。 */
private class MemoryDraft(
    val id: String,
    title: String = "",
    keywords: String = "",
    content: String = "",
    projectBasePath: String = "",
    /** 打开编辑时这条记忆的 updatedAt：保存时用它判断期间是否被自动提炼改过；新增为 0。 */
    val baseUpdatedAt: Long = 0L,
    val isNew: Boolean = true,
) {
    var title by mutableStateOf(title)
    var keywords by mutableStateOf(keywords)
    var content by mutableStateOf(content)

    /** 归属项目根路径；空串表示全局。新增时默认带出当前项目，可在编辑器里改成全局。 */
    var projectBasePath by mutableStateOf(projectBasePath)
}

/**
 * 「长期记忆」页的编辑态。
 *
 * 增删改都是即时落盘（走 [MemorySettings] 的细粒度写入方法）：记忆是数据而不是配置，
 * 没有「应用 / 取消」这一层，删除前用确认框兜底；[MemoryConfigurable.reset] 只负责重新读盘。
 */
private class MemoryPageState(private val store: MemorySettings) {

    /**
     * 设置页是应用级 Configurable，拿不到 project 参数：
     * 取当前打开的第一个项目作为「当前项目」，决定新记忆的默认归属。
     */
    val currentProjectPath: String? = ProjectManager.getInstance().openProjects.firstOrNull()?.basePath

    val items = mutableStateListOf<MemoryItem>()
    var enabled by mutableStateOf(store.enabled())
        private set
    var autoExtract by mutableStateOf(store.autoExtract())
        private set
    var pageIndex by mutableStateOf(0)
        private set
    var draft by mutableStateOf<MemoryDraft?>(null)
        private set
    var expandedId by mutableStateOf<String?>(null)
        private set

    init {
        reload()
    }

    val pageCount: Int
        get() = if (items.isEmpty()) 1 else (items.size + PAGE_SIZE - 1) / PAGE_SIZE

    fun visibleItems(): List<MemoryItem> =
        items.drop(pageIndex * PAGE_SIZE).take(PAGE_SIZE)

    fun reload() {
        items.clear()
        items += store.items()
        enabled = store.enabled()
        autoExtract = store.autoExtract()
        pageIndex = 0
        draft = null
        expandedId = null
    }

    fun changeEnabled(value: Boolean) {
        enabled = value
        // 只改开关：列表不参与写入，避免用页面快照抹掉期间自动提炼新增的条目。
        store.setEnabled(value)
    }

    fun changeAutoExtract(value: Boolean) {
        autoExtract = value
        store.setAutoExtract(value)
    }

    fun toggleExpanded(id: String) {
        expandedId = if (expandedId == id) null else id
    }

    fun startNew() {
        expandedId = null
        draft = MemoryDraft(id = MemorySettings.newId(), projectBasePath = currentProjectPath.orEmpty())
    }

    fun startEdit(item: MemoryItem) {
        expandedId = null
        draft = MemoryDraft(
            id = item.id,
            title = item.title,
            keywords = item.keywords.joinToString(" "),
            content = item.content,
            projectBasePath = item.projectBasePath,
            baseUpdatedAt = item.updatedAt,
            isNew = false,
        )
    }

    fun cancelEdit() {
        draft = null
    }

    fun saveDraft() {
        val current = draft ?: return
        val title = current.title.trim()
        val content = current.content.trim()
        // 标题和正文都为空等于没有记忆，保存按钮此时也是禁用的。
        if (title.isEmpty() || content.isEmpty()) return
        val item = MemoryItem(
            id = current.id,
            title = title,
            content = content,
            keywords = parseKeywords(current.keywords),
            projectBasePath = current.projectBasePath,
            updatedAt = System.currentTimeMillis(),
        )
        // 新增走 upsert（同标题合并）；编辑走带乐观锁的 update，不覆盖期间被提炼改过的内容。
        // 三种情况都重读列表：页面不再持有权威数据。
        draft = null
        if (current.isNew) {
            syncFromStore(store.upsert(item).id)
            return
        }
        when (val result = store.update(item, current.baseUpdatedAt)) {
            is MemoryUpdate.Saved -> syncFromStore(result.item.id)
            MemoryUpdate.Missing -> {
                // 条目在编辑期间被删（另一个窗口删了 / 清空了）：按新增存回，不丢用户写的内容。
                syncFromStore(store.upsert(item.copy(id = MemorySettings.newId())).id)
                notifyMemoryChanged("这条记忆在编辑期间已被删除，已按新增保存。")
            }
            is MemoryUpdate.Conflict -> {
                syncFromStore(result.current.id)
                notifyMemoryChanged("这条记忆在编辑期间已被自动提炼更新，已刷新为最新内容，请重新编辑。")
            }
        }
    }

    fun delete(id: String) {
        store.remove(id)
        items.removeAll { it.id == id }
        if (draft?.id == id) draft = null
        if (expandedId == id) expandedId = null
        pageIndex = pageIndex.coerceAtMost(pageCount - 1)
    }

    fun clearAll() {
        store.clearAll()
        items.clear()
        draft = null
        expandedId = null
        pageIndex = 0
    }

    fun goTo(index: Int) {
        pageIndex = index.coerceIn(0, pageCount - 1)
    }

    /** upsert / update 后重读整份列表，并把页码定位到 [focusId] 所在页。 */
    private fun syncFromStore(focusId: String) {
        items.clear()
        items += store.items()
        enabled = store.enabled()
        autoExtract = store.autoExtract()
        expandedId = null
        val index = items.indexOfFirst { it.id == focusId }
        pageIndex = (if (index >= 0) index else 0) / PAGE_SIZE
    }
}

/** 「记忆」设置页：Compose + Jewel 渲染，长期记忆列表支持增删改与分页。 */
class MemoryConfigurable : Configurable {

    private var state: MemoryPageState? = null

    override fun getDisplayName(): String = "记忆"

    override fun createComponent(): JComponent {
        val page = MemoryPageState(MemorySettings.getInstance())
        state = page
        return jewelSettingsPanel { MemoryPage(page) }
    }

    /** 增删改即时生效，对话框不出现「应用」这一层。 */
    override fun isModified(): Boolean = false

    override fun apply() = Unit

    override fun reset() {
        state?.reload()
    }
}

@Composable
private fun MemoryPage(page: MemoryPageState) {
    SettingsPage {
        PageDescription("记忆可以帮助 Praxis 理解当前项目的上下文。长期记忆会跨会话保留，参与后续对话；除手动新增与自动提炼，Praxis 也会在对话中把值得记住的结论写进来。")

        Row(verticalAlignment = Alignment.CenterVertically) {
            Checkbox(checked = page.enabled, onCheckedChange = { value -> page.changeEnabled(value) })
            HGap(6.dp)
            BasicText(
                text = "启用长期记忆",
                style = TextStyle(fontSize = 12.sp, color = settingsText),
            )
        }
        Spacer(Modifier.height(4.dp))
        HintText("开启后，全局记忆与当前项目的记忆会随每轮请求一起发送；关闭后 Praxis 完全不使用它们，列表内容不受影响。")
        Spacer(Modifier.height(6.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Checkbox(checked = page.autoExtract, onCheckedChange = { value -> page.changeAutoExtract(value) })
            HGap(6.dp)
            BasicText(
                text = "自动提炼记忆",
                style = TextStyle(fontSize = 12.sp, color = settingsText),
            )
        }
        Spacer(Modifier.height(4.dp))
        HintText("对话历史被压缩时，用一次轻量请求把其中的结论沉淀成长期记忆；关闭后只保留手动新增与对话中的工具写入。")

        SectionHeader("长期记忆")
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            BasicText(
                text = "记忆列表",
                style = TextStyle(fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = settingsText),
            )
            Spacer(Modifier.weight(1f))
            SecondaryButton("新增") { page.startNew() }
            HGap(8.dp)
            SecondaryButton("刷新") { page.reload() }
            HGap(8.dp)
            SecondaryButton("清空全部", enabled = page.items.isNotEmpty()) { confirmClearAll(page) }
        }
        Spacer(Modifier.height(8.dp))

        page.draft?.let { draft ->
            MemoryEditor(
                draft = draft,
                currentProjectPath = page.currentProjectPath,
                onSave = { page.saveDraft() },
                onCancel = { page.cancelEdit() },
            )
            Spacer(Modifier.height(10.dp))
        }

        MemoryTable(page)
    }
}

@Composable
private fun MemoryTable(page: MemoryPageState) {
    val shape = RoundedCornerShape(4.dp)
    Column(Modifier.fillMaxWidth().clip(shape).border(1.dp, settingsBorder, shape)) {
        MemoryTableHeader()
        Separator()
        val visible = page.visibleItems()
        if (visible.isEmpty()) {
            Box(Modifier.fillMaxWidth().padding(vertical = 20.dp), contentAlignment = Alignment.Center) {
                BasicText(
                    text = "还没有长期记忆，点击「新增」添加一条。",
                    style = TextStyle(fontSize = 11.sp, color = settingsMuted),
                )
            }
        } else {
            visible.forEachIndexed { index, item ->
                if (index > 0) Separator()
                MemoryRow(
                    item = item,
                    expanded = page.expandedId == item.id,
                    onToggle = { page.toggleExpanded(item.id) },
                    onEdit = { page.startEdit(item) },
                    onDelete = { page.delete(item.id) },
                )
            }
        }
    }
    if (page.pageCount > 1) {
        MemoryPager(page)
    }
}

@Composable
private fun MemoryTableHeader() {
    Row(
        Modifier.fillMaxWidth().background(tableHeaderBackground).padding(horizontal = 10.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        HeaderCell("标题", Modifier.weight(1f))
        HeaderCell("范围", Modifier.width(scopeColumnWidth))
        HeaderCell("关键词", Modifier.weight(1.2f))
        HeaderCell("操作", Modifier.width(actionColumnWidth))
    }
}

@Composable
private fun HeaderCell(text: String, modifier: Modifier) {
    BasicText(modifier = modifier, text = text, style = TextStyle(fontSize = 11.sp, color = settingsMuted))
}

@Composable
private fun MemoryRow(
    item: MemoryItem,
    expanded: Boolean,
    onToggle: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
) {
    Column(Modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth().padding(start = 10.dp, end = 10.dp, top = 7.dp, bottom = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // 标题单行省略：列表要对齐，完整正文点一下标题展开。
            BasicText(
                text = item.title,
                style = TextStyle(fontSize = 12.sp, color = settingsText),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f).clickable(onClick = onToggle).padding(end = 12.dp),
            )
            Box(Modifier.width(scopeColumnWidth)) {
                ScopeBadge(if (item.projectBasePath.isBlank()) "全局" else "项目")
            }
            Row(
                // 关键词列宽有限：超过两枚就折成「+N」，再宽宁可截掉也不挤掉标题。
                Modifier.weight(1.2f).clipToBounds().padding(end = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                item.keywords.take(2).forEach { keyword -> KeywordChip(keyword) }
                if (item.keywords.size > 2) KeywordChip("+${item.keywords.size - 2}")
            }
            Row(Modifier.width(actionColumnWidth), verticalAlignment = Alignment.CenterVertically) {
                IconAction(SettingsIcons.PENCIL, onClick = onEdit)
                HGap(4.dp)
                IconAction(SettingsIcons.TRASH, onClick = onDelete)
            }
        }
        if (expanded) {
            BasicText(
                text = item.content,
                style = TextStyle(fontSize = 11.sp, lineHeight = 17.sp, color = settingsMuted),
                modifier = Modifier.fillMaxWidth().padding(start = 10.dp, end = 10.dp, bottom = 9.dp),
            )
        }
    }
}

@Composable
private fun ScopeBadge(label: String) {
    Box(
        Modifier
            .clip(RoundedCornerShape(3.dp))
            .background(scopeBadgeBackground)
            .padding(horizontal = 7.dp, vertical = 2.dp),
    ) {
        BasicText(text = label, style = TextStyle(fontSize = 10.sp, color = scopeBadgeForeground))
    }
}

@Composable
private fun KeywordChip(text: String) {
    Box(
        Modifier
            .widthIn(max = 76.dp)
            .clip(RoundedCornerShape(3.dp))
            .background(keywordChipBackground)
            .padding(horizontal = 6.dp, vertical = 2.dp),
    ) {
        BasicText(
            text = text,
            style = TextStyle(fontSize = 10.sp, color = settingsMuted),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun MemoryPager(page: MemoryPageState) {
    Row(
        Modifier.fillMaxWidth().padding(top = 10.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        PagerButton(
            icon = SettingsIcons.CHEVRON_LEFT,
            enabled = page.pageIndex > 0,
            onClick = { page.goTo(page.pageIndex - 1) },
        )
        Spacer(Modifier.width(10.dp))
        BasicText(
            text = "${page.pageIndex + 1} / ${page.pageCount}",
            style = TextStyle(fontSize = 11.sp, color = settingsText),
        )
        Spacer(Modifier.width(10.dp))
        PagerButton(
            icon = SettingsIcons.CHEVRON_RIGHT,
            enabled = page.pageIndex < page.pageCount - 1,
            onClick = { page.goTo(page.pageIndex + 1) },
        )
    }
}

@Composable
private fun PagerButton(icon: String, enabled: Boolean, onClick: () -> Unit) {
    val shape = RoundedCornerShape(3.dp)
    Box(
        Modifier
            .size(26.dp)
            .clip(shape)
            .background(if (enabled) settingsFieldBackground else Color.Transparent)
            .border(1.dp, settingsBorder, shape)
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        SettingsGlyph(icon, 12.dp, if (enabled) settingsText else settingsMuted.copy(alpha = 0.4f))
    }
}

@Composable
private fun MemoryEditor(
    draft: MemoryDraft,
    currentProjectPath: String?,
    onSave: () -> Unit,
    onCancel: () -> Unit,
) {
    val shape = RoundedCornerShape(4.dp)
    Column(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(settingsSelection.copy(alpha = 0.45f))
            .border(1.dp, settingsBorder, shape)
            .padding(horizontal = 12.dp, vertical = 10.dp),
    ) {
        BasicText(
            text = if (draft.isNew) "新增记忆" else "编辑记忆",
            style = TextStyle(fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = settingsText),
        )
        Spacer(Modifier.height(8.dp))
        EditorField("标题") {
            SettingsTextField(
                value = draft.title,
                onValueChange = { draft.title = it },
                modifier = Modifier.fillMaxWidth(),
                placeholder = "一句话概括这条记忆",
            )
        }
        EditorField("关键词") {
            SettingsTextField(
                value = draft.keywords,
                onValueChange = { draft.keywords = it },
                modifier = Modifier.fillMaxWidth(),
                placeholder = "用空格或逗号分隔，例如 缓存 前缀命中",
            )
        }
        EditorField("归属") {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Checkbox(
                    checked = draft.projectBasePath.isNotBlank(),
                    onCheckedChange = { scoped ->
                        draft.projectBasePath = when {
                            !scoped -> ""
                            draft.projectBasePath.isNotBlank() -> draft.projectBasePath
                            else -> currentProjectPath.orEmpty()
                        }
                    },
                )
                HGap(6.dp)
                BasicText(
                    text = scopeDescription(draft.projectBasePath),
                    style = TextStyle(fontSize = 11.sp, color = settingsMuted),
                )
            }
        }
        EditorField("内容") {
            SettingsTextArea(
                value = draft.content,
                onValueChange = { draft.content = it },
                minHeight = 72.dp,
            )
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            SecondaryButton("取消", onClick = onCancel)
            HGap(8.dp)
            PrimaryButton(
                text = "保存",
                enabled = draft.title.isNotBlank() && draft.content.isNotBlank(),
                onClick = onSave,
            )
        }
    }
}

/** 归属说明：目录名比整条路径好读，且能一眼看出注入到哪个项目。 */
private fun scopeDescription(path: String): String =
    if (path.isBlank()) "所有项目（全局记忆）" else "仅 ${File(path).name}（项目记忆）"

@Composable
private fun EditorField(label: String, field: @Composable () -> Unit) {
    BasicText(text = label, style = TextStyle(fontSize = 11.sp, color = settingsMuted))
    Spacer(Modifier.height(4.dp))
    field()
    Spacer(Modifier.height(8.dp))
}

/** 编辑期间数据被改动时的提示：刷新后需要重新编辑，不能让人以为已经保存成功。 */
private fun notifyMemoryChanged(message: String) {
    Messages.showInfoMessage(message, "记忆已更新")
}

/** 清空是不可撤销的批量删除，先让用户确认一次。 */
private fun confirmClearAll(page: MemoryPageState) {
    val confirmed = Messages.showYesNoDialog(
        "将删除全部 ${page.items.size} 条长期记忆，删除后无法恢复。",
        "清空全部记忆",
        "清空",
        "取消",
        Messages.getWarningIcon(),
    ) == Messages.YES
    if (confirmed) page.clearAll()
}

private fun parseKeywords(raw: String): List<String> =
    raw.split(KEYWORD_SEPARATOR)
        .map { it.trim() }
        .filter { it.isNotEmpty() }
        .distinct()
        .take(MAX_KEYWORDS)
