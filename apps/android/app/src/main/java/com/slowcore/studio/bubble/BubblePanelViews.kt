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
import com.slowcore.studio.R
import kotlin.math.roundToInt

/**
 * Construtores reutilizáveis de chips, grades de duas colunas e SeekBars do painel da Bolha Flutuante.
 */
internal object BubblePanelViews {

    fun dp(context: Context, value: Int): Int =
        (value * context.resources.displayMetrics.density).roundToInt()

    fun createChipView(
        context: Context,
        label: String,
        tag: Any? = null,
        horizontalPaddingDp: Int = 6,
        textSizeSp: Float = 13f,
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
            minHeight = dp(context, 48)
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
