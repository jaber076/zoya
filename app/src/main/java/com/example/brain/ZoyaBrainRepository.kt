package com.example.brain

import android.content.Context
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.util.UUID

/**
 * Private on-device repository for Zoya Brain (likes, dislikes, and personal memories).
 * Works completely offline with instant persistence and zero sign-in or cloud setup.
 */
class ZoyaBrainRepository(context: Context) {

    private val appContext: Context = context.applicationContext

    fun observeMemories(): Flow<List<BrainMemory>> = channelFlow {
        send(readAllInternal())
        val refreshJob = launch {
            refreshSignal.collect {
                send(readAllInternal())
            }
        }
        refreshJob.join()
    }.flowOn(Dispatchers.IO)

    suspend fun getMemoriesOnce(): List<BrainMemory> = withContext(Dispatchers.IO) {
        readAllInternal()
    }

    suspend fun addMemory(
        category: BrainCategory,
        content: String,
        source: BrainSource = BrainSource.MANUAL
    ): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            val trimmed = content.trim()
            require(trimmed.isNotEmpty()) { "Please write something for Zoya to remember." }
            require(trimmed.length <= MAX_CONTENT_LENGTH) { "Keep memories under $MAX_CONTENT_LENGTH characters." }
            require(!containsSensitiveCredentials(trimmed)) {
                "Passwords, OTP, PIN aur card numbers privacy ke liye save nahi hote."
            }

            val now = System.currentTimeMillis().toString()
            val entry = BrainMemory(
                id = UUID.randomUUID().toString(),
                userId = "local",
                category = category.wireValue,
                content = trimmed,
                source = source.wireValue,
                createdAt = now,
                updatedAt = now
            )

