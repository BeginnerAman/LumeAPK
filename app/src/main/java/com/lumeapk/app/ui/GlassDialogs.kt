package com.lumeapk.app.ui

import android.app.Dialog
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.text.InputType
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
import com.lumeapk.app.R
import com.lumeapk.app.data.ApkStore
import com.lumeapk.app.model.ApkFormatters
import com.lumeapk.app.model.ApkInspectionDetails
import com.lumeapk.app.model.ApkItem
import com.lumeapk.app.model.InstallStatus
import com.lumeapk.app.model.SignatureMatch
import com.lumeapk.app.model.SortOrder
import com.lumeapk.app.model.ThemeMode
import java.lang.ref.WeakReference

object GlassDialogs {

    class DetailsDialogHandle(
        private val dialogRef: WeakReference<Dialog>,
        private val iconView: ImageView,
        private val sigValueView: TextView,
        private val shaValueView: TextView,
        private val permsValueView: TextView,
        private val palette: GlassPalette
    ) {
        fun updateDetails(iconBitmap: Bitmap?, inspection: ApkInspectionDetails) {
            val dialog = dialogRef.get() ?: return
            if (!dialog.isShowing) return

            if (iconBitmap != null) {
                iconView.clearColorFilter()
                iconView.setImageBitmap(iconBitmap)
            }

            val sigValueColor = when (inspection.signatureMatch) {
                SignatureMatch.MATCH -> palette.statusInstalledFg
                SignatureMatch.MISMATCH -> palette.destructive
                else -> palette.textPrimary
            }
            sigValueView.text = inspection.signatureMatch.label
            sigValueView.setTextColor(sigValueColor)

            shaValueView.text = inspection.sha256Signature
            shaValueView.setTextColor(palette.textPrimary)

            val permsSummary = if (inspection.permissions.isEmpty()) {
                "None declared"
            } else {
                "${inspection.permissions.size} permissions:\n" +
                    inspection.permissions.joinToString(", ")
            }
            permsValueView.text = permsSummary
            permsValueView.setTextColor(palette.textPrimary)
        }
    }

