package com.example.ide.tools

import com.example.core.tool.ToolFailure
import com.example.core.tool.ToolIcons
import com.example.core.tool.ToolMeta
import com.example.core.tool.ToolOutput
import com.example.core.tool.ToolParam
import com.example.core.tool.ToolParams
import com.intellij.openapi.project.Project
import java.nio.file.Files

/**
 * 把图片真正送进对话。
 *
 * 为什么 tool 返回里不能直接塞 base64：OpenAI 协议的 tool 消息只接受文本。
 * 所以这里返回 [ToolOutput.images]，由 agent 在 tool 结果之后补一条带图消息
 * （见 ReActAgent），模型下一轮才真的「看见」。
 *
 * 体积与编码统一走 [ImageSupport]：和聊天框粘贴图片是同一条通道，
 * 不会出现「粘贴的图能发、read_image 的图被网关拒绝」。
 */
@ToolMeta(
    name = "read_image",
    description = "读取项目内的图片（png/jpg/jpeg/webp/gif）并附到对话里，" +
        "用于看设计稿、报错截图、UI 对比图。大图会自动缩小。",
    icon = ToolIcons.IMAGE,
    params = [
        ToolParam(name = ToolParams.CWD, description = ToolParams.CWD_DESCRIPTION),
        ToolParam(name = "path", description = "图片路径", required = true),
    ],
)
class ReadImageTool(private val project: Project) {

    fun handle(args: Map<String, Any?>): ToolOutput {
        val target = ToolPaths.resolveFile(project, args[ToolParams.CWD], args["path"])
        val extension = target.fileName.toString().substringAfterLast('.', "").lowercase()
        if (!ImageSupport.isSupported(extension)) {
            throw ToolFailure(
                "不支持的图片格式: ${extension.ifBlank { "(无扩展名)" }}（支持 ${ImageSupport.supportedLabel()}）。" +
                    "svg 是文本，请用 read_file。",
            )
        }
        val size = Files.size(target)
        if (size > ImageSupport.MAX_SOURCE_BYTES) {
            throw ToolFailure("图片太大（${size / 1024 / 1024}MB）。请先压缩，或截取需要的区域再看。")
        }
        val bytes = Files.readAllBytes(target)
        val source = ImageSupport.decode(bytes)
            ?: throw ToolFailure("无法解码图片（可能是 svg 或未压缩的 webp）。svg 请用 read_file。")

        val (encoded, mime) = ImageSupport.shrink(source)
        val relative = ToolPaths.relative(ToolPaths.root(project), target)
        return ToolOutput(
            text = "已读取 $relative（${source.width}×${source.height}，原文件 ${size / 1024}KB，" +
                "发送 ${encoded.size / 1024}KB）。图片已附在本条结果之后，直接据此回答。",
            images = listOf("data:$mime;base64," + java.util.Base64.getEncoder().encodeToString(encoded)),
        )
    }
}
