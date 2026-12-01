package com.example.core
import com.example.core.tool.Tool
import com.example.core.tool.ToolParam
import com.example.core.tool.ToolParamType
import com.example.core.tool.ToolMeta
import com.example.core.tool.ToolProvider
import com.example.core.tool.ToolContext
import com.example.core.tool.ToolRegistry

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

object TestContext : ToolContext

@ToolMeta(
    name = "greet",
    description = "打招呼",
    params = [ToolParam(name = "who", description = "名字", required = true)],
)
class GreetTool {
    fun handle(args: Map<String, Any?>) = "hi ${args["who"]}"
}

class TestProvider : ToolProvider {
    override fun provide(context: ToolContext) = listOf(
        Tool.of<GreetTool> { GreetTool().handle(it) },
    )
}

class AutoRegisterTest {

    @Test
    fun `tool spec is built from annotation`() {
        val tool = Tool.of<GreetTool> { GreetTool().handle(it) }

        assertEquals("greet", tool.spec.name)
        assertEquals("打招呼", tool.spec.description)
        assertEquals(ToolParamType.STRING, tool.spec.parameters["who"]?.type)
        assertEquals(listOf("who"), tool.spec.required)
        assertEquals("hi bob", tool.handler(mapOf("who" to "bob")).text)
    }

    @Test
    fun `provider is auto discovered`() {
        val registry = ToolRegistry()

        registry.autoRegister(TestContext)

        assertTrue(registry.execute("greet", """{"who":"bob"}""").ok)
        assertEquals(
            "hi bob",
            registry.execute("greet", """{"who":"bob"}""").content,
        )
    }
}