    private class MaxHeightScrollView(
        context: Context,
        private val maxHeightPx: Int
    ) : ScrollView(context) {
        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            val cappedSpec = MeasureSpec.makeMeasureSpec(maxHeightPx, MeasureSpec.AT_MOST)
            super.onMeasure(widthMeasureSpec, cappedSpec)
        }
    }

    private var activeDialogRef: WeakReference<Dialog>? = null

    fun dismissActiveDialog() {
        runCatching {
            activeDialogRef?.get()?.takeIf { it.isShowing }?.dismiss()
        }
        activeDialogRef = null
    }

    private fun createGlassDialog(
        context: Context,
        palette: GlassPalette,
        bottomAligned: Boolean = false
    ): Pair<Dialog, LinearLayout> {
        dismissActiveDialog()
        val dialog = Dialog(context, R.style.GlassDialogTheme)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        activeDialogRef = WeakReference(dialog)
        dialog.setOnDismissListener {
            if (activeDialogRef?.get() === dialog) {
                activeDialogRef = null
            }
        }

        val container = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = ThemeManager.createSheetDrawable(context, palette)
            elevation = ThemeManager.dp(context, 14f).toFloat()
            val padH = ThemeManager.dp(context, 20f)
            val padTop = ThemeManager.dp(context, if (bottomAligned) 12f else 22f)
            val padBottom = ThemeManager.dp(context, 20f)
            setPadding(padH, padTop, padH, padBottom)
        }

        val wrapper = FrameLayout(context).apply {
            val mH = ThemeManager.dp(context, if (bottomAligned) 12f else 18f)
            val mV = ThemeManager.dp(context, if (bottomAligned) 14f else 18f)
            setPadding(mH, mV, mH, mV)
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
            win.setGravity(
                if (bottomAligned) Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL else Gravity.CENTER
            )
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
            val padH = ThemeManager.dp(context, 16f)
            val padV = ThemeManager.dp(context, 11f)
            setPadding(padH, padV, padH, padV)
            when {
                primary -> {
                    val base = ThemeManager.createRoundedRectDrawable(context, palette.accent, 14f)
                    background = ThemeManager.wrapWithRipple(context, base, 14f, palette, onAccent = true)
                    setTextColor(Color.WHITE)
                }
                destructive -> {
                    val base = ThemeManager.createRoundedRectDrawable(
                        context,
                        Color.argb(
                            34,
                            Color.red(palette.destructive),
                            Color.green(palette.destructive),
                            Color.blue(palette.destructive)
                        ),
                        14f
                    )
                    background = ThemeManager.wrapWithRipple(context, base, 14f, palette)
                    setTextColor(palette.destructive)
                }
                else -> {
                    val base = ThemeManager.createDialogRowDrawable(context, palette, selected = false)
                    background = ThemeManager.wrapWithRipple(context, base, 14f, palette)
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
            val transparentBase = ThemeManager.createRoundedRectDrawable(
                context,
                Color.TRANSPARENT,
                12f
            )
            background = ThemeManager.wrapWithRipple(context, transparentBase, 12f, palette)
            val padH = ThemeManager.dp(context, 12f)
            val padV = ThemeManager.dp(context, 12f)
            setPadding(padH, padV, padH, padV)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )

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
                    fontFamilyCompat(this)
                    setTextColor(tintColor)
                    layoutParams = LinearLayout.LayoutParams(
                        0,
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        1f
                    ).apply {
                        marginStart = ThemeManager.dp(context, 14f)
                    }
                }
            )
            setOnClickListener { onClick() }
        }
    }

    private fun fontFamilyCompat(tv: TextView) {
        tv.typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    }

    private fun dividerView(context: Context, palette: GlassPalette): View {
        return View(context).apply {
            setBackgroundColor(
                if (palette.isDark) 0x16FFFFFF else 0x14000000
            )
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ThemeManager.dp(context, 1f).coerceAtLeast(1)
            ).apply {
                marginStart = ThemeManager.dp(context, 46f)
                marginEnd = ThemeManager.dp(context, 12f)
            }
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
            "Auto-Discovery & Status" to "Scans device storage & MediaStore for .apk packages with real icons, source folders, and installed/update status.",
            "Signature & Permissions Inspector" to "Inspect SHA-256 signing certificates, verify update signature match, and review requested permissions before installing.",
            "Duplicate & Old APK Cleaner" to "Use the Cleanable filter to spot redundant or already-installed APK installers and reclaim storage in one tap.",
            "Adaptive Glass Themes" to "Automatically follows your phone's Light/Dark mode with 4 curated glassmorphism palettes."
        )
        bullets.forEach { (heading, body) ->
            root.addView(
                LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    background = ThemeManager.createDialogRowDrawable(context, palette)
                    val p = ThemeManager.dp(context, 13f)
                    setPadding(p, p, p, p)
                    layoutParams = LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT
                    ).apply { topMargin = ThemeManager.dp(context, 9f) }

                    addView(TextView(context).apply {
                        text = heading
                        textSize = 13.5f
                        setTypeface(typeface, Typeface.BOLD)
                        setTextColor(palette.textPrimary)
                    })
                    addView(TextView(context).apply {
                        text = body
                        textSize = 12.2f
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
        val initialPalette = ThemeManager.currentPalette(context, store)
        val (dialog, root) = createGlassDialog(context, initialPalette)

        fun renderContent() {
            val palette = ThemeManager.currentPalette(context, store)
            root.removeAllViews()
            root.background = ThemeManager.createSheetDrawable(context, palette)

            root.addView(titleView(context, palette, "Glass Appearance"))
            root.addView(
                subtitleView(
                    context,
                    palette,
                    "Tap any mode or palette to preview live"
                )
            )

            val currentMode = store.getThemeMode()
            val modeRow = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = ThemeManager.dp(context, 14f) }
            }

            ThemeMode.entries.forEachIndexed { index, mode ->
                val btn = pillButton(context, palette, mode.label, primary = mode == currentMode) {
                    if (store.getThemeMode() != mode) {
                        store.setThemeMode(mode)
                        ThemeManager.performThemeSwitchHaptic(context)
                        onThemeChanged()
                        renderContent()
                    }
                }.apply {
                    layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                        .apply {
                            if (index > 0) marginStart = ThemeManager.dp(context, 6f)
                        }
                }
                modeRow.addView(btn)
            }
            root.addView(modeRow)

            val selectedId = store.getThemeId()
            ThemeManager.themes.forEach { theme ->
                val isSelected = theme.id == selectedId
                val row = LinearLayout(context).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    val cardBg =
                        ThemeManager.createDialogRowDrawable(context, palette, selected = isSelected)
                    background = ThemeManager.wrapWithRipple(context, cardBg, 14f, palette)
                    val p = ThemeManager.dp(context, 12f)
                    setPadding(p, p, p, p)
                    layoutParams = LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT
                    ).apply { topMargin = ThemeManager.dp(context, 10f) }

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
                        if (store.getThemeId() != theme.id) {
                            store.setThemeId(theme.id)
                            ThemeManager.performThemeSwitchHaptic(context)
                            onThemeChanged()
                            renderContent()
                        }
                    }
                }
                root.addView(row)
            }

            root.addView(
                pillButton(context, palette, "Done", primary = true) { dialog.dismiss() }.apply {
                    layoutParams = LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT
                    ).apply { topMargin = ThemeManager.dp(context, 14f) }
                }
            )
        }

        renderContent()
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
                val cardBg =
                    ThemeManager.createDialogRowDrawable(context, palette, selected = selected)
                background = ThemeManager.wrapWithRipple(context, cardBg, 14f, palette)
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

    fun showRenameDialog(
        context: Context,
        palette: GlassPalette,
        item: ApkItem,
        onRename: (String) -> Unit
    ) {
        val baseName = item.fileName
            .removeSuffix(".apk")
            .removeSuffix(".APK")
        val (dialog, root) = createGlassDialog(context, palette)
        root.addView(titleView(context, palette, "Rename APK File"))
        root.addView(subtitleView(context, palette, "The .apk extension is preserved automatically"))

        val input = EditText(context).apply {
            setText(baseName)
            setSelection(baseName.length)
            hint = "Filename"
            inputType = InputType.TYPE_CLASS_TEXT
            setTextColor(palette.textPrimary)
            setHintTextColor(palette.textSecondary)
            textSize = 14.5f
            background = ThemeManager.createDialogRowDrawable(context, palette)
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
        btnRow.addView(pillButton(context, palette, "Rename", primary = true) {
            val text = input.text?.toString()?.trim().orEmpty()
            if (text.isNotEmpty()) {
                dialog.dismiss()
                onRename(text)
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
        iconBitmap: Bitmap?,
        inspection: ApkInspectionDetails? = null,
        onInstall: () -> Unit,
        onDelete: () -> Unit
    ): DetailsDialogHandle {
        val (dialog, root) = createGlassDialog(context, palette)

        val iconView = ImageView(context).apply {
            val iconSize = ThemeManager.dp(context, 38f)
            layoutParams = FrameLayout.LayoutParams(iconSize, iconSize, Gravity.CENTER)
            if (iconBitmap != null) {
                setImageBitmap(iconBitmap)
            } else {
                setImageResource(R.drawable.ic_apk_badge)
                setColorFilter(palette.accent)
            }
        }

        val header = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        header.addView(FrameLayout(context).apply {
            background = ThemeManager.createBadgeDrawable(context, palette)
            val boxSize = ThemeManager.dp(context, 52f)
            layoutParams = LinearLayout.LayoutParams(boxSize, boxSize)
            addView(iconView)
        })
        header.addView(LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                .apply { marginStart = ThemeManager.dp(context, 12f) }
            addView(titleView(context, palette, item.effectiveLabel))
            addView(
                subtitleView(
                    context,
                    palette,
                    item.packageName.ifBlank { "Unreadable / Corrupt APK" }
                )
            )
        })
        root.addView(header)

        val statusSummary = buildString {
            append(if (item.isCorrupt) context.getString(R.string.corrupt) else item.installStatus.badgeLabel)
            if (!item.installedVersionName.isNullOrBlank() && item.installedVersionCode != null) {
                append(" (Device: v${item.installedVersionName} • ${item.installedVersionCode})")
            }
        }

        val inspectingPlaceholder = context.getString(R.string.inspecting_details)

        val initialSigText = inspection?.signatureMatch?.label ?: inspectingPlaceholder
        val initialSigColor = when (inspection?.signatureMatch) {
            SignatureMatch.MATCH -> palette.statusInstalledFg
            SignatureMatch.MISMATCH -> palette.destructive
            null -> palette.textSecondary
            else -> palette.textPrimary
        }
        val initialShaText = inspection?.sha256Signature ?: inspectingPlaceholder
        val initialPermsText = if (inspection == null) {
            inspectingPlaceholder
        } else if (inspection.permissions.isEmpty()) {
            "None declared"
        } else {
            "${inspection.permissions.size} permissions:\n" +
                inspection.permissions.joinToString(", ")
        }

        val detailsCard = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = ThemeManager.createDialogRowDrawable(context, palette)
            val p = ThemeManager.dp(context, 14f)
            setPadding(p, p, p, p)
        }

        fun addDetailRow(
            index: Int,
            label: String,
            value: String,
            valueColor: Int
        ): TextView {
            val valueView = TextView(context).apply {
                text = value
                textSize = 12.5f
                setTextColor(valueColor)
                setTextIsSelectable(true)
            }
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
                addView(valueView)
            }
            detailsCard.addView(entry)
            return valueView
        }

        addDetailRow(0, "Version", item.fullVersionString, palette.textPrimary)
        addDetailRow(1, "Install Status", statusSummary, palette.textPrimary)
        val sigValueView = addDetailRow(2, "Signature Check", initialSigText, initialSigColor)
        val shaValueView = addDetailRow(
            3,
            "SHA-256 Certificate",
            initialShaText,
            if (inspection == null) palette.textSecondary else palette.textPrimary
        )
        addDetailRow(4, "Source Folder", item.folderName, palette.textPrimary)
        addDetailRow(5, "File Name", item.fileName, palette.textPrimary)
        addDetailRow(6, "Storage Path", item.filePath ?: item.contentUri ?: "SAF Document", palette.textPrimary)
        addDetailRow(
            7,
            "Size & Date",
            "${ApkFormatters.formatSize(item.fileSize)} • ${ApkFormatters.formatDate(item.lastModified)}",
            palette.textPrimary
        )
        addDetailRow(
            8,
            "SDK Levels",
            if (item.targetSdk > 0) "Min SDK ${item.minSdk} • Target SDK ${item.targetSdk}" else "Unknown",
            palette.textPrimary
        )
        val permsValueView = addDetailRow(
            9,
            "Requested Permissions",
            initialPermsText,
            if (inspection == null) palette.textSecondary else palette.textPrimary
        )

        val maxScrollH = (context.resources.displayMetrics.heightPixels * 0.52f).toInt()
        val scroll = MaxHeightScrollView(context, maxScrollH).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = ThemeManager.dp(context, 12f) }
            addView(detailsCard)
        }
        root.addView(scroll)

        val btnRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = ThemeManager.dp(context, 14f) }
        }
        btnRow.addView(pillButton(context, palette, "Delete APK", destructive = true) {
            dialog.dismiss()
            onDelete()
        }.apply {
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        })
        if (!item.isCorrupt) {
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
        } else {
            btnRow.addView(
                pillButton(context, palette, "Close") {
                    dialog.dismiss()
                }.apply {
                    layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                        .apply { marginStart = ThemeManager.dp(context, 8f) }
                }
            )
        }
        root.addView(btnRow)
        dialog.show()

        return DetailsDialogHandle(
            dialogRef = WeakReference(dialog),
            iconView = iconView,
            sigValueView = sigValueView,
            shaValueView = shaValueView,
            permsValueView = permsValueView,
            palette = palette
        )
    }

    fun showActionsSheet(
        context: Context,
        palette: GlassPalette,
        item: ApkItem,
        canLaunchApp: Boolean,
        onInstall: () -> Unit,
        onDetails: () -> Unit,
        onOpenApp: () -> Unit,
        onAppInfo: () -> Unit,
        onRename: () -> Unit,
        onShare: () -> Unit,
        onUninstallApp: () -> Unit,
        onDeleteFile: () -> Unit
    ) {
        val (dialog, root) = createGlassDialog(context, palette, bottomAligned = true)

        // Subtle drag handle indicator
        root.addView(
            View(context).apply {
                background = ThemeManager.createTagDrawable(
                    context,
                    if (palette.isDark) 0x38FFFFFF else 0x26000000
                )
                layoutParams = LinearLayout.LayoutParams(
                    ThemeManager.dp(context, 38f),
                    ThemeManager.dp(context, 4f)
                ).apply {
                    gravity = Gravity.CENTER_HORIZONTAL
                    bottomMargin = ThemeManager.dp(context, 14f)
                }
            }
        )

        root.addView(titleView(context, palette, item.effectiveLabel))
        root.addView(
            subtitleView(
                context,
                palette,
                "${item.fileName} • ${item.folderName} • ${ApkFormatters.formatSize(item.fileSize)}"
            )
        )

        val installLabel = when (item.installStatus) {
            InstallStatus.UPDATE_AVAILABLE -> "Update APK"
            InstallStatus.INSTALLED -> "Reinstall APK"
            else -> "Install APK"
        }

        val list = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = ThemeManager.createDialogRowDrawable(context, palette)
            val pv = ThemeManager.dp(context, 4f)
            setPadding(0, pv, 0, pv)
        }

        fun appendGroupedRow(
            iconRes: Int,
            label: String,
            tintColor: Int = palette.textPrimary,
            onClick: () -> Unit
        ) {
            if (list.childCount > 0) {
                list.addView(dividerView(context, palette))
            }
            list.addView(actionRow(context, palette, iconRes, label, tintColor, onClick))
        }

        appendGroupedRow(R.drawable.ic_install, installLabel, palette.accent) {
            dialog.dismiss()
            onInstall()
        }
        appendGroupedRow(R.drawable.ic_info, "APK Details & Signature") {
            dialog.dismiss()
            onDetails()
        }

        if (item.installStatus != InstallStatus.NOT_INSTALLED && item.packageName.isNotBlank()) {
            if (canLaunchApp) {
                appendGroupedRow(R.drawable.ic_open_app, "Open Installed App") {
                    dialog.dismiss()
                    onOpenApp()
                }
            }
            appendGroupedRow(R.drawable.ic_settings, "App Info (System Settings)") {
                dialog.dismiss()
                onAppInfo()
            }
        }

        appendGroupedRow(R.drawable.ic_edit, "Rename .apk File") {
            dialog.dismiss()
            onRename()
        }
        appendGroupedRow(R.drawable.ic_share, "Share .apk") {
            dialog.dismiss()
            onShare()
        }

        if (item.installStatus != InstallStatus.NOT_INSTALLED && item.packageName.isNotBlank()) {
            appendGroupedRow(R.drawable.ic_uninstall, "Uninstall Installed App") {
                dialog.dismiss()
                onUninstallApp()
            }
        }

        val deleteCard = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = ThemeManager.createDialogRowDrawable(context, palette)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = ThemeManager.dp(context, 10f) }
            addView(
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
        }

        val sheetContent = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            addView(list)
            addView(deleteCard)
        }

        val maxH = (context.resources.displayMetrics.heightPixels * 0.65f).toInt()
        val scroll = MaxHeightScrollView(context, maxH).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = ThemeManager.dp(context, 14f) }
            addView(sheetContent)
        }
        root.addView(scroll)
        dialog.show()
    }

    fun showDeleteConfirmDialog(
        context: Context,
        palette: GlassPalette,
        count: Int,
        singleName: String?,
        titleOverride: String? = null,
        onConfirmDelete: () -> Unit
    ) {
        val (dialog, root) = createGlassDialog(context, palette)
        val title = titleOverride ?: if (count == 1) "Delete APK File?" else "Delete $count APK Files?"
        val msg = if (count == 1 && singleName != null) {
            "This will permanently delete \"$singleName\" from storage."
        } else {
            "This will permanently delete $count .apk files from storage."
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
