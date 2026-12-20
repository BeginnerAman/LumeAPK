package com.lumeapk.app.model

import java.io.File
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

enum class ApkSource {
    STORAGE,
    MEDIA_STORE,
    SAF
}

enum class ThemeMode(val label: String) {
    AUTO("Auto"),
    LIGHT("Light"),
    DARK("Dark");

    companion object {
        fun fromName(name: String?): ThemeMode {
            return entries.firstOrNull { it.name == name } ?: AUTO
        }
    }
}

enum class ApkFilter(val label: String) {
    ALL("All"),
    UPDATES("Updates"),
    NOT_INSTALLED("Not Installed"),
    INSTALLED("Installed"),
    OBSOLETE("Cleanable");

    companion object {
        fun fromName(name: String?): ApkFilter {
            return entries.firstOrNull { it.name == name } ?: ALL
        }
    }
}

enum class InstallStatus {
    NOT_INSTALLED,
    INSTALLED,
    UPDATE_AVAILABLE,
    OLDER_VERSION;

    val badgeLabel: String
        get() = when (this) {
            NOT_INSTALLED -> "Not Installed"
            INSTALLED -> "Installed"
            UPDATE_AVAILABLE -> "Update"
            OLDER_VERSION -> "Older"
        }

    val quickActionLabel: String
        get() = when (this) {
            NOT_INSTALLED -> "Install"
            INSTALLED -> "Reinstall"
            UPDATE_AVAILABLE -> "Update"
            OLDER_VERSION -> "Install"
        }
}

enum class SignatureMatch(val label: String) {
    UNKNOWN("Unavailable"),
    NOT_INSTALLED("App not installed on device"),
    MATCH("Matches installed app signature"),
    MISMATCH("Different signature (uninstall existing app before installing)")
}

enum class SortOrder(val label: String, val shortLabel: String) {
    NEWEST("Newest First", "New"),
    OLDEST("Oldest First", "Old"),
    NAME_ASC("Name (A–Z)", "A–Z"),
    NAME_DESC("Name (Z–A)", "Z–A"),
    LARGEST("Largest First", "Large"),
    SMALLEST("Smallest First", "Small");

    companion object {
        fun fromName(name: String?): SortOrder {
            return entries.firstOrNull { it.name == name } ?: NEWEST
        }
    }
}

data class ApkItem(
    val id: String,
    val fileName: String,
    val displayName: String,
    val packageName: String,
    val versionName: String,
    val versionCode: Long,
    val minSdk: Int,
    val targetSdk: Int,
    val fileSize: Long,
    val lastModified: Long,
    val filePath: String?,
    val contentUri: String?,
    val mediaStoreId: Long,
    val source: ApkSource,
    val folderName: String = "Storage",
    val installStatus: InstallStatus = InstallStatus.NOT_INSTALLED,
    val installedVersionName: String? = null,
    val installedVersionCode: Long? = null,
    val isDuplicate: Boolean = false,
    val isCorrupt: Boolean = false
) {
    val effectiveLabel: String
        get() = displayName.ifBlank { fileName.removeSuffix(".apk").removeSuffix(".APK") }

    val isCleanable: Boolean
        get() = isDuplicate ||
            installStatus == InstallStatus.INSTALLED ||
            installStatus == InstallStatus.OLDER_VERSION

    val shortVersionLine: String
        get() = buildString {
            if (versionName.isNotBlank()) {
                append("v").append(versionName.removePrefix("v").removePrefix("V"))
            } else if (versionCode > 0L) {
                append("build ").append(versionCode)
            } else {
                append("APK")
            }
            append(" • ")
            append(ApkFormatters.formatSize(fileSize))
            if (lastModified > 0L) {
                append(" • ")
                append(ApkFormatters.formatDate(lastModified))
            }
        }

    val fullVersionString: String
        get() = when {
            versionName.isNotBlank() && versionCode > 0L -> "v$versionName ($versionCode)"
            versionName.isNotBlank() -> "v$versionName"
            versionCode > 0L -> "Code $versionCode"
            else -> "Unknown"
        }
}