            storageMutex.withLock {
                val current = readAllUnsafe().toMutableList()
                current.add(0, entry)
                writeAllUnsafe(current)
            }
            notifyChanged()
            Result.success(Unit)
        } catch (e: Exception) {
            Log.w(TAG, "Add memory failed: ${e.message}")
            Result.failure(e)
        }
    }

    suspend fun updateMemory(
        memoryId: String,
        category: BrainCategory,
        content: String,
        source: BrainSource = BrainSource.MANUAL
    ): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            require(memoryId.isNotBlank()) { "Memory ID cannot be blank." }
            val trimmed = content.trim()
            require(trimmed.isNotEmpty()) { "Memory content cannot be empty." }
            require(trimmed.length <= MAX_CONTENT_LENGTH) { "Keep memories under $MAX_CONTENT_LENGTH characters." }

            val now = System.currentTimeMillis().toString()
            storageMutex.withLock {
                val current = readAllUnsafe().toMutableList()
                val idx = current.indexOfFirst { it.id == memoryId }
                if (idx >= 0) {
                    val old = current[idx]
                    current.removeAt(idx)
                    current.add(
                        0,
                        old.copy(
                            category = category.wireValue,
                            content = trimmed,
                            source = source.wireValue,
                            updatedAt = now
                        )
                    )
                    writeAllUnsafe(current)
                }
            }
            notifyChanged()
            Result.success(Unit)
        } catch (e: Exception) {
            Log.w(TAG, "Update memory failed: ${e.message}")
            Result.failure(e)
        }
    }

    suspend fun deleteMemory(memoryId: String): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            require(memoryId.isNotBlank()) { "Memory ID cannot be blank." }
            storageMutex.withLock {
                val filtered = readAllUnsafe().filterNot { it.id == memoryId }
                writeAllUnsafe(filtered)
            }
            notifyChanged()
            Result.success(Unit)
        } catch (e: Exception) {
            Log.w(TAG, "Delete memory failed: ${e.message}")
            Result.failure(e)
        }
    }

    suspend fun saveOrUpdateVoiceMemory(
        category: BrainCategory,
        content: String
    ): Result<String> = withContext(Dispatchers.IO) {
        if (!isAutoMemoryEnabled(appContext)) {
            return@withContext Result.success(
                "Auto-memory saving is currently paused in Settings (Yaaddasht). Did not auto-save."
            )
        }
        val trimmed = content.trim().take(MAX_CONTENT_LENGTH)
        if (trimmed.isEmpty()) {
            return@withContext Result.failure(IllegalArgumentException("Memory content cannot be empty."))
        }
        if (containsSensitiveCredentials(trimmed)) {
            return@withContext Result.success(
                "Blocked saving sensitive info: Passwords, OTP, PIN and card numbers are never stored in memory."
            )
        }

        val existing = readAllInternal()
        val normalizedNew = trimmed.lowercase()
        val match = existing.firstOrNull { item ->
            val normalizedExisting = item.content.trim().lowercase()
            normalizedExisting == normalizedNew ||
                (normalizedExisting.length >= 4 && normalizedNew.contains(normalizedExisting)) ||
                (normalizedNew.length >= 4 && normalizedExisting.contains(normalizedNew))
        }

        if (match != null && match.id.isNotBlank()) {
            updateMemory(
                memoryId = match.id,
                category = category,
                content = trimmed,
                source = BrainSource.VOICE
            ).map { "Updated ${category.badgeLabel}: $trimmed" }
        } else {
            addMemory(
                category = category,
                content = trimmed,
                source = BrainSource.VOICE
            ).map { "Saved ${category.badgeLabel}: $trimmed" }
        }
    }

    suspend fun removeVoiceMemory(queryText: String): Result<Int> = withContext(Dispatchers.IO) {
        val normalizedQuery = queryText.trim().lowercase()
        if (normalizedQuery.isEmpty()) return@withContext Result.success(0)

        var removedCount = 0
        storageMutex.withLock {
            val current = readAllUnsafe()
            val remaining = current.filterNot { item ->
                val matches = item.content.trim().lowercase().contains(normalizedQuery)
                if (matches) removedCount++
                matches
            }
            if (removedCount > 0) {
                writeAllUnsafe(remaining)
            }
        }
        if (removedCount > 0) {
            notifyChanged()
        }
        Result.success(removedCount)
    }

    private suspend fun readAllInternal(): List<BrainMemory> = storageMutex.withLock {
        readAllUnsafe()
    }

    private fun readAllUnsafe(): List<BrainMemory> {
        val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val raw = prefs.getString(KEY_MEMORIES_JSON, null)?.trim().orEmpty()
        if (raw.isEmpty()) return emptyList()
        return try {
            json.decodeFromString<List<BrainMemory>>(raw)
        } catch (e: Exception) {
            Log.w(TAG, "Failed to decode local Brain memories: ${e.message}")
            emptyList()
        }
    }

    private fun writeAllUnsafe(items: List<BrainMemory>) {
        val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val encoded = json.encodeToString(items)
        prefs.edit().putString(KEY_MEMORIES_JSON, encoded).apply()
    }

    companion object {
        private const val TAG = "ZoyaBrainLocal"
        private const val PREFS_NAME = "ZoyaLocalBrain"
        private const val ZOYA_PREFS_NAME = "ZoyaPrefs"
        private const val KEY_AUTO_MEMORY_ENABLED = "zoya_auto_memory_enabled"
        private const val KEY_MEMORIES_JSON = "brain_memories_json"
        const val MAX_CONTENT_LENGTH = 240

        private val json = Json {
            ignoreUnknownKeys = true
            coerceInputValues = true
            encodeDefaults = true
        }
        private val storageMutex = Mutex()
        private val refreshSignal = MutableSharedFlow<Unit>(extraBufferCapacity = 1)

        fun isAutoMemoryEnabled(context: Context): Boolean {
            return context.getSharedPreferences(ZOYA_PREFS_NAME, Context.MODE_PRIVATE)
                .getBoolean(KEY_AUTO_MEMORY_ENABLED, true)
        }

        fun setAutoMemoryEnabled(context: Context, enabled: Boolean) {
            context.getSharedPreferences(ZOYA_PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putBoolean(KEY_AUTO_MEMORY_ENABLED, enabled)
                .apply()
        }

        fun containsSensitiveCredentials(text: String): Boolean {
            val lower = text.lowercase()
            if (Regex("\\b(password|passcode|otp|pin|cvv|cvc|atm\\s*pin|upi\\s*pin|mpin|card\\s*number|debit\\s*card|credit\\s*card)\\b")
                    .containsMatchIn(lower)
            ) {
                return true
            }
            val digitsOnly = text.replace(Regex("[\\s-]+"), "")
            if (Regex("\\d{13,19}").containsMatchIn(digitsOnly)) {
                return true
            }
            return false
        }

        fun notifyChanged() {
            refreshSignal.tryEmit(Unit)
        }
    }
}
