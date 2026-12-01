package com.lumeapk.app.ui

import android.app.Dialog
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.text.InputType
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.content.ContextCompat
import com.lumeapk.app.R
import com.lumeapk.app.data.ApkStore
import com.lumeapk.app.model.ApkFormatters
import com.lumeapk.app.model.ApkItem
import com.lumeapk.app.model.InstallStatus
import com.lumeapk.app.model.SortOrder

object GlassDialogs {

    private fun createGlassDialog(
        context: Context,
        palette: GlassPalette,
        bottomAligned: Boolean = false
    ): Pair<Dialog, LinearLayout> {
        val dialog = Dialog(context, R.style.GlassDialogTheme)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)

        val container = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = ThemeManager.createSheetDrawable(context, palette)
            val padH = ThemeManager.dp(context, 20f)
            val padV = ThemeManager.dp(context, 20f)
            setPadding(padH, padV, padH, padV)
        }

        val wrapper = FrameLayout(context).apply {
            val m = ThemeManager.dp(context, 16f)
            setPadding(m, m, m, m)
            addView(
                container,
                FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                )
            )
        }

        dialog.setContentView(wrapper)
        dialog.window?.let { win ->
            win.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            val dm = context.resources.displayMetrics
            val maxW = ThemeManager.dp(context, 460f)
            val targetW = minOf(dm.widthPixels, maxW)
            win.setLayout(targetW, ViewGroup.LayoutParams.WRAP_CONTENT)
            if (bottomAligned) {
                win.setGravity(Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL)
            } else {
                win.setGravity(Gravity.CENTER)
            }
        }
        return dialog to container
    }

    private fun titleView(context: Context, palette: GlassPalette, text: String): TextView {
        return TextView(context).apply {
            this.text = text
            textSize = 19f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(palette.textPrimary)
        }
    }

    private fun subtitleView(context: Context, palette: GlassPalette, text: String): TextView {
        return TextView(context).apply {
            this.text = text
            textSize = 13.5f
            setTextColor(palette.textSecondary)
            setPadding(0, ThemeManager.dp(context, 4f), 0, 0)
        }
    }

    private fun pillButton(
        context: Context,
        palette: GlassPalette,
        label: String,
        primary: Boolean = false,
        destructive: Boolean = false,
        onClick: () -> Unit
    ): TextView {
        return TextView(context).apply {
            text = label
            textSize = 13.5f
            setTypeface(typeface, Typeface.BOLD)
            gravity = Gravity.CENTER
            val padH = ThemeManager.dp(context, 18f)
            val padV = ThemeManager.dp(context, 11f)
            setPadding(padH, padV, padH, padV)
            when {
                primary -> {
                    background = ThemeManager.createChipActiveDrawable(context, palette)
                    setTextColor(Color.WHITE)
                }
                destructive -> {
                    background = ThemeManager.createTagDrawable(
                        context,
                        Color.argb(38, Color.red(palette.destructive), Color.green(palette.destructive), Color.blue(palette.destructive))
                    )
                    setTextColor(palette.destructive)
                }
                else -> {
                    background = ThemeManager.createGlassPillDrawable(context, palette)
                    setTextColor(palette.textPrimary)
                }
            }
            isClickable = true
            isFocusable = true
            setOnClickListener { onClick() }
        }
    }

    private fun actionRow(
        context: Context,
        palette: GlassPalette,
        iconRes: Int,
        label: String,
        tintColor: Int = palette.textPrimary,
        onClick: () -> Unit
    ): LinearLayout {
        return LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = ThemeManager.createGlassPillDrawable(context, palette)
            val padH = ThemeManager.dp(context, 14f)
            val padV = ThemeManager.dp(context, 12f)
            setPadding(padH, padV, padH, padV)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = ThemeManager.dp(context, 8f)
            }

            addView(
                ImageView(context).apply {
                    setImageResource(iconRes)
                    setColorFilter(tintColor)
                    layoutParams = LinearLayout.LayoutParams(
                        ThemeManager.dp(context, 20f),
                        ThemeManager.dp(context, 20f)
                    )
                }
            )
            addView(
                TextView(context).apply {
                    text = label
                    textSize = 14.5f
                    setTypeface(typeface, Typeface.BOLD)
                    setTextColor(tintColor)
                    layoutParams = LinearLayout.LayoutParams(
                        0,
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        1f
                    ).apply {
                        marginStart = ThemeManager.dp(context, 12f)
                    }
                }
            )
            setOnClickListener { onClick() }
        }
    }

    fun showWelcomeDialog(context: Context, palette: GlassPalette) {
        val (dialog, root) = createGlassDialog(context, palette)

        val headerRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        headerRow.addView(
            FrameLayout(context).apply {
                background = ThemeManager.createBadgeDrawable(context, palette)
                val size = ThemeManager.dp(context, 44f)
                layoutParams = LinearLayout.LayoutParams(size, size)
                addView(
                    ImageView(context).apply {
                        setImageResource(R.drawable.ic_sparkle)
                        setColorFilter(palette.accent)
                        val iconSize = ThemeManager.dp(context, 22f)
                        layoutParams = FrameLayout.LayoutParams(iconSize, iconSize, Gravity.CENTER)
                    }
                )
            }
        )
        headerRow.addView(
            LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(
                    0,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    1f
                ).apply { marginStart = ThemeManager.dp(context, 12f) }
                addView(titleView(context, palette, "LumeAPK"))
                addView(subtitleView(context, palette, "Ultra-lightweight APK Manager & Installer"))
            }
        )
        root.addView(headerRow)

        val bullets = listOf(
            "Auto-Discovery" to "Scans device storage & MediaStore for .apk packages with real app icons and install status badges.",
            "One-Tap Install" to "Launch the Android Package Installer directly for any local or SAF-imported APK.",
            "Organize & Clean" to "Group into custom categories, search by app or package name, rename, share, or batch-delete APKs.",
            "100% Local & Fast" to "Zero telemetry, zero cloud sync, and instant cache-first startup."
        )
        bullets.forEach { (heading, body) ->
            root.addView(
                LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    background = ThemeManager.createGlassCardDrawable(context, palette)
                    val p = ThemeManager.dp(context, 12f)
                    setPadding(p, p, p, p)
                    layoutParams = LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT
                    ).apply { topMargin = ThemeManager.dp(context, 10f) }

                    addView(TextView(context).apply {
                        text = heading
                        textSize = 13.5f
                        setTypeface(typeface, Typeface.BOLD)
                        setTextColor(palette.textPrimary)
                    })
                    addView(TextView(context).apply {
                        text = body
                        textSize = 12.5f
                        setTextColor(palette.textSecondary)
                        setPadding(0, ThemeManager.dp(context, 2f), 0, 0)
                    })
                }
            )
        }

        root.addView(
            pillButton(context, palette, "Done", primary = true) { dialog.dismiss() }.apply {
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = ThemeManager.dp(context, 16f) }
            }
        )
        dialog.show()
    }

    fun showThemePickerDialog(
        context: Context,
        store: ApkStore,
        onThemeChanged: () -> Unit
    ) {
        val palette = ThemeManager.currentPalette(store)
        val (dialog, root) = createGlassDialog(context, palette)

        root.addView(titleView(context, palette, "Glass Appearance"))
        root.addView(subtitleView(context, palette, "Choose a curated glass palette and brightness mode"))

        // Night / Light mode segmented toggle
        val modeRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = ThemeManager.dp(context, 14f) }
        }
        val isNight = store.isNightMode()
        val lightBtn = pillButton(context, palette, "Light Mode", primary = !isNight) {
            if (store.isNightMode()) {
                store.setNightMode(false)
                ThemeManager.performThemeSwitchHaptic(context)
                dialog.dismiss()
                onThemeChanged()
            }
        }.apply {
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        val darkBtn = pillButton(context, palette, "Night Mode", primary = isNight) {
            if (!store.isNightMode()) {
                store.setNightMode(true)
                ThemeManager.performThemeSwitchHaptic(context)
                dialog.dismiss()
                onThemeChanged()
            }
        }.apply {
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                .apply { marginStart = ThemeManager.dp(context, 8f) }
        }
        modeRow.addView(lightBtn)
        modeRow.addView(darkBtn)
        root.addView(modeRow)

        val selectedId = store.getThemeId()
        ThemeManager.themes.forEach { theme ->
            val isSelected = theme.id == selectedId
            val row = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                background = ThemeManager.createGlassCardDrawable(context, palette, selected = isSelected)
                val p = ThemeManager.dp(context, 12f)
                setPadding(p, p, p, p)
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = ThemeManager.dp(context, 10f) }

                // Color orb swatch
                addView(View(context).apply {
                    val orbSize = ThemeManager.dp(context, 30f)
                    layoutParams = LinearLayout.LayoutParams(orbSize, orbSize)
                    background = GradientDrawable(
                        GradientDrawable.Orientation.TL_BR,
                        intArrayOf(theme.swatchLight, theme.swatchDark)
                    ).apply {
                        shape = GradientDrawable.OVAL
                        setStroke(ThemeManager.dp(context, 2f), Color.parseColor("#CCFFFFFF"))
                    }
                })

                addView(LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    layoutParams = LinearLayout.LayoutParams(
                        0,
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        1f
                    ).apply { marginStart = ThemeManager.dp(context, 12f) }
                    addView(TextView(context).apply {
                        text = theme.name
                        textSize = 14.5f
                        setTypeface(typeface, Typeface.BOLD)
                        setTextColor(palette.textPrimary)
                    })
                    addView(TextView(context).apply {
                        text = theme.subtitle
                        textSize = 12f
                        setTextColor(palette.textSecondary)
                    })
                })

                if (isSelected) {
                    addView(ImageView(context).apply {
                        setImageResource(R.drawable.ic_check)
                        setColorFilter(palette.accent)
                        val s = ThemeManager.dp(context, 20f)
                        layoutParams = LinearLayout.LayoutParams(s, s)
                    })
                }

                setOnClickListener {
                    store.setThemeId(theme.id)
                    ThemeManager.performThemeSwitchHaptic(context)
                    dialog.dismiss()
                    onThemeChanged()
                }
            }
            root.addView(row)
        }

        root.addView(
            pillButton(context, palette, "Close") { dialog.dismiss() }.apply {
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = ThemeManager.dp(context, 14f) }
            }
        )
        dialog.show()
    }

    fun showSortDialog(
        context: Context,
        palette: GlassPalette,
        current: SortOrder,
        onSelected: (SortOrder) -> Unit
    ) {
        val (dialog, root) = createGlassDialog(context, palette)
        root.addView(titleView(context, palette, "Sort APKs"))
        root.addView(subtitleView(context, palette, "Choose how your packages are ordered"))

        SortOrder.entries.forEach { order ->
            val selected = order == current
            val row = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                background = ThemeManager.createGlassCardDrawable(context, palette, selected = selected)
                val padH = ThemeManager.dp(context, 14f)
                val padV = ThemeManager.dp(context, 12f)
                setPadding(padH, padV, padH, padV)
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = ThemeManager.dp(context, 8f) }

                addView(TextView(context).apply {
                    text = order.label
                    textSize = 14.5f
                    setTypeface(typeface, if (selected) Typeface.BOLD else Typeface.NORMAL)
                    setTextColor(if (selected) palette.accent else palette.textPrimary)
                    layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                })
                if (selected) {
                    addView(ImageView(context).apply {
                        setImageResource(R.drawable.ic_check)
                        setColorFilter(palette.accent)
                        val s = ThemeManager.dp(context, 18f)
                        layoutParams = LinearLayout.LayoutParams(s, s)
                    })
                }
                setOnClickListener {
                    dialog.dismiss()
                    onSelected(order)
                }
            }
            root.addView(row)
        }
        dialog.show()
    }

    fun showCategoryPickerDialog(
        context: Context,
        palette: GlassPalette,
        categories: List<String>,
        currentCategory: String?,
        onSelectCategory: (String) -> Unit,
        onCreateNew: () -> Unit
    ) {
        val (dialog, root) = createGlassDialog(context, palette)
        root.addView(titleView(context, palette, "Move to Category"))
        root.addView(subtitleView(context, palette, "Select a category for this APK"))

        val listContainer = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        val options = categories + ApkStore.CATEGORY_OTHER
        options.distinct().forEach { cat ->
            val isCurrent = currentCategory != null && currentCategory.equals(cat, ignoreCase = true)
            val row = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                background = ThemeManager.createGlassCardDrawable(context, palette, selected = isCurrent)
                val p = ThemeManager.dp(context, 13f)
                setPadding(p, p, p, p)
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = ThemeManager.dp(context, 8f) }

                addView(ImageView(context).apply {
                    setImageResource(R.drawable.ic_folder)
                    setColorFilter(if (isCurrent) palette.accent else palette.textSecondary)
                    val s = ThemeManager.dp(context, 18f)
                    layoutParams = LinearLayout.LayoutParams(s, s)
                })
                addView(TextView(context).apply {
                    text = cat
                    textSize = 14.5f
                    setTypeface(typeface, Typeface.BOLD)
                    setTextColor(if (isCurrent) palette.accent else palette.textPrimary)
                    layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                        .apply { marginStart = ThemeManager.dp(context, 10f) }
                })
                if (isCurrent) {
                    addView(ImageView(context).apply {
                        setImageResource(R.drawable.ic_check)
                        setColorFilter(palette.accent)
                        val s = ThemeManager.dp(context, 18f)
                        layoutParams = LinearLayout.LayoutParams(s, s)
                    })
                }
                setOnClickListener {
                    dialog.dismiss()
                    onSelectCategory(cat)
                }
            }
            listContainer.addView(row)
        }

        val scroll = ScrollView(context).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = ThemeManager.dp(context, 6f) }
            addView(listContainer)
        }
        root.addView(scroll)

        val btnRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = ThemeManager.dp(context, 14f) }
        }
        btnRow.addView(pillButton(context, palette, "+ New Category") {
            dialog.dismiss()
            onCreateNew()
        }.apply {
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        })
        btnRow.addView(pillButton(context, palette, "Cancel") {
            dialog.dismiss()
        }.apply {
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                .apply { marginStart = ThemeManager.dp(context, 8f) }
        })
        root.addView(btnRow)
        dialog.show()
    }

    fun showMultiPickAssignDialog(
        context: Context,
        palette: GlassPalette,
        targetCategory: String,
        allApks: List<ApkItem>,
        onAssignSelected: (List<String>) -> Unit
    ) {
        val (dialog, root) = createGlassDialog(context, palette)
        root.addView(titleView(context, palette, "Add to $targetCategory"))
        root.addView(subtitleView(context, palette, "Tap APKs to include in this category"))

        val chosenIds = allApks
            .filter { it.category.equals(targetCategory, ignoreCase = true) }
            .map { it.id }
            .toMutableSet()

        val listContainer = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        allApks.forEach { apk ->
            val row = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                val p = ThemeManager.dp(context, 11f)
                setPadding(p, p, p, p)
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = ThemeManager.dp(context, 7f) }
            }
            val title = TextView(context).apply {
                text = apk.effectiveLabel
                textSize = 14f
                setTypeface(typeface, Typeface.BOLD)
                setTextColor(palette.textPrimary)
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            }
            val sub = TextView(context).apply {
                text = "${apk.fileName} • ${ApkFormatters.formatSize(apk.fileSize)}"
                textSize = 11.5f
                setTextColor(palette.textSecondary)
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            }
            val checkIcon = ImageView(context).apply {
                setImageResource(R.drawable.ic_check)
                val s = ThemeManager.dp(context, 18f)
                layoutParams = LinearLayout.LayoutParams(s, s)
            }

            fun refreshRow() {
                val active = chosenIds.contains(apk.id)
                row.background = ThemeManager.createGlassCardDrawable(context, palette, selected = active)
                checkIcon.visibility = if (active) View.VISIBLE else View.INVISIBLE
                checkIcon.setColorFilter(palette.accent)
            }

            row.addView(LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                addView(title)
                addView(sub)
            })
            row.addView(checkIcon)
            refreshRow()

            row.setOnClickListener {
                if (!chosenIds.add(apk.id)) {
                    chosenIds.remove(apk.id)
                }
                refreshRow()
            }
            listContainer.addView(row)
        }

        val maxScrollHeight = (context.resources.displayMetrics.heightPixels * 0.48f).toInt()
        val scroll = ScrollView(context).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                if (allApks.size > 6) maxScrollHeight else ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = ThemeManager.dp(context, 8f) }
            addView(listContainer)
        }
        root.addView(scroll)

        val btnRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = ThemeManager.dp(context, 14f) }
        }
        btnRow.addView(pillButton(context, palette, "Cancel") {
            dialog.dismiss()
        }.apply {
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        })
        btnRow.addView(pillButton(context, palette, "Save", primary = true) {
            dialog.dismiss()
            onAssignSelected(chosenIds.toList())
        }.apply {
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                .apply { marginStart = ThemeManager.dp(context, 8f) }
        })
        root.addView(btnRow)
        dialog.show()
    }

    fun showNewCategoryDialog(
        context: Context,
        palette: GlassPalette,
        onCreate: (String) -> Unit
    ) {
        showTextInputDialog(
            context = context,
            palette = palette,
            title = "New Category",
            subtitle = "Organize APKs into a custom frosted tab",
            hint = "Category name (e.g. Open Source)",
            initialValue = "",
            confirmLabel = "Create",
            onConfirm = onCreate
        )
    }

    fun showRenameDialog(
        context: Context,
        palette: GlassPalette,
        item: ApkItem,
        onRename: (String) -> Unit
    ) {
        val baseName = item.fileName
            .removeSuffix(".apk")
            .removeSuffix(".APK")
        showTextInputDialog(
            context = context,
            palette = palette,
            title = "Rename APK File",
            subtitle = "The .apk extension is preserved automatically",
            hint = "Filename",
            initialValue = baseName,
            confirmLabel = "Rename",
            onConfirm = onRename
        )
    }

    private fun showTextInputDialog(
        context: Context,
        palette: GlassPalette,
        title: String,
        subtitle: String,
        hint: String,
        initialValue: String,
        confirmLabel: String,
        onConfirm: (String) -> Unit
    ) {
        val (dialog, root) = createGlassDialog(context, palette)
        root.addView(titleView(context, palette, title))
        root.addView(subtitleView(context, palette, subtitle))

        val input = EditText(context).apply {
            setText(initialValue)
            setSelection(initialValue.length)
            this.hint = hint
            inputType = InputType.TYPE_CLASS_TEXT
            setTextColor(palette.textPrimary)
            setHintTextColor(palette.textSecondary)
            textSize = 14.5f
            background = ThemeManager.createGlassCardDrawable(context, palette)
            val padH = ThemeManager.dp(context, 14f)
            val padV = ThemeManager.dp(context, 12f)
            setPadding(padH, padV, padH, padV)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = ThemeManager.dp(context, 14f) }
        }
        root.addView(input)

        val btnRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = ThemeManager.dp(context, 14f) }
        }
        btnRow.addView(pillButton(context, palette, "Cancel") {
            dialog.dismiss()
        }.apply {
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        })
        btnRow.addView(pillButton(context, palette, confirmLabel, primary = true) {
            val text = input.text?.toString()?.trim().orEmpty()
            if (text.isNotEmpty()) {
                dialog.dismiss()
                onConfirm(text)
            }
        }.apply {
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                .apply { marginStart = ThemeManager.dp(context, 8f) }
        })
        root.addView(btnRow)
        dialog.show()
    }

    fun showApkDetailsDialog(
        context: Context,
        palette: GlassPalette,
        item: ApkItem,
        iconDrawable: Drawable?,
        onInstall: () -> Unit,
        onDelete: () -> Unit
    ) {
        val (dialog, root) = createGlassDialog(context, palette)

        // Header with icon
        val header = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        header.addView(FrameLayout(context).apply {
            background = ThemeManager.createBadgeDrawable(context, palette)
            val boxSize = ThemeManager.dp(context, 52f)
            layoutParams = LinearLayout.LayoutParams(boxSize, boxSize)
            addView(ImageView(context).apply {
                val iconSize = ThemeManager.dp(context, 38f)
                layoutParams = FrameLayout.LayoutParams(iconSize, iconSize, Gravity.CENTER)
                if (iconDrawable != null) {
                    setImageDrawable(iconDrawable)
                } else {
                    setImageResource(R.drawable.ic_apk_badge)
                    setColorFilter(palette.accent)
                }
            })
        })
        header.addView(LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                .apply { marginStart = ThemeManager.dp(context, 12f) }
            addView(titleView(context, palette, item.effectiveLabel))
            addView(subtitleView(
                context,
                palette,
                item.packageName.ifBlank { "Unreadable / Corrupt APK" }
            ))
        })
        root.addView(header)

        val statusSummary = buildString {
            append(item.installStatus.badgeLabel)
            if (!item.installedVersionName.isNullOrBlank() && item.installedVersionCode != null) {
                append(" (Device: v${item.installedVersionName} • ${item.installedVersionCode})")
            }
        }

        val rows = listOf(
            "Version" to item.fullVersionString,
            "Install Status" to statusSummary,
            "File Name" to item.fileName,
            "Storage Path" to (item.filePath ?: item.contentUri ?: "SAF Document"),
            "File Size" to ApkFormatters.formatSize(item.fileSize),
            "Modified Date" to ApkFormatters.formatDate(item.lastModified),
            "SDK Levels" to if (item.targetSdk > 0) "Min SDK ${item.minSdk} • Target SDK ${item.targetSdk}" else "Unknown",
            "Category" to item.category
        )

        val detailsCard = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = ThemeManager.createGlassCardDrawable(context, palette)
            val p = ThemeManager.dp(context, 13f)
            setPadding(p, p, p, p)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = ThemeManager.dp(context, 14f) }
        }

        rows.forEachIndexed { index, (label, value) ->
            val entry = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                if (index > 0) {
                    setPadding(0, ThemeManager.dp(context, 8f), 0, 0)
                }
                addView(TextView(context).apply {
                    text = label
                    textSize = 11f
                    setTypeface(typeface, Typeface.BOLD)
                    setTextColor(palette.textSecondary)
                })
                addView(TextView(context).apply {
                    text = value
                    textSize = 13f
                    setTextColor(palette.textPrimary)
                    setTextIsSelectable(true)
                })
            }
            detailsCard.addView(entry)
        }

        val scroll = ScrollView(context).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
            addView(detailsCard)
        }
        root.addView(scroll)

        val btnRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = ThemeManager.dp(context, 16f) }
        }
        btnRow.addView(pillButton(context, palette, "Delete APK", destructive = true) {
            dialog.dismiss()
            onDelete()
        }.apply {
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        })
        btnRow.addView(
            pillButton(
                context,
                palette,
                item.installStatus.quickActionLabel,
                primary = true
            ) {
                dialog.dismiss()
                onInstall()
            }.apply {
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                    .apply { marginStart = ThemeManager.dp(context, 8f) }
            }
        )
        root.addView(btnRow)
        dialog.show()
    }

    fun showActionsSheet(
        context: Context,
        palette: GlassPalette,
        item: ApkItem,
        onInstall: () -> Unit,
        onDetails: () -> Unit,
        onMoveCategory: () -> Unit,
        onRename: () -> Unit,
        onShare: () -> Unit,
        onUninstallApp: () -> Unit,
        onDeleteFile: () -> Unit
    ) {
        val (dialog, root) = createGlassDialog(context, palette, bottomAligned = true)
        root.addView(titleView(context, palette, item.effectiveLabel))
        root.addView(
            subtitleView(
                context,
                palette,
                "${item.fileName} • ${ApkFormatters.formatSize(item.fileSize)}"
            )
        )

        val installLabel = when (item.installStatus) {
            InstallStatus.UPDATE_AVAILABLE -> "Update APK"
            InstallStatus.INSTALLED -> "Reinstall APK"
            else -> "Install APK"
        }

        root.addView(actionRow(context, palette, R.drawable.ic_install, installLabel, palette.accent) {
            dialog.dismiss()
            onInstall()
        })
        root.addView(actionRow(context, palette, R.drawable.ic_info, "APK Details") {
            dialog.dismiss()
            onDetails()
        })
        root.addView(actionRow(context, palette, R.drawable.ic_folder, "Move to Category") {
            dialog.dismiss()
            onMoveCategory()
        })
        root.addView(actionRow(context, palette, R.drawable.ic_edit, "Rename .apk File") {
            dialog.dismiss()
            onRename()
        })
        root.addView(actionRow(context, palette, R.drawable.ic_share, "Share .apk") {
            dialog.dismiss()
            onShare()
        })

        if (item.installStatus != InstallStatus.NOT_INSTALLED && item.packageName.isNotBlank()) {
            root.addView(
                actionRow(context, palette, R.drawable.ic_uninstall, "Uninstall Installed App") {
                    dialog.dismiss()
                    onUninstallApp()
                }
            )
        }

        root.addView(
            actionRow(
                context,
                palette,
                R.drawable.ic_delete,
                "Delete APK File",
                tintColor = palette.destructive
            ) {
                dialog.dismiss()
                onDeleteFile()
            }
        )

        dialog.show()
    }

    fun showDeleteConfirmDialog(
        context: Context,
        palette: GlassPalette,
        count: Int,
        singleName: String?,
        onConfirmDelete: () -> Unit
    ) {
        val (dialog, root) = createGlassDialog(context, palette)
        val title = if (count == 1) "Delete APK File?" else "Delete $count APK Files?"
        val msg = if (count == 1 && singleName != null) {
            "This will permanently delete \"$singleName\" from storage (or remove an imported link)."
        } else {
            "This will permanently delete $count selected .apk files from storage."
        }
        root.addView(titleView(context, palette, title))
        root.addView(subtitleView(context, palette, msg))

        val btnRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = ThemeManager.dp(context, 16f) }
        }
        btnRow.addView(pillButton(context, palette, "Cancel") {
            dialog.dismiss()
        }.apply {
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        })
        btnRow.addView(pillButton(context, palette, "Delete", destructive = true) {
            dialog.dismiss()
            onConfirmDelete()
        }.apply {
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                .apply { marginStart = ThemeManager.dp(context, 8f) }
        })
        root.addView(btnRow)
        dialog.show()
    }

    fun showDeleteCategoryConfirmDialog(
        context: Context,
        palette: GlassPalette,
        categoryName: String,
        onConfirm: () -> Unit
    ) {
        val (dialog, root) = createGlassDialog(context, palette)
        root.addView(titleView(context, palette, "Delete \"$categoryName\"?"))
        root.addView(
            subtitleView(
                context,
                palette,
                "APKs in this category won't be deleted from storage; they will move back to Other."
            )
        )
        val btnRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = ThemeManager.dp(context, 16f) }
        }
        btnRow.addView(pillButton(context, palette, "Cancel") {
            dialog.dismiss()
        }.apply {
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        })
        btnRow.addView(pillButton(context, palette, "Delete", destructive = true) {
            dialog.dismiss()
            onConfirm()
        }.apply {
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                .apply { marginStart = ThemeManager.dp(context, 8f) }
        })
        root.addView(btnRow)
        dialog.show()
    }

    fun showUnknownSourcesConfirmDialog(
        context: Context,
        palette: GlassPalette,
        onOpenSettings: () -> Unit
    ) {
        val (dialog, root) = createGlassDialog(context, palette)
        root.addView(titleView(context, palette, "Allow Install Unknown Apps"))
        root.addView(
            subtitleView(
                context,
                palette,
                "Android requires permission for LumeAPK to launch the Package Installer. Enable \"Allow from this source\" on the next screen and LumeAPK will resume installation automatically."
            )
        )
        val btnRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = ThemeManager.dp(context, 16f) }
        }
        btnRow.addView(pillButton(context, palette, "Cancel") {
            dialog.dismiss()
        }.apply {
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        })
        btnRow.addView(pillButton(context, palette, "Open Settings", primary = true) {
            dialog.dismiss()
            onOpenSettings()
        }.apply {
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                .apply { marginStart = ThemeManager.dp(context, 8f) }
        })
        root.addView(btnRow)
        dialog.show()
    }
}
