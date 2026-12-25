package se.handsfree.hallo

import android.content.Context
import android.text.format.DateUtils
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.LinearLayout
import android.widget.TextView
import java.text.DateFormat

/** Visar historiken som pratbubblor, med dina egna till höger. */
class HistoryAdapter(private val context: Context) : BaseAdapter() {
    private var messages = emptyList<History.Message>()

    fun show(newMessages: List<History.Message>) {
        if (newMessages == messages) return
        messages = newMessages
        notifyDataSetChanged()
    }

    override fun getCount() = messages.size
    override fun getItem(position: Int) = messages[position]
    override fun getItemId(position: Int) = position.toLong()
    override fun isEnabled(position: Int) = false

    override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
        val view = convertView ?: LayoutInflater.from(context).inflate(R.layout.item_message, parent, false)
        val m = messages[position]
        val own = m.sender == null
        (view as LinearLayout).gravity = if (own) android.view.Gravity.END else android.view.Gravity.START
        view.findViewById<View>(R.id.bubble).backgroundTintList =
            context.getColorStateList(if (own) R.color.bubble_own else R.color.card)
        view.findViewById<TextView>(R.id.sender).apply {
            text = m.sender
            visibility = if (own) View.GONE else View.VISIBLE
        }
        view.findViewById<TextView>(R.id.text).text = m.text
        view.findViewById<TextView>(R.id.time).text = DateUtils.formatSameDayTime(
            m.time, System.currentTimeMillis(), DateFormat.SHORT, DateFormat.SHORT,
        )
        return view
    }
}
