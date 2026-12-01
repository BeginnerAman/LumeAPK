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
        chips = newChips
        selectedFilter = selected
        palette = glassPalette
        notifyDataSetChanged()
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

        fun bind(chip: FilterChipItem) {
            val pal = palette ?: return
            val isSelected = chip.filter == selectedFilter

            binding.tvChipTitle.text = chip.filter.label
            binding.tvChipTitle.setTypeface(
                binding.tvChipTitle.typeface,
                if (isSelected) Typeface.BOLD else Typeface.NORMAL
            )

            if (chip.count > 0) {
                binding.tvChipCount.visibility = View.VISIBLE
                binding.tvChipCount.text = chip.count.toString()
            } else {
                binding.tvChipCount.visibility = View.GONE
            }

            if (isSelected) {
                binding.chipContainer.background =
                    ThemeManager.createChipActiveDrawable(binding.root.context, pal)
                binding.tvChipTitle.setTextColor(Color.WHITE)
                binding.tvChipCount.setTextColor(Color.parseColor("#E0FFFFFF"))
            } else {
                binding.chipContainer.background =
                    ThemeManager.createChipInactiveDrawable(binding.root.context, pal)
                binding.tvChipTitle.setTextColor(pal.textPrimary)
                binding.tvChipCount.setTextColor(pal.textSecondary)
            }

            binding.chipContainer.setOnClickListener { onFilterClick(chip.filter) }
        }
    }
}
