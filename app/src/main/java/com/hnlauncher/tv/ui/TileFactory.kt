package com.hnlauncher.tv.ui

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.hnlauncher.tv.model.AppEntry
import com.hnlauncher.tv.model.SystemAction

object TileFactory {

    // Midnight Blue + Electric Cyan Console Palette
    val COLOR_MIDNIGHT_CARD: Int = Color.parseColor("#CC0A1E45")
    val COLOR_MIDNIGHT_CARD_FOCUSED: Int = Color.parseColor("#E60F2D63")
    val COLOR_CYAN: Int = Color.parseColor("#00E5FF")
    val COLOR_CYAN_BRIGHT: Int = Color.parseColor("#6CF3FF")
    val COLOR_BORDER_SUBTLE: Int = Color.parseColor("#3800E5FF")
    val COLOR_TEXT_PRIMARY: Int = Color.parseColor("#F2F8FF")
    val COLOR_TEXT_SECONDARY: Int = Color.parseColor("#9CC0E8")

    fun dp(context: Context, value: Int): Int =
        TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            value.toFloat(),
            context.resources.displayMetrics
        ).toInt()

    fun makeCardBackground(context: Context, focused: Boolean, radiusDp: Int = 16): GradientDrawable {
        return GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(context, radiusDp).toFloat()
            if (focused) {
                setColor(COLOR_MIDNIGHT_CARD_FOCUSED)
                setStroke(dp(context, 3), COLOR_CYAN)
            } else {
                setColor(COLOR_MIDNIGHT_CARD)
                setStroke(dp(context, 1), COLOR_BORDER_SUBTLE)
            }
        }
    }

    fun makePanelBackground(context: Context, radiusDp: Int = 16): GradientDrawable {
        return GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(context, radiusDp).toFloat()
            setColor(Color.parseColor("#D4081D46"))
            setStroke(dp(context, 1), Color.parseColor("#4400E5FF"))
        }
    }

    fun makeTabBackground(context: Context, selected: Boolean, focused: Boolean): GradientDrawable {
        return GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(context, 20).toFloat()
            when {
                focused -> {
                    setColor(COLOR_CYAN)
                    setStroke(dp(context, 2), COLOR_CYAN_BRIGHT)
                }
                selected -> {
                    setColor(Color.parseColor("#CC0E336E"))
                    setStroke(dp(context, 1), COLOR_CYAN)
                }
                else -> {
                    setColor(Color.TRANSPARENT)
                    setStroke(dp(context, 1), Color.TRANSPARENT)
                }
            }
        }
    }

    fun createAppTile(
        context: Context,
        app: AppEntry,
        widthPx: Int,
        heightPx: Int,
        iconSizeDp: Int,
        isLarge: Boolean,
        onFocused: () -> Unit,
        onClick: () -> Unit,
        onLongClick: () -> Unit
    ): FrameLayout {
        val container = FrameLayout(context).apply {
            id = View.generateViewId()
            isFocusable = true
            isFocusableInTouchMode = false
            isClickable = true
            isLongClickable = true
            background = makeCardBackground(context, focused = false)
            layoutParams = LinearLayout.LayoutParams(widthPx, heightPx).apply {
                setMargins(0, 0, dp(context, 14), 0)
            }
            contentDescription = app.label
        }

        // If the app provides a real TV banner on large tiles, use it subtly behind the label
        val inner = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            val pad = dp(context, if (isLarge) 14 else 10)
            setPadding(pad, pad, pad, pad)
        }

        val iconView = ImageView(context).apply {
            scaleType = ImageView.ScaleType.FIT_CENTER
            val size = dp(context, iconSizeDp)
            layoutParams = LinearLayout.LayoutParams(size, size).apply {
                bottomMargin = dp(context, if (isLarge) 10 else 8)
            }
            when {
                isLarge && app.banner != null -> {
                    setImageDrawable(app.banner)
                    scaleType = ImageView.ScaleType.CENTER_CROP
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        0,
                        1f
                    ).apply {
                        bottomMargin = dp(context, 8)
                    }
                }
                app.icon != null -> setImageDrawable(app.icon)
                else -> setBackgroundColor(Color.parseColor("#132D5E"))
            }
        }

        val labelView = TextView(context).apply {
            text = app.label
            setTextColor(COLOR_TEXT_PRIMARY)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, if (isLarge) 14f else 12.5f)
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            gravity = Gravity.CENTER
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }

        inner.addView(iconView)
        inner.addView(labelView)
        container.addView(
            inner,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        )

        // Small Electric Cyan corner dot indicator on focused tile (matches PS5 reference look)
        val dot = View(context).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(COLOR_CYAN)
            }
            visibility = View.INVISIBLE
        }
        container.addView(
            dot,
            FrameLayout.LayoutParams(dp(context, 9), dp(context, 9)).apply {
                gravity = Gravity.TOP or Gravity.END
                topMargin = dp(context, 10)
                rightMargin = dp(context, 10)
            }
        )

        container.setOnFocusChangeListener { v, hasFocus ->
            v.background = makeCardBackground(context, focused = hasFocus)
            dot.visibility = if (hasFocus) View.VISIBLE else View.INVISIBLE
            val scale = if (hasFocus) 1.07f else 1.0f
            v.animate().scaleX(scale).scaleY(scale).setDuration(110L).start()
            if (hasFocus) onFocused()
        }

        container.setOnClickListener { onClick() }
        container.setOnLongClickListener {
            onLongClick()
            true
        }
        return container
    }

    fun createActionTile(
        context: Context,
        title: String,
        subtitle: String,
        glyph: String,
        widthPx: Int,
        heightPx: Int,
        onFocused: () -> Unit,
        onClick: () -> Unit
    ): FrameLayout {
        val container = FrameLayout(context).apply {
            id = View.generateViewId()
            isFocusable = true
            isFocusableInTouchMode = false
            isClickable = true
            background = makeCardBackground(context, focused = false)
            layoutParams = LinearLayout.LayoutParams(widthPx, heightPx)
            contentDescription = title
        }

        val inner = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            val pad = dp(context, 14)
            setPadding(pad, pad, pad, pad)
        }

        val badge = TextView(context).apply {
            text = glyph
            setTextColor(COLOR_CYAN)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f)
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.parseColor("#112E61"))
                setStroke(dp(context, 1), COLOR_CYAN)
            }
            val size = dp(context, 44)
            layoutParams = LinearLayout.LayoutParams(size, size).apply {
                rightMargin = dp(context, 12)
            }
        }

        val textCol = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }

        val titleView = TextView(context).apply {
            text = title
            setTextColor(COLOR_TEXT_PRIMARY)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }

        val subView = TextView(context).apply {
            text = subtitle
            setTextColor(COLOR_TEXT_SECONDARY)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }

        textCol.addView(titleView)
        textCol.addView(subView)
        inner.addView(badge)
        inner.addView(textCol)
        container.addView(inner)

        container.setOnFocusChangeListener { v, hasFocus ->
            v.background = makeCardBackground(context, focused = hasFocus)
            val scale = if (hasFocus) 1.04f else 1.0f
            v.animate().scaleX(scale).scaleY(scale).setDuration(110L).start()
            if (hasFocus) onFocused()
        }
        container.setOnClickListener { onClick() }
        return container
    }

    fun createSettingsTile(
        context: Context,
        action: SystemAction,
        widthPx: Int,
        heightPx: Int,
        onFocused: () -> Unit,
        onClick: () -> Unit
    ): FrameLayout = createActionTile(
        context = context,
        title = action.title,
        subtitle = action.subtitle,
        glyph = action.glyph,
        widthPx = widthPx,
        heightPx = heightPx,
        onFocused = onFocused,
        onClick = onClick
    )
}
