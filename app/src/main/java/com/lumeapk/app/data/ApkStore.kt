package com.lumeapk.app.data

import android.content.Context
import android.content.SharedPreferences
import com.lumeapk.app.model.ApkFilter
import com.lumeapk.app.model.ApkItem
import com.lumeapk.app.model.ApkSource
import com.lumeapk.app.model.InstallStatus
import com.lumeapk.app.model.SortOrder
import com.lumeapk.app.model.ThemeMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

class ApkStore(context: Context) {

    private val appContext: Context = context.applicationContext
    private val prefs: SharedPreferences =
        appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val cacheFile: File = File(appContext.cacheDir, CACHE_FILE_NAME)
    private val cacheWriteLock = Any()

    companion object {
        private const val PREFS_NAME = "lume_apk_store"
        private const val CACHE_FILE_NAME = "apks_cache_v2.json"
        private const val KEY_CACHED_APKS_LEGACY = "cached_apks_v2"
        private const val KEY_IMPORTED_URIS = "imported_uris_v1"
        private const val KEY_SORT_ORDER = "sort_order_v1"
        private const val KEY_DATE_GROUPING = "date_grouping_v1"
        private const val KEY_SELECTED_FILTER = "selected_filter_v1"
        private const val KEY_THEME_ID = "theme_id_v1"
        private const val KEY_THEME_MODE = "theme_mode_v1"
    }

    fun getThemeId(): String = prefs.getString(KEY_THEME_ID, "lavender") ?: "lavender"

    fun setThemeId(themeId: String) {
        prefs.edit().putString(KEY_THEME_ID, themeId).apply()
    }

    fun getThemeMode(): ThemeMode = ThemeMode.fromName(prefs.getString(KEY_THEME_MODE, null))

    fun setThemeMode(mode: ThemeMode) {
        prefs.edit().putString(KEY_THEME_MODE, mode.name).apply()
    }

    fun getSortOrder(): SortOrder = SortOrder.fromName(prefs.getString(KEY_SORT_ORDER, null))

    fun setSortOrder(order: SortOrder) {
        prefs.edit().putString(KEY_SORT_ORDER, order.name).apply()
    }

    fun isDateGroupingEnabled(): Boolean = prefs.getBoolean(KEY_DATE_GROUPING, true)

