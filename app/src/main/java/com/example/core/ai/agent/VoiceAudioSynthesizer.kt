package com.example.core.ai.agent

import java.io.File

data class SynthesizedVoiceTrack(
  val audioFile: File,
  val relativePath: String,
  val durationMs: Long,
  val sampleRateHz: Int,
  val byteSize: Long,
)

/**
 * Contrato puro en el núcleo para síntesis de voz de la pista de locución del proyecto.
 * La implementación concreta vive aislada en `com.example.voice.tts`, de modo que puede
 * intercambiarse o eliminarse sin afectar al núcleo editorial ni a las pruebas JVM.
 */
interface VoiceAudioSynthesizer {
  val synthesizerId: String
    get() = "voice_synthesizer"

  val supportedLanguageTags: Set<String>
    get() = setOf("es-ES", "en-US", "pt-BR", "fr-FR")

  suspend fun synthesizeToWav(
    plan: VoiceNarrationPlan,
    outputFile: File,
    relativePath: String,
  ): Result<SynthesizedVoiceTrack>
}
