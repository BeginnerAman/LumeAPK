package com.lumeapk.app.data

import android.Manifest
import android.app.RecoverableSecurityException
import android.content.ComponentCallbacks2
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.IntentSender
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.content.pm.Signature
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.drawable.BitmapDrawable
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
import com.lumeapk.app.model.ApkRules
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

    private val maxIconCacheBytes: Int = (Runtime.getRuntime().maxMemory() / 12L)
        .coerceIn(4L * 1024L * 1024L, 12L * 1024L * 1024L)
        .toInt()

    private val iconCache = object : LruCache<String, Bitmap>(maxIconCacheBytes) {
        override fun sizeOf(key: String, value: Bitmap): Int {
            return value.allocationByteCount.coerceAtLeast(1)
        }
    }

    fun getCachedIcon(item: ApkItem): Bitmap? {
        return iconCache.get(iconCacheKey(item))
    }

    fun trimIconCache(level: Int) {
        @Suppress("DEPRECATION")
        when {
            level >= ComponentCallbacks2.TRIM_MEMORY_COMPLETE ||
                level == ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL -> iconCache.evictAll()
            level >= ComponentCallbacks2.TRIM_MEMORY_MODERATE ||
                level == ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW -> {
                iconCache.trimToSize(maxIconCacheBytes / 4)
            }
            level >= ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN -> {
                iconCache.trimToSize(maxIconCacheBytes / 2)
            }
        }
    }

    fun clearIconCache() {
        iconCache.evictAll()
    }

    private const val ICON_DISK_DIR = "icons_cache"
    private const val MAX_DISK_ICON_FILES = 250
    private const val PRUNE_DISK_ICON_TARGET = 180

    private fun iconCacheKey(item: ApkItem): String {
        return "${item.id}_${item.fileSize}_${item.lastModified}"
    }

    private fun iconDiskFile(context: Context, key: String): File {
        val digest = MessageDigest.getInstance("SHA-256").digest(key.toByteArray(Charsets.UTF_8))
        val hex = buildString(24) {
            for (i in 0 until 12) {
                append("%02x".format(digest[i]))
            }
        }
        return File(File(context.cacheDir, ICON_DISK_DIR), "$hex.webp")
    }

    private fun readDiskIcon(context: Context, key: String): Bitmap? {
        val file = runCatching { iconDiskFile(context, key) }.getOrNull() ?: return null
        if (!file.exists() || file.length() <= 0L) return null
        return runCatching {
            file.setLastModified(System.currentTimeMillis())
            BitmapFactory.decodeFile(file.absolutePath)
        }.getOrNull()
    }

    private fun writeDiskIcon(context: Context, key: String, bitmap: Bitmap) {
        runCatching {
            val dir = File(context.cacheDir, ICON_DISK_DIR)
            if (!dir.exists()) dir.mkdirs()
            val outFile = iconDiskFile(context, key)
            val tmpFile = File(dir, "${outFile.name}.tmp")
            FileOutputStream(tmpFile).use { out ->
                val format = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    Bitmap.CompressFormat.WEBP_LOSSY
                } else {
                    @Suppress("DEPRECATION")
                    Bitmap.CompressFormat.WEBP
                }
                bitmap.compress(format, 82, out)
            }
            if (tmpFile.length() > 0L) {
                if (!tmpFile.renameTo(outFile)) {
                    tmpFile.copyTo(outFile, overwrite = true)
                    tmpFile.delete()
                }
            } else {
                tmpFile.delete()
            }
            pruneDiskIconCacheIfNeeded(dir)
        }
    }

    private fun pruneDiskIconCacheIfNeeded(dir: File) {
        val files = dir.listFiles()?.filter { it.isFile && it.name.endsWith(".webp") } ?: return
        if (files.size <= MAX_DISK_ICON_FILES) return
        files.sortedBy { it.lastModified() }
            .take(files.size - PRUNE_DISK_ICON_TARGET)
            .forEach { it.delete() }
    }

    private fun drawableToScaledBitmap(drawable: Drawable, context: Context): Bitmap? {
        val maxPx = (56f * context.resources.displayMetrics.density + 0.5f)
            .toInt()
            .coerceIn(64, 168)

        if (drawable is BitmapDrawable) {
            val bmp = drawable.bitmap
            if (bmp != null && !bmp.isRecycled) {
                val w = bmp.width
                val h = bmp.height
                if (w > 0 && h > 0) {
                    if (w <= maxPx && h <= maxPx) {
                        return bmp
                    }
                    val scale = minOf(maxPx.toFloat() / w, maxPx.toFloat() / h)
                    val targetW = (w * scale).toInt().coerceAtLeast(1)
                    val targetH = (h * scale).toInt().coerceAtLeast(1)
                    return runCatching {
                        Bitmap.createScaledBitmap(bmp, targetW, targetH, true)
                    }.getOrNull()
                }
            }
        }

        val iw = drawable.intrinsicWidth.takeIf { it > 0 } ?: maxPx
        val ih = drawable.intrinsicHeight.takeIf { it > 0 } ?: maxPx
        val scale = minOf(1f, minOf(maxPx.toFloat() / iw, maxPx.toFloat() / ih))
        val targetW = (iw * scale).toInt().coerceIn(1, maxPx)
        val targetH = (ih * scale).toInt().coerceIn(1, maxPx)

        return runCatching {
            val bitmap = Bitmap.createBitmap(targetW, targetH, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bitmap)
            drawable.setBounds(0, 0, targetW, targetH)
            drawable.draw(canvas)
            bitmap
        }.getOrNull()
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

    suspend fun scanAllApks(
        context: Context,
        store: ApkStore,
        existingCache: List<ApkItem> = emptyList()
    ): List<ApkItem> =
        withContext(Dispatchers.IO) {
            val pm = context.packageManager
            val installedPackages = loadInstalledPackages(pm)

            val cachedById = HashMap<String, ApkItem>(existingCache.size)
            val cachedByUri = HashMap<String, ApkItem>(existingCache.size)
            existingCache.forEach { item ->
                cachedById[item.id] = item
                item.contentUri?.let { cachedByUri[it] = item }
            }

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
                        val fileSize = file.length()
                        val fileModified = file.lastModified()
                        seenNameSize.add("${file.name.lowercase()}_$fileSize")

                        val cached = cachedById[canonical]
                        val item = if (cached != null &&
                            !cached.isCorrupt &&
                            cached.packageName.isNotBlank() &&
                            cached.fileSize == fileSize &&
                            cached.lastModified == fileModified
                        ) {
                            val (status, instName, instCode) = computeInstallStatus(
                                cached.packageName,
                                cached.versionCode,
                                installedPackages
                            )
                            cached.copy(
                                filePath = canonical,
                                source = ApkSource.STORAGE,
                                installStatus = status,
                                installedVersionName = instName,
                                installedVersionCode = instCode
                            )
                        } else {
                            parseApkFromFile(
                                pm = pm,
                                file = file,
                                id = canonical,
                                contentUri = null,
                                mediaStoreId = -1L,
                                source = ApkSource.STORAGE,
                                installedPackages = installedPackages
                            )
                        }
                        discovered[item.id] = item
                    }
                }
            }

            // 2. Fast MediaStore.Files query
            scanMediaStore(context, pm, installedPackages, seenPaths, seenNameSize, cachedById, cachedByUri)
                .forEach { item ->
                    if (!discovered.containsKey(item.id)) {
                        discovered[item.id] = item
                    }
                }

            // 3. Previously opened / imported SAF URIs if still readable (skip temp copy if unchanged)
            for (uriStr in store.getImportedUris()) {
                val uri = runCatching { Uri.parse(uriStr) }.getOrNull() ?: continue
                val cached = cachedByUri[uriStr] ?: cachedById[uriStr]
                if (cached != null && !cached.isCorrupt && cached.packageName.isNotBlank()) {
                    val docName = queryDisplayName(context, uri)
                    val docSize = queryFileSize(context, uri)
                    val docModified = queryLastModified(context, uri)
                    val normalizedName = docName?.let {
                        if (it.endsWith(".apk", ignoreCase = true)) it else "$it.apk"
                    }
                    if (docName != null &&
                        normalizedName == cached.fileName &&
                        (docSize <= 0L || docSize == cached.fileSize) &&
                        (docModified <= 0L || docModified == cached.lastModified)
                    ) {
                        val (status, instName, instCode) = computeInstallStatus(
                            cached.packageName,
                            cached.versionCode,
                            installedPackages
                        )
                        val sig = "${cached.fileName.lowercase()}_${cached.fileSize}"
                        if (!seenNameSize.contains(sig) || cached.filePath == null) {
                            discovered[cached.id] = cached.copy(
                                installStatus = status,
                                installedVersionName = instName,
                                installedVersionCode = instCode
                            )
                        }
                        continue
                    }
                }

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

    fun markDuplicates(items: List<ApkItem>): List<ApkItem> = ApkRules.markDuplicates(items)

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

    suspend fun loadIconForItem(context: Context, item: ApkItem): Bitmap? =
        withContext(Dispatchers.IO) {
            val key = iconCacheKey(item)
            iconCache.get(key)?.let { return@withContext it }

            // Check tiny WebP disk thumbnail cache before touching APK / SAF URI
            readDiskIcon(context, key)?.let { diskBmp ->
                iconCache.put(key, diskBmp)
                return@withContext diskBmp
            }

            val pm = context.packageManager
            val path = item.filePath
            if (path != null && File(path).canRead()) {
                val info = getArchivePackageInfo(pm, path)
                val appInfo = info?.applicationInfo
                if (appInfo != null) {
                    appInfo.sourceDir = path
                    appInfo.publicSourceDir = path
                    val drawable = runCatching { appInfo.loadIcon(pm) }.getOrNull()
                    val bitmap = drawable?.let { drawableToScaledBitmap(it, context) }
                    if (bitmap != null) {
                        iconCache.put(key, bitmap)
                        writeDiskIcon(context, key, bitmap)
                        return@withContext bitmap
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
                        val bitmap = drawable?.let { drawableToScaledBitmap(it, context) }
                        tempFile.delete()
                        if (bitmap != null) {
                            iconCache.put(key, bitmap)
                            writeDiskIcon(context, key, bitmap)
                            return@withContext bitmap
                        }
                    }
                }
            }
            null
        }

    suspend fun prepareInstallIntent(context: Context, item: ApkItem): Intent? =
        withContext(Dispatchers.IO) {
            val apkUri = resolveFileProviderUri(context, item, "install_temp")
                ?: return@withContext null
            Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(apkUri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        }

    suspend fun prepareShareIntent(context: Context, item: ApkItem): Intent? =
        withContext(Dispatchers.IO) {
            val apkUri = resolveFileProviderUri(context, item, "share_temp")
                ?: return@withContext null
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
                cleanupAfterDelete(context, store, item)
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
                cleanupAfterDelete(context, store, item)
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
                        cleanupAfterDelete(context, store, item)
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
            val uri = item.contentUri?.let { runCatching { Uri.parse(it) }.getOrNull() }
            val stillExists = uri != null && isUriStillAccessible(context, uri)
            if (!stillExists) {
                cleanupAfterDelete(context, store, item)
                return@withContext DeleteResult.Deleted
            }
            return@withContext DeleteResult.Failed("Could not delete ${item.fileName} from document provider")
        }

        DeleteResult.Failed("Permission required to delete ${item.fileName}")
    }

    private fun cleanupAfterDelete(context: Context, store: ApkStore, item: ApkItem) {
        val key = iconCacheKey(item)
        iconCache.remove(key)
        runCatching { iconDiskFile(context, key).delete() }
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
        seenNameSize: MutableSet<String>,
        cachedById: Map<String, ApkItem>,
        cachedByUri: Map<String, ApkItem>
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
                                val cached = cachedById[canonical]
                                val fileSize = file.length()
                                val fileModified = file.lastModified()
                                val entry = if (cached != null &&
                                    !cached.isCorrupt &&
                                    cached.packageName.isNotBlank() &&
                                    cached.fileSize == fileSize &&
                                    cached.lastModified == fileModified
                                ) {
                                    val (status, instName, instCode) = computeInstallStatus(
                                        cached.packageName,
                                        cached.versionCode,
                                        installedPackages
                                    )
                                    cached.copy(
                                        filePath = canonical,
                                        contentUri = contentUri.toString(),
                                        mediaStoreId = msId,
                                        installStatus = status,
                                        installedVersionName = instName,
                                        installedVersionCode = instCode
                                    )
                                } else {
                                    parseApkFromFile(
                                        pm = pm,
                                        file = file,
                                        id = canonical,
                                        contentUri = contentUri.toString(),
                                        mediaStoreId = msId,
                                        source = ApkSource.MEDIA_STORE,
                                        installedPackages = installedPackages
                                    )
                                }
                                results.add(entry)
                                continue
                            }
                        }
                    }

                    val sig = "${fileName.lowercase()}_$size"
                    if (seenNameSize.contains(sig)) continue
                    seenNameSize.add(sig)

                    val uriId = contentUri.toString()
                    val cachedNonDirect = cachedById[uriId] ?: cachedByUri[uriId]
                    if (cachedNonDirect != null &&
                        !cachedNonDirect.isCorrupt &&
                        cachedNonDirect.packageName.isNotBlank() &&
                        cachedNonDirect.fileName == fileName &&
                        cachedNonDirect.fileSize == size &&
                        cachedNonDirect.lastModified == lastModified
                    ) {
                        val (status, instName, instCode) = computeInstallStatus(
                            cachedNonDirect.packageName,
                            cachedNonDirect.versionCode,
                            installedPackages
                        )
                        results.add(
                            cachedNonDirect.copy(
                                installStatus = status,
                                installedVersionName = instName,
                                installedVersionCode = instCode
                            )
                        )
                        continue
                    }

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
        val docModified = queryLastModified(context, uri).takeIf { it > 0L }
            ?: System.currentTimeMillis()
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
            overrideModified = docModified,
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
            // Icons are loaded lazily when visible in the list or opened in details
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

    private fun resolveFileProviderUri(
        context: Context,
        item: ApkItem,
        tempSubDir: String
    ): Uri? {
        val authority = "${context.packageName}.fileprovider"
        val path = item.filePath
        if (path != null) {
            val file = File(path)
            if (file.exists() && file.canRead()) {
                val directUri = runCatching {
                    FileProvider.getUriForFile(context, authority, file)
                }.getOrNull()
                if (directUri != null) return directUri

                // Fallback for files on removable SD cards or paths outside FileProvider XML
                val tempDir = File(context.cacheDir, tempSubDir)
                cleanupTempDir(tempDir)
                val safeName = item.fileName.replace(Regex("[^a-zA-Z0-9._-]"), "_")
                    .ifBlank { "temp_${System.currentTimeMillis()}.apk" }
                val outFile = File(tempDir, "${System.nanoTime()}_$safeName")
                val copied = runCatching {
                    if (!tempDir.exists()) tempDir.mkdirs()
                    file.inputStream().use { input ->
                        FileOutputStream(outFile).use { output ->
                            input.copyTo(output, bufferSize = 32 * 1024)
                        }
                    }
                    outFile.length() > 0L
                }.getOrDefault(false)
                if (copied) {
                    return runCatching {
                        FileProvider.getUriForFile(context, authority, outFile)
                    }.getOrNull()
                }
                outFile.delete()
            }
        }
        val uriStr = item.contentUri ?: return null
        val uri = runCatching { Uri.parse(uriStr) }.getOrNull() ?: return null
        val tempDir = File(context.cacheDir, tempSubDir)
        cleanupTempDir(tempDir)
        val tempFile = copyUriToTemp(context, uri, tempSubDir, item.fileName) ?: return null
        return runCatching {
            FileProvider.getUriForFile(context, authority, tempFile)
        }.getOrNull()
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

    private fun queryLastModified(context: Context, uri: Uri): Long {
        return runCatching {
            context.contentResolver.query(
                uri,
                arrayOf(DocumentsContract.Document.COLUMN_LAST_MODIFIED),
                null,
                null,
                null
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val idx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_LAST_MODIFIED)
                    if (idx >= 0 && !cursor.isNull(idx)) cursor.getLong(idx) else 0L
                } else 0L
            } ?: 0L
        }.getOrDefault(0L)
    }

    private fun isUriStillAccessible(context: Context, uri: Uri): Boolean {
        return runCatching {
            context.contentResolver.openAssetFileDescriptor(uri, "r")?.use { true } ?: false
        }.getOrDefault(false)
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
