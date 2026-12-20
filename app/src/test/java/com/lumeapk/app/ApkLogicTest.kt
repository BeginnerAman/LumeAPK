package com.lumeapk.app

import com.lumeapk.app.model.ApkFormatters
import com.lumeapk.app.model.ApkItem
import com.lumeapk.app.model.ApkRules
import com.lumeapk.app.model.ApkSource
import com.lumeapk.app.model.InstallStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar

class ApkLogicTest {

    @Test
    fun formatSize_formatsBytesKbMbGbCleanly() {
        assertEquals("0 B", ApkFormatters.formatSize(0L))
        assertEquals("0 B", ApkFormatters.formatSize(-50L))
        assertEquals("1 KB", ApkFormatters.formatSize(10L))
        assertEquals("512 KB", ApkFormatters.formatSize(512L * 1024L))
        assertEquals("1.5 MB", ApkFormatters.formatSize((1.5 * 1024 * 1024).toLong()))
        assertEquals("2.00 GB", ApkFormatters.formatSize(2L * 1024L * 1024L * 1024L))
    }

    @Test
    fun formatDateGroupHeader_classifiesTodayAndYesterday() {
        val now = Calendar.getInstance()
        val today = now.timeInMillis
        val yesterday = (now.clone() as Calendar).apply {
            set(Calendar.HOUR_OF_DAY, 12)
            add(Calendar.DAY_OF_YEAR, -1)
        }.timeInMillis

        assertEquals("Today", ApkFormatters.formatDateGroupHeader(today))
        assertEquals("Yesterday", ApkFormatters.formatDateGroupHeader(yesterday))
        assertEquals("Earlier", ApkFormatters.formatDateGroupHeader(0L))
    }

    @Test
    fun extractFolderName_normalizesDownloadAndFallbacks() {
        assertEquals("External", ApkFormatters.extractFolderName(null, ApkSource.SAF))
        assertEquals("MediaStore", ApkFormatters.extractFolderName(null, ApkSource.MEDIA_STORE))
        assertEquals("Storage", ApkFormatters.extractFolderName(null, ApkSource.STORAGE))
        assertEquals(
            "Downloads",
            ApkFormatters.extractFolderName("/storage/emulated/0/Download/app.apk", ApkSource.STORAGE)
        )
    }

    @Test
    fun markDuplicates_keepsNewestVersionAsPrimary() {
        val oldCopy = sampleApk(id = "old", pkg = "com.example.demo", versionCode = 10L, modified = 100L)
        val newCopy = sampleApk(id = "new", pkg = "com.example.demo", versionCode = 20L, modified = 200L)
        val unique = sampleApk(id = "uniq", pkg = "com.example.other", versionCode = 1L, modified = 50L)

        val result = ApkRules.markDuplicates(listOf(oldCopy, newCopy, unique))
            .associateBy { it.id }

        assertTrue(result.getValue("old").isDuplicate)
        assertFalse(result.getValue("new").isDuplicate)
        assertFalse(result.getValue("uniq").isDuplicate)
    }

    @Test
    fun markDuplicates_breaksVersionTieByLastModified() {
        val olderTime = sampleApk(id = "t1", pkg = "com.example.tie", versionCode = 5L, modified = 1000L)
        val newerTime = sampleApk(id = "t2", pkg = "com.example.tie", versionCode = 5L, modified = 2000L)

        val result = ApkRules.markDuplicates(listOf(olderTime, newerTime))
            .associateBy { it.id }

        assertTrue(result.getValue("t1").isDuplicate)
        assertFalse(result.getValue("t2").isDuplicate)
    }

    @Test
    fun apkItem_isCleanableAndEffectiveLabelWork() {
        val installed = sampleApk(id = "1", status = InstallStatus.INSTALLED)
        val update = sampleApk(id = "2", status = InstallStatus.UPDATE_AVAILABLE)
        val duplicate = sampleApk(id = "3", status = InstallStatus.NOT_INSTALLED, isDuplicate = true)
        val blankLabel = sampleApk(id = "4", displayName = "", fileName = "CoolApp.APK")

        assertTrue(installed.isCleanable)
        assertFalse(update.isCleanable)
        assertTrue(duplicate.isCleanable)
        assertEquals("CoolApp", blankLabel.effectiveLabel)
    }

    private fun sampleApk(
        id: String,
        pkg: String = "com.example.app",
        displayName: String = "Example",
        fileName: String = "example.apk",
        versionCode: Long = 1L,
        modified: Long = 1000L,
        status: InstallStatus = InstallStatus.NOT_INSTALLED,
        isDuplicate: Boolean = false
    ) = ApkItem(
        id = id,
        fileName = fileName,
        displayName = displayName,
        packageName = pkg,
        versionName = "1.0",
        versionCode = versionCode,
        minSdk = 24,
        targetSdk = 35,
        fileSize = 1024L,
        lastModified = modified,
        filePath = "/storage/emulated/0/Download/$fileName",
        contentUri = null,
        mediaStoreId = -1L,
        source = ApkSource.STORAGE,
        folderName = "Downloads",
        installStatus = status,
        isDuplicate = isDuplicate
    )
}
