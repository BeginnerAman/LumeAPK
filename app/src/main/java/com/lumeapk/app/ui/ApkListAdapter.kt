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
    private val onDetailsClick: (ApkItem) -> Unit,
    private val onInstallClick: (ApkItem) -> Unit,
    private val onMoreClick: (ApkItem) -> Unit,
    private val onLongPress: (ApkItem) -> Unit,
    private val onToggleSelect: (ApkItem) -> Unit
) : ListAdapter<ApkListRow, RecyclerView.ViewHolder>(DIFF_CALLBACK) {

    companion object {
        const val VIEW_TYPE_HEADER = 0
        const val VIEW_TYPE_APK = 1
        private const val PAYLOAD_VISUAL_STATE = "visual_state"
        private const val PAYLOAD_SELECTION = "selection"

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
        val styleChanged = palette != glassPalette || selectionMode != isSelectionMode
        val oldSelected = selectedIds
        val selectionChanged = oldSelected != selected

        palette = glassPalette
        selectionMode = isSelectionMode
        selectedIds = selected.toSet()

        if (itemCount == 0) return

        when {
            styleChanged -> {
                notifyItemRangeChanged(0, itemCount, PAYLOAD_VISUAL_STATE)
            }
            selectionChanged -> {
                val changedIds = (oldSelected - selectedIds) + (selectedIds - oldSelected)
                val list = currentList
                for (i in list.indices) {
                    val row = list[i]
                    if (row is ApkListRow.ApkEntry && row.item.id in changedIds) {
                        notifyItemChanged(i, PAYLOAD_SELECTION)
                    }
                }
            }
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

    override fun onBindViewHolder(
        holder: RecyclerView.ViewHolder,
        position: Int,
        payloads: MutableList<Any>
    ) {
        if (payloads.isEmpty()) {
            onBindViewHolder(holder, position)
            return
        }
        val row = getItem(position)
        when (row) {
            is ApkListRow.DateHeader -> (holder as HeaderViewHolder).applyPalette()
            is ApkListRow.ApkEntry -> {
                val apkHolder = holder as ApkViewHolder
                if (payloads.contains(PAYLOAD_VISUAL_STATE)) {
                    apkHolder.bindVisualState(row.item)
                } else if (payloads.contains(PAYLOAD_SELECTION)) {
                    apkHolder.bindSelectionOnly(row.item)
                } else {
                    apkHolder.bind(row.item)
                }
            }
        }
    }

    override fun onViewRecycled(holder: RecyclerView.ViewHolder) {
        if (holder is ApkViewHolder) {
            holder.cancelPendingIcon()
        }
        super.onViewRecycled(holder)
    }

    inner class HeaderViewHolder(
        private val binding: ItemDateHeaderBinding
    ) : RecyclerView.ViewHolder(binding.root) {
        fun bind(row: ApkListRow.DateHeader) {
            binding.tvDateHeader.text = row.title
            applyPalette()
        }

        fun applyPalette() {
            palette?.let { binding.tvDateHeader.setTextColor(it.textSecondary) }
        }
    }

    inner class ApkViewHolder(
        private val binding: ItemApkBinding
    ) : RecyclerView.ViewHolder(binding.root) {

        private var boundItem: ApkItem? = null
        private var boundId: String? = null
        private var iconJob: Job? = null

        init {
            binding.cardRoot.setOnClickListener {
                val item = boundItem ?: return@setOnClickListener
                if (selectionMode) {
                    onToggleSelect(item)
                } else {
                    onDetailsClick(item)
                }
            }

            binding.cardRoot.setOnLongClickListener {
                val item = boundItem ?: return@setOnLongClickListener false
                onLongPress(item)
                true
            }

            binding.btnQuickInstall.setOnClickListener {
                val item = boundItem ?: return@setOnClickListener
                if (!selectionMode && !item.isCorrupt) onInstallClick(item)
            }

            binding.btnMore.setOnClickListener {
                val item = boundItem ?: return@setOnClickListener
                if (!selectionMode) onMoreClick(item)
            }
        }

        fun cancelPendingIcon() {
            iconJob?.cancel()
            iconJob = null
        }

        fun bindSelectionOnly(item: ApkItem) {
            val pal = palette ?: return
            val ctx = binding.root.context
            boundItem = item
            val isSelected = selectionMode && selectedIds.contains(item.id)

            val cardBg = ThemeManager.createGlassCardDrawable(ctx, pal, selected = isSelected)
            binding.cardRoot.background =
                ThemeManager.wrapWithRipple(ctx, cardBg, 18f, pal)

            if (isSelected) {
                binding.selectOverlay.visibility = View.VISIBLE
                binding.selectOverlay.background = ThemeManager.createTagDrawable(ctx, pal.accent)
                binding.ivSelectCheck.setColorFilter(Color.WHITE)
            } else {
                binding.selectOverlay.visibility = View.GONE
            }
        }

        fun bindVisualState(item: ApkItem) {
            val pal = palette ?: return
            val ctx = binding.root.context
            boundItem = item

            bindSelectionOnly(item)
            binding.iconContainer.background = ThemeManager.createBadgeDrawable(ctx, pal)
            binding.tvAppName.setTextColor(pal.textPrimary)
            binding.tvPackageName.setTextColor(pal.textSecondary)
            binding.tvMeta.setTextColor(pal.textSecondary)

            binding.tvFolderBadge.background = ThemeManager.createTagDrawable(ctx, pal.accentSoft)
            binding.tvFolderBadge.setTextColor(pal.accent)

            if (item.isDuplicate) {
                binding.tvDuplicateBadge.background =
                    ThemeManager.createTagDrawable(ctx, pal.statusOlderBg)
                binding.tvDuplicateBadge.setTextColor(pal.statusOlderFg)
            }

            val (statusBg, statusFg) = if (item.isCorrupt) {
                val errBg = Color.argb(
                    38,
                    Color.red(pal.destructive),
                    Color.green(pal.destructive),
                    Color.blue(pal.destructive)
                )
                errBg to pal.destructive
            } else {
                when (item.installStatus) {
                    InstallStatus.INSTALLED -> pal.statusInstalledBg to pal.statusInstalledFg
                    InstallStatus.UPDATE_AVAILABLE -> pal.statusUpdateBg to pal.statusUpdateFg
                    InstallStatus.OLDER_VERSION -> pal.statusOlderBg to pal.statusOlderFg
                    InstallStatus.NOT_INSTALLED -> pal.statusNeutralBg to pal.statusNeutralFg
                }
            }
            binding.tvInstallStatus.background = ThemeManager.createTagDrawable(ctx, statusBg)
            binding.tvInstallStatus.setTextColor(statusFg)

            if (selectionMode) {
                binding.btnQuickInstall.visibility = View.GONE
                binding.btnMore.visibility = View.GONE
            } else {
                binding.btnQuickInstall.visibility = View.VISIBLE
                binding.btnMore.visibility = View.VISIBLE
                if (item.isCorrupt) {
                    binding.btnQuickInstall.isEnabled = false
                    binding.btnQuickInstall.text = ctx.getString(R.string.invalid)
                    binding.btnQuickInstall.background =
                        ThemeManager.createTagDrawable(ctx, pal.statusNeutralBg)
                    binding.btnQuickInstall.setTextColor(pal.textSecondary)
                    binding.btnQuickInstall.alpha = 0.72f
                } else {
                    binding.btnQuickInstall.isEnabled = true
                    binding.btnQuickInstall.alpha = 1f
                    binding.btnQuickInstall.text = item.installStatus.quickActionLabel
                    val activeBg = ThemeManager.createChipActiveDrawable(ctx, pal)
                    binding.btnQuickInstall.background =
                        ThemeManager.wrapWithRipple(ctx, activeBg, 999f, pal, onAccent = true)
                    binding.btnQuickInstall.setTextColor(Color.WHITE)
                }
                binding.btnMore.background = ThemeManager.createBorderlessRipple(ctx, pal)
                binding.btnMore.setColorFilter(pal.textSecondary)
            }

            // Re-tint placeholder icon if bitmap not yet loaded
            if (ApkScanner.getCachedIcon(item) == null && iconJob == null) {
                binding.ivAppIcon.setColorFilter(pal.accent)
            }
        }

        fun bind(item: ApkItem) {
            val pal = palette ?: return
            val ctx = binding.root.context

            boundItem = item
            boundId = item.id
            cancelPendingIcon()

            binding.tvAppName.text = item.effectiveLabel
            binding.tvPackageName.text = item.packageName.ifBlank { item.fileName }
            binding.tvMeta.text = item.shortVersionLine
            binding.tvFolderBadge.text = item.folderName
            binding.tvDuplicateBadge.visibility = if (item.isDuplicate) View.VISIBLE else View.GONE
            binding.tvDuplicateBadge.text = ctx.getString(
                if (item.installStatus == InstallStatus.OLDER_VERSION) {
                    R.string.older_copy
                } else {
                    R.string.duplicate
                }
            )
            binding.tvInstallStatus.text = if (item.isCorrupt) {
                ctx.getString(R.string.corrupt)
            } else {
                item.installStatus.badgeLabel
            }

            // Cached or async scaled Bitmap APK icon loading
            val cachedIcon = ApkScanner.getCachedIcon(item)
            if (cachedIcon != null) {
                binding.ivAppIcon.clearColorFilter()
                binding.ivAppIcon.setImageBitmap(cachedIcon)
            } else {
                binding.ivAppIcon.setImageResource(R.drawable.ic_apk_badge)
                binding.ivAppIcon.setColorFilter(pal.accent)
                iconJob = scope.launch {
                    val loaded = ApkScanner.loadIconForItem(ctx, item)
                    if (loaded != null && boundId == item.id) {
                        binding.ivAppIcon.clearColorFilter()
                        binding.ivAppIcon.setImageBitmap(loaded)
                    }
                    if (boundId == item.id) {
                        iconJob = null
                    }
                }
            }

            bindVisualState(item)
        }
    }
}
