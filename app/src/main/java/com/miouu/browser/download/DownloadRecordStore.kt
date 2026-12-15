package com.miouu.browser.download

import android.content.Context
import androidx.core.content.edit
import com.miouu.browser.model.BrowserDownloadRecord
import com.miouu.browser.model.BrowserDownloadStatus
import com.miouu.browser.model.ResumeSupport
import org.json.JSONArray
import org.json.JSONObject

/**
 * Local JSON-backed store for browser-managed download records and resume metadata.
 */
internal class DownloadRecordStore(context: Context) {

    private val prefs = context.applicationContext.getSharedPreferences(
        PREFS_NAME,
        Context.MODE_PRIVATE,
    )
    private var cachedRecords: List<BrowserDownloadRecord>? = null

    @Synchronized
    fun getAllRecords(): List<BrowserDownloadRecord> {
        cachedRecords?.let { return it }
        val raw = prefs.getString(KEY_RECORDS, null).orEmpty()
        val parsed = if (raw.isBlank()) {
            emptyList()
        } else {
            runCatching {
                val array = JSONArray(raw)
                buildList(array.length()) {
                    for (i in 0 until array.length()) {
                        val obj = array.optJSONObject(i) ?: continue
                        parseRecord(obj)?.let(::add)
                    }
                }
            }.getOrDefault(emptyList())
        }
        cachedRecords = parsed
        return parsed
    }

    @Synchronized
    fun saveAllRecords(records: List<BrowserDownloadRecord>): List<BrowserDownloadRecord> {
        val trimmed = records
            .sortedByDescending { it.createdAt }
            .take(MAX_RECORDS)
        cachedRecords = trimmed
        val array = JSONArray()
        trimmed.forEach { record ->
            array.put(toJson(record))
        }
        prefs.edit { putString(KEY_RECORDS, array.toString()) }
        return trimmed
    }

    @Synchronized
    fun upsertRecord(record: BrowserDownloadRecord): List<BrowserDownloadRecord> {
        val list = getAllRecords().toMutableList()
        val index = list.indexOfFirst { it.recordId == record.recordId }
        if (index >= 0) {
            list[index] = record
        } else {
            list.add(0, record)
        }
        return saveAllRecords(list)
    }

    @Synchronized
    fun updateRecord(
        recordId: String,
        transform: (BrowserDownloadRecord) -> BrowserDownloadRecord,
    ): BrowserDownloadRecord? {
        val list = getAllRecords().toMutableList()
        val index = list.indexOfFirst { it.recordId == recordId }
        if (index < 0) return null
        val updated = transform(list[index])
        list[index] = updated
        saveAllRecords(list)
        return updated
    }

    @Synchronized
    fun findByRecordId(recordId: String): BrowserDownloadRecord? {
        return getAllRecords().firstOrNull { it.recordId == recordId }
    }

    @Synchronized
    fun removeRecord(recordId: String): BrowserDownloadRecord? {
        val list = getAllRecords().toMutableList()
        val index = list.indexOfFirst { it.recordId == recordId }
        if (index < 0) return null
        val removed = list.removeAt(index)
        saveAllRecords(list)
        return removed
    }

    private fun toJson(record: BrowserDownloadRecord): JSONObject {
        return JSONObject().apply {
            put("recordId", record.recordId)
            put("url", record.url)
            put("fileName", record.fileName)
            put("mimeType", record.mimeType ?: JSONObject.NULL)
            put("downloadedBytes", record.downloadedBytes)
            put("totalBytes", record.totalBytes)
            put("createdAt", record.createdAt)
            put("updatedAt", record.updatedAt)
            put("status", record.status.name)
            put("localUri", record.localUri ?: JSONObject.NULL)
            put("localFilePath", record.localFilePath ?: JSONObject.NULL)
            put("partialFilePath", record.partialFilePath ?: JSONObject.NULL)
            put("userAgent", record.userAgent ?: JSONObject.NULL)
            put("resumeSupport", record.resumeSupport.name)
            put("etag", record.etag ?: JSONObject.NULL)
            put("failureReason", record.failureReason ?: JSONObject.NULL)
        }
    }

    private fun parseRecord(obj: JSONObject): BrowserDownloadRecord? {
        val recordId = obj.optString("recordId").trim()
        val fileName = obj.optString("fileName").trim()
        if (recordId.isEmpty() || fileName.isEmpty()) return null

        val statusName = obj.optString("status", BrowserDownloadStatus.PENDING.name)
        val status = runCatching { BrowserDownloadStatus.valueOf(statusName) }
            .getOrDefault(BrowserDownloadStatus.PENDING)

        val resumeName = obj.optString("resumeSupport", ResumeSupport.UNKNOWN.name)
        val resumeSupport = runCatching { ResumeSupport.valueOf(resumeName) }
            .getOrDefault(ResumeSupport.UNKNOWN)

        return BrowserDownloadRecord(
            recordId = recordId,
            url = obj.optString("url", ""),
            fileName = fileName,
            mimeType = obj.optNullableString("mimeType"),
            downloadedBytes = obj.optLong("downloadedBytes", 0L).coerceAtLeast(0L),
            totalBytes = obj.optLong("totalBytes", -1L),
            createdAt = obj.optLong("createdAt", System.currentTimeMillis()),
            updatedAt = obj.optLong("updatedAt", System.currentTimeMillis()),
            status = status,
            localUri = obj.optNullableString("localUri"),
            localFilePath = obj.optNullableString("localFilePath"),
            partialFilePath = obj.optNullableString("partialFilePath"),
            userAgent = obj.optNullableString("userAgent"),
            resumeSupport = resumeSupport,
            etag = obj.optNullableString("etag"),
            failureReason = obj.optNullableString("failureReason"),
        )
    }

    private fun JSONObject.optNullableString(key: String): String? {
        if (!has(key) || isNull(key)) return null
        return optString(key).takeIf { it.isNotBlank() }
    }

    companion object {
        private const val PREFS_NAME = "miouu_browser_downloads"
        private const val KEY_RECORDS = "download_records"
        private const val MAX_RECORDS = 300
    }
}