data class ApkInspectionDetails(
    val sha256Signature: String,
    val signatureMatch: SignatureMatch,
    val permissions: List<String>
)

data class FilterChipItem(
    val filter: ApkFilter,
    val count: Int
)

sealed class ApkListRow {
    data class DateHeader(val title: String) : ApkListRow()
    data class ApkEntry(val item: ApkItem) : ApkListRow()
}

object ApkRules {
    fun markDuplicates(items: List<ApkItem>): List<ApkItem> {
        val duplicateIds = HashSet<String>()
        items.filter { it.packageName.isNotBlank() }
            .groupBy { it.packageName }
            .values
            .forEach { group ->
                if (group.size > 1) {
                    val ordered = group.sortedWith(
                        compareByDescending<ApkItem> { it.versionCode }
                            .thenByDescending { it.lastModified }
                    )
                    // First one is the newest/primary copy; remaining copies are older or duplicates
                    ordered.drop(1).forEach { duplicateIds.add(it.id) }
                }
            }

        return items.map { item ->
            val dup = item.id in duplicateIds
            if (item.isDuplicate == dup) item else item.copy(isDuplicate = dup)
        }
    }
}

object ApkFormatters {
    private val shortDateFormat = ThreadLocal.withInitial {
        SimpleDateFormat("dd MMM yyyy", Locale.getDefault())
    }
    private val monthYearFormat = ThreadLocal.withInitial {
        SimpleDateFormat("MMMM yyyy", Locale.getDefault())
    }

    fun formatSize(bytes: Long): String {
        if (bytes <= 0L) return "0 B"
        val kb = bytes / 1024.0
        if (kb < 1024.0) return String.format(Locale.US, "%.0f KB", kb.coerceAtLeast(1.0))
        val mb = kb / 1024.0
        if (mb < 1024.0) return String.format(Locale.US, "%.1f MB", mb)
        val gb = mb / 1024.0
        return String.format(Locale.US, "%.2f GB", gb)
    }

    fun formatDate(millis: Long): String {
        if (millis <= 0L) return "Unknown date"
        return shortDateFormat.get()?.format(Date(millis)) ?: ""
    }

    fun formatDateGroupHeader(millis: Long): String {
        if (millis <= 0L) return "Earlier"
        val now = Calendar.getInstance()
        val target = Calendar.getInstance().apply { timeInMillis = millis }

        val todayCal = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val todayStart = todayCal.timeInMillis
        val yesterdayStart = (todayCal.clone() as Calendar).apply {
            add(Calendar.DAY_OF_YEAR, -1)
        }.timeInMillis
        val weekStart = (todayCal.clone() as Calendar).apply {
            add(Calendar.DAY_OF_YEAR, -6)
        }.timeInMillis

        return when {
            millis >= todayStart -> "Today"
            millis >= yesterdayStart -> "Yesterday"
            millis >= weekStart -> "This Week"
            now.get(Calendar.YEAR) == target.get(Calendar.YEAR) &&
                now.get(Calendar.MONTH) == target.get(Calendar.MONTH) -> "Earlier This Month"
            else -> monthYearFormat.get()?.format(Date(millis)) ?: "Earlier"
        }
    }

    fun extractFolderName(filePath: String?, source: ApkSource): String {
        if (filePath.isNullOrBlank()) {
            return when (source) {
                ApkSource.SAF -> "External"
                ApkSource.MEDIA_STORE -> "MediaStore"
                ApkSource.STORAGE -> "Storage"
            }
        }
        val parent = File(filePath).parentFile?.name?.trim().orEmpty()
        if (parent.isEmpty() || parent == "0") return "Internal Root"
        return when {
            parent.equals("Download", ignoreCase = true) -> "Downloads"
            else -> parent
        }
    }
}
