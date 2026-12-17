package com.slowcore.studio.bubble

import android.content.Context
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import androidx.annotation.ColorRes
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import com.slowcore.core.effects.R
import kotlin.math.roundToInt

/** Abas internas dos painéis flutuantes da Bolha (Opção A). */
internal enum class BubblePanelTab {
    EFFECTS,
    MORE,
}

/**
 * Construtores reutilizáveis de chips, abas, grades de duas colunas e SeekBars do painel da Bolha Flutuante.
 */
internal object BubblePanelViews {

    fun dp(context: Context, value: Int): Int =
        (value * context.resources.displayMetrics.density).roundToInt()

    fun applyTabSelection(
        tab: BubblePanelTab,
        effectsTab: TextView,
        moreTab: TextView,
        effectsSection: View,
        moreSection: View,
        selectedDesc: String? = null,
    ) {
        val showEffects = tab == BubblePanelTab.EFFECTS
        effectsTab.isSelected = showEffects
        moreTab.isSelected = !showEffects
        val activeColor = ContextCompat.getColor(effectsTab.context, R.color.studio_text)
        val mutedColor = ContextCompat.getColor(effectsTab.context, R.color.studio_muted)
        effectsTab.setTextColor(if (showEffects) activeColor else mutedColor)
        moreTab.setTextColor(if (!showEffects) activeColor else mutedColor)
        ViewCompat.setStateDescription(effectsTab, if (showEffects) selectedDesc else null)
        ViewCompat.setStateDescription(moreTab, if (!showEffects) selectedDesc else null)
        effectsSection.visibility = if (showEffects) View.VISIBLE else View.GONE
        moreSection.visibility = if (!showEffects) View.VISIBLE else View.GONE
    }

    fun createChipView(
        context: Context,
        label: String,
        tag: Any? = null,
        horizontalPaddingDp: Int = 8,
        textSizeSp: Float = 12.5f,
        maxLines: Int = 2,
        @ColorRes textColorRes: Int = R.color.studio_text,
        bold: Boolean = false,
        contentDescription: String? = null,
        onClick: () -> Unit,
    ): TextView =
        TextView(context).apply {
            if (tag != null) this.tag = tag
            text = label
            gravity = Gravity.CENTER
            minHeight = dp(context, 44)
            val padPx = dp(context, horizontalPaddingDp)
            val vPadPx = dp(context, 4)
            setPadding(padPx, vPadPx, padPx, vPadPx)
            textSize = textSizeSp
            this.maxLines = maxLines
            ellipsize = TextUtils.TruncateAt.END
            if (bold) {
                setTypeface(typeface, android.graphics.Typeface.BOLD)
            }
            setTextColor(ContextCompat.getColor(context, textColorRes))
            background = ContextCompat.getDrawable(context, R.drawable.bg_bubble_chip)
            if (contentDescription != null) {
                this.contentDescription = contentDescription
            }
            isClickable = true
            isFocusable = true
            setOnClickListener { onClick() }
        }

    fun populateTwoColumnGrid(
        context: Context,
        grid: LinearLayout,
        chips: List<BubbleChip>,
        createView: (BubbleChip) -> TextView,
    ) {
        chips.chunked(2).forEachIndexed { rowIndex, rowChips ->
            val row = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                ).apply { if (rowIndex > 0) topMargin = dp(context, 8) }
            }
            rowChips.forEachIndexed { colIndex, chip ->
                row.addView(
                    createView(chip),
                    LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                        if (colIndex > 0) marginStart = dp(context, 8)
                    },
                )
            }
            if (rowChips.size == 1) {
                row.addView(View(context), LinearLayout.LayoutParams(0, 0, 1f))
            }
            grid.addView(row)
        }
    }

    fun createSeekBarListener(
        onUserChange: (Int) -> Unit,
        onRelease: () -> Unit,
    ): SeekBar.OnSeekBarChangeListener = object : SeekBar.OnSeekBarChangeListener {
        override fun onProgressChanged(seekBar: SeekBar, progress: Int, fromUser: Boolean) {
            if (fromUser) onUserChange(progress)
        }

        override fun onStartTrackingTouch(seekBar: SeekBar) = Unit

        override fun onStopTrackingTouch(seekBar: SeekBar) {
            onRelease()
        }
    }
}