    fun setDateGroupingEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_DATE_GROUPING, enabled).apply()
    }

    fun getSelectedFilter(): ApkFilter =
        ApkFilter.fromName(prefs.getString(KEY_SELECTED_FILTER, null))

    fun setSelectedFilter(filter: ApkFilter) {
        prefs.edit().putString(KEY_SELECTED_FILTER, filter.name).apply()
    }

    fun getImportedUris(): Set<String> {
        val raw = prefs.getString(KEY_IMPORTED_URIS, null) ?: return emptySet()
        return try {
            val arr = JSONArray(raw)
            buildSet {
                for (i in 0 until arr.length()) {
                    val s = arr.optString(i)
                    if (s.isNotBlank()) add(s)
                }
            }
        } catch (_: Exception) {
            emptySet()
        }
    }

    fun addImportedUri(uriString: String) {
        val current = getImportedUris().toMutableSet()
        if (current.add(uriString)) {
            saveImportedUris(current)
        }
    }

    fun removeImportedUri(uriString: String) {
        val current = getImportedUris().toMutableSet()
        if (current.remove(uriString)) {
            saveImportedUris(current)
        }
    }

    private fun saveImportedUris(uris: Set<String>) {
        val arr = JSONArray()
        uris.forEach { arr.put(it) }
        prefs.edit().putString(KEY_IMPORTED_URIS, arr.toString()).apply()
    }

    suspend fun getCachedApksAsync(): List<ApkItem> = withContext(Dispatchers.IO) {
        getCachedApks()
    }

    suspend fun saveCachedApksAsync(apks: List<ApkItem>) = withContext(Dispatchers.IO) {
        saveCachedApks(apks)
    }

    fun getCachedApks(): List<ApkItem> {
        val raw = synchronized(cacheWriteLock) {
            if (cacheFile.exists() && cacheFile.canRead()) {
                runCatching { cacheFile.readText(Charsets.UTF_8) }.getOrNull()
            } else {
                // One-time migration from legacy SharedPreferences JSON blob
                val legacy = prefs.getString(KEY_CACHED_APKS_LEGACY, null)
                if (!legacy.isNullOrBlank()) {
                    writeCacheAtomically(legacy)
                    prefs.edit().remove(KEY_CACHED_APKS_LEGACY).apply()
                }
                legacy
            }
        } ?: return emptyList()

        return parseCachedApksJson(raw)
    }

    fun saveCachedApks(apks: List<ApkItem>) {
        val arr = JSONArray()
        apks.forEach { item ->
            val o = JSONObject().apply {
                put("id", item.id)
                put("fileName", item.fileName)
                put("displayName", item.displayName)
                put("packageName", item.packageName)
                put("versionName", item.versionName)
                put("versionCode", item.versionCode)
                put("minSdk", item.minSdk)
                put("targetSdk", item.targetSdk)
                put("fileSize", item.fileSize)
                put("lastModified", item.lastModified)
                put("filePath", item.filePath ?: "")
                put("contentUri", item.contentUri ?: "")
                put("mediaStoreId", item.mediaStoreId)
                put("source", item.source.name)
                put("folderName", item.folderName)
                put("installStatus", item.installStatus.name)
                put("installedVersionName", item.installedVersionName ?: "")
                if (item.installedVersionCode != null) {
                    put("installedVersionCode", item.installedVersionCode)
                }
                put("isDuplicate", item.isDuplicate)
                put("isCorrupt", item.isCorrupt)
            }
            arr.put(o)
        }
        synchronized(cacheWriteLock) {
            writeCacheAtomically(arr.toString())
        }
    }

    private fun writeCacheAtomically(json: String) {
        runCatching {
            val parent = cacheFile.parentFile
            if (parent != null && !parent.exists()) {
                parent.mkdirs()
            }
            val tmpFile = File(parent ?: appContext.cacheDir, "${CACHE_FILE_NAME}.tmp")
            tmpFile.writeText(json, Charsets.UTF_8)
            if (!tmpFile.renameTo(cacheFile)) {
                cacheFile.writeText(json, Charsets.UTF_8)
                tmpFile.delete()
            }
        }
    }

    private fun parseCachedApksJson(raw: String): List<ApkItem> {
        return try {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val id = o.optString("id")
                    if (id.isBlank()) continue
                    add(
                        ApkItem(
                            id = id,
                            fileName = o.optString("fileName"),
                            displayName = o.optString("displayName"),
                            packageName = o.optString("packageName"),
                            versionName = o.optString("versionName"),
                            versionCode = o.optLong("versionCode", 0L),
                            minSdk = o.optInt("minSdk", 0),
                            targetSdk = o.optInt("targetSdk", 0),
                            fileSize = o.optLong("fileSize", 0L),
                            lastModified = o.optLong("lastModified", 0L),
                            filePath = o.optString("filePath").ifBlank { null },
                            contentUri = o.optString("contentUri").ifBlank { null },
                            mediaStoreId = o.optLong("mediaStoreId", -1L),
                            source = runCatching {
                                ApkSource.valueOf(o.optString("source", ApkSource.STORAGE.name))
                            }.getOrDefault(ApkSource.STORAGE),
                            folderName = o.optString("folderName", "Storage").ifBlank { "Storage" },
                            installStatus = runCatching {
                                InstallStatus.valueOf(
                                    o.optString("installStatus", InstallStatus.NOT_INSTALLED.name)
                                )
                            }.getOrDefault(InstallStatus.NOT_INSTALLED),
                            installedVersionName = o.optString("installedVersionName").ifBlank { null },
                            installedVersionCode = if (o.has("installedVersionCode")) {
                                o.optLong("installedVersionCode")
                            } else {
                                null
                            },
                            isDuplicate = o.optBoolean("isDuplicate", false),
                            isCorrupt = o.optBoolean("isCorrupt", false)
                        )
                    )
                }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }
}
