package com.example.core
import com.example.core.context.ContextPolicy

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class ContextPolicyTest {

    @Test
    fun `input budget subtracts the reserved answer tokens`() {
        val budget = ContextPolicy.Budget(maxTokens = 4096, reserveForAnswer = 1024)
        assertEquals(3072, budget.tokenLimit)
    }

    @Test
    fun `token limit never goes negative`() {
        assertEquals(0, ContextPolicy.Budget(maxTokens = 100, reserveForAnswer = 4096).tokenLimit)
    }
}
