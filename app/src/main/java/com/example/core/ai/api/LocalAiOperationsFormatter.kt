package com.example.core.ai.api

import com.example.core.model.BuiltInLutPresets
import com.example.core.model.ClipKind
import com.example.core.model.MediaAsset
import com.example.core.model.OverlayContentKind
import com.example.core.model.TimelineClip
import com.example.core.model.TimelineState
import com.example.core.timeline.TimelineEngine
import kotlin.math.abs

/**
 * Constantes compartidas de memoria de aprendizaje para Piloto IA sin acoplar UI con `ai.local`.
 */
object AiPilotMemoryConstants {
  const val OUTCOME_PREFER = "LEARNED_PREFER"
  const val OUTCOME_AVOID = "LEARNED_AVOID"
}

/**
 * Utilidades deterministas y puras del dominio para formatear etiquetas de clips, métricas de
 * proyecto y resumen vivo de operaciones de IA consumidas por el núcleo y la UI.
 */
object LocalAiOperationsFormatter {

  fun sanitizeClipDisplayLabel(rawLabel: String?): String {
    if (rawLabel.isNullOrBlank()) return "clip seleccionado"
    val base = rawLabel.substringBeforeLast(".").replace('_', ' ').replace('-', ' ').trim()
    val cleanTokens =
      base.split(Regex("\\s+")).filter { token ->
        val lower = token.lowercase()
        token.isNotBlank() &&
          !Regex("^\\d+$").matches(lower) &&
          !Regex("^[0-9a-f]{6,}$").matches(lower) &&
          lower !in setOf("vid", "pxl", "img", "mov", "dcim", "mvimg", "rec", "clip", "track", "asset", "sub", "adj") &&
          !Regex("^(clip|track|t|asset|sub|adj)_?\\w*\\d*$").matches(lower)
      }
    val joined = cleanTokens.joinToString(" ").trim()
    return if (joined.length >= 2) joined.take(24) else "clip seleccionado"
  }

  fun collectProjectMetrics(
    timeline: TimelineState,
    targetClip: TimelineClip,
    assets: List<MediaAsset> = emptyList(),
    targetAsset: MediaAsset? = null,
  ): ProjectEditMetrics {
    val hasAdj =
      timeline.clips.any {
        it.isEnabled &&
          it.kind == ClipKind.ADJUSTMENT &&
          it.timelineStartMs < targetClip.timelineEndMs &&
          it.timelineEndMs > targetClip.timelineStartMs
      }
    val resolvedAsset =
      targetAsset ?: targetClip.assetId?.let { id -> assets.find { it.assetId == id } }
    val hasAudio =
      when (targetClip.kind) {
        ClipKind.AUDIO -> true
        ClipKind.VIDEO -> resolvedAsset?.fingerprint?.hasAudio ?: true
        else -> false
      }
    val hasFades =
      when (targetClip.kind) {
        ClipKind.VIDEO ->
          (targetClip.videoConfig?.fadeInMs ?: 0L) > 0L ||
            (targetClip.videoConfig?.fadeOutMs ?: 0L) > 0L
        ClipKind.AUDIO ->
          (targetClip.audioConfig?.fadeInMs ?: 0L) > 0L ||
            (targetClip.audioConfig?.fadeOutMs ?: 0L) > 0L
        else -> false
      }
    val overlayTrackIds = timeline.tracks.filter { it.isOverlay }.mapTo(mutableSetOf()) { it.trackId }
    val overlayClips =
      timeline.clips.filter { clip ->
        clip.isEnabled &&
          (clip.trackId in overlayTrackIds ||
            (clip.videoConfig?.overlayKind ?: OverlayContentKind.NONE) != OverlayContentKind.NONE)
      }
    val pipCount =
      overlayClips.count {
        it.videoConfig?.overlayKind == OverlayContentKind.VIDEO_PIP
      }
    val subtitleCount = timeline.clips.count { it.isEnabled && it.kind == ClipKind.SUBTITLE }
    val speedRampCount = timeline.clips.count { it.isEnabled && it.hasVariableSpeed }
    val canonicalCoreTrackIds = TimelineEngine.CANONICAL_CORE_TRACK_IDS
    val addedTrackCount = timeline.tracks.count { it.trackId !in canonicalCoreTrackIds }

    val fxTags = collectActiveEffectTags(timeline)
    val fxSummary = if (fxTags.isEmpty()) "Sin FX activos" else fxTags.joinToString(" · ")

    return ProjectEditMetrics(
      totalClips = timeline.clips.size,
      videoClipCount = timeline.clips.count { it.kind == ClipKind.VIDEO },
      timelineDurationMs = timeline.totalDurationMs,
      markerCount = timeline.markers.size,
      hasAdjustmentLayer = hasAdj,
      selectedClipLabel = targetClip.label,
      selectedClipDurationMs = targetClip.durationMs,
      selectedClipKeyframeCount = targetClip.videoConfig?.keyframes?.size ?: 0,
      selectedClipHasFades = hasFades,
      selectedClipHasAudio = hasAudio,
      trackCount = timeline.tracks.size,
      addedTrackCount = addedTrackCount,
      activeOverlayCount = overlayClips.size,
      pipClipCount = pipCount,
      subtitleCount = subtitleCount,
      speedRampCount = speedRampCount,
      hasAudioDucking = timeline.duckingConfig.enabled,
      activeEffectsSummary = fxSummary,
    )
  }

