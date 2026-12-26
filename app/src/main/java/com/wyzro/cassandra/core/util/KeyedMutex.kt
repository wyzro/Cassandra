package com.wyzro.cassandra.core.util

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Per-key mutexes with reference counting: work for one key serializes,
 * work for different keys runs concurrently, and the map entry is removed
 * when the last user finishes, so it stays bounded by the number of keys
 * with work in flight. Not reentrant for the same key.
 */
internal class KeyedMutex {
    private class Entry {
        val mutex = Mutex()
        var references = 0
    }

    private val guard = Any()
    private val entries = mutableMapOf<String, Entry>()

    suspend fun <T> withLock(key: String, block: suspend () -> T): T {
        val entry = synchronized(guard) {
            entries.getOrPut(key) { Entry() }.also { it.references += 1 }
        }
        try {
            return entry.mutex.withLock { block() }
        } finally {
            synchronized(guard) {
                entry.references -= 1
                if (entry.references <= 0) entries.remove(key, entry)
            }
        }
    }
}
