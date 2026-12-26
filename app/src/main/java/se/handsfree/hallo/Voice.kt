package se.handsfree.hallo

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.util.Log
import java.io.File
import java.util.Locale

/**
 * Korta radiofraser. De talas in av telefonens talsyntes en gång och sparas som ljudfiler,
 * så att de kan spelas upp utan fördröjning.
 */
object Voice {
    enum class Phrase(val text: String) { KOM("Kom"), UPPFATTAT("Uppfattat"), SKICKAT("Meddelande skickat") }

    private const val TAG = "Voice"
    private val main = Handler(Looper.getMainLooper())
    private var tts: TextToSpeech? = null

    private fun file(context: Context, phrase: Phrase) = File(context.filesDir, "voice/${phrase.name}.wav")

    /** Talar in de fraser som saknas. Anropas på huvudtråden. */
    fun prepare(context: Context) {
        val app = context.applicationContext
        val missing = Phrase.entries.filterNot { file(app, it).exists() }
        if (missing.isEmpty() || tts != null) return
        File(app.filesDir, "voice").mkdirs()
        var left = missing.size
        fun done() = main.post { if (--left == 0) close() }
        tts = TextToSpeech(app) { status ->
            val engine = tts
            if (status != TextToSpeech.SUCCESS || engine == null ||
                engine.setLanguage(Locale.forLanguageTag("sv-SE")) < TextToSpeech.LANG_AVAILABLE
            ) {
                Log.w(TAG, "Svensk talsyntes saknas: $status")
                main.post { close() }
                return@TextToSpeech
            }
            fun temp(id: String?) = File(app.filesDir, "voice/$id.tmp")
            engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(id: String?) {}
                override fun onDone(id: String?) {
                    temp(id).renameTo(file(app, Phrase.valueOf(id!!)))
                    done()
                }
                @Deprecated("Krävs av basklassen")
                override fun onError(id: String?) { done() }
                override fun onError(id: String?, code: Int) {
                    Log.w(TAG, "Kunde inte tala in $id: $code")
                    done()
                }
            })
            for (p in missing) {
                if (engine.synthesizeToFile(p.text, null, temp(p.name), p.name) != TextToSpeech.SUCCESS) done()
            }
        }
    }

    private fun close() {
        tts?.shutdown()
        tts = null
    }

    /** Spelar upp frasen och returnerar längden i ms, eller null om den inte kan spelas upp. */
    fun play(context: Context, phrase: Phrase, sco: Boolean): Long? {
        val file = file(context, phrase)
        if (!file.exists()) return null
        val player = MediaPlayer()
        return try {
            player.setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(if (sco) AudioAttributes.USAGE_VOICE_COMMUNICATION else AudioAttributes.USAGE_ASSISTANT)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build(),
            )
            player.setDataSource(file.path)
            player.prepare()
            val ms = player.duration.toLong()
            player.start()
            main.postDelayed({ player.release() }, ms + 1000)
            ms
        } catch (e: Exception) {
            Log.w(TAG, "Kunde inte spela upp ${phrase.name}", e)
            player.release()
            null
        }
    }
}
