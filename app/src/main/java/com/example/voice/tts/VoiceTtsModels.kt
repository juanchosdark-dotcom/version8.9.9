package com.example.voice.tts

import com.example.core.ai.agent.VoiceLanguage

/**
 * Estado operativo interno del adaptador de voz / TTS encapsulado en `com.example.voice.tts`.
 */
enum class TtsEngineMode(val description: String) {
  READY_ON_DEVICE("Motor TTS y síntesis PCM listos en dispositivo"),
  MISSING_VOICE_PACK("Falta paquete de voz local para el idioma elegido"),
  DISABLED("Motor TTS deshabilitado por el usuario o sistema"),
  ERROR("Error controlado al inicializar o sintetizar TTS"),
}

/**
 * Metadatos de paquete de voz TTS por idioma/locale (`es-ES`, `en-US`, etc.).
 */
data class TtsVoicePackRecord(
  val language: VoiceLanguage,
  val languageTag: String,
  val isDownloaded: Boolean,
  val engineSupported: Boolean,
  val modelFileName: String,
  val statusMessage: String,
)
