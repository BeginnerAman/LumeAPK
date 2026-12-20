package com.lumeapk.app.ui

import android.animation.ArgbEvaluator
import android.animation.ValueAnimator
import android.content.Context
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.util.LruCache
import android.view.View
import android.view.animation.DecelerateInterpolator
import com.lumeapk.app.data.ApkStore
import com.lumeapk.app.model.ThemeMode

data class GlassPalette(
    val isDark: Boolean,
    val ambientStart: Int,
    val ambientCenter: Int,
    val ambientEnd: Int,
    val cardFill: Int,
    val cardStroke: Int,
    val cardSelectedFill: Int,
    val pillFill: Int,
    val pillStroke: Int,
    val chipInactiveFill: Int,
    val chipInactiveStroke: Int,
    val sheetFill: Int,
    val sheetStroke: Int,
    val accent: Int,
    val accentSoft: Int,
    val textPrimary: Int,
    val textSecondary: Int,
    val destructive: Int,
    val statusInstalledBg: Int,
    val statusInstalledFg: Int,
    val statusUpdateBg: Int,
    val statusUpdateFg: Int,
    val statusOlderBg: Int,
    val statusOlderFg: Int,
    val statusNeutralBg: Int,
    val statusNeutralFg: Int
)

data class LumeTheme(
    val id: String,
    val name: String,
    val subtitle: String,
    val swatchLight: Int,
    val swatchDark: Int,
    val light: GlassPalette,
    val dark: GlassPalette
)

object ThemeManager {

