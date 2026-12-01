package com.example.core
import com.example.core.context.ContextPolicy

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class ContextPolicyTest {

    @Test
    fun `input budget equals the whole window`() {
        assertEquals(4096, ContextPolicy.Budget(maxTokens = 4096).tokenLimit)
    }

    @Test
    fun `token limit never goes negative`() {
        assertEquals(0, ContextPolicy.Budget(maxTokens = -1).tokenLimit)
    }
}
