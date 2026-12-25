package se.handsfree.hallo

import android.app.Notification
import android.app.Person
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.util.Log
import java.util.Locale

/**
 * Läser upp nya Signal-meddelanden i hörlurarna. Texten hämtas ur Signals notiser, så det som
 * notisen döljer kan inte läsas upp. Inget läses upp utan hörlurar.
 */
class MessageReader : NotificationListenerService() {

    companion object {
        private const val TAG = "MessageReader"
        private const val PREFS = "reader"
        private const val KEY_ENABLED = "enabled"
        private const val KEY_GROUP_ONLY = "group_only"
        private val HEADPHONES = setOf(
            AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, AudioDeviceInfo.TYPE_BLUETOOTH_SCO, AudioDeviceInfo.TYPE_BLE_HEADSET,
            AudioDeviceInfo.TYPE_WIRED_HEADSET, AudioDeviceInfo.TYPE_WIRED_HEADPHONES, AudioDeviceInfo.TYPE_USB_HEADSET,
            AudioDeviceInfo.TYPE_HEARING_AID,
        )

        private fun prefs(c: Context) = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        @JvmStatic fun isEnabled(c: Context) = prefs(c).getBoolean(KEY_ENABLED, true)
        @JvmStatic fun setEnabled(c: Context, on: Boolean) = prefs(c).edit().putBoolean(KEY_ENABLED, on).apply()
        @JvmStatic fun isGroupOnly(c: Context) = prefs(c).getBoolean(KEY_GROUP_ONLY, false)
        @JvmStatic fun setGroupOnly(c: Context, on: Boolean) = prefs(c).edit().putBoolean(KEY_GROUP_ONLY, on).apply()
    }

    private val main = Handler(Looper.getMainLooper())
    private val audio by lazy { getSystemService(AudioManager::class.java) }
    private val attributes = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_ASSISTANT)
        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
        .build()
    private val focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
        .setAudioAttributes(attributes).build()

    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private val queue = ArrayDeque<String>()
    private var speaking = false
    /** Senast hanterade meddelandets tid per notis; Signal skickar om hela listan vid varje nytt meddelande. */
    private val lastSeen = HashMap<String, Long>()

    override fun onListenerConnected() {
        // Det som redan ligger i notislistan är gammalt och ska inte läsas upp.
        runCatching { activeNotifications?.forEach { newMessages(it) } }
        Dictation.get(this).onIdle = { speakNext() }
        if (tts == null) {
            tts = TextToSpeech(this) { status ->
                val engine = tts
                if (status != TextToSpeech.SUCCESS || engine == null) {
                    Log.w(TAG, "Talsyntesen startade inte: $status")
                    return@TextToSpeech
                }
                val lang = engine.setLanguage(Locale.forLanguageTag("sv-SE"))
                if (lang < TextToSpeech.LANG_AVAILABLE) Log.w(TAG, "Svensk röst saknas: $lang")
                engine.setAudioAttributes(attributes)
                engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(id: String?) {}
                    override fun onDone(id: String?) { main.post { spoken() } }
                    @Deprecated("Krävs av basklassen")
                    override fun onError(id: String?) { main.post { spoken() } }
                    override fun onError(id: String?, code: Int) {
                        Log.w(TAG, "Uppläsningen misslyckades: $code")
                        main.post { spoken() }
                    }
                })
                ttsReady = true
                speakNext()
            }
        }
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        val messages = newMessages(sbn) // räkna dem som sedda även när uppläsningen är avstängd
        if (messages.isEmpty() || !isEnabled(this) || !hasHeadphones()) return
        queue += messages
        speakNext()
    }

    /** Meddelanden som inte setts tidigare, formulerade för uppläsning. */
    private fun newMessages(sbn: StatusBarNotification): List<String> {
        if (sbn.packageName != HalloActivity.SIGNAL_PACKAGE) return emptyList()
        val n = sbn.notification
        if (n.flags and Notification.FLAG_GROUP_SUMMARY != 0) return emptyList()
        val extras = n.extras
        @Suppress("DEPRECATION")
        val bundles = extras.getParcelableArray(Notification.EXTRA_MESSAGES)?.filterIsInstance<Bundle>() ?: return emptyList()

        val since = lastSeen[sbn.key] ?: 0L
        val fresh = bundles.filter { it.getLong("time") > since }
        lastSeen[sbn.key] = maxOf(since, bundles.maxOfOrNull { it.getLong("time") } ?: 0L)

        val group = extras.getCharSequence(Notification.EXTRA_CONVERSATION_TITLE)?.toString()?.takeIf { it.isNotBlank() }
        val id = n.shortcutId
        if (group != null && id != null) SignalGroup.remember(this, SignalGroup(id, group))
        if (id != null) History.get(this).add(id, bundles.mapNotNull(::parse))
        if (isGroupOnly(this)) {
            val chosen = SignalGroup.current(this)
            if (if (id != null) id != chosen?.id else group != chosen?.name) return emptyList()
        }
        return fresh.mapNotNull(::parse).map { if (group != null) "${it.sender} i $group: ${it.text}" else "${it.sender}: ${it.text}" }
    }

    private fun parse(m: Bundle): History.Message? {
        @Suppress("DEPRECATION")
        val sender = (m.getParcelable<Person>("sender_person")?.name ?: m.getCharSequence("sender"))
            ?.toString()?.takeIf { it.isNotBlank() } ?: return null // utan avsändare = ditt eget svar
        val text = m.getCharSequence("text")?.toString()?.trim().orEmpty()
        return if (text.isEmpty()) null else History.Message(sender, text, m.getLong("time"))
    }

    private fun hasHeadphones() =
        audio.getDevices(AudioManager.GET_DEVICES_OUTPUTS).any { it.type in HEADPHONES }

    private fun speakNext() {
        // Vänta medan du pratar; Dictation.onIdle fortsätter kön.
        if (!ttsReady || speaking || Dictation.get(this).isRecording) return
        if (!hasHeadphones()) queue.clear()
        val text = queue.removeFirstOrNull() ?: return
        speaking = true
        audio.requestAudioFocus(focus)
        val max = TextToSpeech.getMaxSpeechInputLength()
        if (tts?.speak(text.take(max), TextToSpeech.QUEUE_ADD, null, "signal") != TextToSpeech.SUCCESS) spoken()
    }

    private fun spoken() {
        speaking = false
        audio.abandonAudioFocusRequest(focus)
        speakNext()
    }

    override fun onDestroy() {
        Dictation.get(this).onIdle = null
        audio.abandonAudioFocusRequest(focus)
        tts?.shutdown()
        tts = null
        super.onDestroy()
    }
}
