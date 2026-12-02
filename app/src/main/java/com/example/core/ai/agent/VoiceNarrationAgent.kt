package com.example.core.ai.agent

import com.example.core.media.audio.AudioTrackMixer
import com.example.core.model.AudioClipConfig
import com.example.core.model.AudioDuckingConfig
import com.example.core.model.ClipKind
import com.example.core.model.MediaAsset
import com.example.core.model.MediaFingerprint
import com.example.core.model.MediaType
import com.example.core.model.OverlayContentKind
import com.example.core.model.TimelineClip
import com.example.core.model.TimelineState
import com.example.core.model.Track
import com.example.core.model.TrackType
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean

data class VoiceNarrationStageResult(
  val updatedWorkingState: AgentWorkingState,
  val plan: VoiceNarrationPlan,
  val voiceTrackId: String?,
  val addedVoiceClipIds: List<String>,
  val duckedTargetTrackIds: List<String>,
  val autoDuckingApplied: Boolean,
  val skippedByIdempotency: Boolean = false,
  val synthesizedAsset: MediaAsset? = null,
  val failedDueToUnavailableEngine: Boolean = false,
  val unavailableReason: String? = null,
)

/**
 * Coordinador del flujo de Voz dentro del núcleo de FrameLine Studio.
 *
 * Opera exclusivamente a través de los contratos [VoiceScriptGenerator], [VoiceAudioSynthesizer]
 * y [LocalAiCapabilityStatus], garantizando:
 *  1. Cero acoplamiento directo a implementaciones concretas de IA Local o TTS.
 *  2. Respeto de diálogo original previo en modo Auto y preservación de [ManualHookFrameSpec].
 *  3. Generación determinista de guion (fallback) incluso si TTS o IA Local están ausentes.
 *  4. Síntesis y auto-ducking off-Main cuando un sintetizador y voz válida están activos,
 *     o registro controlado en auditoría si el motor TTS no está disponible o falla.
 */
