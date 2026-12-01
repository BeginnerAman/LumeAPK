package com.lumeapk.app.data

import android.content.Context
import android.content.SharedPreferences
import com.lumeapk.app.model.ApkItem
import com.lumeapk.app.model.ApkSource
import com.lumeapk.app.model.InstallStatus
import com.lumeapk.app.model.SortOrder
import org.json.JSONArray
import org.json.JSONObject

class ApkStore(context: Context) {

    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    companion object {
        private const val PREFS_NAME = "lume_apk_store"
        private const val KEY_CACHED_APKS = "cached_apks_v1"
        private const val KEY_CATEGORIES = "categories_v1"
        private const val KEY_CATEGORIES_INIT = "categories_init_v1"
        private const val KEY_ASSIGNMENTS = "category_assignments_v1"
        private const val KEY_IMPORTED_URIS = "imported_uris_v1"
        private const val KEY_SORT_ORDER = "sort_order_v1"
        private const val KEY_DATE_GROUPING = "date_grouping_v1"
        private const val KEY_SELECTED_CATEGORY = "selected_category_v1"
        private const val KEY_THEME_ID = "theme_id_v1"
        private const val KEY_NIGHT_MODE = "night_mode_v1"

        val DEFAULT_CATEGORIES = listOf("Apps", "Games", "Tools", "Mods")
        const val CATEGORY_ALL = "All"
        const val CATEGORY_OTHER = "Other"
    }

    init {
        if (!prefs.getBoolean(KEY_CATEGORIES_INIT, false)) {
            saveCategories(DEFAULT_CATEGORIES)
            prefs.edit().putBoolean(KEY_CATEGORIES_INIT, true).apply()
        }
    }

    fun getThemeId(): String = prefs.getString(KEY_THEME_ID, "lavender") ?: "lavender"

    fun setThemeId(themeId: String) {
        prefs.edit().putString(KEY_THEME_ID, themeId).apply()
    }

    fun isNightMode(): Boolean = prefs.getBoolean(KEY_NIGHT_MODE, false)

