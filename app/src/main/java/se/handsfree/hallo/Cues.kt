package se.handsfree.hallo

import android.content.Context
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Handler
import android.os.Looper
import android.os.VibrationEffect
import android.os.Vibrator

/** Ljud- och vibrationssignaler, eftersom telefonen ofta ligger i fickan. */
object Cues {
    enum class Cue { START, STOP, CANCEL, SENT, ERROR }

    /**
     * [sco]: spela i headsetets samtalskanal, som används medan mikrofonen är inkopplad.
     * Returnerar ungefär hur länge ljudet hörs, i ms.
     */
    @JvmStatic
    @JvmOverloads
    fun play(context: Context, cue: Cue, sco: Boolean = false): Long {
        val phrase = when (cue) {
            Cue.START -> Voice.Phrase.KOM
            Cue.STOP -> Voice.Phrase.UPPFATTAT
            Cue.SENT -> Voice.Phrase.SKICKAT
            else -> null
        }
        val spoken = phrase?.let { Voice.play(context, it, sco) }
        var length = spoken ?: 0L
        // Pip för övriga signaler, och som reserv om rösten saknas.
        if (spoken == null) runCatching {
            val tg = ToneGenerator(if (sco) AudioManager.STREAM_VOICE_CALL else AudioManager.STREAM_MUSIC, 90)
            val (tone, ms) = when (cue) {
                Cue.START -> ToneGenerator.TONE_PROP_BEEP to 150
                Cue.STOP -> ToneGenerator.TONE_PROP_ACK to 250
                Cue.CANCEL -> ToneGenerator.TONE_PROP_NACK to 300
                Cue.SENT -> ToneGenerator.TONE_PROP_BEEP2 to 250
                Cue.ERROR -> ToneGenerator.TONE_SUP_ERROR to 600
            }
            tg.startTone(tone, ms)
            length = ms.toLong()
            Handler(Looper.getMainLooper()).postDelayed({ tg.release() }, ms + 300L)
        }
        runCatching {
            val pattern = when (cue) {
                Cue.START -> longArrayOf(0, 60)
                Cue.STOP, Cue.SENT -> longArrayOf(0, 40, 80, 40)
                Cue.CANCEL, Cue.ERROR -> longArrayOf(0, 200, 100, 200)
            }
            context.getSystemService(Vibrator::class.java).vibrate(VibrationEffect.createWaveform(pattern, -1))
        }
        return length
    }
}
