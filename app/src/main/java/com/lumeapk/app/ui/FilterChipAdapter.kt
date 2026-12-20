package com.lumeapk.app.ui

import android.graphics.Color
import android.graphics.Typeface
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.recyclerview.widget.RecyclerView
import com.lumeapk.app.databinding.ItemCategoryChipBinding
import com.lumeapk.app.model.ApkFilter
import com.lumeapk.app.model.FilterChipItem

class FilterChipAdapter(
    private val onFilterClick: (ApkFilter) -> Unit
) : RecyclerView.Adapter<FilterChipAdapter.ChipViewHolder>() {

    private var chips: List<FilterChipItem> = emptyList()
    private var selectedFilter: ApkFilter = ApkFilter.ALL
    private var palette: GlassPalette? = null

    fun submit(
        newChips: List<FilterChipItem>,
        selected: ApkFilter,
        glassPalette: GlassPalette
    ) {
        val oldChips = chips
        val oldSelected = selectedFilter
        val oldPalette = palette

        chips = newChips
        selectedFilter = selected
        palette = glassPalette

        if (oldChips.size != newChips.size || oldPalette != glassPalette) {
            notifyDataSetChanged()
            return
        }

        for (i in newChips.indices) {
            val changed = oldChips[i] != newChips[i] ||
                (oldChips[i].filter == oldSelected) != (newChips[i].filter == selected)
            if (changed) {
                notifyItemChanged(i)
            }
        }
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ChipViewHolder {
        val binding = ItemCategoryChipBinding.inflate(
            LayoutInflater.from(parent.context),
            parent,
            false
        )
        return ChipViewHolder(binding)
    }

    override fun onBindViewHolder(holder: ChipViewHolder, position: Int) {
        holder.bind(chips[position])
    }

    override fun getItemCount(): Int = chips.size

    inner class ChipViewHolder(
        private val binding: ItemCategoryChipBinding
    ) : RecyclerView.ViewHolder(binding.root) {

        private var boundFilter: ApkFilter? = null

        init {
            binding.chipContainer.setOnClickListener {
                boundFilter?.let(onFilterClick)
            }
        }

        fun bind(chip: FilterChipItem) {
            val pal = palette ?: return
            boundFilter = chip.filter
            val isSelected = chip.filter == selectedFilter

            binding.tvChipTitle.text = chip.filter.label
            binding.tvChipTitle.setTypeface(
                null,
                if (isSelected) Typeface.BOLD else Typeface.NORMAL
            )

            if (chip.count > 0) {
                binding.tvChipCount.visibility = View.VISIBLE
                binding.tvChipCount.text = chip.count.toString()
            } else {
                binding.tvChipCount.visibility = View.GONE
            }

            val ctx = binding.root.context
            if (isSelected) {
                val activeBg = ThemeManager.createChipActiveDrawable(ctx, pal)
                binding.chipContainer.background =
                    ThemeManager.wrapWithRipple(ctx, activeBg, 999f, pal, onAccent = true)
                binding.tvChipTitle.setTextColor(Color.WHITE)
                binding.tvChipCount.setTextColor(0xE0FFFFFF.toInt())
            } else {
                val inactiveBg = ThemeManager.createChipInactiveDrawable(ctx, pal)
                binding.chipContainer.background =
                    ThemeManager.wrapWithRipple(ctx, inactiveBg, 999f, pal)
                binding.tvChipTitle.setTextColor(pal.textPrimary)
                binding.tvChipCount.setTextColor(pal.textSecondary)
            }
        }
    }
}
