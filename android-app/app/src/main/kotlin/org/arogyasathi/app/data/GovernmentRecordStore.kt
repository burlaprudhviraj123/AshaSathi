package org.arogyasathi.app.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

data class GovernmentHealthRecord(
    val id: String,
    val indicatorCode: Int,
    val indicator: String,
    val value: String,
    val unit: String,
    val geography: String,
    val geographicLevel: String,
    val reportingPeriod: String,
    val source: String,
    val retrievedAt: String,
)

/**
 * Atomic JSON store for synced MoSPI e-Sankhyiki MCP public health survey snapshots.
 * Stored under filesDir/mcp/government_records.json so it requires no SQLCipher schema bump.
 */
class GovernmentRecordStore(context: Context) {

    private val file: File = File(File(context.applicationContext.filesDir, "mcp"), "government_records.json")

    fun load(limit: Int = 500): List<GovernmentHealthRecord> {
        if (!file.exists()) return emptyList()
        return runCatching {
            val arr = JSONArray(file.readText(Charsets.UTF_8))
            val out = mutableListOf<GovernmentHealthRecord>()
            val count = minOf(arr.length(), limit)
            for (i in 0 until count) {
                val obj = arr.optJSONObject(i) ?: continue
                out.add(
                    GovernmentHealthRecord(
                        id = obj.optString("id"),
                        indicatorCode = obj.optInt("indicatorCode", 0),
                        indicator = obj.optString("indicator"),
                        value = obj.optString("value"),
                        unit = obj.optString("unit"),
                        geography = obj.optString("geography"),
                        geographicLevel = obj.optString("geographicLevel", "unknown"),
                        reportingPeriod = obj.optString("reportingPeriod"),
                        source = obj.optString("source"),
                        retrievedAt = obj.optString("retrievedAt"),
                    ),
                )
            }
            out
        }.getOrDefault(emptyList())
    }

    fun count(): Int {
        if (!file.exists()) return 0
        return runCatching { JSONArray(file.readText(Charsets.UTF_8)).length() }.getOrDefault(0)
    }

    fun replaceAll(records: List<GovernmentHealthRecord>) {
        file.parentFile?.mkdirs()
        val arr = JSONArray()
        for (r in records) {
            arr.put(
                JSONObject()
                    .put("id", r.id)
                    .put("indicatorCode", r.indicatorCode)
                    .put("indicator", r.indicator)
                    .put("value", r.value)
                    .put("unit", r.unit)
                    .put("geography", r.geography)
                    .put("geographicLevel", r.geographicLevel)
                    .put("reportingPeriod", r.reportingPeriod)
                    .put("source", r.source)
                    .put("retrievedAt", r.retrievedAt),
            )
        }
        val tmp = File(file.parentFile, "${file.name}.tmp")
        tmp.writeText(arr.toString(), Charsets.UTF_8)
        tmp.renameTo(file)
    }
}
