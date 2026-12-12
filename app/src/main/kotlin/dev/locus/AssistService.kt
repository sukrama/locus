package dev.locus

import android.content.Intent
import android.os.Bundle
import android.service.voice.VoiceInteractionService
import android.service.voice.VoiceInteractionSession
import android.service.voice.VoiceInteractionSessionService
import android.speech.RecognitionService
import android.speech.SpeechRecognizer

/**
 * The default digital assistant (docs/design/android-bridge.md). The ACTION_ASSIST alias alone
 * qualifies in AOSP, but retail OEM settings (ColorOS among them) only list apps with a
 * VoiceInteractionService, so Locus never appeared under Default apps → Digital assistant app.
 * This service is only the marker that makes Locus selectable: its session opens home's ask bar
 * and ends, reading nothing from the assist invocation.
 */
class AssistVoiceInteractionService : VoiceInteractionService()

class AssistSessionService : VoiceInteractionSessionService() {
    override fun onNewSession(args: Bundle?): VoiceInteractionSession = AssistSession(this)
}

private class AssistSession(context: android.content.Context) : VoiceInteractionSession(context) {
    override fun onShow(args: Bundle?, showFlags: Int) {
        super.onShow(args, showFlags)
        context.startActivity(
            Intent(context, MainActivity::class.java)
                .setAction(Intent.ACTION_ASSIST)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
        finish()
    }
}

/** Required by the voice-interaction contract; Locus does its own speech input in the app. */
class AssistRecognitionService : RecognitionService() {
    override fun onStartListening(recognizerIntent: Intent?, listener: Callback?) {
        listener?.error(SpeechRecognizer.ERROR_CLIENT)
    }

    override fun onCancel(listener: Callback?) = Unit

    override fun onStopListening(listener: Callback?) = Unit
}
