package org.arogyasathi.app.sync

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.arogyasathi.app.data.GovernmentHealthRecord
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

data class GovernmentConnectionStatus(
    val connected: Boolean,
    val source: String,
    val availableIndicators: Int,
    val message: String,
)

data class GovernmentSyncResult(
    val recordCount: Int,
    val source: String,
    val retrievedAt: String,
    val records: List<GovernmentHealthRecord>,
)

/**
 * Client for the MoSPI e-Sankhyiki MCP bridge hosted on Railway.
 */
class GovernmentMcpClient(
    private val baseUrl: () -> String = { DEFAULT_BASE_URL },
) {
    companion object {
        const val DEFAULT_BASE_URL = "https://ashasathi-mospi-mcp-production.up.railway.app"
    }

    suspend fun connect(): GovernmentConnectionStatus = withContext(Dispatchers.IO) {
        val response = getJson("${baseUrl().trimEnd('/')}/api/mospi/health-overview/?product=nss71h")
        val indicators = response.optJSONArray("available_indicators")?.length() ?: 0
        GovernmentConnectionStatus(
            connected = true,
            source = response.optString("source", "MoSPI e-Sankhyiki MCP Server"),
            availableIndicators = indicators,
            message = "Government MCP connected",
        )
    }

    suspend fun syncSnapshot(
        onProgress: ((page: Int, totalPages: Int, loaded: Int) -> Unit)? = null,
    ): GovernmentSyncResult = withContext(Dispatchers.IO) {
        val all = mutableListOf<GovernmentHealthRecord>()
        var page = 1
        var totalPages = 1
        var source = "MoSPI e-Sankhyiki MCP Server"
        var retrievedAt = ""

        do {
            if (page > 1) delay(1_050)
            val response = getJsonWithRetry(
                "${baseUrl().trimEnd('/')}/api/mospi/products/nss71h/?page=$page&page_size=500",
            )
            source = response.optString("source", source)
            val pagination = response.optJSONObject("pagination")
            totalPages = pagination?.optInt("total_pages", 1)?.coerceAtLeast(1) ?: 1
            val records = response.optJSONArray("records")
                ?: throw IllegalStateException("Government MCP snapshot response has no records.")
            if (retrievedAt.isBlank()) retrievedAt = response.optString("retrieved_at", "")

            for (index in 0 until records.length()) {
                val record = records.optJSONObject(index) ?: continue
                val geography = record.optJSONObject("geography")
                val geographyText = geography?.let {
                    it.keys().asSequence().joinToString(", ") { key ->
                        "$key=${it.optString(key)}"
                    }
                }.orEmpty().ifBlank { "All-India" }
                val indicatorCode = record.optInt("indicator_code", 0)
                all.add(
                    GovernmentHealthRecord(
                        id = "nss71h-$indicatorCode-$page-$index",
                        indicatorCode = indicatorCode,
                        indicator = record.optString("indicator"),
                        value = record.optString("value"),
                        unit = record.optString("unit"),
                        geography = geographyText,
                        geographicLevel = record.optString("geographic_level", "unknown"),
                        reportingPeriod = record.optString("reporting_period"),
                        source = record.optString("source", source),
                        retrievedAt = record.optString("retrieved_at", retrievedAt),
                    ),
                )
            }
            if (onProgress != null) {
                val count = all.size
                withContext(Dispatchers.Main) {
                    onProgress.invoke(page, totalPages, count)
                }
            }
            page++
        } while (page <= totalPages)

        GovernmentSyncResult(
            recordCount = all.size,
            source = source,
            retrievedAt = retrievedAt,
            records = all,
        )
    }

    private suspend fun getJsonWithRetry(urlText: String, maxAttempts: Int = 3): JSONObject {
        var lastError: Exception? = null
        for (attempt in 1..maxAttempts) {
            try {
                return getJson(urlText)
            } catch (e: Exception) {
                lastError = e
                if (attempt < maxAttempts) delay(1_200L * attempt)
            }
        }
        throw lastError ?: IllegalStateException("Government MCP request failed")
    }

    private fun getJson(urlText: String): JSONObject {
        val connection = (URL(urlText).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 30_000
            readTimeout = 60_000
            useCaches = false
            setRequestProperty("Accept", "application/json")
            setRequestProperty("Connection", "close")
        }
        val code = connection.responseCode
        val stream = if (code in 200..299) connection.inputStream else connection.errorStream
        val body = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
        connection.disconnect()
        if (code !in 200..299) throw IllegalStateException(
            if (body.isBlank()) "Government MCP returned HTTP $code" else body,
        )
        return JSONObject(body)
    }
}
