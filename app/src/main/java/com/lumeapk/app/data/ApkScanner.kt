package com.lumeapk.app.data

import android.Manifest
import android.app.RecoverableSecurityException
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.IntentSender
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.content.pm.Signature
import android.graphics.drawable.Drawable
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.provider.Settings
import android.util.LruCache
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.core.content.pm.PackageInfoCompat
import com.lumeapk.app.model.ApkFormatters
import com.lumeapk.app.model.ApkInspectionDetails
import com.lumeapk.app.model.ApkItem
import com.lumeapk.app.model.ApkSource
import com.lumeapk.app.model.InstallStatus
import com.lumeapk.app.model.SignatureMatch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest

sealed class DeleteResult {
    data object Deleted : DeleteResult()
    data class NeedsPermission(val intentSender: IntentSender) : DeleteResult()
    data class Failed(val reason: String) : DeleteResult()
}

object ApkScanner {

    private val iconCache = object : LruCache<String, Drawable>(160) {}

    fun getCachedIcon(item: ApkItem): Drawable? {
        return iconCache.get(iconCacheKey(item))
    }

    private fun iconCacheKey(item: ApkItem): String {
        return "${item.id}_${item.fileSize}_${item.lastModified}"
    }

    fun hasFullStorageAccess(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Environment.isExternalStorageManager()
        } else {
            val read = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.READ_EXTERNAL_STORAGE
            ) == PackageManager.PERMISSION_GRANTED
            val write = if (Build.VERSION.SDK_INT <= Build.VERSION_CODES.Q) {
                ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.WRITE_EXTERNAL_STORAGE
                ) == PackageManager.PERMISSION_GRANTED
            } else {
                true
            }
            read && write
        }
    }

    suspend fun scanAllApks(context: Context, store: ApkStore): List<ApkItem> =
        withContext(Dispatchers.IO) {
            val pm = context.packageManager
            val installedPackages = loadInstalledPackages(pm)

            val discovered = LinkedHashMap<String, ApkItem>()
            val seenPaths = HashSet<String>()
            val seenNameSize = HashSet<String>()

            // 1. Directory walk when storage access is granted
            if (hasFullStorageAccess(context)) {
                val roots = collectStorageRoots(context)
                for (root in roots) {
                    walkDirectoryForApks(root) { file ->
                        val canonical = runCatching { file.canonicalPath }.getOrElse { file.absolutePath }
                        if (!seenPaths.add(canonical)) return@walkDirectoryForApks
                        seenNameSize.add("${file.name.lowercase()}_${file.length()}")

                        val item = parseApkFromFile(
                            pm = pm,
                            file = file,
                            id = canonical,
                            contentUri = null,
                            mediaStoreId = -1L,
                            source = ApkSource.STORAGE,
                            installedPackages = installedPackages
                        )
                        discovered[item.id] = item
                    }
                }
            }

            // 2. Fast MediaStore.Files query
            scanMediaStore(context, pm, installedPackages, seenPaths, seenNameSize)
                .forEach { item ->
                    if (!discovered.containsKey(item.id)) {
                        discovered[item.id] = item
                    }
                }

            // 3. Previously opened / imported SAF URIs if still readable
            for (uriStr in store.getImportedUris()) {
                val uri = runCatching { Uri.parse(uriStr) }.getOrNull() ?: continue
                val parsed = parseSafUri(
                    context = context,
                    pm = pm,
                    uri = uri,
                    installedPackages = installedPackages
                )
                if (parsed != null) {
                    val sig = "${parsed.fileName.lowercase()}_${parsed.fileSize}"
                    if (!seenNameSize.contains(sig) || parsed.filePath == null) {
                        discovered[parsed.id] = parsed
                    }
                }
            }

            cleanupTempDir(File(context.cacheDir, "parse_temp"))

            val marked = markDuplicates(discovered.values.sortedByDescending { it.lastModified })
            store.saveCachedApks(marked)
            marked
        }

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

    suspend fun parseSingleUriForView(
        context: Context,
        uri: Uri
    ): ApkItem? = withContext(Dispatchers.IO) {
        val pm = context.packageManager
        val installed = loadInstalledPackages(pm)
        val item = parseSafUri(context, pm, uri, installed)
        cleanupTempDir(File(context.cacheDir, "parse_temp"))
        item
    }

    suspend fun refreshInstallStatuses(
        context: Context,
        items: List<ApkItem>
    ): List<ApkItem> = withContext(Dispatchers.IO) {
        val pm = context.packageManager
        val installed = loadInstalledPackages(pm)
        val updated = items.map { item ->
            if (item.packageName.isBlank()) {
                item
            } else {
                val (status, instName, instCode) = computeInstallStatus(
                    item.packageName,
                    item.versionCode,
                    installed
                )
                item.copy(
                    installStatus = status,
                    installedVersionName = instName,
                    installedVersionCode = instCode
                )
            }
        }
        markDuplicates(updated)
    }

    suspend fun inspectApkDetails(
        context: Context,
        item: ApkItem
    ): ApkInspectionDetails = withContext(Dispatchers.IO) {
        val pm = context.packageManager
        var tempFile: File? = null
        val archivePath = when {
            item.filePath != null && File(item.filePath).canRead() -> item.filePath
            item.contentUri != null -> {
                val uri = runCatching { Uri.parse(item.contentUri) }.getOrNull()
                if (uri != null) {
                    tempFile = copyUriToTemp(context, uri, "parse_temp", item.fileName)
                    tempFile?.absolutePath
                } else null
            }
            else -> null
        }

        if (archivePath == null) {
            return@withContext ApkInspectionDetails(
                sha256Signature = "Unavailable",
                signatureMatch = SignatureMatch.UNKNOWN,
                permissions = emptyList()
            )
        }

        val archiveInfo = getArchiveDetailedInfo(pm, archivePath)
        tempFile?.delete()

        val archiveDigests = extractCertSha256List(archiveInfo)
        val primarySha = archiveDigests.firstOrNull() ?: "Unavailable"

        val permissions = archiveInfo?.requestedPermissions
            ?.map { perm -> perm.substringAfterLast('.') }
            ?.distinct()
            ?.sorted()
            ?: emptyList()

        val sigMatch = if (item.packageName.isBlank() ||
            item.installStatus == InstallStatus.NOT_INSTALLED
        ) {
            SignatureMatch.NOT_INSTALLED
        } else if (archiveDigests.isEmpty()) {
            SignatureMatch.UNKNOWN
        } else {
            val installedInfo = getInstalledDetailedInfo(pm, item.packageName)
            val installedDigests = extractCertSha256List(installedInfo)
            if (installedDigests.isEmpty()) {
                SignatureMatch.UNKNOWN
            } else if (archiveDigests.any { it in installedDigests }) {
                SignatureMatch.MATCH
            } else {
                SignatureMatch.MISMATCH
            }
        }

        ApkInspectionDetails(
            sha256Signature = primarySha,
            signatureMatch = sigMatch,
            permissions = permissions
        )
    }

    suspend fun loadIconForItem(context: Context, item: ApkItem): Drawable? =
        withContext(Dispatchers.IO) {
            getCachedIcon(item)?.let { return@withContext it }

            val pm = context.packageManager
            val path = item.filePath
            if (path != null && File(path).canRead()) {
                val info = getArchivePackageInfo(pm, path)
                val appInfo = info?.applicationInfo
                if (appInfo != null) {
                    appInfo.sourceDir = path
                    appInfo.publicSourceDir = path
                    val drawable = runCatching { appInfo.loadIcon(pm) }.getOrNull()
                    if (drawable != null) {
                        iconCache.put(iconCacheKey(item), drawable)
                        return@withContext drawable
                    }
                }
            }

            val uriStr = item.contentUri
            if (uriStr != null) {
                val uri = runCatching { Uri.parse(uriStr) }.getOrNull()
                if (uri != null) {
                    val tempFile = copyUriToTemp(context, uri, "parse_temp", item.fileName)
                    if (tempFile != null) {
                        val info = getArchivePackageInfo(pm, tempFile.absolutePath)
                        val appInfo = info?.applicationInfo
                        val drawable = if (appInfo != null) {
                            appInfo.sourceDir = tempFile.absolutePath
                            appInfo.publicSourceDir = tempFile.absolutePath
                            runCatching { appInfo.loadIcon(pm) }.getOrNull()
                        } else {
                            null
                        }
                        tempFile.delete()
                        if (drawable != null) {
                            iconCache.put(iconCacheKey(item), drawable)
                            return@withContext drawable
                        }
                    }
                }
            }
            null
        }

    suspend fun prepareInstallIntent(context: Context, item: ApkItem): Intent? =
        withContext(Dispatchers.IO) {
            val file = resolveReadableFileForSharing(context, item, "install_temp")
                ?: return@withContext null
            val authority = "${context.packageName}.fileprovider"
            val apkUri = FileProvider.getUriForFile(context, authority, file)
            Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(apkUri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        }

    suspend fun prepareShareIntent(context: Context, item: ApkItem): Intent? =
        withContext(Dispatchers.IO) {
            val file = resolveReadableFileForSharing(context, item, "share_temp")
                ?: return@withContext null
            val authority = "${context.packageName}.fileprovider"
            val apkUri = FileProvider.getUriForFile(context, authority, file)
            Intent(Intent.ACTION_SEND).apply {
                type = "application/vnd.android.package-archive"
                putExtra(Intent.EXTRA_STREAM, apkUri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
        }

    fun createLaunchAppIntent(context: Context, packageName: String): Intent? {
        if (packageName.isBlank()) return null
        return context.packageManager.getLaunchIntentForPackage(packageName)?.apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }

    fun createAppInfoIntent(packageName: String): Intent {
        return Intent(
            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
            Uri.parse("package:$packageName")
        ).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }

    suspend fun renameApk(
        context: Context,
        store: ApkStore,
        item: ApkItem,
        requestedName: String
    ): ApkItem? = withContext(Dispatchers.IO) {
        val sanitized = requestedName.trim()
            .replace(Regex("[\\\\/:*?\"<>|]"), "_")
            .trim()
        if (sanitized.isEmpty()) return@withContext null
        val targetName = if (sanitized.endsWith(".apk", ignoreCase = true)) {
            sanitized
        } else {
            "$sanitized.apk"
        }

        val path = item.filePath
        if (path != null) {
            val oldFile = File(path)
            val parent = oldFile.parentFile
            if (oldFile.exists() && parent != null) {
                val newFile = File(parent, targetName)
                if (newFile.exists() && newFile.absolutePath != oldFile.absolutePath) {
                    return@withContext null
                }
                if (oldFile.renameTo(newFile)) {
                    val newCanonical = runCatching { newFile.canonicalPath }
                        .getOrElse { newFile.absolutePath }
                    MediaScannerConnection.scanFile(
                        context,
                        arrayOf(oldFile.absolutePath, newFile.absolutePath),
                        null,
                        null
                    )
                    return@withContext item.copy(
                        id = newCanonical,
                        fileName = newFile.name,
                        filePath = newCanonical,
                        lastModified = newFile.lastModified()
                    )
                }
            }
        }

        val uriStr = item.contentUri ?: return@withContext null
        val uri = runCatching { Uri.parse(uriStr) }.getOrNull() ?: return@withContext null

        if (item.source == ApkSource.SAF) {
            val renamedUri = runCatching {
                DocumentsContract.renameDocument(context.contentResolver, uri, targetName)
            }.getOrNull()
            if (renamedUri != null) {
                val newUriStr = renamedUri.toString()
                if (newUriStr != uriStr) {
                    store.removeImportedUri(uriStr)
                    store.addImportedUri(newUriStr)
                }
                return@withContext item.copy(
                    id = newUriStr,
                    fileName = targetName,
                    contentUri = newUriStr
                )
            }
        }

        if (item.mediaStoreId > 0L) {
            val values = ContentValues().apply {
                put(MediaStore.Files.FileColumns.DISPLAY_NAME, targetName)
            }
            val updated = runCatching {
                context.contentResolver.update(uri, values, null, null)
            }.getOrDefault(0)
            if (updated > 0) {
                return@withContext item.copy(fileName = targetName)
            }
        }

        null
    }

    suspend fun deleteApk(
        context: Context,
        store: ApkStore,
        item: ApkItem
    ): DeleteResult = withContext(Dispatchers.IO) {
        val path = item.filePath
        if (path != null) {
            val file = File(path)
            if (!file.exists()) {
                cleanupAfterDelete(store, item)
                return@withContext DeleteResult.Deleted
            }
            if (file.delete()) {
                if (item.mediaStoreId > 0L) {
                    val msUri = ContentUris.withAppendedId(
                        MediaStore.Files.getContentUri("external"),
                        item.mediaStoreId
                    )
                    runCatching { context.contentResolver.delete(msUri, null, null) }
                } else {
                    MediaScannerConnection.scanFile(context, arrayOf(path), null, null)
                }
                cleanupAfterDelete(store, item)
                return@withContext DeleteResult.Deleted
            }
        }

        val uriStr = item.contentUri
        if (uriStr != null) {
            val uri = runCatching { Uri.parse(uriStr) }.getOrNull()
            if (uri != null) {
                try {
                    val deletedRows = if (item.source == ApkSource.SAF &&
                        DocumentsContract.isDocumentUri(context, uri)
                    ) {
                        val docDeleted = runCatching {
                            DocumentsContract.deleteDocument(context.contentResolver, uri)
                        }.getOrDefault(false)
                        if (docDeleted) 1 else 0
                    } else {
                        context.contentResolver.delete(uri, null, null)
                    }

                    if (deletedRows > 0) {
                        cleanupAfterDelete(store, item)
                        return@withContext DeleteResult.Deleted
                    }
                } catch (sec: SecurityException) {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q &&
                        sec is RecoverableSecurityException
                    ) {
                        return@withContext DeleteResult.NeedsPermission(
                            sec.userAction.actionIntent.intentSender
                        )
                    }
                } catch (_: Exception) {
                }
            }
        }

        if (item.source == ApkSource.SAF) {
            cleanupAfterDelete(store, item)
            return@withContext DeleteResult.Deleted
        }

        DeleteResult.Failed("Permission required to delete ${item.fileName}")
    }

    private fun cleanupAfterDelete(store: ApkStore, item: ApkItem) {
        iconCache.remove(iconCacheKey(item))
        item.contentUri?.let { store.removeImportedUri(it) }
        if (item.source == ApkSource.SAF) {
            store.removeImportedUri(item.id)
        }
    }

    private fun collectStorageRoots(context: Context): List<File> {
        val roots = LinkedHashSet<File>()
        @Suppress("DEPRECATION")
        val primary = Environment.getExternalStorageDirectory()
        if (primary != null && primary.exists() && primary.canRead()) {
            roots.add(primary)
        }
        context.getExternalFilesDirs(null).forEach { appDir ->
            val path = appDir?.absolutePath ?: return@forEach
            val idx = path.indexOf("/Android/data/")
            if (idx > 0) {
                val volRoot = File(path.substring(0, idx))
                if (volRoot.exists() && volRoot.canRead()) {
                    roots.add(volRoot)
                }
            }
        }
        return roots.toList()
    }

    private fun walkDirectoryForApks(dir: File, onApkFound: (File) -> Unit) {
        val children = dir.listFiles() ?: return
        for (child in children) {
            val name = child.name
            if (name.startsWith(".")) continue
            if (child.isDirectory) {
                if (name.equals("Android", ignoreCase = true)) continue
                walkDirectoryForApks(child, onApkFound)
            } else if (child.isFile && name.endsWith(".apk", ignoreCase = true)) {
                onApkFound(child)
            }
        }
    }

    private fun scanMediaStore(
        context: Context,
        pm: PackageManager,
        installedPackages: Map<String, Pair<String?, Long>>,
        seenPaths: MutableSet<String>,
        seenNameSize: MutableSet<String>
    ): List<ApkItem> {
        val results = mutableListOf<ApkItem>()
        val collection = MediaStore.Files.getContentUri("external")

        @Suppress("DEPRECATION")
        val dataCol = MediaStore.Files.FileColumns.DATA
        val projection = arrayOf(
            MediaStore.Files.FileColumns._ID,
            MediaStore.Files.FileColumns.DISPLAY_NAME,
            MediaStore.Files.FileColumns.SIZE,
            MediaStore.Files.FileColumns.DATE_MODIFIED,
            dataCol
        )
        val selection =
            "${MediaStore.Files.FileColumns.MIME_TYPE} = ? OR LOWER(${MediaStore.Files.FileColumns.DISPLAY_NAME}) LIKE ?"
        val selectionArgs = arrayOf("application/vnd.android.package-archive", "%.apk")
        val sortOrder = "${MediaStore.Files.FileColumns.DATE_MODIFIED} DESC"

        runCatching {
            context.contentResolver.query(
                collection,
                projection,
                selection,
                selectionArgs,
                sortOrder
            )?.use { cursor ->
                val idIdx = cursor.getColumnIndexOrThrow(MediaStore.Files.FileColumns._ID)
                val nameIdx = cursor.getColumnIndex(MediaStore.Files.FileColumns.DISPLAY_NAME)
                val sizeIdx = cursor.getColumnIndex(MediaStore.Files.FileColumns.SIZE)
                val dateIdx = cursor.getColumnIndex(MediaStore.Files.FileColumns.DATE_MODIFIED)
                val dataIdx = cursor.getColumnIndex(dataCol)

                while (cursor.moveToNext()) {
                    val msId = cursor.getLong(idIdx)
                    val contentUri = ContentUris.withAppendedId(collection, msId)
                    val rawPath = if (dataIdx >= 0) cursor.getString(dataIdx) else null
                    val fileName = (if (nameIdx >= 0) cursor.getString(nameIdx) else null)
                        ?: rawPath?.substringAfterLast('/')
                        ?: "package_$msId.apk"
                    val size = if (sizeIdx >= 0) cursor.getLong(sizeIdx) else 0L
                    val modifiedSec = if (dateIdx >= 0) cursor.getLong(dateIdx) else 0L
                    val lastModified = modifiedSec * 1000L

                    if (!rawPath.isNullOrBlank()) {
                        val file = File(rawPath)
                        if (file.exists()) {
                            val canonical = runCatching { file.canonicalPath }
                                .getOrElse { file.absolutePath }
                            if (seenPaths.contains(canonical)) continue
                            seenPaths.add(canonical)
                            seenNameSize.add("${file.name.lowercase()}_${file.length()}")

                            if (file.canRead()) {
                                results.add(
                                    parseApkFromFile(
                                        pm = pm,
                                        file = file,
                                        id = canonical,
                                        contentUri = contentUri.toString(),
                                        mediaStoreId = msId,
                                        source = ApkSource.MEDIA_STORE,
                                        installedPackages = installedPackages
                                    )
                                )
                                continue
                            }
                        }
                    }

                    val sig = "${fileName.lowercase()}_$size"
                    if (seenNameSize.contains(sig)) continue
                    seenNameSize.add(sig)

                    val uriId = contentUri.toString()
                    val tempFile = copyUriToTemp(context, contentUri, "parse_temp", fileName)
                    val parsed = if (tempFile != null) {
                        val item = parseApkFromFile(
                            pm = pm,
                            file = tempFile,
                            id = uriId,
                            contentUri = uriId,
                            mediaStoreId = msId,
                            source = ApkSource.MEDIA_STORE,
                            installedPackages = installedPackages,
                            overrideFileName = fileName,
                            overrideSize = size,
                            overrideModified = lastModified,
                            overridePath = rawPath
                        )
                        tempFile.delete()
                        item
                    } else {
                        ApkItem(
                            id = uriId,
                            fileName = fileName,
                            displayName = fileName.removeSuffix(".apk").removeSuffix(".APK"),
                            packageName = "",
                            versionName = "",
                            versionCode = 0L,
                            minSdk = 0,
                            targetSdk = 0,
                            fileSize = size,
                            lastModified = lastModified,
                            filePath = rawPath,
                            contentUri = uriId,
                            mediaStoreId = msId,
                            source = ApkSource.MEDIA_STORE,
                            folderName = ApkFormatters.extractFolderName(rawPath, ApkSource.MEDIA_STORE),
                            installStatus = InstallStatus.NOT_INSTALLED,
                            isCorrupt = true
                        )
                    }
                    results.add(parsed)
                }
            }
        }
        return results
    }

    private fun parseSafUri(
        context: Context,
        pm: PackageManager,
        uri: Uri,
        installedPackages: Map<String, Pair<String?, Long>>
    ): ApkItem? {
        val uriStr = uri.toString()
        val displayName = queryDisplayName(context, uri)
            ?: uri.lastPathSegment?.substringAfterLast('/')
            ?: "imported.apk"
        val size = queryFileSize(context, uri)
        val fileName = if (displayName.endsWith(".apk", ignoreCase = true)) {
            displayName
        } else {
            "$displayName.apk"
        }

        if (uri.scheme == "file" && !uri.path.isNullOrBlank()) {
            val f = File(uri.path!!)
            if (f.exists() && f.canRead()) {
                val canonical = runCatching { f.canonicalPath }.getOrElse { f.absolutePath }
                return parseApkFromFile(
                    pm = pm,
                    file = f,
                    id = canonical,
                    contentUri = uriStr,
                    mediaStoreId = -1L,
                    source = ApkSource.SAF,
                    installedPackages = installedPackages
                )
            }
        }

        val tempFile = copyUriToTemp(context, uri, "parse_temp", fileName) ?: return null
        val actualSize = if (size > 0L) size else tempFile.length()
        val item = parseApkFromFile(
            pm = pm,
            file = tempFile,
            id = uriStr,
            contentUri = uriStr,
            mediaStoreId = -1L,
            source = ApkSource.SAF,
            installedPackages = installedPackages,
            overrideFileName = fileName,
            overrideSize = actualSize,
            overrideModified = System.currentTimeMillis(),
            overridePath = null
        )
        tempFile.delete()
        return item
    }

    private fun parseApkFromFile(
        pm: PackageManager,
        file: File,
        id: String,
        contentUri: String?,
        mediaStoreId: Long,
        source: ApkSource,
        installedPackages: Map<String, Pair<String?, Long>>,
        overrideFileName: String? = null,
        overrideSize: Long? = null,
        overrideModified: Long? = null,
        overridePath: String? = file.absolutePath
    ): ApkItem {
        val fileName = overrideFileName ?: file.name
        val size = overrideSize ?: file.length()
        val lastModified = overrideModified ?: file.lastModified()
        val folderName = ApkFormatters.extractFolderName(overridePath, source)
        val pkgInfo = getArchivePackageInfo(pm, file.absolutePath)

        if (pkgInfo == null) {
            return ApkItem(
                id = id,
                fileName = fileName,
                displayName = fileName.removeSuffix(".apk").removeSuffix(".APK"),
                packageName = "",
                versionName = "",
                versionCode = 0L,
                minSdk = 0,
                targetSdk = 0,
                fileSize = size,
                lastModified = lastModified,
                filePath = overridePath,
                contentUri = contentUri,
                mediaStoreId = mediaStoreId,
                source = source,
                folderName = folderName,
                installStatus = InstallStatus.NOT_INSTALLED,
                isCorrupt = true
            )
        }

        val pkgName = pkgInfo.packageName ?: ""
        val verName = pkgInfo.versionName ?: ""
        val verCode = PackageInfoCompat.getLongVersionCode(pkgInfo)
        val appInfo = pkgInfo.applicationInfo
        var label = fileName.removeSuffix(".apk").removeSuffix(".APK")
        var minSdk = 0
        var targetSdk = 0

        if (appInfo != null) {
            appInfo.sourceDir = file.absolutePath
            appInfo.publicSourceDir = file.absolutePath
            val loadedLabel = runCatching { appInfo.loadLabel(pm).toString().trim() }.getOrNull()
            if (!loadedLabel.isNullOrBlank()) {
                label = loadedLabel
            }
            val loadedIcon = runCatching { appInfo.loadIcon(pm) }.getOrNull()
            if (loadedIcon != null) {
                iconCache.put("${id}_${size}_${lastModified}", loadedIcon)
            }
            minSdk = appInfo.minSdkVersion
            targetSdk = appInfo.targetSdkVersion
        }

        val (status, instVerName, instVerCode) = computeInstallStatus(
            pkgName,
            verCode,
            installedPackages
        )

        return ApkItem(
            id = id,
            fileName = fileName,
            displayName = label,
            packageName = pkgName,
            versionName = verName,
            versionCode = verCode,
            minSdk = minSdk,
            targetSdk = targetSdk,
            fileSize = size,
            lastModified = lastModified,
            filePath = overridePath,
            contentUri = contentUri,
            mediaStoreId = mediaStoreId,
            source = source,
            folderName = folderName,
            installStatus = status,
            installedVersionName = instVerName,
            installedVersionCode = instVerCode,
            isCorrupt = false
        )
    }

    private fun computeInstallStatus(
        packageName: String,
        apkVersionCode: Long,
        installedPackages: Map<String, Pair<String?, Long>>
    ): Triple<InstallStatus, String?, Long?> {
        if (packageName.isBlank()) {
            return Triple(InstallStatus.NOT_INSTALLED, null, null)
        }
        val installed = installedPackages[packageName]
            ?: return Triple(InstallStatus.NOT_INSTALLED, null, null)
        val (instVerName, instVerCode) = installed
        val status = when {
            apkVersionCode > instVerCode -> InstallStatus.UPDATE_AVAILABLE
            apkVersionCode == instVerCode -> InstallStatus.INSTALLED
            else -> InstallStatus.OLDER_VERSION
        }
        return Triple(status, instVerName, instVerCode)
    }

    private fun loadInstalledPackages(pm: PackageManager): Map<String, Pair<String?, Long>> {
        val packages: List<PackageInfo> = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getInstalledPackages(PackageManager.PackageInfoFlags.of(0L))
            } else {
                @Suppress("DEPRECATION")
                pm.getInstalledPackages(0)
            }
        }.getOrDefault(emptyList())

        val map = HashMap<String, Pair<String?, Long>>(packages.size)
        for (pkg in packages) {
            val name = pkg.packageName ?: continue
            val code = PackageInfoCompat.getLongVersionCode(pkg)
            map[name] = pkg.versionName to code
        }
        return map
    }

    private fun getArchivePackageInfo(pm: PackageManager, archivePath: String): PackageInfo? {
        return runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getPackageArchiveInfo(archivePath, PackageManager.PackageInfoFlags.of(0L))
            } else {
                @Suppress("DEPRECATION")
                pm.getPackageArchiveInfo(archivePath, 0)
            }
        }.getOrNull()
    }

    @Suppress("DEPRECATION")
    private fun getArchiveDetailedInfo(pm: PackageManager, archivePath: String): PackageInfo? {
        val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            PackageManager.GET_PERMISSIONS or PackageManager.GET_SIGNING_CERTIFICATES
        } else {
            PackageManager.GET_PERMISSIONS or PackageManager.GET_SIGNATURES
        }
        return runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getPackageArchiveInfo(archivePath, PackageManager.PackageInfoFlags.of(flags.toLong()))
            } else {
                pm.getPackageArchiveInfo(archivePath, flags)
            }
        }.getOrNull()
    }

    @Suppress("DEPRECATION")
    private fun getInstalledDetailedInfo(pm: PackageManager, packageName: String): PackageInfo? {
        val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            PackageManager.GET_SIGNING_CERTIFICATES
        } else {
            PackageManager.GET_SIGNATURES
        }
        return runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getPackageInfo(packageName, PackageManager.PackageInfoFlags.of(flags.toLong()))
            } else {
                pm.getPackageInfo(packageName, flags)
            }
        }.getOrNull()
    }

    private fun extractCertSha256List(pkgInfo: PackageInfo?): List<String> {
        if (pkgInfo == null) return emptyList()
        val signatures: Array<Signature> = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val signingInfo = pkgInfo.signingInfo
            when {
                signingInfo == null -> emptyArray()
                signingInfo.hasMultipleSigners() -> signingInfo.apkContentsSigners
                else -> signingInfo.signingCertificateHistory
            }
        } else {
            @Suppress("DEPRECATION")
            pkgInfo.signatures ?: emptyArray()
        }

        val md = MessageDigest.getInstance("SHA-256")
        return signatures.map { sig ->
            val digest = md.digest(sig.toByteArray())
            digest.joinToString(":") { b -> "%02X".format(b) }
        }
    }

    private fun resolveReadableFileForSharing(
        context: Context,
        item: ApkItem,
        tempSubDir: String
    ): File? {
        val path = item.filePath
        if (path != null) {
            val file = File(path)
            if (file.exists() && file.canRead()) {
                return file
            }
        }
        val uriStr = item.contentUri ?: return null
        val uri = runCatching { Uri.parse(uriStr) }.getOrNull() ?: return null
        val tempDir = File(context.cacheDir, tempSubDir)
        cleanupTempDir(tempDir)
        return copyUriToTemp(context, uri, tempSubDir, item.fileName)
    }

    private fun copyUriToTemp(
        context: Context,
        uri: Uri,
        subDir: String,
        preferredName: String
    ): File? {
        val dir = File(context.cacheDir, subDir)
        if (!dir.exists()) dir.mkdirs()
        val safeName = preferredName.replace(Regex("[^a-zA-Z0-9._-]"), "_")
            .ifBlank { "temp_${System.currentTimeMillis()}.apk" }
        val outFile = File(dir, "${System.nanoTime()}_$safeName")
        return runCatching {
            context.contentResolver.openInputStream(uri)?.use { input ->
                FileOutputStream(outFile).use { output ->
                    input.copyTo(output, bufferSize = 32 * 1024)
                }
            } ?: return null
            if (outFile.length() > 0L) outFile else {
                outFile.delete()
                null
            }
        }.getOrElse {
            outFile.delete()
            null
        }
    }

    private fun cleanupTempDir(dir: File) {
        if (!dir.exists()) return
        dir.listFiles()?.forEach { it.delete() }
    }

    private fun queryDisplayName(context: Context, uri: Uri): String? {
        return runCatching {
            context.contentResolver.query(
                uri,
                arrayOf(OpenableColumns.DISPLAY_NAME),
                null,
                null,
                null
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (idx >= 0) cursor.getString(idx) else null
                } else null
            }
        }.getOrNull()
    }

    private fun queryFileSize(context: Context, uri: Uri): Long {
        return runCatching {
            context.contentResolver.query(
                uri,
                arrayOf(OpenableColumns.SIZE),
                null,
                null,
                null
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val idx = cursor.getColumnIndex(OpenableColumns.SIZE)
                    if (idx >= 0) cursor.getLong(idx) else 0L
                } else 0L
            } ?: 0L
        }.getOrDefault(0L)
    }
}