    val themes: List<LumeTheme> = listOf(
        LumeTheme(
            id = "lavender",
            name = "Lavender Mist",
            subtitle = "Soft violet glass",
            swatchLight = Color.parseColor("#8A6CFF"),
            swatchDark = Color.parseColor("#6D4EFF"),
            light = GlassPalette(
                isDark = false,
                ambientStart = Color.parseColor("#F6F2FF"),
                ambientCenter = Color.parseColor("#E9E0FF"),
                ambientEnd = Color.parseColor("#DDEAFF"),
                cardFill = Color.parseColor("#ADFFFFFF"),
                cardStroke = Color.parseColor("#D9FFFFFF"),
                cardSelectedFill = Color.parseColor("#337C5CFC"),
                pillFill = Color.parseColor("#A6FFFFFF"),
                pillStroke = Color.parseColor("#D9FFFFFF"),
                chipInactiveFill = Color.parseColor("#8CFFFFFF"),
                chipInactiveStroke = Color.parseColor("#C7FFFFFF"),
                sheetFill = Color.parseColor("#F0F7F4FF"),
                sheetStroke = Color.parseColor("#E6FFFFFF"),
                accent = Color.parseColor("#7353F6"),
                accentSoft = Color.parseColor("#247353F6"),
                textPrimary = Color.parseColor("#181424"),
                textSecondary = Color.parseColor("#5E5673"),
                destructive = Color.parseColor("#DF3B3B"),
                statusInstalledBg = Color.parseColor("#221E8E5A"),
                statusInstalledFg = Color.parseColor("#157449"),
                statusUpdateBg = Color.parseColor("#241A73E8"),
                statusUpdateFg = Color.parseColor("#135CBC"),
                statusOlderBg = Color.parseColor("#24D97706"),
                statusOlderFg = Color.parseColor("#B45309"),
                statusNeutralBg = Color.parseColor("#18181424"),
                statusNeutralFg = Color.parseColor("#5E5673")
            ),
            dark = GlassPalette(
                isDark = true,
                ambientStart = Color.parseColor("#151126"),
                ambientCenter = Color.parseColor("#1E1738"),
                ambientEnd = Color.parseColor("#111B33"),
                cardFill = Color.parseColor("#1FFFFFFF"),
                cardStroke = Color.parseColor("#2EFFFFFF"),
                cardSelectedFill = Color.parseColor("#408B72FF"),
                pillFill = Color.parseColor("#1FFFFFFF"),
                pillStroke = Color.parseColor("#2EFFFFFF"),
                chipInactiveFill = Color.parseColor("#18FFFFFF"),
                chipInactiveStroke = Color.parseColor("#26FFFFFF"),
                sheetFill = Color.parseColor("#EB1D1831"),
                sheetStroke = Color.parseColor("#38FFFFFF"),
                accent = Color.parseColor("#9A82FF"),
                accentSoft = Color.parseColor("#339A82FF"),
                textPrimary = Color.parseColor("#F5F3FF"),
                textSecondary = Color.parseColor("#B8B0D0"),
                destructive = Color.parseColor("#FF6B6B"),
                statusInstalledBg = Color.parseColor("#2E34D399"),
                statusInstalledFg = Color.parseColor("#6EE7B7"),
                statusUpdateBg = Color.parseColor("#2E60A5FA"),
                statusUpdateFg = Color.parseColor("#93C5FD"),
                statusOlderBg = Color.parseColor("#2EFBBF24"),
                statusOlderFg = Color.parseColor("#FCD34D"),
                statusNeutralBg = Color.parseColor("#1FFFFFFF"),
                statusNeutralFg = Color.parseColor("#B8B0D0")
            )
        ),
        LumeTheme(
            id = "rose",
            name = "Rose Quartz",
            subtitle = "Warm blush crystal",
            swatchLight = Color.parseColor("#E65A8A"),
            swatchDark = Color.parseColor("#C94170"),
            light = GlassPalette(
                isDark = false,
                ambientStart = Color.parseColor("#FFF2F6"),
                ambientCenter = Color.parseColor("#FFE0EC"),
                ambientEnd = Color.parseColor("#F6E6FF"),
                cardFill = Color.parseColor("#ADFFFFFF"),
                cardStroke = Color.parseColor("#D9FFFFFF"),
                cardSelectedFill = Color.parseColor("#33E24E80"),
                pillFill = Color.parseColor("#A6FFFFFF"),
                pillStroke = Color.parseColor("#D9FFFFFF"),
                chipInactiveFill = Color.parseColor("#8CFFFFFF"),
                chipInactiveStroke = Color.parseColor("#C7FFFFFF"),
                sheetFill = Color.parseColor("#F0FFF5F8"),
                sheetStroke = Color.parseColor("#E6FFFFFF"),
                accent = Color.parseColor("#DF4A7D"),
                accentSoft = Color.parseColor("#24DF4A7D"),
                textPrimary = Color.parseColor("#24131B"),
                textSecondary = Color.parseColor("#715360"),
                destructive = Color.parseColor("#D93025"),
                statusInstalledBg = Color.parseColor("#221E8E5A"),
                statusInstalledFg = Color.parseColor("#157449"),
                statusUpdateBg = Color.parseColor("#241A73E8"),
                statusUpdateFg = Color.parseColor("#135CBC"),
                statusOlderBg = Color.parseColor("#24D97706"),
                statusOlderFg = Color.parseColor("#B45309"),
                statusNeutralBg = Color.parseColor("#1624131B"),
                statusNeutralFg = Color.parseColor("#715360")
            ),
            dark = GlassPalette(
                isDark = true,
                ambientStart = Color.parseColor("#22101A"),
                ambientCenter = Color.parseColor("#331727"),
                ambientEnd = Color.parseColor("#1D142E"),
                cardFill = Color.parseColor("#1FFFFFFF"),
                cardStroke = Color.parseColor("#2EFFFFFF"),
                cardSelectedFill = Color.parseColor("#40F06A98"),
                pillFill = Color.parseColor("#1FFFFFFF"),
                pillStroke = Color.parseColor("#2EFFFFFF"),
                chipInactiveFill = Color.parseColor("#18FFFFFF"),
                chipInactiveStroke = Color.parseColor("#26FFFFFF"),
                sheetFill = Color.parseColor("#EB291520"),
                sheetStroke = Color.parseColor("#38FFFFFF"),
                accent = Color.parseColor("#FF79A8"),
                accentSoft = Color.parseColor("#33FF79A8"),
                textPrimary = Color.parseColor("#FFF4F8"),
                textSecondary = Color.parseColor("#D2B4C2"),
                destructive = Color.parseColor("#FF6B6B"),
                statusInstalledBg = Color.parseColor("#2E34D399"),
                statusInstalledFg = Color.parseColor("#6EE7B7"),
                statusUpdateBg = Color.parseColor("#2E60A5FA"),
                statusUpdateFg = Color.parseColor("#93C5FD"),
                statusOlderBg = Color.parseColor("#2EFBBF24"),
                statusOlderFg = Color.parseColor("#FCD34D"),
                statusNeutralBg = Color.parseColor("#1FFFFFFF"),
                statusNeutralFg = Color.parseColor("#D2B4C2")
            )
        ),
        LumeTheme(
            id = "champagne",
            name = "Champagne Pearl",
            subtitle = "Warm ivory & amber",
            swatchLight = Color.parseColor("#C78A3B"),
            swatchDark = Color.parseColor("#A67128"),
            light = GlassPalette(
                isDark = false,
                ambientStart = Color.parseColor("#FFF9F0"),
                ambientCenter = Color.parseColor("#F9EBD9"),
                ambientEnd = Color.parseColor("#EFECE6"),
                cardFill = Color.parseColor("#B3FFFFFF"),
                cardStroke = Color.parseColor("#E0FFFFFF"),
                cardSelectedFill = Color.parseColor("#33C08232"),
                pillFill = Color.parseColor("#ADFFFFFF"),
                pillStroke = Color.parseColor("#E0FFFFFF"),
                chipInactiveFill = Color.parseColor("#94FFFFFF"),
                chipInactiveStroke = Color.parseColor("#CCFFFFFF"),
                sheetFill = Color.parseColor("#F2FFFBF5"),
                sheetStroke = Color.parseColor("#E6FFFFFF"),
                accent = Color.parseColor("#B97A28"),
                accentSoft = Color.parseColor("#24B97A28"),
                textPrimary = Color.parseColor("#221C14"),
                textSecondary = Color.parseColor("#6C6152"),
                destructive = Color.parseColor("#D93025"),
                statusInstalledBg = Color.parseColor("#221E8E5A"),
                statusInstalledFg = Color.parseColor("#157449"),
                statusUpdateBg = Color.parseColor("#241A73E8"),
                statusUpdateFg = Color.parseColor("#135CBC"),
                statusOlderBg = Color.parseColor("#24D97706"),
                statusOlderFg = Color.parseColor("#B45309"),
                statusNeutralBg = Color.parseColor("#16221C14"),
                statusNeutralFg = Color.parseColor("#6C6152")
            ),
            dark = GlassPalette(
                isDark = true,
                ambientStart = Color.parseColor("#1C1711"),
                ambientCenter = Color.parseColor("#2B2218"),
                ambientEnd = Color.parseColor("#1E1D1A"),
                cardFill = Color.parseColor("#1EFFFFFF"),
                cardStroke = Color.parseColor("#2DFFFFFF"),
                cardSelectedFill = Color.parseColor("#40E3A451"),
                pillFill = Color.parseColor("#1EFFFFFF"),
                pillStroke = Color.parseColor("#2DFFFFFF"),
                chipInactiveFill = Color.parseColor("#17FFFFFF"),
                chipInactiveStroke = Color.parseColor("#25FFFFFF"),
                sheetFill = Color.parseColor("#EB231C15"),
                sheetStroke = Color.parseColor("#38FFFFFF"),
                accent = Color.parseColor("#E6AB5C"),
                accentSoft = Color.parseColor("#33E6AB5C"),
                textPrimary = Color.parseColor("#FAF6F0"),
                textSecondary = Color.parseColor("#C7BCA9"),
                destructive = Color.parseColor("#FF6B6B"),
                statusInstalledBg = Color.parseColor("#2E34D399"),
                statusInstalledFg = Color.parseColor("#6EE7B7"),
                statusUpdateBg = Color.parseColor("#2E60A5FA"),
                statusUpdateFg = Color.parseColor("#93C5FD"),
                statusOlderBg = Color.parseColor("#2EFBBF24"),
                statusOlderFg = Color.parseColor("#FCD34D"),
                statusNeutralBg = Color.parseColor("#1EFFFFFF"),
                statusNeutralFg = Color.parseColor("#C7BCA9")
            )
        ),
        LumeTheme(
            id = "ice",
            name = "Ice Blue",
            subtitle = "Crisp glacial frost",
            swatchLight = Color.parseColor("#2E8BFF"),
            swatchDark = Color.parseColor("#1F73DB"),
            light = GlassPalette(
                isDark = false,
                ambientStart = Color.parseColor("#F0F8FF"),
                ambientCenter = Color.parseColor("#DCEEFF"),
                ambientEnd = Color.parseColor("#E4F5FA"),
                cardFill = Color.parseColor("#ADFFFFFF"),
                cardStroke = Color.parseColor("#D9FFFFFF"),
                cardSelectedFill = Color.parseColor("#33237EEB"),
                pillFill = Color.parseColor("#A6FFFFFF"),
                pillStroke = Color.parseColor("#D9FFFFFF"),
                chipInactiveFill = Color.parseColor("#8CFFFFFF"),
                chipInactiveStroke = Color.parseColor("#C7FFFFFF"),
                sheetFill = Color.parseColor("#F0F4FAFF"),
                sheetStroke = Color.parseColor("#E6FFFFFF"),
                accent = Color.parseColor("#1E7AE8"),
                accentSoft = Color.parseColor("#241E7AE8"),
                textPrimary = Color.parseColor("#101B29"),
                textSecondary = Color.parseColor("#4F6278"),
                destructive = Color.parseColor("#D93025"),
                statusInstalledBg = Color.parseColor("#221E8E5A"),
                statusInstalledFg = Color.parseColor("#157449"),
                statusUpdateBg = Color.parseColor("#241A73E8"),
                statusUpdateFg = Color.parseColor("#135CBC"),
                statusOlderBg = Color.parseColor("#24D97706"),
                statusOlderFg = Color.parseColor("#B45309"),
                statusNeutralBg = Color.parseColor("#16101B29"),
                statusNeutralFg = Color.parseColor("#4F6278")
            ),
            dark = GlassPalette(
                isDark = true,
                ambientStart = Color.parseColor("#0D1724"),
                ambientCenter = Color.parseColor("#13253B"),
                ambientEnd = Color.parseColor("#0F232B"),
                cardFill = Color.parseColor("#1FFFFFFF"),
                cardStroke = Color.parseColor("#2EFFFFFF"),
                cardSelectedFill = Color.parseColor("#405BA4FF"),
                pillFill = Color.parseColor("#1FFFFFFF"),
                pillStroke = Color.parseColor("#2EFFFFFF"),
                chipInactiveFill = Color.parseColor("#18FFFFFF"),
                chipInactiveStroke = Color.parseColor("#26FFFFFF"),
                sheetFill = Color.parseColor("#EB122031"),
                sheetStroke = Color.parseColor("#38FFFFFF"),
                accent = Color.parseColor("#5CA8FF"),
                accentSoft = Color.parseColor("#335CA8FF"),
                textPrimary = Color.parseColor("#F0F7FF"),
                textSecondary = Color.parseColor("#A6BDD6"),
                destructive = Color.parseColor("#FF6B6B"),
                statusInstalledBg = Color.parseColor("#2E34D399"),
                statusInstalledFg = Color.parseColor("#6EE7B7"),
                statusUpdateBg = Color.parseColor("#2E60A5FA"),
                statusUpdateFg = Color.parseColor("#93C5FD"),
                statusOlderBg = Color.parseColor("#2EFBBF24"),
                statusOlderFg = Color.parseColor("#FCD34D"),
                statusNeutralBg = Color.parseColor("#1FFFFFFF"),
                statusNeutralFg = Color.parseColor("#A6BDD6")
            )
        )
    )

