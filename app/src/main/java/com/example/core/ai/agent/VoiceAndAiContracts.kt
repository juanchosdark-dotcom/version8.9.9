package com.example.core.ai.agent

import com.example.core.model.TimelineState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Estado operativo desacoplado de la IA local o del motor TTS.
 */
enum class EngineAvailabilityState(val label: String) {
  ACTIVE("Activo"),
  VOICE_NOT_DOWNLOADED("Sin voz descargada"),
  DISABLED("Deshabilitado"),
  ERROR("Error controlado"),
}

/**
 * Estado de disponibilidad de un paquete/voz TTS por idioma (`es-ES`, `en-US`, etc.).
 */
data class VoicePackCapability(
  val language: VoiceLanguage,
  val languageTag: String,
  val isDownloaded: Boolean,
  val isAvailable: Boolean,
  val statusMessage: String,
)

/**
 * Instantánea observable de capacidades de IA Local y TTS consumida por el núcleo y la UI
 * sin conocer ninguna clase concreta de `ai.local` ni `voice.tts`.
 */
data class LocalAiCapabilitySnapshot(
  val localAiState: EngineAvailabilityState = EngineAvailabilityState.DISABLED,
  val ttsState: EngineAvailabilityState = EngineAvailabilityState.DISABLED,
  val localAiReason: String? = "Módulo de IA local deshabilitado o no instalado",
  val ttsReason: String? = "Motor TTS deshabilitado o no instalado",
  val voicePacks: Map<VoiceLanguage, VoicePackCapability> = emptyMap(),
  val activeModelLabel: String = "Núcleo determinista",
) {
  fun packFor(language: VoiceLanguage): VoicePackCapability? = voicePacks[language]

  fun isVoiceAvailable(language: VoiceLanguage): Boolean =
    ttsState == EngineAvailabilityState.ACTIVE && voicePacks[language]?.isAvailable == true
}

/**
 * Contrato puro en el núcleo para consultar y refrescar el estado de la IA local y del TTS.
 */
interface LocalAiCapabilityStatus {
  val capabilityState: StateFlow<LocalAiCapabilitySnapshot>

  fun currentSnapshot(): LocalAiCapabilitySnapshot

  fun refreshCapabilities(): LocalAiCapabilitySnapshot

  fun isLocalAiActive(): Boolean

  fun isTtsAvailable(language: VoiceLanguage): Boolean

  fun unavailabilityReason(language: VoiceLanguage): String?

  suspend fun ensureVoiceDownloaded(language: VoiceLanguage): Result<VoicePackCapability>

  fun onLocalAiSettingsChanged(settings: com.example.core.ai.api.LocalAiSettings) {
    refreshCapabilities()
  }
}

/**
 * Contrato de alto nivel en el núcleo para consultar/gestionar packs de voz sin acoplar a `voice.tts`.
 */
interface VoicePackStatusProvider {
  fun currentVoicePacks(): Map<VoiceLanguage, VoicePackCapability>

  fun ttsEngineState(): EngineAvailabilityState

  fun ttsUnavailabilityReason(language: VoiceLanguage): String?

  fun isVoiceReady(language: VoiceLanguage): Boolean

  suspend fun ensureVoiceDownloaded(language: VoiceLanguage): Result<VoicePackCapability>
}

/**
 * Contrato limpio en el núcleo para generar guiones de locución ajustados al presupuesto de palabras
 * del clip activo y plataforma aislada ([PlatformTarget]).
 */
interface VoiceScriptGenerator {
  val generatorId: String

  fun generateScript(
    target: PlatformTarget,
    profile: PlatformEditProfile,
    contextSnapshot: ClipContextSnapshot,
    timeline: TimelineState,
    voiceConfig: PlatformVoiceConfig,
    winningPattern: PlatformWinningPattern? = null,
    projectName: String = "FrameLine",
  ): VoiceNarrationPlan
}

/**
 * Implementación base mínima en el núcleo cuando el módulo de IA local y/o TTS se eliminan o
 * desactivan por completo: el flujo de edición continúa de forma determinista y auditable.
 */
class CoreFallbackLocalAiCapabilityStatus : LocalAiCapabilityStatus {
  private val _state =
    MutableStateFlow(
      LocalAiCapabilitySnapshot(
        localAiState = EngineAvailabilityState.DISABLED,
        ttsState = EngineAvailabilityState.DISABLED,
        localAiReason = "IA local no adjunta (modo núcleo determinista).",
        ttsReason = "Síntesis TTS no disponible en modo núcleo sin módulo de voz.",
        voicePacks = emptyMap(),
        activeModelLabel = "Fallback determinista del núcleo",
      ),
    )

  override val capabilityState: StateFlow<LocalAiCapabilitySnapshot> = _state.asStateFlow()

  override fun currentSnapshot(): LocalAiCapabilitySnapshot = _state.value

  override fun refreshCapabilities(): LocalAiCapabilitySnapshot = _state.value

  override fun isLocalAiActive(): Boolean = false

  override fun isTtsAvailable(language: VoiceLanguage): Boolean = false

  override fun unavailabilityReason(language: VoiceLanguage): String =
    "Motor TTS no adjunto o deshabilitado (${language.code}); el editor conserva cortes, subtítulos y RenderPlan."

  override suspend fun ensureVoiceDownloaded(language: VoiceLanguage): Result<VoicePackCapability> =
    Result.failure(
      IllegalStateException("Módulo TTS no adjunto: no es posible descargar voces para ${language.displayName}."),
    )
}
