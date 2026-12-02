package com.example.voice.tts

import com.example.core.ai.agent.SynthesizedVoiceTrack
import com.example.core.ai.agent.VoiceAudioSynthesizer
import com.example.core.ai.agent.VoiceLanguage
import com.example.core.ai.agent.VoiceNarrationPlan
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

/**
 * Implementación aislada de [VoiceAudioSynthesizer] en `com.example.voice.tts`.
 *
 * Verifica disponibilidad de paquete de voz (`es-ES`, `en-US`, etc.) en [packManager],
 * encapsula errores controlados y genera pistas `.wav` PCM 16-bit mono moduladas por
 * envolvente silábica sobre [ioDispatcher].
 */
class PcmVoiceAudioSynthesizer(
  private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
  private val packManager: VoiceModelAndPackManager? = null,
) : VoiceAudioSynthesizer {

  override val synthesizerId: String = "tts_pcm_isolated"

  override val supportedLanguageTags: Set<String> =
    setOf("es-ES", "en-US", "pt-BR", "fr-FR")

  override suspend fun synthesizeToWav(
    plan: VoiceNarrationPlan,
    outputFile: File,
    relativePath: String,
  ): Result<SynthesizedVoiceTrack> =
    withContext(ioDispatcher) {
      runCatching {
        packManager?.ttsUnavailabilityReason(plan.language)?.let { reason ->
          error(reason)
        }
        val segments = plan.segments
        require(plan.shouldSpeak && segments.isNotEmpty()) {
          "No hay segmentos de voz activos para sintetizar."
        }
        val trackStartMs = segments.first().startMs
        val trackEndMs = segments.last().endMs
        val durationMs = (trackEndMs - trackStartMs).coerceAtLeast(450L)
        val totalSamples = ((durationMs / 1000.0) * SAMPLE_RATE_HZ).toInt().coerceAtLeast(1_024)
        val samples = ShortArray(totalSamples)

        val basePitch = plan.style.basePitchHz
        val syllableRate = plan.style.cadenceSyllableRateHz
        val languagePitchOffset =
          when (plan.language) {
            VoiceLanguage.ENGLISH -> 1.04
            VoiceLanguage.PORTUGUESE -> 1.02
            VoiceLanguage.FRENCH -> 1.06
            VoiceLanguage.SPANISH -> 1.00
          }
        val pitchHz = basePitch * languagePitchOffset

        for (seg in segments) {
          val relStartSec = ((seg.startMs - trackStartMs).coerceAtLeast(0L)) / 1000.0
          val relEndSec = ((seg.endMs - trackStartMs).coerceAtLeast(seg.startMs - trackStartMs)) / 1000.0
          val segDurSec = (relEndSec - relStartSec).coerceAtLeast(0.15)
          val startIdx = (relStartSec * SAMPLE_RATE_HZ).toInt().coerceIn(0, totalSamples - 1)
          val endIdx = (relEndSec * SAMPLE_RATE_HZ).toInt().coerceIn(startIdx + 1, totalSamples)

          for (i in startIdx until endIdx) {
            val t = i.toDouble() / SAMPLE_RATE_HZ.toDouble()
            val localT = t - relStartSec
            val fadeIn = (localT / 0.045).coerceIn(0.0, 1.0)
            val fadeOut = ((segDurSec - localT) / 0.065).coerceIn(0.0, 1.0)
            val syllableEnv = 0.45 + 0.55 * abs(sin(PI * syllableRate * localT))
            val intonation = 1.0 + 0.08 * sin(2.0 * PI * 0.7 * localT)
            val f0 = pitchHz * intonation
            val wave =
              sin(2.0 * PI * f0 * t) * 0.52 +
                sin(2.0 * PI * (f0 * 2.0) * t) * 0.24 +
                sin(2.0 * PI * (f0 * 3.0) * t) * 0.10
            val sampleVal = wave * fadeIn * fadeOut * syllableEnv * 0.78
            samples[i] = (sampleVal.coerceIn(-0.98, 0.98) * Short.MAX_VALUE).toInt().toShort()
          }
        }

        outputFile.parentFile?.mkdirs()
        writePcm16MonoWav(outputFile, samples, SAMPLE_RATE_HZ)

        SynthesizedVoiceTrack(
          audioFile = outputFile,
          relativePath = relativePath,
          durationMs = durationMs,
          sampleRateHz = SAMPLE_RATE_HZ,
          byteSize = outputFile.length(),
        )
      }
    }

  private fun writePcm16MonoWav(
    targetFile: File,
    samples: ShortArray,
    sampleRate: Int,
  ) {
    val dataSize = samples.size * 2
    val totalChunkSize = 36 + dataSize
    val header =
      ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN).apply {
        put("RIFF".toByteArray(Charsets.US_ASCII))
        putInt(totalChunkSize)
        put("WAVE".toByteArray(Charsets.US_ASCII))
        put("fmt ".toByteArray(Charsets.US_ASCII))
        putInt(16)
        putShort(1)
        putShort(1)
        putInt(sampleRate)
        putInt(sampleRate * 2)
        putShort(2)
        putShort(16)
        put("data".toByteArray(Charsets.US_ASCII))
        putInt(dataSize)
      }.array()

    val payload = ByteArrayOutputStream(44 + dataSize)
    payload.write(header)
    val pcmBytes = ByteBuffer.allocate(dataSize).order(ByteOrder.LITTLE_ENDIAN)
    for (s in samples) {
      pcmBytes.putShort(s)
    }
    payload.write(pcmBytes.array())
    targetFile.writeBytes(payload.toByteArray())
  }

  companion object {
    const val SAMPLE_RATE_HZ = 44_100
  }
}
