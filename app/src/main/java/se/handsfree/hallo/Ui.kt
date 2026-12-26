package se.handsfree.hallo

import android.app.Activity
import android.graphics.Typeface
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.WindowInsets
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView

/** Byggstenar som ger inställningssidorna samma utseende. */
class Ui(private val activity: Activity) {
    /** En rad med rubrik och förklaring. */
    class Row(val view: View, val title: TextView, val subtitle: TextView)

    fun dp(value: Int) = (value * activity.resources.displayMetrics.density).toInt()

    /** Skapar sidan med tillbakaknapp och rubrik, och returnerar ytan där korten läggs. */
    fun page(title: Int): LinearLayout {
        val content = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), 0, dp(16), dp(24))
        }
        val header = LinearLayout(activity).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(ImageButton(activity).apply {
                setImageResource(R.drawable.ic_back)
                setBackgroundResource(ripple(android.R.attr.selectableItemBackgroundBorderless))
                contentDescription = activity.getString(R.string.back)
                setOnClickListener { activity.finish() }
            }, LinearLayout.LayoutParams(dp(56), dp(64)))
            addView(text(24f, R.color.text).apply { setText(title); typeface = Typeface.DEFAULT_BOLD })
        }
        activity.setContentView(LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setOnApplyWindowInsetsListener { v, insets ->
                val bars = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
                v.setPadding(bars.left, bars.top, bars.right, bars.bottom)
                insets
            }
            addView(header)
            addView(ScrollView(activity).apply { addView(content) }, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
        })
        return content
    }

    /** Ett kort med rubrik ovanför. */
    fun card(page: LinearLayout, title: Int): LinearLayout {
        page.addView(text(14f, R.color.accent).apply {
            setText(title)
            typeface = Typeface.DEFAULT_BOLD
            setPadding(dp(16), dp(20), dp(16), dp(8))
        })
        return LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundResource(R.drawable.bg_card)
            clipToOutline = true
            setPadding(0, dp(8), 0, dp(8))
            page.addView(this, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        }
    }

    fun row(card: LinearLayout, title: Int, subtitle: Int, onClick: View.OnClickListener): Row {
        val titleView = text(18f, R.color.text).apply { setText(title) }
        val subtitleView = text(14f, R.color.text_muted).apply { if (subtitle != 0) setText(subtitle) else visibility = View.GONE }
        val row = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(12), dp(20), dp(12))
            setBackgroundResource(ripple(android.R.attr.selectableItemBackground))
            setOnClickListener(onClick)
            addView(titleView)
            addView(subtitleView)
        }
        card.addView(row)
        return Row(row, titleView, subtitleView)
    }

    fun toggle(card: LinearLayout, checked: Boolean, onChange: (Boolean) -> Unit) = Switch(activity).apply {
        textSize = 18f
        setTextColor(activity.getColor(R.color.text))
        setPadding(dp(20), dp(12), dp(20), dp(12))
        switchPadding = dp(16)
        isChecked = checked
        setOnCheckedChangeListener { _, on -> onChange(on) }
        card.addView(this, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
    }

    /** Ett val mellan flera alternativ. */
    fun choice(card: LinearLayout, options: List<String>, chosen: Int, onChange: (Int) -> Unit) = RadioGroup(activity).apply {
        options.forEachIndexed { i, option ->
            addView(RadioButton(activity).apply {
                id = i + 1 // RadioGroup kräver id skilt från 0
                text = option
                textSize = 18f
                setTextColor(activity.getColor(R.color.text))
                setPadding(dp(12), dp(12), dp(20), dp(12))
            }, RadioGroup.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { marginStart = dp(14) })
        }
        check(chosen + 1)
        setOnCheckedChangeListener { _, id -> if (id > 0) onChange(id - 1) }
        card.addView(this, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
    }

    fun hint(card: LinearLayout, hint: Int) = card.addView(text(14f, R.color.text_muted).apply {
        setText(hint)
        setPadding(dp(20), dp(4), dp(20), dp(12))
    })

    private fun text(size: Float, color: Int) = TextView(activity).apply {
        textSize = size
        setTextColor(activity.getColor(color))
    }

    private fun ripple(attr: Int) = android.util.TypedValue()
        .also { activity.theme.resolveAttribute(attr, it, true) }.resourceId
}
