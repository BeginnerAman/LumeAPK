package com.lumeapk.app.ui

import android.graphics.Color
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.lumeapk.app.R
import com.lumeapk.app.data.ApkScanner
import com.lumeapk.app.databinding.ItemApkBinding
import com.lumeapk.app.databinding.ItemDateHeaderBinding
import com.lumeapk.app.model.ApkItem
import com.lumeapk.app.model.ApkListRow
import com.lumeapk.app.model.InstallStatus
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

class ApkListAdapter(
    private val scope: CoroutineScope,
    private val onInstallClick: (ApkItem) -> Unit,
    private val onMoreClick: (ApkItem) -> Unit,
    private val onLongPress: (ApkItem) -> Unit,
    private val onToggleSelect: (ApkItem) -> Unit
) : ListAdapter<ApkListRow, RecyclerView.ViewHolder>(DIFF_CALLBACK) {

    companion object {
        const val VIEW_TYPE_HEADER = 0
        const val VIEW_TYPE_APK = 1

        private val DIFF_CALLBACK = object : DiffUtil.ItemCallback<ApkListRow>() {
            override fun areItemsTheSame(oldItem: ApkListRow, newItem: ApkListRow): Boolean {
                return when {
                    oldItem is ApkListRow.DateHeader && newItem is ApkListRow.DateHeader ->
                        oldItem.title == newItem.title
                    oldItem is ApkListRow.ApkEntry && newItem is ApkListRow.ApkEntry ->
                        oldItem.item.id == newItem.item.id
                    else -> false
                }
            }

            override fun areContentsTheSame(oldItem: ApkListRow, newItem: ApkListRow): Boolean {
                return oldItem == newItem
            }
        }
    }

    private var palette: GlassPalette? = null
    private var selectionMode: Boolean = false
    private var selectedIds: Set<String> = emptySet()

    fun updateVisualState(
        glassPalette: GlassPalette,
        isSelectionMode: Boolean,
        selected: Set<String>
    ) {
        val changed = palette != glassPalette ||
            selectionMode != isSelectionMode ||
            selectedIds != selected
        palette = glassPalette
        selectionMode = isSelectionMode
        selectedIds = selected.toSet()
        if (changed) {
            notifyDataSetChanged()
        }
    }

    override fun getItemViewType(position: Int): Int {
        return when (getItem(position)) {
            is ApkListRow.DateHeader -> VIEW_TYPE_HEADER
            is ApkListRow.ApkEntry -> VIEW_TYPE_APK
        }
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
        val inflater = LayoutInflater.from(parent.context)
        return when (viewType) {
            VIEW_TYPE_HEADER -> HeaderViewHolder(
                ItemDateHeaderBinding.inflate(inflater, parent, false)
            )
            else -> ApkViewHolder(
                ItemApkBinding.inflate(inflater, parent, false)
            )
        }
    }

    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
        when (val row = getItem(position)) {
            is ApkListRow.DateHeader -> (holder as HeaderViewHolder).bind(row)
            is ApkListRow.ApkEntry -> (holder as ApkViewHolder).bind(row.item)
        }
    }

    inner class HeaderViewHolder(
        private val binding: ItemDateHeaderBinding
    ) : RecyclerView.ViewHolder(binding.root) {
        fun bind(row: ApkListRow.DateHeader) {
            binding.tvDateHeader.text = row.title
            palette?.let { binding.tvDateHeader.setTextColor(it.textSecondary) }
        }
    }

    inner class ApkViewHolder(
        private val binding: ItemApkBinding
    ) : RecyclerView.ViewHolder(binding.root) {

        private var boundId: String? = null
        private var iconJob: Job? = null

        fun bind(item: ApkItem) {
            val pal = palette ?: return
            val ctx = binding.root.context
            val isSelected = selectionMode && selectedIds.contains(item.id)

            boundId = item.id
            iconJob?.cancel()

            binding.cardRoot.background =
                ThemeManager.createGlassCardDrawable(ctx, pal, selected = isSelected)
            binding.iconContainer.background = ThemeManager.createBadgeDrawable(ctx, pal)

            binding.tvAppName.text = item.effectiveLabel
            binding.tvAppName.setTextColor(pal.textPrimary)

            binding.tvPackageName.text = item.packageName.ifBlank { item.fileName }
            binding.tvPackageName.setTextColor(pal.textSecondary)

            binding.tvMeta.text = item.shortVersionLine
            binding.tvMeta.setTextColor(pal.textSecondary)

            // Folder badge
            binding.tvFolderBadge.text = item.folderName
            binding.tvFolderBadge.background = ThemeManager.createTagDrawable(ctx, pal.accentSoft)
            binding.tvFolderBadge.setTextColor(pal.accent)

            // Duplicate / older copy badge
            if (item.isDuplicate) {
                binding.tvDuplicateBadge.visibility = View.VISIBLE
                binding.tvDuplicateBadge.background =
                    ThemeManager.createTagDrawable(ctx, pal.statusOlderBg)
                binding.tvDuplicateBadge.setTextColor(pal.statusOlderFg)
            } else {
                binding.tvDuplicateBadge.visibility = View.GONE
            }

            // Install status pill
            val (statusBg, statusFg) = when (item.installStatus) {
                InstallStatus.INSTALLED -> pal.statusInstalledBg to pal.statusInstalledFg
                InstallStatus.UPDATE_AVAILABLE -> pal.statusUpdateBg to pal.statusUpdateFg
                InstallStatus.OLDER_VERSION -> pal.statusOlderBg to pal.statusOlderFg
                InstallStatus.NOT_INSTALLED -> pal.statusNeutralBg to pal.statusNeutralFg
            }
            binding.tvInstallStatus.text = item.installStatus.badgeLabel
            binding.tvInstallStatus.background = ThemeManager.createTagDrawable(ctx, statusBg)
            binding.tvInstallStatus.setTextColor(statusFg)

            // Quick Install & More buttons
            if (selectionMode) {
                binding.btnQuickInstall.visibility = View.GONE
                binding.btnMore.visibility = View.GONE
            } else {
                binding.btnQuickInstall.visibility = View.VISIBLE
                binding.btnMore.visibility = View.VISIBLE
                binding.btnQuickInstall.text = item.installStatus.quickActionLabel
                binding.btnQuickInstall.background = ThemeManager.createChipActiveDrawable(ctx, pal)
                binding.btnQuickInstall.setTextColor(Color.WHITE)
                binding.btnMore.setColorFilter(pal.textSecondary)
            }

            // Selection checkmark overlay
            if (isSelected) {
                binding.selectOverlay.visibility = View.VISIBLE
                binding.selectOverlay.background = ThemeManager.createTagDrawable(ctx, pal.accent)
                binding.ivSelectCheck.setColorFilter(Color.WHITE)
            } else {
                binding.selectOverlay.visibility = View.GONE
            }

            // Cached or async APK icon loading
            val cachedIcon = ApkScanner.getCachedIcon(item)
            if (cachedIcon != null) {
                binding.ivAppIcon.clearColorFilter()
                binding.ivAppIcon.setImageDrawable(cachedIcon)
            } else {
                binding.ivAppIcon.setImageResource(R.drawable.ic_apk_badge)
                binding.ivAppIcon.setColorFilter(pal.accent)
                iconJob = scope.launch {
                    val loaded = ApkScanner.loadIconForItem(ctx, item)
                    if (loaded != null && boundId == item.id) {
                        binding.ivAppIcon.clearColorFilter()
                        binding.ivAppIcon.setImageDrawable(loaded)
                    }
                }
            }

            binding.cardRoot.setOnClickListener {
                if (selectionMode) {
                    onToggleSelect(item)
                } else {
                    onInstallClick(item)
                }
            }

            binding.cardRoot.setOnLongClickListener {
                onLongPress(item)
                true
            }

            binding.btnQuickInstall.setOnClickListener {
                if (!selectionMode) onInstallClick(item)
            }

            binding.btnMore.setOnClickListener {
                if (!selectionMode) onMoreClick(item)
            }
        }
    }
}