    fun setNightMode(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_NIGHT_MODE, enabled).apply()
    }

    fun getSortOrder(): SortOrder = SortOrder.fromName(prefs.getString(KEY_SORT_ORDER, null))

    fun setSortOrder(order: SortOrder) {
        prefs.edit().putString(KEY_SORT_ORDER, order.name).apply()
    }

    fun isDateGroupingEnabled(): Boolean = prefs.getBoolean(KEY_DATE_GROUPING, true)

    fun setDateGroupingEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_DATE_GROUPING, enabled).apply()
    }

    fun getSelectedCategory(): String =
        prefs.getString(KEY_SELECTED_CATEGORY, CATEGORY_ALL) ?: CATEGORY_ALL

    fun setSelectedCategory(category: String) {
        prefs.edit().putString(KEY_SELECTED_CATEGORY, category).apply()
    }

    fun getCategories(): List<String> {
        val raw = prefs.getString(KEY_CATEGORIES, null) ?: return DEFAULT_CATEGORIES
        return try {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val item = arr.optString(i).trim()
                    if (item.isNotEmpty() &&
                        !item.equals(CATEGORY_ALL, ignoreCase = true) &&
                        !item.equals(CATEGORY_OTHER, ignoreCase = true)
                    ) {
                        add(item)
                    }
                }
            }
        } catch (_: Exception) {
            DEFAULT_CATEGORIES
        }
    }

    fun saveCategories(categories: List<String>) {
        val arr = JSONArray()
        categories.distinct().forEach { arr.put(it) }
        prefs.edit().putString(KEY_CATEGORIES, arr.toString()).apply()
    }

    fun addCategory(name: String): Boolean {
        val clean = name.trim()
        if (clean.isEmpty() ||
            clean.equals(CATEGORY_ALL, ignoreCase = true) ||
            clean.equals(CATEGORY_OTHER, ignoreCase = true)
        ) {
            return false
        }
        val current = getCategories().toMutableList()
        if (current.any { it.equals(clean, ignoreCase = true) }) {
            return false
        }
        current.add(clean)
        saveCategories(current)
        return true
    }

    fun deleteCategory(name: String) {
        val current = getCategories().filterNot { it.equals(name, ignoreCase = true) }
        saveCategories(current)

        val assignments = getAssignments().toMutableMap()
        var changed = false
        val iterator = assignments.entries.iterator()
        while (iterator.hasNext()) {
            val entry = iterator.next()
            if (entry.value.equals(name, ignoreCase = true)) {
                entry.setValue(CATEGORY_OTHER)
                changed = true
            }
        }
        if (changed) {
            saveAssignments(assignments)
        }
        if (getSelectedCategory().equals(name, ignoreCase = true)) {
            setSelectedCategory(CATEGORY_ALL)
        }
    }

    fun getAssignments(): Map<String, String> {
        val raw = prefs.getString(KEY_ASSIGNMENTS, null) ?: return emptyMap()
        return try {
            val obj = JSONObject(raw)
            val map = mutableMapOf<String, String>()
            val keys = obj.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                val v = obj.optString(k, CATEGORY_OTHER)
                if (v.isNotBlank()) map[k] = v
            }
            map
        } catch (_: Exception) {
            emptyMap()
        }
    }

    fun saveAssignments(assignments: Map<String, String>) {
        val obj = JSONObject()
        assignments.forEach { (k, v) -> obj.put(k, v) }
        prefs.edit().putString(KEY_ASSIGNMENTS, obj.toString()).apply()
    }

    fun setApkCategory(apkId: String, category: String) {
        val map = getAssignments().toMutableMap()
        if (category == CATEGORY_OTHER) {
            map.remove(apkId)
        } else {
            map[apkId] = category
        }
        saveAssignments(map)
    }

    fun setApksCategory(apkIds: Collection<String>, category: String) {
        val map = getAssignments().toMutableMap()
        apkIds.forEach { id ->
            if (category == CATEGORY_OTHER) {
                map.remove(id)
            } else {
                map[id] = category
            }
        }
        saveAssignments(map)
    }

    fun migrateAssignmentKey(oldId: String, newId: String) {
        if (oldId == newId) return
        val map = getAssignments().toMutableMap()
        val existing = map.remove(oldId)
        if (existing != null) {
            map[newId] = existing
            saveAssignments(map)
        }
    }

    fun removeAssignment(apkId: String) {
        val map = getAssignments().toMutableMap()
        if (map.remove(apkId) != null) {
            saveAssignments(map)
        }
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

    fun getCachedApks(): List<ApkItem> {
        val raw = prefs.getString(KEY_CACHED_APKS, null) ?: return emptyList()
        return try {
            val arr = JSONArray(raw)
            val assignments = getAssignments()
            val validCategories = getCategories().toSet()
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val id = o.optString("id")
                    if (id.isBlank()) continue
                    val assigned = assignments[id]
                        ?.takeIf { it == CATEGORY_OTHER || it in validCategories }
                        ?: o.optString("category", CATEGORY_OTHER)
                            .takeIf { it == CATEGORY_OTHER || it in validCategories }
                        ?: CATEGORY_OTHER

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
                            category = assigned,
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
                            isCorrupt = o.optBoolean("isCorrupt", false)
                        )
                    )
                }
            }
        } catch (_: Exception) {
            emptyList()
        }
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
                put("category", item.category)
                put("installStatus", item.installStatus.name)
                put("installedVersionName", item.installedVersionName ?: "")
                if (item.installedVersionCode != null) {
                    put("installedVersionCode", item.installedVersionCode)
                }
                put("isCorrupt", item.isCorrupt)
            }
            arr.put(o)
        }
        prefs.edit().putString(KEY_CACHED_APKS, arr.toString()).apply()
    }
}
