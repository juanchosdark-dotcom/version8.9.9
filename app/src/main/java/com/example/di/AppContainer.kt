package com.example.di

import android.content.Context
import com.example.ai.local.DeviceResourceGuard
import com.example.ai.local.LocalAiCapabilityManager
import com.example.ai.local.LocalAiPilotEngine
import com.example.ai.local.LocalAiVoiceScriptGenerator
import com.example.ai.local.LocalEditAssistant
import com.example.ai.local.LocalHttpLlmBridge
import com.example.ai.local.LocalRhythmAndSilenceAssistant
import com.example.ai.local.LocalSpeechTranscriptionService
import com.example.core.ai.agent.AiModelBridge
import com.example.core.ai.agent.EditorToolRegistry
import com.example.core.ai.agent.FrameLineAiOrchestrator
import com.example.core.ai.agent.LocalAiCapabilityStatus
import com.example.core.ai.agent.PlatformWinningPatternStore
import com.example.core.ai.agent.TimelineEditorStateStore
import com.example.core.ai.agent.VoiceAudioSynthesizer
import com.example.core.ai.agent.VoiceNarrationAgent
import com.example.core.ai.agent.VoiceScriptGenerator
import com.example.core.ai.agent.reactive.AgentTriggerBus
import com.example.core.ai.agent.reactive.AiRetentionStrategist
import com.example.core.ai.agent.reactive.AudioCadenceAgent
import com.example.core.ai.agent.reactive.ClipTelemetryAnalyzer
import com.example.core.ai.agent.reactive.EditorStyleMemoryStore
import com.example.core.ai.agent.reactive.QualityGuardAgent
import com.example.core.ai.agent.reactive.SmartReframeAgent
import com.example.core.ai.api.AiPilotEngine
import com.example.core.ai.api.LocalAudioAssistEngine
import com.example.core.ai.api.LocalEditAssistEngine
import com.example.core.ai.api.LocalTranscriptionBackend
import com.example.core.ai.api.ResourceGuard
import com.example.voice.tts.PcmVoiceAudioSynthesizer
import com.example.voice.tts.VoiceModelAndPackManager
import com.example.core.export.ExportQueueManager
import com.example.core.export.GallerySaveHelper
import com.example.core.media.audio.AudioWaveformCache
import com.example.core.media.audio.SilenceDetectorEngine
import com.example.core.media.engine.CompositionCompiler
import com.example.core.media.engine.Media3EngineBackend
import com.example.core.media.engine.MediaEngineBackend
import com.example.core.media.playback.PreviewPlayerController
import com.example.core.media.playback.VideoThumbnailCache
import com.example.core.media.probe.DeviceCapabilityProfiler
import com.example.core.media.probe.MediaProbe
import com.example.core.media.proxy.ProxyManager
import com.example.core.project.ProjectJsonSerializer
import com.example.core.project.ProjectRepository
import com.example.core.storage.TempCacheStorageManager
import com.example.core.subtitles.SubtitleStyleRepository
import com.example.core.timeline.AttributeTransferEngine
import com.example.core.timeline.TimelineEngine
import com.example.core.timeline.TimelineSnapshotManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import java.io.File

/**
 * Lightweight dependency container wiring timeline logic, JSON project repository (`filesDir`),
 * temporary storage manager (`cacheDir`), hardware profiler, audio analysis, waveform cache,
 * batch subtitles, optional Local AI & Agentic Orchestrator, native Media3 engine, and export queue.
 */
class AppContainer(context: Context) {
  private val appContext = context.applicationContext
  private val applicationScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

  val projectsJsonDir: File by lazy {
    File(appContext.filesDir, "projects").apply { mkdirs() }
  }
  val presetsDir: File by lazy {
    File(appContext.filesDir, "presets").apply { mkdirs() }
  }
  val tempCacheRootDir: File by lazy {
    appContext.cacheDir.apply { mkdirs() }
  }

  val timelineEngine: TimelineEngine by lazy { TimelineEngine() }
  val projectJsonSerializer: ProjectJsonSerializer by lazy { ProjectJsonSerializer() }
  val projectRepository: ProjectRepository by lazy {
    ProjectRepository(projectsDir = projectsJsonDir, serializer = projectJsonSerializer)
  }
  val tempCacheStorageManager: TempCacheStorageManager by lazy {
    TempCacheStorageManager(
      cacheRootDir = tempCacheRootDir,
      projectsRootDir = projectsJsonDir,
    )
  }
  val attributeTransferEngine: AttributeTransferEngine by lazy { AttributeTransferEngine() }
  val timelineSnapshotManager: TimelineSnapshotManager by lazy { TimelineSnapshotManager() }
  val subtitleStyleRepository: SubtitleStyleRepository by lazy {
    SubtitleStyleRepository(presetsDir)
  }
  val silenceDetectorEngine: SilenceDetectorEngine by lazy { SilenceDetectorEngine() }

  // Hardware Profiler (<50ms GPU/MediaCodec/RAM inspection)
  val deviceCapabilityProfiler: DeviceCapabilityProfiler by lazy {
    DeviceCapabilityProfiler(appContext)
  }

