package com.example.core.agent

class AgentPool<T : Agent>(private val maxSize: Int = 8) {

    private val lock = Any()
    private val agents = object : LinkedHashMap<String, T>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, T>?): Boolean = size > maxSize
    }

    fun getOrCreate(key: String, factory: () -> T): T = synchronized(lock) {
        agents[key] ?: factory().also { agents[key] = it }
    }

    fun clear() = synchronized(lock) { agents.clear() }

    val size: Int get() = synchronized(lock) { agents.size }
}
