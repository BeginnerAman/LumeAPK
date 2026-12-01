package com.lumeapk.app.ui

import android.graphics.Color
import android.graphics.Typeface
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.recyclerview.widget.RecyclerView
import com.lumeapk.app.databinding.ItemCategoryChipBinding
import com.lumeapk.app.model.CategoryChip

class CategoryChipAdapter(
    private val onChipClick: (CategoryChip) -> Unit,
    private val onChipLongPress: (CategoryChip) -> Unit
) : RecyclerView.Adapter<CategoryChipAdapter.ChipViewHolder>() {

    private var chips: List<CategoryChip> = emptyList()
    private var selectedName: String = "All"
    private var palette: GlassPalette? = null

    fun submit(
        newChips: List<CategoryChip>,
        selectedCategory: String,
        glassPalette: GlassPalette
    ) {
        chips = newChips
        selectedName = selectedCategory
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

        fun bind(chip: CategoryChip) {
            val pal = palette ?: return
            val isSelected = !chip.isAddButton &&
                chip.name.equals(selectedName, ignoreCase = true)

            binding.tvChipTitle.text = if (chip.isAddButton) "+ New" else chip.name
            binding.tvChipTitle.setTypeface(
                binding.tvChipTitle.typeface,
                if (isSelected || chip.isAddButton) Typeface.BOLD else Typeface.NORMAL
            )

            if (!chip.isAddButton && chip.count > 0) {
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
                binding.tvChipTitle.setTextColor(
                    if (chip.isAddButton) pal.accent else pal.textPrimary
                )
                binding.tvChipCount.setTextColor(pal.textSecondary)
            }

            binding.chipContainer.setOnClickListener { onChipClick(chip) }
            binding.chipContainer.setOnLongClickListener {
                if (chip.isCustom && !chip.isAddButton) {
                    onChipLongPress(chip)
                    true
                } else {
                    false
                }
            }
        }
    }
}