  fun collectActiveEffectTags(timeline: TimelineState): List<String> {
    val fxTags = linkedSetOf<String>()
    timeline.clips.filter { it.isEnabled }.forEach { c ->
      c.adjustmentConfig?.let { adj ->
        if (!adj.lutPresetId.isNullOrBlank() && adj.lutPresetId != BuiltInLutPresets.ID_NONE) fxTags += "LUT"
        if (adj.chromaticAberration > 0.02f) fxTags += "Aberración"
        if (adj.glitchIntensity > 0.02f) fxTags += "Glitch"
        if (adj.depthBlur > 0.02f) fxTags += "Bokeh"
        if (adj.vignette > 0.02f) fxTags += "Viñeta"
        if (abs(adj.contrast - 1f) > 0.03f || abs(adj.brightness) > 0.02f || abs(adj.saturation - 1f) > 0.03f) fxTags += "Color"
      }
      c.videoConfig?.let { vid ->
        if (!vid.lutPresetId.isNullOrBlank() && vid.lutPresetId != BuiltInLutPresets.ID_NONE) fxTags += "LUT"
        if (vid.chromaticAberration > 0.02f) fxTags += "Aberración"
        if (vid.glitchIntensity > 0.02f) fxTags += "Glitch"
        if (vid.depthBlur > 0.02f) fxTags += "Bokeh"
        if (vid.vignette > 0.02f) fxTags += "Viñeta"
        if (vid.keyframes.isNotEmpty()) fxTags += "Keyframes"
        if (vid.fadeInMs > 0L || vid.fadeOutMs > 0L) fxTags += "Fades"
      }
      c.audioConfig?.let { aud ->
        if (aud.fadeInMs > 0L || aud.fadeOutMs > 0L) fxTags += "Fades"
      }
      if (c.kind == ClipKind.VIDEO && (abs(c.speed - 1.0f) > 0.01f || c.hasVariableSpeed)) {
        fxTags += "Velocidad"
      }
      if (c.kind == ClipKind.SUBTITLE) {
        fxTags += "Subtítulos"
      }
    }
    if (timeline.duckingConfig.enabled) {
      fxTags += "Ducking"
    }
    return fxTags.toList()
  }

