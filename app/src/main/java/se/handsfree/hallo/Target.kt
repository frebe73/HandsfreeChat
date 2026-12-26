package se.handsfree.hallo

import android.content.Context
import android.content.Intent
import android.content.pm.LauncherApps
import android.net.Uri
import android.os.Process
import android.util.Log

/** Appen du pratar med. Signal använder Whisper, de andra sitt eget röstläge. */
enum class Target(private val packageName: String, @JvmField val label: String) {
    SIGNAL(HalloActivity.SIGNAL_PACKAGE, "Signal"),
    CHATGPT("com.openai.chatgpt", "ChatGPT") {
        override fun openVoice(c: Context) = attempt {
            c.startActivity(view("https://chatgpt.com/voice"))
        }
    },
    CLAUDE("com.anthropic.claude", "Claude") {
        /** Röstläget har ingen länk, bara appens egen genväg. Den får bara den digitala assistenten starta. */
        override fun openVoice(c: Context) = attempt {
            c.getSystemService(LauncherApps::class.java)
                .startShortcut("com.anthropic.claude", "quick_action_voice", null, null, Process.myUserHandle())
        }
    };

    /** Öppnar appens röstläge. Returnerar false om det inte gick. */
    open fun openVoice(c: Context): Boolean = false

    protected fun view(link: String): Intent = Intent(Intent.ACTION_VIEW, Uri.parse(link))
        .setPackage(packageName).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    protected fun attempt(open: () -> Unit): Boolean = try {
        open()
        true
    } catch (e: RuntimeException) { // appen eller genvägen saknas, eller så är HandsfreeChat inte assistent
        Log.w("Target", "Kunde inte öppna röstläget i $label", e)
        false
    }

    companion object {
        private const val KEY = "target"
        private fun prefs(c: Context) = c.getSharedPreferences("target", Context.MODE_PRIVATE)

        @JvmStatic
        fun current(c: Context): Target =
            prefs(c).getString(KEY, null).let { name -> entries.find { it.name == name } } ?: SIGNAL

        @JvmStatic
        fun select(c: Context, target: Target) = prefs(c).edit().putString(KEY, target.name).apply()
    }
}
