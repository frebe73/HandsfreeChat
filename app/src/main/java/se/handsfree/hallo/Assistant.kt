package se.handsfree.hallo

import android.content.Intent
import android.os.Bundle
import android.service.voice.VoiceInteractionService
import android.service.voice.VoiceInteractionSession
import android.service.voice.VoiceInteractionSessionService
import android.speech.RecognitionService
import android.speech.SpeechRecognizer

/**
 * Gör appen till en fullvärdig digital assistent. Bara en sådan får läsa Signals chattlista
 * (se [SignalGroup]). Headsetknappen går inte hit utan direkt till [HalloActivity].
 */
class AssistantService : VoiceInteractionService()

class AssistantSessionService : VoiceInteractionSessionService() {
    override fun onNewSession(args: Bundle?) = object : VoiceInteractionSession(this) {
        override fun onCreate() {
            super.onCreate()
            setUiEnabled(false)
        }

        /** Telefonens egen assistentgest startar samma diktering som headsetknappen. */
        override fun onShow(args: Bundle?, showFlags: Int) {
            super.onShow(args, showFlags)
            context.startActivity(Intent(context, HalloActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            finish()
        }
    }
}

/** Android kräver att en assistent anger en taligenkänningstjänst. Den här erbjuder inget till andra appar. */
class NoRecognitionService : RecognitionService() {
    override fun onStartListening(intent: Intent?, listener: Callback) {
        runCatching { listener.error(SpeechRecognizer.ERROR_CLIENT) }
    }
    override fun onCancel(listener: Callback) {}
    override fun onStopListening(listener: Callback) {}
}
