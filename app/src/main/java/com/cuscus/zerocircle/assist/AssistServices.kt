package com.cuscus.zerocircle.assist

import android.content.Intent
import android.os.Bundle
import android.service.voice.VoiceInteractionService
import android.service.voice.VoiceInteractionSession
import android.service.voice.VoiceInteractionSessionService
import android.speech.RecognitionService
import android.speech.SpeechRecognizer

/** Lets the user choose ZeroCircle as the default digital assistant. */
class ZeroAssistantService : VoiceInteractionService()

/** Creates the overlay each time the assistant gesture is used. */
class ZeroSessionService : VoiceInteractionSessionService() {
    override fun onNewSession(args: Bundle?): VoiceInteractionSession = ZeroSession(this)
}

/**
 * Android requires every assistant to declare a speech recognizer. ZeroCircle does
 * not listen: this one never touches the microphone and refuses every request.
 */
class SilentRecognitionService : RecognitionService() {
    override fun onStartListening(recognizerIntent: Intent?, listener: Callback?) {
        listener?.error(SpeechRecognizer.ERROR_CLIENT)
    }

    override fun onCancel(listener: Callback?) = Unit

    override fun onStopListening(listener: Callback?) = Unit
}
