package com.lumeapk.app

import android.Manifest
import android.animation.ObjectAnimator
import android.app.Activity
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.text.Editable
import android.text.TextWatcher
import android.view.View
import android.view.animation.LinearInterpolator
import android.view.inputmethod.InputMethodManager
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.LinearLayoutManager
import com.lumeapk.app.data.ApkScanner
import com.lumeapk.app.data.ApkStore
import com.lumeapk.app.data.DeleteResult
import com.lumeapk.app.databinding.ActivityMainBinding
import com.lumeapk.app.model.ApkFilter
import com.lumeapk.app.model.ApkFormatters
import com.lumeapk.app.model.ApkItem
import com.lumeapk.app.model.ApkListRow
import com.lumeapk.app.model.FilterChipItem
import com.lumeapk.app.model.InstallStatus
import com.lumeapk.app.model.SortOrder
import com.lumeapk.app.ui.ApkListAdapter
import com.lumeapk.app.ui.FilterChipAdapter
import com.lumeapk.app.ui.GlassDialogs
import com.lumeapk.app.ui.ThemeManager
import kotlinx.coroutines.async
import kotlinx.coroutines.launch

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private lateinit var store: ApkStore
    private lateinit var apkAdapter: ApkListAdapter
    private lateinit var filterAdapter: FilterChipAdapter

    private var allApks: List<ApkItem> = emptyList()
    private var visibleApks: List<ApkItem> = emptyList()
    private var searchQuery: String = ""
    private var selectedFilter: ApkFilter = ApkFilter.ALL
    private var sortOrder: SortOrder = SortOrder.NEWEST
    private var dateGroupingEnabled: Boolean = true

    private var isSelectionMode: Boolean = false
    private val selectedIds = LinkedHashSet<String>()

    private var pendingInstallItem: ApkItem? = null
    private val pendingBatchInstallQueue = ArrayDeque<ApkItem>()
    private var isBatchInstalling = false

    private val pendingDeleteQueue = ArrayDeque<ApkItem>()
    private var currentDeleteCandidate: ApkItem? = null
    private var deletedInBatchCount = 0

    private var refreshAnimator: ObjectAnimator? = null
    private var isScanning = false
    private var baseMainPadTop = 0
    private var baseMainPadLeft = 0
    private var baseMainPadRight = 0
    private var baseSelBarMarginBottom = 0

    private val storagePermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        updatePermissionBanner()
        if (ApkScanner.hasFullStorageAccess(this)) {
            refreshApks(showToast = false)
        }
    }

    private val manageFilesLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) {
        updatePermissionBanner()
        if (ApkScanner.hasFullStorageAccess(this)) {
            refreshApks(showToast = false)
        }
    }

    private val unknownSourcesLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) {
        val pending = pendingInstallItem
        pendingInstallItem = null
        if (pending != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            packageManager.canRequestPackageInstalls()
        ) {
            if (isBatchInstalling) {
                launchSingleQueuedInstall(pending)
            } else {
                installApk(pending)
            }
        } else {
            isBatchInstalling = false
            pendingBatchInstallQueue.clear()
        }
    }

    private val batchInstallLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) {
        if (isBatchInstalling) {
            processNextBatchInstall()
        }
    }

    private val recoverableDeleteLauncher = registerForActivityResult(
        ActivityResultContracts.StartIntentSenderForResult()
    ) { result ->
        val candidate = currentDeleteCandidate
        currentDeleteCandidate = null
        if (result.resultCode == Activity.RESULT_OK && candidate != null) {
            lifecycleScope.launch {
                val retry = ApkScanner.deleteApk(this@MainActivity, store, candidate)
                if (retry is DeleteResult.Deleted) {
                    deletedInBatchCount++
                }
                processNextPendingDelete()
            }
        } else {
            processNextPendingDelete()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        store = ApkStore(this)
        selectedFilter = store.getSelectedFilter()
        sortOrder = store.getSortOrder()
        dateGroupingEnabled = store.isDateGroupingEnabled()

        setupWindowInsets()
        setupRecyclerViews()
        setupListeners()
        setupBackNavigation()

        applyCurrentTheme(animate = false)

        // Instant cache-first startup
        allApks = store.getCachedApks()
        rebuildUi()
        updatePermissionBanner()

        // Background device scan
        refreshApks(showToast = false)

        // Handle incoming ACTION_VIEW .apk intent if opened from file manager/browser
        handleIncomingIntent(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncomingIntent(intent)
    }

    override fun onResume() {
        super.onResume()
        updatePermissionBanner()
        applyCurrentTheme(animate = false)
        if (allApks.isNotEmpty()) {
            lifecycleScope.launch {
                val updated = ApkScanner.refreshInstallStatuses(this@MainActivity, allApks)
                if (updated != allApks) {
                    allApks = updated
                    store.saveCachedApks(updated)
                }
                rebuildUi()
            }
        }
    }

    private fun setupWindowInsets() {
        baseMainPadTop = binding.mainContent.paddingTop
        baseMainPadLeft = binding.mainContent.paddingLeft
        baseMainPadRight = binding.mainContent.paddingRight
        baseSelBarMarginBottom = ThemeManager.dp(this, 18f)

        ViewCompat.setOnApplyWindowInsetsListener(binding.rootAmbient) { _, insets ->
            val bars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
            )
            binding.mainContent.setPadding(
                baseMainPadLeft + bars.left,
                baseMainPadTop + bars.top,
                baseMainPadRight + bars.right,
                0
            )
            (binding.selectionBar.layoutParams as? android.widget.FrameLayout.LayoutParams)?.let { lp ->
                lp.bottomMargin = baseSelBarMarginBottom + bars.bottom
                lp.leftMargin = ThemeManager.dp(this, 16f) + bars.left
                lp.rightMargin = ThemeManager.dp(this, 16f) + bars.right
                binding.selectionBar.layoutParams = lp
            }
            val bottomListPad = if (isSelectionMode) ThemeManager.dp(this, 90f) else ThemeManager.dp(this, 24f)
            binding.rvApks.setPadding(0, 0, 0, bottomListPad + bars.bottom)
            insets
        }
    }

    private fun setupRecyclerViews() {
        filterAdapter = FilterChipAdapter { filter ->
            selectedFilter = filter
            store.setSelectedFilter(filter)
            rebuildUi()
        }
        binding.rvFilters.layoutManager =
            LinearLayoutManager(this, LinearLayoutManager.HORIZONTAL, false)
        binding.rvFilters.adapter = filterAdapter

        apkAdapter = ApkListAdapter(
            scope = lifecycleScope,
            onInstallClick = { item -> installApk(item) },
            onMoreClick = { item -> openActionsSheet(item) },
            onLongPress = { item ->
                if (!isSelectionMode) {
                    enterSelectionMode(item.id)
                } else {
                    toggleSelectItem(item.id)
                }
            },
            onToggleSelect = { item -> toggleSelectItem(item.id) }
        )

        val isLandscape =
            resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
        binding.rvApks.layoutManager = if (isLandscape) {
            GridLayoutManager(this, 2).apply {
                spanSizeLookup = object : GridLayoutManager.SpanSizeLookup() {
                    override fun getSpanSize(position: Int): Int {
                        return if (apkAdapter.getItemViewType(position) == ApkListAdapter.VIEW_TYPE_HEADER) {
                            2
                        } else {
                            1
                        }
                    }
                }
            }
        } else {
            LinearLayoutManager(this)
        }
        binding.rvApks.adapter = apkAdapter
    }

    private fun setupListeners() {
        binding.btnPersonalBadge.setOnClickListener {
            GlassDialogs.showWelcomeDialog(this, ThemeManager.currentPalette(this, store))
        }

        binding.btnTheme.setOnClickListener {
            GlassDialogs.showThemePickerDialog(this, store) {
                applyCurrentTheme(animate = true)
                rebuildUi()
            }
        }

        binding.btnRefresh.setOnClickListener {
            refreshApks(showToast = true)
        }

        binding.btnSelectMode.setOnClickListener {
            if (isSelectionMode) {
                exitSelectionMode()
            } else {
                enterSelectionMode(initialId = null)
            }
        }

        binding.etSearch.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                searchQuery = s?.toString()?.trim().orEmpty()
                binding.btnClearSearch.visibility =
                    if (searchQuery.isEmpty()) View.GONE else View.VISIBLE
                rebuildUi()
            }
            override fun afterTextChanged(s: Editable?) {}
        })

        binding.btnClearSearch.setOnClickListener {
            clearSearchAndHideKeyboard()
        }

        binding.btnDateGroup.setOnClickListener {
            dateGroupingEnabled = !dateGroupingEnabled
            store.setDateGroupingEnabled(dateGroupingEnabled)
            applyCurrentTheme(animate = false)
            rebuildUi()
        }

        binding.btnSort.setOnClickListener {
            GlassDialogs.showSortDialog(
                this,
                ThemeManager.currentPalette(this, store),
                sortOrder
            ) { chosen ->
                sortOrder = chosen
                store.setSortOrder(chosen)
                rebuildUi()
            }
        }

        binding.btnGrantAccess.setOnClickListener {
            requestFullStorageAccess()
        }

        binding.btnCleanAll.setOnClickListener {
            val cleanable = allApks.filter { it.isCleanable }
            if (cleanable.isEmpty()) return@setOnClickListener
            val totalSize = ApkFormatters.formatSize(cleanable.sumOf { it.fileSize })
            GlassDialogs.showDeleteConfirmDialog(
                context = this,
                palette = ThemeManager.currentPalette(this, store),
                count = cleanable.size,
                singleName = cleanable.firstOrNull()?.fileName,
                titleOverride = "Clean ${cleanable.size} APKs ($totalSize)?"
            ) {
                startDeleteQueue(cleanable)
            }
        }

        binding.btnSelectAll.setOnClickListener {
            val visibleIds = visibleApks.map { it.id }
            if (visibleIds.isNotEmpty() && selectedIds.containsAll(visibleIds)) {
                selectedIds.clear()
            } else {
                selectedIds.addAll(visibleIds)
            }
            updateSelectionBar()
            apkAdapter.updateVisualState(
                ThemeManager.currentPalette(this, store),
                isSelectionMode,
                selectedIds
            )
        }

        binding.btnBulkInstall.setOnClickListener {
            val targets = allApks.filter { it.id in selectedIds && !it.isCorrupt }
            if (targets.isEmpty()) {
                Toast.makeText(this, "Select valid APKs to install", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            exitSelectionMode()
            startBatchInstall(targets)
        }

        binding.btnBulkDelete.setOnClickListener {
            if (selectedIds.isEmpty()) return@setOnClickListener
            val targets = allApks.filter { it.id in selectedIds }
            GlassDialogs.showDeleteConfirmDialog(
                this,
                ThemeManager.currentPalette(this, store),
                targets.size,
                targets.firstOrNull()?.fileName
            ) {
                exitSelectionMode()
                startDeleteQueue(targets)
            }
        }
    }

    private fun setupBackNavigation() {
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                when {
                    isSelectionMode -> exitSelectionMode()
                    searchQuery.isNotEmpty() -> clearSearchAndHideKeyboard()
                    else -> {
                        isEnabled = false
                        onBackPressedDispatcher.onBackPressed()
                    }
                }
            }
        })
    }

    private fun clearSearchAndHideKeyboard() {
        binding.etSearch.setText("")
        binding.etSearch.clearFocus()
        val imm = getSystemService(INPUT_METHOD_SERVICE) as? InputMethodManager
        imm?.hideSoftInputFromWindow(binding.etSearch.windowToken, 0)
    }

    private fun applyCurrentTheme(animate: Boolean) {
        val palette = ThemeManager.currentPalette(this, store)
        ThemeManager.applyAmbientBackground(binding.rootAmbient, palette, animate)

        WindowInsetsControllerCompat(window, window.decorView).apply {
            isAppearanceLightStatusBars = !palette.isDark
            isAppearanceLightNavigationBars = !palette.isDark
        }

        binding.tvHeaderTitle.setTextColor(palette.textPrimary)
        binding.sparkleBadge.background = ThemeManager.createGlassPillDrawable(this, palette)
        binding.ivBadgeIcon.setColorFilter(palette.accent)
        binding.tvSubtitle.setTextColor(palette.textSecondary)

        binding.btnTheme.background = ThemeManager.createGlassPillDrawable(this, palette)
        binding.ivTheme.setColorFilter(palette.textPrimary)

        binding.btnRefresh.background = ThemeManager.createGlassPillDrawable(this, palette)
        binding.ivRefresh.setColorFilter(palette.textPrimary)

        binding.btnSelectMode.background = if (isSelectionMode) {
            ThemeManager.createChipActiveDrawable(this, palette)
        } else {
            ThemeManager.createGlassPillDrawable(this, palette)
        }
        binding.btnSelectMode.setTextColor(if (isSelectionMode) Color.WHITE else palette.textPrimary)

        binding.searchContainer.background = ThemeManager.createGlassPillDrawable(this, palette)
        binding.ivSearch.setColorFilter(palette.textSecondary)
        binding.etSearch.setTextColor(palette.textPrimary)
        binding.etSearch.setHintTextColor(palette.textSecondary)
        binding.btnClearSearch.setColorFilter(palette.textSecondary)

        if (dateGroupingEnabled) {
            binding.btnDateGroup.background = ThemeManager.createChipActiveDrawable(this, palette)
            binding.ivDateGroup.setColorFilter(Color.WHITE)
            binding.tvDateGroup.setTextColor(Color.WHITE)
        } else {
            binding.btnDateGroup.background = ThemeManager.createGlassPillDrawable(this, palette)
            binding.ivDateGroup.setColorFilter(palette.textSecondary)
            binding.tvDateGroup.setTextColor(palette.textPrimary)
        }

        binding.btnSort.background = ThemeManager.createGlassPillDrawable(this, palette)
        binding.ivSort.setColorFilter(palette.textSecondary)
        binding.tvSort.setTextColor(palette.textPrimary)

        binding.permissionBanner.background = ThemeManager.createGlassCardDrawable(this, palette)
        binding.ivPermissionIcon.setColorFilter(palette.accent)
        binding.tvPermissionTitle.setTextColor(palette.textPrimary)
        binding.tvPermissionDesc.setTextColor(palette.textSecondary)
        binding.btnGrantAccess.background = ThemeManager.createChipActiveDrawable(this, palette)

        binding.cleanBanner.background = ThemeManager.createGlassCardDrawable(this, palette)
        binding.tvCleanTitle.setTextColor(palette.textPrimary)
        binding.tvCleanDesc.setTextColor(palette.textSecondary)
        binding.btnCleanAll.background = ThemeManager.createTagDrawable(
            this,
            Color.argb(
                38,
                Color.red(palette.destructive),
                Color.green(palette.destructive),
                Color.blue(palette.destructive)
            )
        )
        binding.btnCleanAll.setTextColor(palette.destructive)

        binding.emptyIconBadge.background = ThemeManager.createBadgeDrawable(this, palette)
        binding.ivEmptyIcon.setColorFilter(palette.accent)
        binding.tvEmptyTitle.setTextColor(palette.textPrimary)
        binding.tvEmptySubtitle.setTextColor(palette.textSecondary)

        binding.selectionBar.background = ThemeManager.createSheetDrawable(this, palette)
        binding.tvSelectionCount.setTextColor(palette.textPrimary)
        binding.btnSelectAll.background = ThemeManager.createGlassPillDrawable(this, palette)
        binding.btnSelectAll.setTextColor(palette.textPrimary)
        binding.btnBulkInstall.background = ThemeManager.createChipActiveDrawable(this, palette)
        binding.btnBulkDelete.background = ThemeManager.createTagDrawable(
            this,
            Color.argb(
                38,
                Color.red(palette.destructive),
                Color.green(palette.destructive),
                Color.blue(palette.destructive)
            )
        )
        binding.btnBulkDelete.setTextColor(palette.destructive)

        apkAdapter.updateVisualState(palette, isSelectionMode, selectedIds)
    }

    private fun updatePermissionBanner() {
        binding.permissionBanner.visibility =
            if (ApkScanner.hasFullStorageAccess(this)) View.GONE else View.VISIBLE
    }

    private fun requestFullStorageAccess() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val intent = Intent(
                Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                Uri.parse("package:$packageName")
            )
            runCatching {
                manageFilesLauncher.launch(intent)
            }.onFailure {
                manageFilesLauncher.launch(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION))
            }
        } else {
            val perms = mutableListOf(Manifest.permission.READ_EXTERNAL_STORAGE)
            if (Build.VERSION.SDK_INT <= Build.VERSION_CODES.Q) {
                perms.add(Manifest.permission.WRITE_EXTERNAL_STORAGE)
            }
            storagePermissionLauncher.launch(perms.toTypedArray())
        }
    }

    private fun refreshApks(showToast: Boolean) {
        if (isScanning) return
        isScanning = true
        startRefreshAnimation()

        val previousIds = allApks.map { it.id }.toSet()
        lifecycleScope.launch {
            try {
                val scanned = ApkScanner.scanAllApks(this@MainActivity, store)
                allApks = scanned
                rebuildUi()

                if (showToast) {
                    val newCount = scanned.count { it.id !in previousIds }
                    val msg = if (newCount > 0) {
                        "Found $newCount new APK${if (newCount > 1) "s" else ""}"
                    } else {
                        "Up to date"
                    }
                    Toast.makeText(this@MainActivity, msg, Toast.LENGTH_SHORT).show()
                }
            } finally {
                isScanning = false
                stopRefreshAnimation()
            }
        }
    }

    private fun startRefreshAnimation() {
        refreshAnimator?.cancel()
        refreshAnimator = ObjectAnimator.ofFloat(binding.ivRefresh, View.ROTATION, 0f, 360f).apply {
            duration = 800L
            repeatCount = ObjectAnimator.INFINITE
            interpolator = LinearInterpolator()
            start()
        }
    }

    private fun stopRefreshAnimation() {
        refreshAnimator?.cancel()
        binding.ivRefresh.rotation = 0f
    }

    private fun rebuildUi() {
        val palette = ThemeManager.currentPalette(this, store)

        // Status filter chips with live counts
        val filterChips = listOf(
            FilterChipItem(ApkFilter.ALL, allApks.size),
            FilterChipItem(
                ApkFilter.UPDATES,
                allApks.count { it.installStatus == InstallStatus.UPDATE_AVAILABLE }
            ),
            FilterChipItem(
                ApkFilter.NOT_INSTALLED,
                allApks.count { it.installStatus == InstallStatus.NOT_INSTALLED }
            ),
            FilterChipItem(
                ApkFilter.INSTALLED,
                allApks.count { it.installStatus == InstallStatus.INSTALLED }
            ),
            FilterChipItem(
                ApkFilter.OBSOLETE,
                allApks.count { it.isCleanable }
            )
        )
        filterAdapter.submit(filterChips, selectedFilter, palette)

        // Filter by status & search query
        val filtered = allApks.filter { item ->
            val filterMatch = when (selectedFilter) {
                ApkFilter.ALL -> true
                ApkFilter.UPDATES -> item.installStatus == InstallStatus.UPDATE_AVAILABLE
                ApkFilter.NOT_INSTALLED -> item.installStatus == InstallStatus.NOT_INSTALLED
                ApkFilter.INSTALLED -> item.installStatus == InstallStatus.INSTALLED
                ApkFilter.OBSOLETE -> item.isCleanable
            }
            val queryMatch = searchQuery.isBlank() ||
                item.effectiveLabel.contains(searchQuery, ignoreCase = true) ||
                item.fileName.contains(searchQuery, ignoreCase = true) ||
                item.packageName.contains(searchQuery, ignoreCase = true) ||
                item.folderName.contains(searchQuery, ignoreCase = true)
            filterMatch && queryMatch
        }

        // Sort
        val sorted = when (sortOrder) {
            SortOrder.NEWEST -> filtered.sortedByDescending { it.lastModified }
            SortOrder.OLDEST -> filtered.sortedBy { it.lastModified }
            SortOrder.NAME_ASC -> filtered.sortedBy { it.effectiveLabel.lowercase() }
            SortOrder.NAME_DESC -> filtered.sortedByDescending { it.effectiveLabel.lowercase() }
            SortOrder.LARGEST -> filtered.sortedByDescending { it.fileSize }
            SortOrder.SMALLEST -> filtered.sortedBy { it.fileSize }
        }
        visibleApks = sorted

        // Cleanable banner visibility
        if (selectedFilter == ApkFilter.OBSOLETE && sorted.isNotEmpty()) {
            val reclaimable = ApkFormatters.formatSize(sorted.sumOf { it.fileSize })
            binding.tvCleanTitle.text = "${sorted.size} Cleanable • $reclaimable"
            binding.cleanBanner.visibility = View.VISIBLE
        } else {
            binding.cleanBanner.visibility = View.GONE
        }

        // Build rows with optional Date Grouping
        val rows = buildList {
            if (dateGroupingEnabled &&
                (sortOrder == SortOrder.NEWEST || sortOrder == SortOrder.OLDEST)
            ) {
                var lastHeader: String? = null
                sorted.forEach { item ->
                    val header = ApkFormatters.formatDateGroupHeader(item.lastModified)
                    if (header != lastHeader) {
                        add(ApkListRow.DateHeader(header))
                        lastHeader = header
                    }
                    add(ApkListRow.ApkEntry(item))
                }
            } else {
                sorted.forEach { add(ApkListRow.ApkEntry(it)) }
            }
        }

        apkAdapter.updateVisualState(palette, isSelectionMode, selectedIds)
        apkAdapter.submitList(rows)

        // Header subtitle & empty state
        val totalBytes = sorted.sumOf { it.fileSize }
        binding.tvSubtitle.text =
            "${sorted.size} APK${if (sorted.size == 1) "" else "s"} • ${ApkFormatters.formatSize(totalBytes)}"

        binding.emptyState.visibility = if (sorted.isEmpty()) View.VISIBLE else View.GONE
        binding.rvApks.visibility = if (sorted.isEmpty()) View.GONE else View.VISIBLE
    }

    private fun enterSelectionMode(initialId: String?) {
        isSelectionMode = true
        selectedIds.clear()
        if (initialId != null) selectedIds.add(initialId)
        binding.btnSelectMode.text = getString(R.string.done)
        binding.selectionBar.visibility = View.VISIBLE
        applyCurrentTheme(animate = false)
        updateSelectionBar()
        ViewCompat.requestApplyInsets(binding.rootAmbient)
    }

    private fun exitSelectionMode() {
        isSelectionMode = false
        selectedIds.clear()
        binding.btnSelectMode.text = getString(R.string.select)
        binding.selectionBar.visibility = View.GONE
        applyCurrentTheme(animate = false)
        ViewCompat.requestApplyInsets(binding.rootAmbient)
    }

    private fun toggleSelectItem(id: String) {
        if (!selectedIds.add(id)) {
            selectedIds.remove(id)
        }
        updateSelectionBar()
        apkAdapter.updateVisualState(
            ThemeManager.currentPalette(this, store),
            isSelectionMode,
            selectedIds
        )
    }

    private fun updateSelectionBar() {
        binding.tvSelectionCount.text = "${selectedIds.size} selected"
        val visibleIds = visibleApks.map { it.id }
        val allSelected = visibleIds.isNotEmpty() && selectedIds.containsAll(visibleIds)
        binding.btnSelectAll.text = getString(if (allSelected) R.string.none else R.string.all)
    }

    private fun installApk(item: ApkItem) {
        if (item.isCorrupt) {
            Toast.makeText(this, "Cannot install corrupted APK", Toast.LENGTH_SHORT).show()
            return
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            !packageManager.canRequestPackageInstalls()
        ) {
            pendingInstallItem = item
            isBatchInstalling = false
            GlassDialogs.showUnknownSourcesConfirmDialog(
                this,
                ThemeManager.currentPalette(this, store)
            ) {
                val intent = Intent(
                    Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    Uri.parse("package:$packageName")
                )
                unknownSourcesLauncher.launch(intent)
            }
            return
        }

        lifecycleScope.launch {
            val installIntent = ApkScanner.prepareInstallIntent(this@MainActivity, item)
            if (installIntent == null) {
                Toast.makeText(
                    this@MainActivity,
                    "Unable to read APK file for installation",
                    Toast.LENGTH_SHORT
                ).show()
                return@launch
            }
            runCatching {
                startActivity(installIntent)
            }.onFailure {
                Toast.makeText(
                    this@MainActivity,
                    "No package installer available",
                    Toast.LENGTH_SHORT
                ).show()
            }
        }
    }

    private fun startBatchInstall(items: List<ApkItem>) {
        pendingBatchInstallQueue.clear()
        pendingBatchInstallQueue.addAll(items)
        isBatchInstalling = true
        processNextBatchInstall()
    }

    private fun processNextBatchInstall() {
        val next = pendingBatchInstallQueue.removeFirstOrNull()
        if (next == null) {
            isBatchInstalling = false
            return
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            !packageManager.canRequestPackageInstalls()
        ) {
            pendingInstallItem = next
            GlassDialogs.showUnknownSourcesConfirmDialog(
                this,
                ThemeManager.currentPalette(this, store)
            ) {
                val intent = Intent(
                    Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    Uri.parse("package:$packageName")
                )
                unknownSourcesLauncher.launch(intent)
            }
            return
        }
        launchSingleQueuedInstall(next)
    }

    private fun launchSingleQueuedInstall(item: ApkItem) {
        lifecycleScope.launch {
            val installIntent = ApkScanner.prepareInstallIntent(this@MainActivity, item)
            if (installIntent != null) {
                // Remove FLAG_ACTIVITY_NEW_TASK so startActivityForResult delivers sequential callbacks
                installIntent.flags = Intent.FLAG_GRANT_READ_URI_PERMISSION
                runCatching {
                    batchInstallLauncher.launch(installIntent)
                }.onFailure {
                    processNextBatchInstall()
                }
            } else {
                processNextBatchInstall()
            }
        }
    }

    private fun openActionsSheet(item: ApkItem) {
        val palette = ThemeManager.currentPalette(this, store)
        val launchIntent = ApkScanner.createLaunchAppIntent(this, item.packageName)

        GlassDialogs.showActionsSheet(
            context = this,
            palette = palette,
            item = item,
            canLaunchApp = launchIntent != null,
            onInstall = { installApk(item) },
            onDetails = { showApkDetails(item) },
            onOpenApp = {
                if (launchIntent != null) {
                    runCatching { startActivity(launchIntent) }
                }
            },
            onAppInfo = {
                if (item.packageName.isNotBlank()) {
                    runCatching {
                        startActivity(ApkScanner.createAppInfoIntent(item.packageName))
                    }
                }
            },
            onRename = {
                GlassDialogs.showRenameDialog(this, palette, item) { newName ->
                    lifecycleScope.launch {
                        val renamed = ApkScanner.renameApk(this@MainActivity, store, item, newName)
                        if (renamed != null) {
                            allApks = ApkScanner.markDuplicates(
                                allApks.map { if (it.id == item.id) renamed else it }
                            )
                            store.saveCachedApks(allApks)
                            rebuildUi()
                            Toast.makeText(
                                this@MainActivity,
                                "Renamed to ${renamed.fileName}",
                                Toast.LENGTH_SHORT
                            ).show()
                        } else {
                            Toast.makeText(
                                this@MainActivity,
                                "Could not rename file",
                                Toast.LENGTH_SHORT
                            ).show()
                        }
                    }
                }
            },
            onShare = {
                lifecycleScope.launch {
                    val shareIntent = ApkScanner.prepareShareIntent(this@MainActivity, item)
                    if (shareIntent != null) {
                        startActivity(Intent.createChooser(shareIntent, "Share ${item.fileName}"))
                    } else {
                        Toast.makeText(
                            this@MainActivity,
                            "Unable to share APK file",
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                }
            },
            onUninstallApp = {
                if (item.packageName.isNotBlank()) {
                    val uninstallIntent = Intent(
                        Intent.ACTION_DELETE,
                        Uri.parse("package:${item.packageName}")
                    )
                    runCatching { startActivity(uninstallIntent) }
                }
            },
            onDeleteFile = {
                GlassDialogs.showDeleteConfirmDialog(
                    this,
                    palette,
                    1,
                    item.fileName
                ) {
                    startDeleteQueue(listOf(item))
                }
            }
        )
    }

    private fun showApkDetails(item: ApkItem) {
        val palette = ThemeManager.currentPalette(this, store)
        lifecycleScope.launch {
            val iconDeferred = async {
                ApkScanner.getCachedIcon(item)
                    ?: ApkScanner.loadIconForItem(this@MainActivity, item)
            }
            val inspectDeferred = async {
                ApkScanner.inspectApkDetails(this@MainActivity, item)
            }
            val icon = iconDeferred.await()
            val inspection = inspectDeferred.await()

            GlassDialogs.showApkDetailsDialog(
                context = this@MainActivity,
                palette = palette,
                item = item,
                iconDrawable = icon,
                inspection = inspection,
                onInstall = { installApk(item) },
                onDelete = {
                    GlassDialogs.showDeleteConfirmDialog(
                        this@MainActivity,
                        palette,
                        1,
                        item.fileName
                    ) {
                        startDeleteQueue(listOf(item))
                    }
                }
            )
        }
    }

    private fun startDeleteQueue(items: List<ApkItem>) {
        pendingDeleteQueue.clear()
        pendingDeleteQueue.addAll(items)
        deletedInBatchCount = 0
        processNextPendingDelete()
    }

    private fun processNextPendingDelete() {
        val next = pendingDeleteQueue.removeFirstOrNull()
        if (next == null) {
            if (deletedInBatchCount > 0) {
                Toast.makeText(
                    this,
                    "Deleted $deletedInBatchCount APK${if (deletedInBatchCount > 1) "s" else ""}",
                    Toast.LENGTH_SHORT
                ).show()
                refreshApks(showToast = false)
            }
            return
        }

        lifecycleScope.launch {
            when (val res = ApkScanner.deleteApk(this@MainActivity, store, next)) {
                is DeleteResult.Deleted -> {
                    deletedInBatchCount++
                    allApks = ApkScanner.markDuplicates(allApks.filterNot { it.id == next.id })
                    store.saveCachedApks(allApks)
                    rebuildUi()
                    processNextPendingDelete()
                }
                is DeleteResult.NeedsPermission -> {
                    currentDeleteCandidate = next
                    val req = IntentSenderRequest.Builder(res.intentSender).build()
                    recoverableDeleteLauncher.launch(req)
                }
                is DeleteResult.Failed -> {
                    Toast.makeText(this@MainActivity, res.reason, Toast.LENGTH_SHORT).show()
                    processNextPendingDelete()
                }
            }
        }
    }

    private fun handleIncomingIntent(incoming: Intent?) {
        if (incoming?.action != Intent.ACTION_VIEW) return
        val dataUri = incoming.data ?: return
        incoming.action = null

        lifecycleScope.launch {
            val item = ApkScanner.parseSingleUriForView(this@MainActivity, dataUri)
            if (item != null) {
                showApkDetails(item)
            } else {
                Toast.makeText(
                    this@MainActivity,
                    "Could not open APK file",
                    Toast.LENGTH_SHORT
                ).show()
            }
        }
    }

    override fun onDestroy() {
        refreshAnimator?.cancel()
        super.onDestroy()
    }
}
