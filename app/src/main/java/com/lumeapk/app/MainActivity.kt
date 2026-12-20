package com.lumeapk.app

import android.Manifest
import android.animation.ObjectAnimator
import android.app.Activity
import android.content.Intent
import android.content.res.ColorStateList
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
import android.view.inputmethod.EditorInfo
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
import com.lumeapk.app.ui.GlassPalette
import com.lumeapk.app.ui.ThemeManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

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
    private val deletedIdsInBatch = HashSet<String>()
    private var currentDeleteCandidate: ApkItem? = null
    private var deletedInBatchCount = 0

    private var refreshAnimator: ObjectAnimator? = null
    private var searchJob: Job? = null
    private var rebuildJob: Job? = null
    private var isScanning = false
    private var lastAppliedPalette: GlassPalette? = null
    private var lastAppliedSelectionMode: Boolean? = null
    private var shouldRefreshStatusesOnResume = false
    private var lastStatusRefreshMs = 0L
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
                    deletedIdsInBatch.add(candidate.id)
                }
                processNextPendingDelete()
            }
        } else {
            processNextPendingDelete()
        }
    }

    companion object {
        private const val STATE_SELECTION_MODE = "state_selection_mode"
        private const val STATE_SELECTED_IDS = "state_selected_ids"
        private const val STATE_SEARCH_QUERY = "state_search_query"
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

        // Restore UI state across configuration changes (rotation)
        if (savedInstanceState != null) {
            isSelectionMode = savedInstanceState.getBoolean(STATE_SELECTION_MODE, false)
            savedInstanceState.getStringArrayList(STATE_SELECTED_IDS)?.let { ids ->
                selectedIds.clear()
                selectedIds.addAll(ids)
            }
            searchQuery = savedInstanceState.getString(STATE_SEARCH_QUERY, "")
        }

        setupWindowInsets()
        setupRecyclerViews()
        setupListeners()
        setupBackNavigation()

        if (searchQuery.isNotEmpty()) {
            binding.etSearch.setText(searchQuery)
            binding.etSearch.setSelection(searchQuery.length)
            binding.btnClearSearch.visibility = View.VISIBLE
        }
        if (isSelectionMode) {
            binding.btnSelectMode.text = getString(R.string.done)
            binding.selectionBar.visibility = View.VISIBLE
            updateSelectionBar()
        }

        applyCurrentTheme(animate = false)

        // Instant async cache-first startup, then incremental background scan
        lifecycleScope.launch {
            val cached = store.getCachedApksAsync()
            if (cached.isNotEmpty()) {
                allApks = cached
                rebuildUi()
                if (isSelectionMode) {
                    updateSelectionBar()
                }
            }
            refreshApks(showToast = false)
        }

        // Handle incoming ACTION_VIEW .apk intent if opened from file manager/browser
        handleIncomingIntent(intent)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean(STATE_SELECTION_MODE, isSelectionMode)
        outState.putStringArrayList(STATE_SELECTED_IDS, ArrayList(selectedIds))
        outState.putString(STATE_SEARCH_QUERY, searchQuery)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncomingIntent(intent)
    }

    override fun onStop() {
        super.onStop()
        shouldRefreshStatusesOnResume = true
    }

    override fun onResume() {
        super.onResume()
        updatePermissionBanner()

        val palette = ThemeManager.currentPalette(this, store)
        if (lastAppliedPalette != palette || lastAppliedSelectionMode != isSelectionMode) {
            applyCurrentTheme(animate = false)
            rebuildUi()
        }

        val now = System.currentTimeMillis()
        val stale = (now - lastStatusRefreshMs) > 60_000L
        if (allApks.isNotEmpty() && !isScanning && (shouldRefreshStatusesOnResume || stale)) {
            shouldRefreshStatusesOnResume = false
            lastStatusRefreshMs = now
            lifecycleScope.launch {
                val updated = ApkScanner.refreshInstallStatuses(this@MainActivity, allApks)
                if (updated != allApks) {
                    allApks = updated
                    withContext(Dispatchers.IO) { store.saveCachedApks(updated) }
                    rebuildUi()
                }
            }
        }
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        ApkScanner.trimIconCache(level)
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
            onDetailsClick = { item -> showApkDetails(item) },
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
                val nextQuery = s?.toString()?.trim().orEmpty()
                binding.btnClearSearch.visibility =
                    if (nextQuery.isEmpty()) View.GONE else View.VISIBLE
                if (nextQuery == searchQuery) return
                searchQuery = nextQuery
                searchJob?.cancel()
                if (nextQuery.isEmpty()) {
                    rebuildUi()
                } else {
                    searchJob = lifecycleScope.launch {
                        delay(150L)
                        rebuildUi()
                    }
                }
            }
            override fun afterTextChanged(s: Editable?) {}
        })

        binding.etSearch.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_SEARCH) {
                binding.etSearch.clearFocus()
                val imm = getSystemService(INPUT_METHOD_SERVICE) as? InputMethodManager
                imm?.hideSoftInputFromWindow(binding.etSearch.windowToken, 0)
                searchJob?.cancel()
                rebuildUi()
                true
            } else {
                false
            }
        }

        binding.btnClearSearch.setOnClickListener {
            clearSearchAndHideKeyboard()
        }

        binding.btnDateGroup.setOnClickListener {
            dateGroupingEnabled = !dateGroupingEnabled
            store.setDateGroupingEnabled(dateGroupingEnabled)
            updateDateGroupPill(ThemeManager.currentPalette(this, store))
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

        binding.btnEmptyAction.setOnClickListener {
            when {
                searchQuery.isNotBlank() -> clearSearchAndHideKeyboard()
                selectedFilter != ApkFilter.ALL -> {
                    selectedFilter = ApkFilter.ALL
                    store.setSelectedFilter(ApkFilter.ALL)
                    rebuildUi()
                }
                !ApkScanner.hasFullStorageAccess(this) -> requestFullStorageAccess()
                else -> refreshApks(showToast = true)
            }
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

        binding.btnTheme.background = ThemeManager.wrapWithRipple(
            this, ThemeManager.createGlassPillDrawable(this, palette), 999f, palette
        )
        binding.ivTheme.setColorFilter(palette.textPrimary)

        binding.btnRefresh.background = ThemeManager.wrapWithRipple(
            this, ThemeManager.createGlassPillDrawable(this, palette), 999f, palette
        )
        binding.ivRefresh.setColorFilter(palette.textPrimary)

        binding.btnSelectMode.background = if (isSelectionMode) {
            ThemeManager.wrapWithRipple(
                this, ThemeManager.createChipActiveDrawable(this, palette), 999f, palette, onAccent = true
            )
        } else {
            ThemeManager.wrapWithRipple(
                this, ThemeManager.createGlassPillDrawable(this, palette), 999f, palette
            )
        }
        binding.btnSelectMode.setTextColor(if (isSelectionMode) Color.WHITE else palette.textPrimary)

        binding.searchContainer.background = ThemeManager.createGlassPillDrawable(this, palette)
        binding.ivSearch.setColorFilter(palette.textSecondary)
        binding.etSearch.setTextColor(palette.textPrimary)
        binding.etSearch.setHintTextColor(palette.textSecondary)
        binding.btnClearSearch.background = ThemeManager.createBorderlessRipple(this, palette)
        binding.btnClearSearch.setColorFilter(palette.textSecondary)

        updateDateGroupPill(palette)
        updateSortPill(palette)

        binding.scanProgressBar.indeterminateTintList = ColorStateList.valueOf(palette.accent)

        binding.permissionBanner.background = ThemeManager.createGlassCardDrawable(this, palette)
        binding.ivPermissionIcon.setColorFilter(palette.accent)
        binding.tvPermissionTitle.setTextColor(palette.textPrimary)
        binding.tvPermissionDesc.setTextColor(palette.textSecondary)
        binding.btnGrantAccess.background = ThemeManager.wrapWithRipple(
            this, ThemeManager.createChipActiveDrawable(this, palette), 999f, palette, onAccent = true
        )

        binding.cleanBanner.background = ThemeManager.createGlassCardDrawable(this, palette)
        binding.tvCleanTitle.setTextColor(palette.textPrimary)
        binding.tvCleanDesc.setTextColor(palette.textSecondary)
        binding.btnCleanAll.background = ThemeManager.wrapWithRipple(
            this,
            ThemeManager.createTagDrawable(
                this,
                Color.argb(
                    38,
                    Color.red(palette.destructive),
                    Color.green(palette.destructive),
                    Color.blue(palette.destructive)
                )
            ),
            999f,
            palette
        )
        binding.btnCleanAll.setTextColor(palette.destructive)

        binding.emptyIconBadge.background = ThemeManager.createBadgeDrawable(this, palette)
        binding.ivEmptyIcon.setColorFilter(palette.accent)
        binding.tvEmptyTitle.setTextColor(palette.textPrimary)
        binding.tvEmptySubtitle.setTextColor(palette.textSecondary)
        binding.btnEmptyAction.background = ThemeManager.wrapWithRipple(
            this, ThemeManager.createChipActiveDrawable(this, palette), 999f, palette, onAccent = true
        )

        binding.selectionBar.background = ThemeManager.createSheetDrawable(this, palette)
        binding.tvSelectionCount.setTextColor(palette.textPrimary)
        binding.btnSelectAll.background = ThemeManager.wrapWithRipple(
            this, ThemeManager.createGlassPillDrawable(this, palette), 999f, palette
        )
        binding.btnSelectAll.setTextColor(palette.textPrimary)
        binding.btnBulkInstall.background = ThemeManager.wrapWithRipple(
            this, ThemeManager.createChipActiveDrawable(this, palette), 999f, palette, onAccent = true
        )
        binding.btnBulkDelete.background = ThemeManager.wrapWithRipple(
            this,
            ThemeManager.createTagDrawable(
                this,
                Color.argb(
                    38,
                    Color.red(palette.destructive),
                    Color.green(palette.destructive),
                    Color.blue(palette.destructive)
                )
            ),
            999f,
            palette
        )
        binding.btnBulkDelete.setTextColor(palette.destructive)

        apkAdapter.updateVisualState(palette, isSelectionMode, selectedIds)
        lastAppliedPalette = palette
        lastAppliedSelectionMode = isSelectionMode
    }

    private fun updateDateGroupPill(palette: GlassPalette) {
        if (dateGroupingEnabled) {
            binding.btnDateGroup.background = ThemeManager.wrapWithRipple(
                this, ThemeManager.createChipActiveDrawable(this, palette), 999f, palette, onAccent = true
            )
            binding.ivDateGroup.setColorFilter(Color.WHITE)
        } else {
            binding.btnDateGroup.background = ThemeManager.wrapWithRipple(
                this, ThemeManager.createGlassPillDrawable(this, palette), 999f, palette
            )
            binding.ivDateGroup.setColorFilter(palette.textSecondary)
        }
    }

    private fun updateSortPill(palette: GlassPalette) {
        val isCustomSort = sortOrder != SortOrder.NEWEST
        binding.tvSort.text = if (isCustomSort) sortOrder.shortLabel else getString(R.string.sort)
        binding.btnSort.background = ThemeManager.wrapWithRipple(
            this, ThemeManager.createGlassPillDrawable(this, palette), 999f, palette
        )
        val fg = if (isCustomSort) palette.accent else palette.textPrimary
        val iconTint = if (isCustomSort) palette.accent else palette.textSecondary
        binding.ivSort.setColorFilter(iconTint)
        binding.tvSort.setTextColor(fg)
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
                val scanned = ApkScanner.scanAllApks(this@MainActivity, store, allApks)
                allApks = scanned
                lastStatusRefreshMs = System.currentTimeMillis()
                shouldRefreshStatusesOnResume = false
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
        binding.scanProgressBar.visibility = View.VISIBLE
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
        binding.scanProgressBar.visibility = View.GONE
    }

    private data class ComputedUiState(
        val filterChips: List<FilterChipItem>,
        val sorted: List<ApkItem>,
        val rows: List<ApkListRow>,
        val totalBytes: Long,
        val reclaimableBytes: Long
    )

    private fun rebuildUi() {
        val snapshotApks = allApks
        val snapshotQuery = searchQuery
        val snapshotFilter = selectedFilter
        val snapshotSort = sortOrder
        val snapshotDateGroup = dateGroupingEnabled
        val palette = ThemeManager.currentPalette(this, store)

        rebuildJob?.cancel()
        rebuildJob = lifecycleScope.launch {
            val state = withContext(Dispatchers.Default) {
                var updateCount = 0
                var notInstalledCount = 0
                var installedCount = 0
                var cleanableCount = 0

                snapshotApks.forEach { item ->
                    when (item.installStatus) {
                        InstallStatus.UPDATE_AVAILABLE -> updateCount++
                        InstallStatus.NOT_INSTALLED -> notInstalledCount++
                        InstallStatus.INSTALLED -> installedCount++
                        InstallStatus.OLDER_VERSION -> Unit
                    }
                    if (item.isCleanable) cleanableCount++
                }

                val filterChips = listOf(
                    FilterChipItem(ApkFilter.ALL, snapshotApks.size),
                    FilterChipItem(ApkFilter.UPDATES, updateCount),
                    FilterChipItem(ApkFilter.NOT_INSTALLED, notInstalledCount),
                    FilterChipItem(ApkFilter.INSTALLED, installedCount),
                    FilterChipItem(ApkFilter.OBSOLETE, cleanableCount)
                )

                val filtered = snapshotApks.filter { item ->
                    val filterMatch = when (snapshotFilter) {
                        ApkFilter.ALL -> true
                        ApkFilter.UPDATES -> item.installStatus == InstallStatus.UPDATE_AVAILABLE
                        ApkFilter.NOT_INSTALLED -> item.installStatus == InstallStatus.NOT_INSTALLED
                        ApkFilter.INSTALLED -> item.installStatus == InstallStatus.INSTALLED
                        ApkFilter.OBSOLETE -> item.isCleanable
                    }
                    val queryMatch = snapshotQuery.isBlank() ||
                        item.effectiveLabel.contains(snapshotQuery, ignoreCase = true) ||
                        item.fileName.contains(snapshotQuery, ignoreCase = true) ||
                        item.packageName.contains(snapshotQuery, ignoreCase = true) ||
                        item.folderName.contains(snapshotQuery, ignoreCase = true)
                    filterMatch && queryMatch
                }

                val sorted = when (snapshotSort) {
                    SortOrder.NEWEST -> filtered.sortedByDescending { it.lastModified }
                    SortOrder.OLDEST -> filtered.sortedBy { it.lastModified }
                    SortOrder.NAME_ASC -> filtered.sortedBy { it.effectiveLabel.lowercase() }
                    SortOrder.NAME_DESC -> filtered.sortedByDescending { it.effectiveLabel.lowercase() }
                    SortOrder.LARGEST -> filtered.sortedByDescending { it.fileSize }
                    SortOrder.SMALLEST -> filtered.sortedBy { it.fileSize }
                }

                val rows = buildList {
                    if (snapshotDateGroup &&
                        (snapshotSort == SortOrder.NEWEST || snapshotSort == SortOrder.OLDEST)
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

                val totalBytes = sorted.sumOf { it.fileSize }
                val reclaimableBytes = if (snapshotFilter == ApkFilter.OBSOLETE) totalBytes else 0L

                ComputedUiState(
                    filterChips = filterChips,
                    sorted = sorted,
                    rows = rows,
                    totalBytes = totalBytes,
                    reclaimableBytes = reclaimableBytes
                )
            }

            visibleApks = state.sorted
            filterAdapter.submit(state.filterChips, snapshotFilter, palette)

            if (snapshotFilter == ApkFilter.OBSOLETE && state.sorted.isNotEmpty()) {
                val reclaimable = ApkFormatters.formatSize(state.reclaimableBytes)
                binding.tvCleanTitle.text = "${state.sorted.size} Cleanable • $reclaimable"
                binding.cleanBanner.visibility = View.VISIBLE
            } else {
                binding.cleanBanner.visibility = View.GONE
            }

            updateSortPill(palette)
            apkAdapter.updateVisualState(palette, isSelectionMode, selectedIds)
            apkAdapter.submitList(state.rows)

            binding.tvSubtitle.text =
                "${state.sorted.size} APK${if (state.sorted.size == 1) "" else "s"} • ${ApkFormatters.formatSize(state.totalBytes)}"

            val isEmpty = state.sorted.isEmpty()
            binding.emptyState.visibility = if (isEmpty) View.VISIBLE else View.GONE
            binding.rvApks.visibility = if (isEmpty) View.GONE else View.VISIBLE

            if (isEmpty) {
                when {
                    snapshotQuery.isNotBlank() -> {
                        binding.tvEmptyTitle.text = getString(R.string.no_search_results_title)
                        binding.tvEmptySubtitle.text = getString(R.string.no_search_results_subtitle)
                        binding.btnEmptyAction.text = getString(R.string.clear_search)
                    }
                    snapshotFilter != ApkFilter.ALL -> {
                        binding.tvEmptyTitle.text = getString(R.string.no_filter_results_title)
                        binding.tvEmptySubtitle.text = getString(R.string.no_filter_results_subtitle)
                        binding.btnEmptyAction.text = getString(R.string.show_all_apks)
                    }
                    !ApkScanner.hasFullStorageAccess(this@MainActivity) -> {
                        binding.tvEmptyTitle.text = getString(R.string.empty_title)
                        binding.tvEmptySubtitle.text = getString(R.string.empty_subtitle)
                        binding.btnEmptyAction.text = getString(R.string.grant_full_access)
                    }
                    else -> {
                        binding.tvEmptyTitle.text = getString(R.string.empty_title)
                        binding.tvEmptySubtitle.text = getString(R.string.empty_subtitle)
                        binding.btnEmptyAction.text = getString(R.string.rescan_device)
                    }
                }
            }
        }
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
                shouldRefreshStatusesOnResume = true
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
                    shouldRefreshStatusesOnResume = true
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
                            store.saveCachedApksAsync(allApks)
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
                    shouldRefreshStatusesOnResume = true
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
        val cachedIcon = ApkScanner.getCachedIcon(item)

        // Open dialog immediately with known metadata; load icon + signature/permissions inline
        val handle = GlassDialogs.showApkDetailsDialog(
            context = this,
            palette = palette,
            item = item,
            iconBitmap = cachedIcon,
            inspection = null,
            onInstall = { installApk(item) },
            onDelete = {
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

        lifecycleScope.launch {
            val iconDeferred = async {
                cachedIcon ?: ApkScanner.loadIconForItem(this@MainActivity, item)
            }
            val inspectDeferred = async {
                ApkScanner.inspectApkDetails(this@MainActivity, item)
            }
            val icon = iconDeferred.await()
            val inspection = inspectDeferred.await()
            handle.updateDetails(icon, inspection)
        }
    }

    private fun startDeleteQueue(items: List<ApkItem>) {
        pendingDeleteQueue.clear()
        deletedIdsInBatch.clear()
        pendingDeleteQueue.addAll(items)
        deletedInBatchCount = 0
        processNextPendingDelete()
    }

    private fun processNextPendingDelete() {
        val next = pendingDeleteQueue.removeFirstOrNull()
        if (next == null) {
            if (deletedInBatchCount > 0) {
                if (deletedIdsInBatch.isNotEmpty()) {
                    allApks = ApkScanner.markDuplicates(
                        allApks.filterNot { it.id in deletedIdsInBatch }
                    )
                    val updatedSnapshot = allApks
                    lifecycleScope.launch(Dispatchers.IO) {
                        store.saveCachedApks(updatedSnapshot)
                    }
                    rebuildUi()
                }
                Toast.makeText(
                    this,
                    "Deleted $deletedInBatchCount APK${if (deletedInBatchCount > 1) "s" else ""}",
                    Toast.LENGTH_SHORT
                ).show()
                deletedIdsInBatch.clear()
            }
            return
        }

        lifecycleScope.launch {
            when (val res = ApkScanner.deleteApk(this@MainActivity, store, next)) {
                is DeleteResult.Deleted -> {
                    deletedInBatchCount++
                    deletedIdsInBatch.add(next.id)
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
        searchJob?.cancel()
        rebuildJob?.cancel()
        refreshAnimator?.cancel()
        refreshAnimator = null
        ThemeManager.cancelAmbientAnimation()
        GlassDialogs.dismissActiveDialog()
        super.onDestroy()
    }
}