  // Optional, disableable Local AI & Agentic Total-Control Orchestrator
  val resourceGuard: ResourceGuard by lazy { DeviceResourceGuard(appContext) }
  val localAudioAssistEngine: LocalAudioAssistEngine by lazy {
    LocalRhythmAndSilenceAssistant(resourceGuard)
  }
  val localEditAssistant: LocalEditAssistEngine by lazy {
    LocalEditAssistant(resourceGuard)
  }
  val localTranscriptionBackend: LocalTranscriptionBackend by lazy {
    LocalSpeechTranscriptionService(appContext)
  }
  val aiPilotEngine: AiPilotEngine = LocalAiPilotEngine
  val voicePackManager: VoiceModelAndPackManager by lazy {
    VoiceModelAndPackManager(
      voicePacksDir = File(projectsJsonDir, "voice_packs"),
      ioDispatcher = Dispatchers.IO,
      context = appContext,
    )
  }
  val localAiCapabilityStatus: LocalAiCapabilityStatus by lazy {
    LocalAiCapabilityManager(
      resourceGuard = resourceGuard,
      voicePackProvider = voicePackManager,
    )
  }
  val voiceScriptGenerator: VoiceScriptGenerator by lazy {
    LocalAiVoiceScriptGenerator(capabilityStatus = localAiCapabilityStatus)
  }
  val voiceAudioSynthesizer: VoiceAudioSynthesizer by lazy {
    PcmVoiceAudioSynthesizer(
      ioDispatcher = Dispatchers.IO,
      packManager = voicePackManager,
    )
  }
  val timelineEditorStateStore: TimelineEditorStateStore by lazy {
    TimelineEditorStateStore(projectRootDir = projectsJsonDir)
  }
  val platformWinningPatternStore: PlatformWinningPatternStore by lazy {
    PlatformWinningPatternStore(storageDir = projectsJsonDir, ioDispatcher = Dispatchers.IO)
  }
  val aiModelBridge: AiModelBridge by lazy {
    LocalHttpLlmBridge(workDispatcher = Dispatchers.Default)
  }
  val editorToolRegistry: EditorToolRegistry by lazy {
    EditorToolRegistry(
      engine = timelineEngine,
      silenceDetector = silenceDetectorEngine,
      stateStore = timelineEditorStateStore,
      workDispatcher = Dispatchers.Default,
      ioDispatcher = Dispatchers.IO,
    )
  }
  val voiceNarrationAgent: VoiceNarrationAgent by lazy {
    VoiceNarrationAgent(
      workDispatcher = Dispatchers.Default,
      ioDispatcher = Dispatchers.IO,
      scriptGenerator = voiceScriptGenerator,
      synthesizer = voiceAudioSynthesizer,
      capabilityStatus = localAiCapabilityStatus,
    )
  }
  val aiOrchestrator: FrameLineAiOrchestrator by lazy {
    FrameLineAiOrchestrator(
      modelBridge = aiModelBridge,
      toolRegistry = editorToolRegistry,
      workDispatcher = Dispatchers.Default,
      stateStore = timelineEditorStateStore,
      winningPatternStore = platformWinningPatternStore,
      voiceNarrationAgent = voiceNarrationAgent,
      voiceScriptGenerator = voiceScriptGenerator,
      voiceAudioSynthesizer = voiceAudioSynthesizer,
      localAiCapabilityStatus = localAiCapabilityStatus,
    )
  }
  val clipTelemetryAnalyzer: ClipTelemetryAnalyzer by lazy { ClipTelemetryAnalyzer() }
  val audioCadenceAgent: AudioCadenceAgent by lazy { AudioCadenceAgent(silenceDetectorEngine) }
  val smartReframeAgent: SmartReframeAgent by lazy { SmartReframeAgent() }
  val editorStyleMemoryStore: EditorStyleMemoryStore by lazy { EditorStyleMemoryStore(projectsJsonDir) }
  val aiRetentionStrategist: AiRetentionStrategist by lazy {
    AiRetentionStrategist(
      clipTelemetryAnalyzer = clipTelemetryAnalyzer,
      audioCadenceAgent = audioCadenceAgent,
      smartReframeAgent = smartReframeAgent,
      styleMemoryStore = editorStyleMemoryStore,
      modelBridge = aiModelBridge,
      workDispatcher = Dispatchers.Default,
    )
  }
  val qualityGuardAgent: QualityGuardAgent by lazy { QualityGuardAgent() }
  val agentTriggerBus: AgentTriggerBus by lazy {
    AgentTriggerBus(
      agents =
        listOf(
          clipTelemetryAnalyzer,
          audioCadenceAgent,
          smartReframeAgent,
          editorStyleMemoryStore,
          aiRetentionStrategist,
          qualityGuardAgent,
          aiOrchestrator,
        ),
    )
  }

  val mediaProbe: MediaProbe by lazy { MediaProbe(appContext) }
  val compositionCompiler: CompositionCompiler by lazy { CompositionCompiler() }
  val mediaBackend: MediaEngineBackend by lazy {
    Media3EngineBackend(appContext, compositionCompiler)
  }
  val proxyManager: ProxyManager by lazy { ProxyManager(mediaBackend) }
  val gallerySaveHelper: GallerySaveHelper by lazy { GallerySaveHelper(appContext) }
  val exportQueueManager: ExportQueueManager by lazy {
    ExportQueueManager(
      backend = mediaBackend,
      gallerySaveHelper = gallerySaveHelper,
      scope = applicationScope,
    )
  }
  val previewPlayerController: PreviewPlayerController by lazy {
    PreviewPlayerController(appContext)
  }
  val videoThumbnailCache: VideoThumbnailCache by lazy {
    VideoThumbnailCache(context = appContext)
  }
  val audioWaveformCache: AudioWaveformCache by lazy {
    AudioWaveformCache(
      waveformsCacheDir = tempCacheStorageManager.waveformsDir,
      context = appContext,
    )
  }
}
