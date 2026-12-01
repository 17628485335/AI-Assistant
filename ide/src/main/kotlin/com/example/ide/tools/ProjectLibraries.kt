package com.example.ide.tools

import com.intellij.openapi.application.ReadAction
import com.intellij.openapi.project.Project
import com.intellij.openapi.roots.OrderEnumerator
import com.intellij.openapi.roots.OrderRootType
import com.intellij.openapi.util.io.FileUtil
import com.intellij.openapi.vfs.VirtualFile
import java.nio.file.Path

/**
 * 项目编译期真正用到的库根（jar 或 class 目录）及其挂载的 sources 根。
 *
 * 为什么不直接扫 ~/.m2：同一个类在缓存里常并存多个版本，模型要的是「这次编译用的那个」；
 * 而且 IDEA 已经知道 sources 挂在哪里，比猜 `-sources.jar` 的兄弟路径可靠。
 */
internal class LibraryRoot(val root: Path, val sources: List<Path>)

internal object ProjectLibraries {

    /** 加库/切分支改构建文件后最多 30 秒可见：既不会读到太旧的结论，也不必每次都过一遍项目模型。 */
    private const val TTL_MILLIS = 30_000L

    @Volatile private var cache: List<LibraryRoot> = emptyList()
    @Volatile private var cachedAt = 0L
    @Volatile private var cachedFor: Project? = null

    fun roots(project: Project): List<LibraryRoot> {
        val now = System.currentTimeMillis()
        if (cachedFor === project && now - cachedAt < TTL_MILLIS) return cache
        return synchronized(this) {
            if (cachedFor !== project || System.currentTimeMillis() - cachedAt >= TTL_MILLIS) {
                cache = collect(project)
                cachedFor = project
                cachedAt = System.currentTimeMillis()
            }
            cache
        }
    }

    private fun collect(project: Project): List<LibraryRoot> = runCatching {
        ReadAction.compute<List<LibraryRoot>, RuntimeException> {
            val byRoot = LinkedHashMap<String, LibraryRoot>()
            OrderEnumerator.orderEntries(project).librariesOnly().forEachLibrary { library ->
                val sources = library.getFiles(OrderRootType.SOURCES).mapNotNull { localPath(it) }
                library.getFiles(OrderRootType.CLASSES).forEach { file ->
                    val path = localPath(file) ?: return@forEach
                    byRoot.putIfAbsent(path.toString(), LibraryRoot(path, sources))
                }
                true
            }
            byRoot.values.toList()
        }
    }.getOrDefault(emptyList())

    /** jrt:// 与嵌套 jar 里的根没有本地路径，跳过即可。 */
    private fun localPath(file: VirtualFile): Path? = runCatching {
        if (!file.isInLocalFileSystem) null else Path.of(FileUtil.toSystemDependentName(file.path))
    }.getOrNull()
}
