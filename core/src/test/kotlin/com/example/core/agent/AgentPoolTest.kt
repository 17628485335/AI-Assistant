package com.example.core.agent

import com.example.core.message.Message
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotSame
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Test

class AgentPoolTest {

    private class StubAgent : Agent {
        override fun run(userInput: String, initialContext: List<Message>, onToken: (String) -> Unit): AgentResult =
            AgentResult(emptyList(), "", 0)
    }

    @Test
    fun `same key returns cached agent`() {
        val pool = AgentPool<Agent>(maxSize = 4)
        val first = pool.getOrCreate("k") { StubAgent() }
        val second = pool.getOrCreate("k") { StubAgent() }

        assertSame(first, second)
        assertEquals(1, pool.size)
    }

    @Test
    fun `different keys create different agents`() {
        val pool = AgentPool<Agent>(maxSize = 4)
        val a = pool.getOrCreate("a") { StubAgent() }
        val b = pool.getOrCreate("b") { StubAgent() }

        assertNotSame(a, b)
        assertEquals(2, pool.size)
    }

    @Test
    fun `evicts least recently used when full`() {
        val pool = AgentPool<Agent>(maxSize = 2)
        val a = pool.getOrCreate("a") { StubAgent() }
        pool.getOrCreate("b") { StubAgent() }
        pool.getOrCreate("a") { StubAgent() } // a 成为最近使用
        val c = pool.getOrCreate("c") { StubAgent() } // 应淘汰 b

        assertSame(a, pool.getOrCreate("a") { StubAgent() })
        assertNotSame(c, pool.getOrCreate("b") { StubAgent() })
        assertEquals(2, pool.size)
    }

    @Test
    fun `clear removes all agents`() {
        val pool = AgentPool<Agent>()
        pool.getOrCreate("a") { StubAgent() }
        pool.getOrCreate("b") { StubAgent() }

        pool.clear()

        assertEquals(0, pool.size)
    }
}