    private var currentAmbientColors: IntArray? = null
    private var ambientAnimator: ValueAnimator? = null
    private val drawableStateCache = LruCache<String, Drawable.ConstantState>(96)

    fun cancelAmbientAnimation() {
        ambientAnimator?.cancel()
        ambientAnimator = null
    }

    private fun obtainRoundedDrawable(
        context: Context,
        key: String,
        cornerRadiusDp: Float,
        fillColor: Int,
        strokeColor: Int = Color.TRANSPARENT,
        strokeWidthDp: Float = 0f
    ): Drawable {
        val densityBits = context.resources.displayMetrics.density.toBits()
        val cacheKey = "${key}_${densityBits}_${fillColor}_${strokeColor}_${cornerRadiusDp}_$strokeWidthDp"
        val cached = drawableStateCache.get(cacheKey)
        if (cached != null) {
            return cached.newDrawable(context.resources).mutate()
        }
        val drawable = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(context, cornerRadiusDp).toFloat()
            setColor(fillColor)
            if (strokeWidthDp > 0f) {
                setStroke(dp(context, strokeWidthDp), strokeColor)
            }
        }
        drawable.constantState?.let { drawableStateCache.put(cacheKey, it) }
        return drawable
    }

    fun wrapWithRipple(
        context: Context,
        content: Drawable,
        cornerRadiusDp: Float,
        palette: GlassPalette,
        onAccent: Boolean = false
    ): Drawable {
        val rippleColor = when {
            onAccent -> 0x44FFFFFF
            palette.isDark -> 0x2EFFFFFF
            else -> Color.argb(
                36,
                Color.red(palette.accent),
                Color.green(palette.accent),
                Color.blue(palette.accent)
            )
        }
        val mask = obtainRoundedDrawable(
            context = context,
            key = "mask",
            cornerRadiusDp = cornerRadiusDp,
            fillColor = Color.WHITE
        )
        return RippleDrawable(ColorStateList.valueOf(rippleColor), content, mask)
    }

    fun createBorderlessRipple(context: Context, palette: GlassPalette): Drawable {
        val rippleColor = if (palette.isDark) {
            0x2EFFFFFF
        } else {
            Color.argb(
                36,
                Color.red(palette.accent),
                Color.green(palette.accent),
                Color.blue(palette.accent)
            )
        }
        val mask = obtainRoundedDrawable(
            context = context,
            key = "mask_circle",
            cornerRadiusDp = 999f,
            fillColor = Color.WHITE
        )
        return RippleDrawable(ColorStateList.valueOf(rippleColor), null, mask)
    }

    fun isSystemDarkMode(context: Context): Boolean {
        val nightMask = context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK
        return nightMask == Configuration.UI_MODE_NIGHT_YES
    }

    fun currentPalette(context: Context, store: ApkStore): GlassPalette {
        val theme = themes.firstOrNull { it.id == store.getThemeId() } ?: themes.first()
        val useDark = when (store.getThemeMode()) {
            ThemeMode.AUTO -> isSystemDarkMode(context)
            ThemeMode.LIGHT -> false
            ThemeMode.DARK -> true
        }
        return if (useDark) theme.dark else theme.light
    }

    fun currentTheme(store: ApkStore): LumeTheme {
        return themes.firstOrNull { it.id == store.getThemeId() } ?: themes.first()
    }

    fun applyAmbientBackground(view: View, palette: GlassPalette, animate: Boolean) {
        val target = intArrayOf(palette.ambientStart, palette.ambientCenter, palette.ambientEnd)
        val previous = currentAmbientColors

        ambientAnimator?.cancel()
        if (!animate || previous == null) {
            currentAmbientColors = target
            view.background = GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                target
            )
            return
        }

        val evaluator = ArgbEvaluator()
        val drawable = GradientDrawable(GradientDrawable.Orientation.TL_BR, previous.clone())
        view.background = drawable

        ambientAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 420L
            interpolator = DecelerateInterpolator()
            addUpdateListener { anim ->
                val f = anim.animatedValue as Float
                val c0 = evaluator.evaluate(f, previous[0], target[0]) as Int
                val c1 = evaluator.evaluate(f, previous[1], target[1]) as Int
                val c2 = evaluator.evaluate(f, previous[2], target[2]) as Int
                val interpolated = intArrayOf(c0, c1, c2)
                drawable.colors = interpolated
                currentAmbientColors = interpolated
            }
            start()
        }
    }

    fun dp(context: Context, value: Float): Int {
        return (value * context.resources.displayMetrics.density + 0.5f).toInt()
    }

    fun createGlassCardDrawable(
        context: Context,
        palette: GlassPalette,
        selected: Boolean = false
    ): Drawable {
        return obtainRoundedDrawable(
            context = context,
            key = if (selected) "card_sel" else "card",
            cornerRadiusDp = 22f,
            fillColor = if (selected) palette.cardSelectedFill else palette.cardFill,
            strokeColor = if (selected) palette.accent else palette.cardStroke,
            strokeWidthDp = 1f
        )
    }

    fun createGlassPillDrawable(context: Context, palette: GlassPalette): Drawable {
        return obtainRoundedDrawable(
            context = context,
            key = "pill",
            cornerRadiusDp = 999f,
            fillColor = palette.pillFill,
            strokeColor = palette.pillStroke,
            strokeWidthDp = 1f
        )
    }

    fun createChipActiveDrawable(context: Context, palette: GlassPalette): Drawable {
        return obtainRoundedDrawable(
            context = context,
            key = "chip_active",
            cornerRadiusDp = 999f,
            fillColor = palette.accent,
            strokeColor = 0x4DFFFFFF,
            strokeWidthDp = 1f
        )
    }

    fun createChipInactiveDrawable(context: Context, palette: GlassPalette): Drawable {
        return obtainRoundedDrawable(
            context = context,
            key = "chip_inactive",
            cornerRadiusDp = 999f,
            fillColor = palette.chipInactiveFill,
            strokeColor = palette.chipInactiveStroke,
            strokeWidthDp = 1f
        )
    }

    fun createFabDrawable(context: Context, palette: GlassPalette): Drawable {
        return obtainRoundedDrawable(
            context = context,
            key = "fab",
            cornerRadiusDp = 999f,
            fillColor = palette.accent,
            strokeColor = 0x66FFFFFF,
            strokeWidthDp = 1f
        )
    }

    fun createSheetDrawable(context: Context, palette: GlassPalette): Drawable {
        return obtainRoundedDrawable(
            context = context,
            key = "sheet",
            cornerRadiusDp = 28f,
            fillColor = palette.sheetFill,
            strokeColor = palette.sheetStroke,
            strokeWidthDp = 1f
        )
    }

    fun createBadgeDrawable(context: Context, palette: GlassPalette): Drawable {
        return obtainRoundedDrawable(
            context = context,
            key = "badge",
            cornerRadiusDp = 15f,
            fillColor = palette.accentSoft,
            strokeColor = palette.cardStroke,
            strokeWidthDp = 1f
        )
    }

    fun createTagDrawable(context: Context, bgColor: Int): Drawable {
        return obtainRoundedDrawable(
            context = context,
            key = "tag",
            cornerRadiusDp = 999f,
            fillColor = bgColor
        )
    }

    fun performThemeSwitchHaptic(context: Context) {
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val vm = context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
                vm?.defaultVibrator?.vibrate(
                    VibrationEffect.createOneShot(18L, VibrationEffect.DEFAULT_AMPLITUDE)
                )
            } else {
                @Suppress("DEPRECATION")
                val vibrator = context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    vibrator?.vibrate(
                        VibrationEffect.createOneShot(18L, VibrationEffect.DEFAULT_AMPLITUDE)
                    )
                } else {
                    @Suppress("DEPRECATION")
                    vibrator?.vibrate(18L)
                }
            }
        }
    }
}