class VoiceNarrationAgent(
  private val workDispatcher: CoroutineDispatcher = Dispatchers.Default,
  private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
  private val scriptGenerator: VoiceScriptGenerator = DeterministicFallbackVoiceScriptGenerator(),
  private val synthesizer: VoiceAudioSynthesizer? = null,
  private val capabilityStatus: LocalAiCapabilityStatus = CoreFallbackLocalAiCapabilityStatus(),
) {
  private val executionMutex = Mutex()
  private val runningFlag = AtomicBoolean(false)
  private val _isRunning = MutableStateFlow(false)
  val isRunning: StateFlow<Boolean> = _isRunning.asStateFlow()

  private val lastPlatformSignatures = mutableMapOf<PlatformTarget, String>()
  private val lastPlatformPlans = mutableMapOf<PlatformTarget, VoiceNarrationPlan>()

  fun clearPlatformIdempotency(target: PlatformTarget) {
    synchronized(lastPlatformSignatures) {
      lastPlatformSignatures.remove(target)
      lastPlatformPlans.remove(target)
    }
  }

  /**
   * Genera una vista previa del guion ajustado al presupuesto real de palabras del clip activo
   * sin mutar el timeline ni requerir TTS activo (usa [scriptGenerator] / fallback determinista).
   */
  fun previewScript(
    target: PlatformTarget,
    profile: PlatformEditProfile,
    contextSnapshot: ClipContextSnapshot,
    timeline: TimelineState,
    voiceConfig: PlatformVoiceConfig,
    winningPattern: PlatformWinningPattern? = null,
    projectName: String = "FrameLine",
  ): VoiceNarrationPlan =
    scriptGenerator.generateScript(
      target = target,
      profile = profile,
      contextSnapshot = contextSnapshot,
      timeline = timeline,
      voiceConfig = voiceConfig.copy(
        enabled = true,
        mode = if (voiceConfig.mode == VoiceNarrationMode.DISABLED) VoiceNarrationMode.AUTO_CONTEXT else voiceConfig.mode,
      ),
      winningPattern = winningPattern,
      projectName = projectName,
    )

  /**
   * Ejecuta planificación y síntesis fuera del hilo principal sobre [workingState] para [target],
   * protegiendo concurrencia con [executionMutex] + [runningFlag] e idempotencia por plataforma.
   */
  suspend fun prepareVoiceStage(
    target: PlatformTarget,
    profile: PlatformEditProfile,
    contextSnapshot: ClipContextSnapshot,
    workingState: AgentWorkingState,
    voiceConfig: PlatformVoiceConfig,
    winningPattern: PlatformWinningPattern? = null,
  ): VoiceNarrationStageResult {
    if (!runningFlag.compareAndSet(false, true)) {
      val busyPlan =
        scriptGenerator.generateScript(
          target = target,
          profile = profile,
          contextSnapshot = contextSnapshot,
          timeline = workingState.timeline,
          voiceConfig = voiceConfig.copy(enabled = false),
          winningPattern = winningPattern,
          projectName = workingState.projectName,
        ).copy(
          decisionReason = "Agente de voz ya en ejecución para otra operación.",
          omissionReason = "Agente de voz ocupado.",
        )
      return VoiceNarrationStageResult(
        updatedWorkingState = workingState,
        plan = busyPlan,
        voiceTrackId = null,
        addedVoiceClipIds = emptyList(),
        duckedTargetTrackIds = emptyList(),
        autoDuckingApplied = false,
      )
    }

    _isRunning.value = true
    return try {
      executionMutex.withLock {
        withContext(workDispatcher) {
          val resolvedStyle = voiceConfig.resolvedStyle(target, profile)
          val voiceTrackId = voiceTrackIdFor(target)
          val signature =
            buildVoiceSignature(
              target = target,
              config = voiceConfig,
              style = resolvedStyle,
              timeline = workingState.timeline,
              manualHook = contextSnapshot.manualHookSpec,
              winningPattern = winningPattern,
              hasSpeech = contextSnapshot.hasSpeech,
            )

          val existingVoiceClips =
            workingState.timeline.clips.filter {
              it.kind == ClipKind.AUDIO && it.trackId == voiceTrackId && it.appliedByAi && it.isEnabled
            }
          val previousSignature = synchronized(lastPlatformSignatures) { lastPlatformSignatures[target] }
          val previousPlan = synchronized(lastPlatformPlans) { lastPlatformPlans[target] }

          if (voiceConfig.enabled &&
            voiceConfig.mode != VoiceNarrationMode.DISABLED &&
            previousSignature == signature &&
            previousPlan != null &&
            previousPlan.shouldSpeak &&
            existingVoiceClips.isNotEmpty()
          ) {
            val currentDuckTargets =
              workingState.timeline.duckingConfig.takeIf { it.enabled && it.triggerTrackId == voiceTrackId }
                ?.allTargetTrackIds()
                .orEmpty()
            return@withContext VoiceNarrationStageResult(
              updatedWorkingState = workingState,
              plan = previousPlan,
              voiceTrackId = voiceTrackId,
              addedVoiceClipIds = existingVoiceClips.map { it.clipId },
              duckedTargetTrackIds = currentDuckTargets,
              autoDuckingApplied = currentDuckTargets.isNotEmpty(),
              skippedByIdempotency = true,
            )
          }

          val plan =
            scriptGenerator.generateScript(
              target = target,
              profile = profile,
              contextSnapshot = contextSnapshot,
              timeline = workingState.timeline,
              voiceConfig = voiceConfig,
              winningPattern = winningPattern,
              projectName = workingState.projectName,
            )

          if (!plan.shouldSpeak || plan.segments.isEmpty()) {
            synchronized(lastPlatformSignatures) {
              lastPlatformSignatures.remove(target)
              lastPlatformPlans[target] = plan
            }
            return@withContext VoiceNarrationStageResult(
              updatedWorkingState = workingState,
              plan = plan,
              voiceTrackId = null,
              addedVoiceClipIds = emptyList(),
              duckedTargetTrackIds = emptyList(),
              autoDuckingApplied = false,
            )
          }

          val activeSynthesizer = synthesizer
          val ttsUnavailableReason =
            when {
              activeSynthesizer == null ->
                capabilityStatus.unavailabilityReason(plan.language)
                  ?: "Motor TTS no adjunto (${plan.language.code}); el editor conserva cortes, subtítulos y RenderPlan."
              !capabilityStatus.isTtsAvailable(plan.language) ->
                capabilityStatus.unavailabilityReason(plan.language)
                  ?: "Voz TTS no disponible o sin descargar para ${plan.language.displayName} (${plan.language.code})."
              else -> null
            }

          if (ttsUnavailableReason != null || activeSynthesizer == null) {
            val omittedByCapability =
              plan.copy(
                shouldSpeak = false,
                omissionReason = ttsUnavailableReason ?: "Motor TTS no disponible.",
                decisionReason =
                  "Guion planificado (${plan.generatedWordCount}/${plan.wordBudget.maxWords} pal.), " +
                    "pero síntesis de audio omitida: ${ttsUnavailableReason ?: "motor TTS no disponible."}",
              )
            synchronized(lastPlatformSignatures) {
              lastPlatformSignatures.remove(target)
              lastPlatformPlans[target] = omittedByCapability
            }
            return@withContext VoiceNarrationStageResult(
              updatedWorkingState = workingState,
              plan = omittedByCapability,
              voiceTrackId = null,
              addedVoiceClipIds = emptyList(),
              duckedTargetTrackIds = emptyList(),
              autoDuckingApplied = false,
              failedDueToUnavailableEngine = true,
              unavailableReason = ttsUnavailableReason,
            )
          }

          val assetId = "voice_${target.shortTag.lowercase(Locale.ROOT)}_${UUID.randomUUID().toString().take(8)}"
          val relPath = "media/$assetId.wav"
          val outFile = File(workingState.projectRootDir, relPath)
          val synthResult =
            withContext(ioDispatcher) {
              activeSynthesizer.synthesizeToWav(plan, outFile, relPath)
            }
          val synthTrack =
            synthResult.getOrElse { err ->
              val reason = "No se pudo sintetizar pista de voz: ${err.message ?: "error controlado de TTS"}"
              val failedPlan =
                plan.copy(
                  shouldSpeak = false,
                  omissionReason = reason,
                  decisionReason = "Síntesis omitida de forma segura ($reason).",
                )
              return@withContext VoiceNarrationStageResult(
                updatedWorkingState = workingState,
                plan = failedPlan,
                voiceTrackId = null,
                addedVoiceClipIds = emptyList(),
                duckedTargetTrackIds = emptyList(),
                autoDuckingApplied = false,
                failedDueToUnavailableEngine = true,
                unavailableReason = reason,
              )
            }

          val voiceAsset =
            MediaAsset(
              assetId = assetId,
              type = MediaType.AUDIO,
              displayName = "Voz IA (${target.displayName} · ${plan.language.shortTag})",
              relativePath = synthTrack.relativePath,
              fingerprint =
                MediaFingerprint(
                  byteSize = synthTrack.byteSize,
                  durationMs = synthTrack.durationMs,
                  partialSha256 = "voice_${plan.planId}",
                  mimeType = "audio/wav",
                  hasAudio = true,
                ),
            )

          val baseTimeline = workingState.timeline
          val ensuredTrack =
            baseTimeline.tracks.firstOrNull { it.trackId == voiceTrackId }
              ?: Track(
                trackId = voiceTrackId,
                type = TrackType.AUDIO,
                order = (baseTimeline.tracks.maxOfOrNull { it.order } ?: 3) + 1,
                name = "Voz IA ${target.shortTag} (${plan.language.shortTag})",
                volume = 1.08f,
              )
          val updatedTracks =
            if (baseTimeline.tracks.any { it.trackId == voiceTrackId }) {
              baseTimeline.tracks.map { tr ->
                if (tr.trackId == voiceTrackId) {
                  tr.copy(
                    name = "Voz IA ${target.shortTag} (${plan.language.shortTag})",
                    isMuted = false,
                  )
                } else {
                  tr
                }
              }
            } else {
              baseTimeline.tracks + ensuredTrack
            }

          // Replace only prior AI-generated voice clips on this platform track; keep all user clips intact
          val cleanedClips =
            baseTimeline.clips.filterNot { clip ->
              clip.trackId == voiceTrackId && clip.appliedByAi
            }

          val trackOriginMs = plan.segments.first().startMs
          val actionTag = "voice_agent_${target.shortTag.lowercase(Locale.ROOT)}"
          val voiceClips =
            plan.segments.mapIndexed { idx, seg ->
              val srcIn = (seg.startMs - trackOriginMs).coerceIn(0L, synthTrack.durationMs - 1L)
              val srcOut = (seg.endMs - trackOriginMs).coerceIn(srcIn + 1L, synthTrack.durationMs)
              val segDur = (seg.endMs - seg.startMs).coerceAtLeast(150L)
              val fadeIn = minOf(90L, segDur / 4L)
              val fadeOut = minOf(120L, segDur / 4L)
              TimelineClip(
                clipId = "voice_ai_${target.shortTag.lowercase(Locale.ROOT)}_${idx}_${UUID.randomUUID().toString().take(5)}",
                trackId = voiceTrackId,
                kind = ClipKind.AUDIO,
                assetId = assetId,
                label = "[${seg.role.displayName} · ${plan.language.shortTag}] ${seg.text.take(28)}",
                timelineStartMs = seg.startMs,
                timelineEndMs = seg.startMs + (srcOut - srcIn),
                sourceInMs = srcIn,
                sourceOutMs = srcOut,
                audioConfig =
                  AudioClipConfig(
                    volume = 1.08f,
                    fadeInMs = fadeIn,
                    fadeOutMs = fadeOut,
                  ),
                appliedByAi = true,
                aiActionId = actionTag,
                summaryLabel = "Voz IA ${plan.language.shortTag} (${plan.generatedWordCount} pal.)",
              )
            }

          val originalTargetTracks =
            resolveOriginalAudioTargetTrackIds(
              timeline = baseTimeline,
              assets = workingState.assets,
              voiceTrackId = voiceTrackId,
            )

          val nextDuckingConfig =
            if (originalTargetTracks.isNotEmpty()) {
              AudioDuckingConfig(
                enabled = true,
                triggerTrackId = voiceTrackId,
                targetTrackId = originalTargetTracks.first(),
                additionalTargetTrackIds = originalTargetTracks.drop(1),
                attenuationFactor = voiceConfig.duckingAttenuationFactor.coerceIn(0.10f, 0.50f),
                rampMs = 180L,
              )
            } else {
              baseTimeline.duckingConfig
            }

          val nextTimeline =
            baseTimeline.copy(
              tracks = updatedTracks.sortedBy { it.order },
              clips = (cleanedClips + voiceClips).sortedBy { it.timelineStartMs },
              duckingConfig = nextDuckingConfig,
            )

          val updatedAssets =
            workingState.assets.filterNot { it.assetId == assetId } + voiceAsset

          val duckWindows = AudioTrackMixer.computeDuckingWindows(nextTimeline)
          val duckingApplied = nextDuckingConfig.enabled && originalTargetTracks.isNotEmpty() && duckWindows.isNotEmpty()

          synchronized(lastPlatformSignatures) {
            lastPlatformSignatures[target] = signature
            lastPlatformPlans[target] = plan
          }

          VoiceNarrationStageResult(
            updatedWorkingState =
              workingState.copy(
                timeline = nextTimeline,
                assets = updatedAssets,
              ),
            plan = plan,
            voiceTrackId = voiceTrackId,
            addedVoiceClipIds = voiceClips.map { it.clipId },
            duckedTargetTrackIds = if (duckingApplied) originalTargetTracks else emptyList(),
            autoDuckingApplied = duckingApplied,
            synthesizedAsset = voiceAsset,
          )
        }
      }
    } finally {
      runningFlag.set(false)
      _isRunning.value = false
    }
  }

  private fun resolveOriginalAudioTargetTrackIds(
    timeline: TimelineState,
    assets: List<MediaAsset>,
    voiceTrackId: String,
  ): List<String> {
    val assetById = assets.associateBy { it.assetId }
    val overlayIds = timeline.tracks.filter { it.isOverlay }.mapTo(mutableSetOf()) { it.trackId }

    val auxAudioTrackIds =
      timeline.clips
        .filter {
          it.kind == ClipKind.AUDIO &&
            it.isEnabled &&
            it.trackId != voiceTrackId
        }
        .map { it.trackId }
        .distinct()

    val videoAudioTrackIds =
      timeline.clips
        .filter { clip ->
          val vc = clip.videoConfig
          val isNonAudioOverlay =
            vc?.overlayKind == OverlayContentKind.IMAGE ||
              vc?.overlayKind == OverlayContentKind.STICKER ||
              vc?.overlayKind == OverlayContentKind.LOGO ||
              !vc?.stickerId.isNullOrBlank() ||
              clip.assetId?.let { id -> assetById[id]?.type == MediaType.IMAGE } == true
          clip.kind == ClipKind.VIDEO &&
            clip.isEnabled &&
            clip.trackId !in overlayIds &&
            !isNonAudioOverlay &&
            (clip.assetId?.let { id -> assetById[id]?.fingerprint?.hasAudio } != false)
        }
        .map { it.trackId }
        .distinct()

    return (auxAudioTrackIds + videoAudioTrackIds).distinct()
  }

  private fun buildVoiceSignature(
    target: PlatformTarget,
    config: PlatformVoiceConfig,
    style: VoiceStyle,
    timeline: TimelineState,
    manualHook: ManualHookFrameSpec,
    winningPattern: PlatformWinningPattern?,
    hasSpeech: Boolean,
  ): String {
    val videoBounds =
      timeline.clips
        .filter { it.kind == ClipKind.VIDEO && it.isEnabled && !PlatformAuditBuilder.isManualHookClip(it, timeline) }
        .sortedBy { it.timelineStartMs }
        .joinToString(",") { "${it.clipId}:${it.timelineStartMs}-${it.timelineEndMs}" }
    return "p=${target.name}|en=${config.enabled}|lang=${config.language.code}|st=${style.name}" +
      "|mode=${config.mode.name}|duck=${config.duckingAttenuationFactor}|sp=$hasSpeech" +
      "|hook=${manualHook.hookClipIds.joinToString(",")}:${manualHook.reservedEndMs}" +
      "|pat=${winningPattern?.patternId.orEmpty()}|v=[$videoBounds]"
  }

  companion object {
    fun voiceTrackIdFor(target: PlatformTarget): String =
      "t_voice_${target.shortTag.lowercase(Locale.ROOT)}"

    fun buildAuditSummary(
      stageResult: VoiceNarrationStageResult,
      syncedSubtitlesCount: Int,
      editorConfirmationMessage: String,
    ): VoiceNarrationAuditSummary {
      val plan = stageResult.plan
      return VoiceNarrationAuditSummary(
        platformTarget = plan.platformTarget,
        languageCode = plan.language.code,
        languageDisplayName = plan.language.displayName,
        styleDisplayName = plan.style.displayName,
        modeDisplayName = plan.mode.displayName,
        spoken = plan.shouldSpeak,
        wasOmitted = !plan.shouldSpeak,
        decisionOrOmissionReason = plan.omissionReason ?: plan.decisionReason,
        budgetedMaxWords = plan.wordBudget.maxWords,
        generatedWordCount = plan.generatedWordCount,
        effectiveSpeechWindowMs = plan.wordBudget.effectiveDurationMs,
        fullScriptText = plan.fullScriptText,
        segments = plan.segments,
        autoDuckingApplied = stageResult.autoDuckingApplied,
        duckingAttenuationFactor =
          if (stageResult.autoDuckingApplied) {
            stageResult.updatedWorkingState.timeline.duckingConfig.attenuationFactor
          } else {
            0f
          },
        duckedTargetTrackIds = stageResult.duckedTargetTrackIds,
        voiceTrackId = stageResult.voiceTrackId,
        voiceClipIds = stageResult.addedVoiceClipIds,
        syncedSubtitlesCount = syncedSubtitlesCount,
        manualHookPreserved = plan.manualHookPreserved,
        editorConfirmationMessage = editorConfirmationMessage,
      )
    }
  }
}