  fun buildOperationsSummary(
    timeline: TimelineState,
    targetClip: TimelineClip?,
    operationsContext: LocalAiOperationsContext,
    projectMetrics: ProjectEditMetrics? = null,
    suggestions: List<LocalEditSuggestion> = emptyList(),
  ): LocalAiOperationsSummary {
    val fxTags = collectActiveEffectTags(timeline)
    val session = operationsContext.aiPilotSession
    val adjustments = operationsContext.appliedAiAdjustments
    val decisions = session?.decisions.orEmpty()
    val isSessionRolledBack = session?.rolledBack == true

    val appliedDecisions =
      if (isSessionRolledBack) {
        emptyList()
      } else {
        decisions.filter {
          it.verdict == AiPilotDecisionVerdict.EXECUTED || it.verdict == AiPilotDecisionVerdict.ALLOWED
        }
      }
    val deniedDecisions =
      if (isSessionRolledBack) {
        emptyList()
      } else {
        decisions.filter { it.verdict == AiPilotDecisionVerdict.DENIED }
      }
    val revertedDecisions =
      if (isSessionRolledBack) {
        decisions.filter {
          it.actionType != AiPilotActionType.CHALLENGE_NOTICE && it.verdict == AiPilotDecisionVerdict.DENIED
        }
      } else {
        emptyList()
      }
    val proposedDecisions = decisions.filter { it.verdict == AiPilotDecisionVerdict.PROPOSED }
    val critiqueDecisions = decisions.filter { it.actionType == AiPilotActionType.CHALLENGE_NOTICE }
    val dismissedSuggestions = suggestions.filter { it.status == EditFixStatus.DISMISSED }

    val appliedCount = maxOf(adjustments.size, appliedDecisions.size)
    val rejectedOrDeniedCount = deniedDecisions.size + dismissedSuggestions.size + critiqueDecisions.size
    val revertedCount = revertedDecisions.size
    val undoDepth = operationsContext.undoStepsCount.coerceAtLeast(0)
    val redoDepth = operationsContext.redoStepsCount.coerceAtLeast(0)

    val entries = mutableListOf<LocalAiOperationEntry>()
    adjustments.forEach { adj ->
      entries +=
        LocalAiOperationEntry(
          label = adj.title,
          detail = adj.parametersSummary,
          stateLabel = "Aplicada",
        )
    }
    if (adjustments.isEmpty()) {
      appliedDecisions.forEach { dec ->
        entries +=
          LocalAiOperationEntry(
            label = dec.title,
            detail = dec.parametersSummary,
            stateLabel = dec.verdict.label,
          )
      }
    }
    proposedDecisions.forEach { dec ->
      entries +=
        LocalAiOperationEntry(
          label = dec.title,
          detail = dec.parametersSummary,
          stateLabel = "Pendiente",
        )
    }
    deniedDecisions.forEach { dec ->
      entries +=
        LocalAiOperationEntry(
          label = dec.title,
          detail = dec.parametersSummary,
          stateLabel = "Rechazada",
        )
    }
    critiqueDecisions.forEach { dec ->
      entries +=
        LocalAiOperationEntry(
          label = dec.title,
          detail = dec.parametersSummary,
          stateLabel = "Objetada",
        )
    }
    revertedDecisions.forEach { dec ->
      entries +=
        LocalAiOperationEntry(
          label = dec.title,
          detail = dec.parametersSummary,
          stateLabel = "Revertida",
        )
    }
    dismissedSuggestions.forEach { sug ->
      entries +=
        LocalAiOperationEntry(
          label = sug.title,
          detail = sug.metricsEvidence,
          stateLabel = "Descartada",
        )
    }

    val distinctEntries = entries.distinctBy { "${it.label}|${it.stateLabel}" }.take(6)
    val totalOperationsCount =
      appliedCount + rejectedOrDeniedCount + revertedCount + proposedDecisions.size

    if (
      totalOperationsCount == 0 &&
      undoDepth == 0 &&
      redoDepth == 0 &&
      fxTags.isEmpty()
    ) {
      return LocalAiOperationsSummary(
        status = LocalAiOperationsStatus.EMPTY,
        headline =
          "Aún no hay operaciones registradas en este proyecto; aplica ajustes o ejecuta el Piloto IA para auditar su impacto.",
        totalOperationsCount = 0,
        appliedCount = 0,
        rejectedOrDeniedCount = 0,
        revertedCount = 0,
        undoDepth = 0,
        redoDepth = 0,
        activeEffectTags = emptyList(),
        entries = emptyList(),
      )
    }

    val status =
      when {
        isSessionRolledBack && appliedCount == 0 -> LocalAiOperationsStatus.REVERTED
        else -> LocalAiOperationsStatus.ACTIVE
      }

    val headline =
      buildList {
        if (appliedCount > 0) add("$appliedCount aplicadas")
        if (proposedDecisions.isNotEmpty()) add("${proposedDecisions.size} por aprobar")
        if (rejectedOrDeniedCount > 0) add("$rejectedOrDeniedCount rechazadas")
        if (revertedCount > 0) add("$revertedCount revertidas")
        if (undoDepth > 0 || redoDepth > 0) add("Historial $undoDepth/$redoDepth")
        if (fxTags.isNotEmpty()) add("FX: ${fxTags.take(4).joinToString(", ")}")
      }.joinToString(" · ")
        .ifBlank {
          targetClip?.let { "Estado limpio en ${sanitizeClipDisplayLabel(it.label)}" }
            ?: "Estado del proyecto verificado."
        }

    return LocalAiOperationsSummary(
      status = status,
      headline = headline,
      totalOperationsCount = totalOperationsCount,
      appliedCount = appliedCount,
      rejectedOrDeniedCount = rejectedOrDeniedCount,
      revertedCount = revertedCount,
      undoDepth = undoDepth,
      redoDepth = redoDepth,
      activeEffectTags = fxTags,
      entries = distinctEntries,
    )
  }
}
