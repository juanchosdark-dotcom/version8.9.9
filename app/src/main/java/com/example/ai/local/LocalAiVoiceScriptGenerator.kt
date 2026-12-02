package com.example.ai.local

import com.example.core.ai.agent.ClipContextSnapshot
import com.example.core.ai.agent.DeterministicFallbackVoiceScriptGenerator
import com.example.core.ai.agent.LocalAiCapabilityStatus
import com.example.core.ai.agent.PlatformEditProfile
import com.example.core.ai.agent.PlatformTarget
import com.example.core.ai.agent.PlatformVoiceConfig
import com.example.core.ai.agent.PlatformWinningPattern
import com.example.core.ai.agent.VoiceNarrationPlan
import com.example.core.ai.agent.VoiceScriptGenerator
import com.example.core.model.TimelineState

/**
 * Generador de guion del módulo aislado `com.example.ai.local` que enriquece la planificación
 * cuando la IA local está activa y delega al fallback determinista del núcleo cuando está
 * pausada o desactivada.
 */
class LocalAiVoiceScriptGenerator(
  private val capabilityStatus: LocalAiCapabilityStatus,
  private val fallbackGenerator: VoiceScriptGenerator = DeterministicFallbackVoiceScriptGenerator(),
) : VoiceScriptGenerator {

  override val generatorId: String = "local_ai_voice_script_generator"

  override fun generateScript(
    target: PlatformTarget,
    profile: PlatformEditProfile,
    contextSnapshot: ClipContextSnapshot,
    timeline: TimelineState,
    voiceConfig: PlatformVoiceConfig,
    winningPattern: PlatformWinningPattern?,
    projectName: String,
  ): VoiceNarrationPlan {
    val basePlan =
      fallbackGenerator.generateScript(
        target = target,
        profile = profile,
        contextSnapshot = contextSnapshot,
        timeline = timeline,
        voiceConfig = voiceConfig,
        winningPattern = winningPattern,
        projectName = projectName,
      )
    if (!basePlan.shouldSpeak) return basePlan
    val localNote =
      if (capabilityStatus.isLocalAiActive()) {
        " [IA Local activa]"
      } else {
        " [Fallback determinista del núcleo]"
      }
    return basePlan.copy(
      decisionReason = basePlan.decisionReason + localNote,
    )
  }
}
