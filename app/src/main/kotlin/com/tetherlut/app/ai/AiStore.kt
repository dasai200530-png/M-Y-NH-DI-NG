package com.tetherlut.app.ai

import com.tetherlut.edit.AtomicFiles
import com.tetherlut.edit.EditJson
import com.tetherlut.edit.ai.AiConfig
import com.tetherlut.edit.ai.UsageCounter
import com.tetherlut.edit.ai.UsageData
import java.io.File
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Cấu hình AI (`config.json`) và số lượt gọi (`usage.json`) trong [dir]. Tệp hỏng → mặc định. */
class AiStore(private val dir: File, private val log: (String) -> Unit) {
    private val lock = Any()
    private val configFile = File(dir, "config.json")
    private val usageFile = File(dir, "usage.json")
    private var config: AiConfig = load(configFile, AiConfig.serializer()) { AiConfig() }.sanitized()
    private val _usage = MutableStateFlow(load(usageFile, UsageData.serializer()) { UsageData() })

    val usage: StateFlow<UsageData> = _usage.asStateFlow()

    fun config(): AiConfig = synchronized(lock) { config }

    fun setConfig(c: AiConfig) {
        synchronized(lock) {
            config = c.sanitized()
            save(configFile, EditJson.encodeToString(AiConfig.serializer(), config))
        }
    }

    /** Tính một lượt gọi vào [today] ("yyyy-MM-dd"); lưu ngay. */
    fun recordCall(today: String) {
        synchronized(lock) {
            _usage.value = UsageCounter.record(_usage.value, today)
            save(usageFile, EditJson.encodeToString(UsageData.serializer(), _usage.value))
        }
    }

    private fun save(file: File, text: String) {
        try {
            AtomicFiles.writeText(file, text)
        } catch (e: Exception) {
            log("AI: không ghi được ${file.name}: ${e.javaClass.simpleName}")
        }
    }

    private fun <T> load(file: File, ser: kotlinx.serialization.KSerializer<T>, default: () -> T): T {
        if (!file.exists()) return default()
        return try {
            EditJson.decodeFromString(ser, file.readText())
        } catch (e: Exception) {
            log("AI: ${file.name} hỏng, dùng mặc định")
            default()
        }
    }
}
