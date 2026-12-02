package com.example.voice.tts

import android.content.Context
import com.example.core.ai.agent.EngineAvailabilityState
import com.example.core.ai.agent.VoiceLanguage
import com.example.core.ai.agent.VoicePackCapability
import com.example.core.ai.agent.VoicePackStatusProvider
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

/**
 * Gestor aislado del módulo `com.example.voice.tts` encargado de:
 *  - Verificar disponibilidad de voces (`es-ES`, `en-US`, `pt-BR`, `fr-FR`).
 *  - Encapsular descarga/verificación offline de paquetes de voz sin bloquear el hilo principal.
 *  - Exponer estados controlados (`Activo`, `Sin voz descargada`, `Deshabilitado`, `Error controlado`)
 *    a través de [VoicePackStatusProvider].
 */
class VoiceModelAndPackManager(
  private val voicePacksDir: File? = null,
  private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
  initialDownloadedLanguages: Set<VoiceLanguage> = VoiceLanguage.entries.toSet(),
  initialEnabled: Boolean = true,
  private val context: Context? = null,
) : VoicePackStatusProvider {

  private val downloadedLanguages = initialDownloadedLanguages.toMutableSet()
  @Volatile private var engineEnabled: Boolean = initialEnabled
  @Volatile private var forcedFailureMessage: String? = null

  private val _records = MutableStateFlow(buildRecords())
  val records: StateFlow<Map<VoiceLanguage, TtsVoicePackRecord>> = _records.asStateFlow()

  fun setEngineEnabled(enabled: Boolean) {
    engineEnabled = enabled
    _records.value = buildRecords()
  }

  fun setVoicePackDownloaded(language: VoiceLanguage, downloaded: Boolean) {
    synchronized(downloadedLanguages) {
      if (downloaded) {
        downloadedLanguages += language
      } else {
        downloadedLanguages -= language
      }
    }
    _records.value = buildRecords()
  }

  fun setSimulatedError(message: String?) {
    forcedFailureMessage = message?.takeIf { it.isNotBlank() }
    _records.value = buildRecords()
  }

  override fun ttsEngineState(): EngineAvailabilityState {
    if (forcedFailureMessage != null) return EngineAvailabilityState.ERROR
    if (!engineEnabled) return EngineAvailabilityState.DISABLED
    val packs = currentVoicePacks()
    val hasPrimaryEnOrEs =
      packs[VoiceLanguage.SPANISH]?.isAvailable == true ||
        packs[VoiceLanguage.ENGLISH]?.isAvailable == true
    return if (hasPrimaryEnOrEs) {
      EngineAvailabilityState.ACTIVE
    } else {
      EngineAvailabilityState.VOICE_NOT_DOWNLOADED
    }
  }

  override fun currentVoicePacks(): Map<VoiceLanguage, VoicePackCapability> {
    val recs = buildRecords()
    _records.value = recs
    return recs.mapValues { (lang, rec) ->
      VoicePackCapability(
        language = lang,
        languageTag = rec.languageTag,
        isDownloaded = rec.isDownloaded,
        isAvailable = engineEnabled && forcedFailureMessage == null && rec.isDownloaded && rec.engineSupported,
        statusMessage = rec.statusMessage,
      )
    }
  }

  override fun isVoiceReady(language: VoiceLanguage): Boolean =
    engineEnabled && forcedFailureMessage == null && (currentVoicePacks()[language]?.isAvailable == true)

  override fun ttsUnavailabilityReason(language: VoiceLanguage): String? {
    forcedFailureMessage?.let { return "Error en motor TTS (${languageTagFor(language)}): $it" }
    if (!engineEnabled) {
      return "Motor TTS deshabilitado para síntesis de voz."
    }
    val pack = currentVoicePacks()[language]
    if (pack == null || !pack.isDownloaded) {
      return "Sin voz descargada para ${language.displayName} (${languageTagFor(language)}). Descárgala en Estudio de Voz/TTS."
    }
    if (!pack.isAvailable) {
      return pack.statusMessage
    }
    return null
  }

  override suspend fun ensureVoiceDownloaded(language: VoiceLanguage): Result<VoicePackCapability> =
    withContext(ioDispatcher) {
      runCatching {
        forcedFailureMessage?.let { errMsg ->
          error("Error al verificar paquete ${languageTagFor(language)}: $errMsg")
        }
        val tag = languageTagFor(language)
        voicePacksDir?.let { dir ->
          dir.mkdirs()
          val manifest = File(dir, "voice_pack_${tag.lowercase(Locale.ROOT)}.vpack")
          manifest.writeText("lang=$tag\nready=true\n")
        }
        synchronized(downloadedLanguages) {
          downloadedLanguages += language
        }
        engineEnabled = true
        val refreshed = currentVoicePacks()
        refreshed[language] ?: error("No se pudo registrar paquete de voz $tag")
      }
    }

  private fun buildRecords(): Map<VoiceLanguage, TtsVoicePackRecord> {
    return VoiceLanguage.entries.associateWith { lang ->
      val tag = languageTagFor(lang)
      val filePresent =
        voicePacksDir?.let { dir ->
          File(dir, "voice_pack_${tag.lowercase(Locale.ROOT)}.vpack").exists()
        } == true
      val isDownloaded =
        synchronized(downloadedLanguages) {
          lang in downloadedLanguages || filePresent
        }
      val statusMsg =
        when {
          forcedFailureMessage != null -> "Error TTS: $forcedFailureMessage"
          !engineEnabled -> "Motor TTS deshabilitado ($tag)"
          !isDownloaded -> "Sin voz descargada ($tag)"
          else -> "Voz $tag lista"
        }
      TtsVoicePackRecord(
        language = lang,
        languageTag = tag,
        isDownloaded = isDownloaded,
        engineSupported = true,
        modelFileName = "voice_pack_${tag.lowercase(Locale.ROOT)}.vpack",
        statusMessage = statusMsg,
      )
    }
  }

  companion object {
    fun languageTagFor(language: VoiceLanguage): String =
      when (language) {
        VoiceLanguage.SPANISH -> "es-ES"
        VoiceLanguage.ENGLISH -> "en-US"
        VoiceLanguage.PORTUGUESE -> "pt-BR"
        VoiceLanguage.FRENCH -> "fr-FR"
      }
  }
}
