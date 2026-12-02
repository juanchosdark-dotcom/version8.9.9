package com.example.ai.local

import com.example.core.ai.agent.EngineAvailabilityState
import com.example.core.ai.agent.LocalAiCapabilitySnapshot
import com.example.core.ai.agent.LocalAiCapabilityStatus
import com.example.core.ai.agent.VoiceLanguage
import com.example.core.ai.agent.VoicePackCapability
import com.example.core.ai.agent.VoicePackStatusProvider
import com.example.core.ai.api.LocalAiSettings
import com.example.core.ai.api.ResourceGuard
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Implementación aislada en `com.example.ai.local` que expone hacia el núcleo y la UI
 * el contrato observable [LocalAiCapabilityStatus], combinando el estado de modelo local
 * ([ResourceGuard] + [LocalAiSettings]) y el estado de voces TTS ([VoicePackStatusProvider]).
 */
class LocalAiCapabilityManager(
  private val resourceGuard: ResourceGuard? = null,
  private val voicePackProvider: VoicePackStatusProvider? = null,
  initialSettings: LocalAiSettings = LocalAiSettings(enabled = true),
) : LocalAiCapabilityStatus {

  @Volatile private var currentSettings: LocalAiSettings = initialSettings
  @Volatile private var forcedLocalAiError: String? = null

  private val _capabilityState = MutableStateFlow(buildSnapshot())
  override val capabilityState: StateFlow<LocalAiCapabilitySnapshot> = _capabilityState.asStateFlow()

  fun updateSettings(settings: LocalAiSettings): LocalAiCapabilitySnapshot {
    currentSettings = settings
    return refreshCapabilities()
  }

  override fun onLocalAiSettingsChanged(settings: LocalAiSettings) {
    updateSettings(settings)
  }

  fun setSimulatedLocalAiError(message: String?) {
    forcedLocalAiError = message?.takeIf { it.isNotBlank() }
    refreshCapabilities()
  }

  override fun currentSnapshot(): LocalAiCapabilitySnapshot = _capabilityState.value

  override fun refreshCapabilities(): LocalAiCapabilitySnapshot {
    val next = buildSnapshot()
    _capabilityState.value = next
    return next
  }

  override fun isLocalAiActive(): Boolean =
    _capabilityState.value.localAiState == EngineAvailabilityState.ACTIVE

  override fun isTtsAvailable(language: VoiceLanguage): Boolean =
    _capabilityState.value.isVoiceAvailable(language)

  override fun unavailabilityReason(language: VoiceLanguage): String? {
    val providerReason = voicePackProvider?.ttsUnavailabilityReason(language)
    if (providerReason != null) return providerReason
    if (voicePackProvider == null) {
      return "Motor TTS no adjunto (${language.code}); el editor mantiene cortes, subtítulos y RenderPlan."
    }
    return null
  }

  override suspend fun ensureVoiceDownloaded(language: VoiceLanguage): Result<VoicePackCapability> {
    val provider =
      voicePackProvider
        ?: return Result.failure(
          IllegalStateException("No hay gestor de voces TTS conectado para ${language.displayName}."),
        )
    val result = provider.ensureVoiceDownloaded(language)
    refreshCapabilities()
    return result
  }

  private fun buildSnapshot(): LocalAiCapabilitySnapshot {
    val guardSnap = resourceGuard?.refreshNow(currentSettings)
    val forcedErr = forcedLocalAiError
    val (localState, localReason) =
      when {
        forcedErr != null -> EngineAvailabilityState.ERROR to forcedErr
        !currentSettings.enabled ->
          EngineAvailabilityState.DISABLED to "IA Local desactivada (el núcleo sigue con fallback determinista)."
        guardSnap != null && !guardSnap.canRunInference ->
          EngineAvailabilityState.ERROR to (guardSnap.blockReason ?: "IA Local bloqueada por recursos del dispositivo.")
        else -> EngineAvailabilityState.ACTIVE to "Motor local listo (${currentSettings.profile.label})"
      }

    val voicePacks = voicePackProvider?.currentVoicePacks().orEmpty()
    val ttsState = voicePackProvider?.ttsEngineState() ?: EngineAvailabilityState.DISABLED
    val ttsReason =
      when (ttsState) {
        EngineAvailabilityState.ACTIVE -> null
        EngineAvailabilityState.VOICE_NOT_DOWNLOADED ->
          "Sin voz descargada en español o inglés (verifica los paquetes es-ES / en-US)."
        EngineAvailabilityState.DISABLED ->
          "Motor TTS deshabilitado o sin módulo de voz conectado."
        EngineAvailabilityState.ERROR ->
          voicePackProvider?.ttsUnavailabilityReason(VoiceLanguage.SPANISH)
            ?: voicePackProvider?.ttsUnavailabilityReason(VoiceLanguage.ENGLISH)
            ?: "Error controlado en el motor TTS."
      }

    return LocalAiCapabilitySnapshot(
      localAiState = localState,
      ttsState = ttsState,
      localAiReason = localReason,
      ttsReason = ttsReason,
      voicePacks = voicePacks,
      activeModelLabel =
        if (localState == EngineAvailabilityState.ACTIVE) {
          currentSettings.profile.label
        } else {
          "Fallback determinista del núcleo"
        },
    )
  }
}
