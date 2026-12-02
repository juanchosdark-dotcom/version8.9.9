package com.example.ui.ai

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Redo
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.CloudDone
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Preview
import androidx.compose.material.icons.filled.RecordVoiceOver
import androidx.compose.material.icons.filled.Verified
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.core.ai.agent.EngineAvailabilityState
import com.example.core.ai.agent.PlatformEditProfile
import com.example.core.ai.agent.PlatformTarget
import com.example.core.ai.agent.VoiceLanguage
import com.example.core.ai.agent.VoiceNarrationMode
import com.example.core.ai.agent.VoiceNarrationPlan
import com.example.core.ai.agent.VoiceStyle
import com.example.ui.editor.TimelineSkeletonUiState
import com.example.ui.theme.GlassCard
import com.example.ui.theme.LocalTrackColors
import com.example.ui.theme.ObsidianMatte
import com.example.ui.theme.ObsidianVoid
import com.example.ui.theme.SpecularDivider
import com.example.ui.theme.StudioElectricCyan
import com.example.ui.theme.StudioTabularTypography
import com.example.ui.theme.StudioWarmAmber
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun LocalAiAndVoiceStudioScreen(
  uiState: TimelineSkeletonUiState,
  onBack: () -> Unit,
  onToggleLocalAiEnabled: (Boolean) -> Unit,
  onVerifyOrDownloadVoicePack: (VoiceLanguage) -> Unit,
  onSelectPlatform: (PlatformTarget) -> Unit,
  onTogglePlatformVoiceEnabled: (PlatformTarget, Boolean) -> Unit,
  onSelectPlatformVoiceLanguage: (PlatformTarget, VoiceLanguage) -> Unit,
  onSelectPlatformVoiceMode: (PlatformTarget, VoiceNarrationMode) -> Unit,
  onSelectPlatformVoiceStyle: (PlatformTarget, VoiceStyle) -> Unit,
  onChangePlatformVoiceDucking: (PlatformTarget, Float) -> Unit,
  onPreviewVoiceScript: (PlatformTarget) -> Unit,
  onApplyVoiceToPlatform: (PlatformTarget) -> Unit,
  onUndo: () -> Unit,
  onRedo: () -> Unit,
  modifier: Modifier = Modifier,
) {
  BackHandler(onBack = onBack)

  val trackColors = LocalTrackColors.current
  val capability = uiState.localAiCapabilitySnapshot
  var selectedPlatform by remember(uiState.activePlatformTarget) {
    mutableStateOf(uiState.activePlatformTarget ?: PlatformTarget.TIKTOK)
  }
  val activeProfile =
    PlatformEditProfile.forTarget(
      target = selectedPlatform,
      youtubeMode = uiState.youtubeFormatMode,
      facebookMode = uiState.facebookFormatMode,
    )
  val voiceConfig = uiState.voiceConfigFor(selectedPlatform)
  val selectedStyle = voiceConfig.resolvedStyle(selectedPlatform, activeProfile)
  val previewPlan = uiState.voiceScriptPreviewByPlatform[selectedPlatform]
  val hasClips = uiState.timeline.clips.isNotEmpty()

  BoxWithConstraints(
    modifier =
      modifier
        .fillMaxSize()
        .background(ObsidianMatte)
        .windowInsetsPadding(WindowInsets.safeDrawing),
  ) {
    val horizontalPad = ((maxWidth - 1040.dp) / 2f).coerceAtLeast(16.dp)
    Column(modifier = Modifier.fillMaxSize().testTag("voice_studio_screen")) {
      // Top navigation & isolated history bar
      Surface(
        color = ObsidianVoid.copy(alpha = 0.88f),
        tonalElevation = 0.dp,
      ) {
        Column {
          Row(
            modifier =
              Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            IconButton(
              onClick = onBack,
              modifier = Modifier.minimumInteractiveComponentSize().testTag("voice_studio_back_button"),
            ) {
              Icon(
                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                contentDescription = stringResource(R.string.cd_navigate_back),
                tint = MaterialTheme.colorScheme.onSurface,
              )
            }
            Column(modifier = Modifier.weight(1f)) {
              Text(
                text = stringResource(R.string.title_voice_ai_studio),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
              )
              Text(
                text = stringResource(R.string.subtitle_voice_ai_studio),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
              )
            }
            OutlinedButton(
              onClick = onUndo,
              enabled = uiState.canUndo && !uiState.isOrchestrating,
              modifier = Modifier.minimumInteractiveComponentSize().testTag("studio_undo_button"),
            ) {
              Icon(
                imageVector = Icons.AutoMirrored.Filled.Undo,
                contentDescription = stringResource(R.string.cd_undo),
                modifier = Modifier.size(16.dp),
              )
            }
            OutlinedButton(
              onClick = onRedo,
              enabled = uiState.canRedo && !uiState.isOrchestrating,
              modifier = Modifier.minimumInteractiveComponentSize().testTag("studio_redo_button"),
            ) {
              Icon(
                imageVector = Icons.AutoMirrored.Filled.Redo,
                contentDescription = stringResource(R.string.cd_redo),
                modifier = Modifier.size(16.dp),
              )
            }
          }
          SpecularDivider()
        }
      }

      LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = horizontalPad, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
      ) {
        // 1. Decoupled Local AI & TTS Engine Status + Voice Packs (es-ES / en-US)
        item(key = "engine_status_card") {
          GlassCard(
            elevated = true,
            accentColor = StudioWarmAmber,
            accentBorderStrength = 0.50f,
            modifier = Modifier.fillMaxWidth().testTag("local_ai_tts_status_card"),
          ) {
            Column(
              modifier = Modifier.padding(14.dp),
              verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
              Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
              ) {
                Column(modifier = Modifier.weight(1f)) {
                  Text(
                    text = stringResource(R.string.studio_engine_status_title),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                  )
                  Text(
                    text = capability.activeModelLabel,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                  )
                }
                Switch(
                  checked = uiState.localAiSettings.enabled,
                  onCheckedChange = onToggleLocalAiEnabled,
                  modifier = Modifier.testTag("studio_local_ai_switch"),
                )
              }

              Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
              ) {
                StudioStatePill(
                  title = stringResource(R.string.studio_local_ai_label),
                  state = capability.localAiState,
                  color = stateAccentColor(capability.localAiState),
                  modifier = Modifier.weight(1f).testTag("studio_local_ai_status_badge"),
                )
                StudioStatePill(
                  title = stringResource(R.string.studio_tts_label),
                  state = capability.ttsState,
                  color = stateAccentColor(capability.ttsState),
                  modifier = Modifier.weight(1f).testTag("tts_engine_status_badge"),
                )
              }

              capability.localAiReason?.let { reason ->
                Text(
                  text = reason,
                  style = MaterialTheme.typography.labelSmall,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
              }
              capability.ttsReason?.let { reason ->
                Text(
                  text = reason,
                  style = MaterialTheme.typography.labelSmall,
                  color = trackColors.markerAmber,
                )
              }

              SpecularDivider()
              Text(
                text = stringResource(R.string.studio_voice_packs_title),
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
              )
              listOf(VoiceLanguage.SPANISH, VoiceLanguage.ENGLISH).forEach { lang ->
                val pack = capability.packFor(lang)
                val isReady = pack?.isAvailable == true
                Row(
                  modifier = Modifier.fillMaxWidth(),
                  verticalAlignment = Alignment.CenterVertically,
                  horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                  Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f),
                  ) {
                    Icon(
                      imageVector = if (isReady) Icons.Default.CloudDone else Icons.Default.Download,
                      contentDescription = null,
                      tint = if (isReady) trackColors.audioTrack else trackColors.markerAmber,
                      modifier = Modifier.size(16.dp),
                    )
                    Column {
                      Text(
                        text = "${lang.displayName} (${pack?.languageTag ?: lang.code})",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                      )
                      Text(
                        text =
                          pack?.statusMessage
                            ?: if (isReady) {
                              stringResource(R.string.studio_voice_pack_ready)
                            } else {
                              stringResource(R.string.studio_voice_pack_missing)
                            },
                        style = MaterialTheme.typography.labelSmall,
                        color = if (isReady) trackColors.audioTrack else trackColors.markerAmber,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.testTag("voice_pack_status_${lang.code}"),
                      )
                    }
                  }
                  FilledTonalButton(
                    onClick = { onVerifyOrDownloadVoicePack(lang) },
                    enabled = !uiState.isDownloadingVoicePack,
                    modifier =
                      Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("voice_pack_action_${lang.code}"),
                  ) {
                    Text(
                      text = stringResource(R.string.action_verify_download_voice),
                      style = MaterialTheme.typography.labelSmall,
                    )
                  }
                }
              }
            }
          }
        }

        // 2. Isolated Platform Target Selector + Voice Configuration & Ducking Slider
        item(key = "platform_voice_config_card") {
          GlassCard(
            elevated = true,
            accentColor = StudioElectricCyan,
            accentBorderStrength = 0.56f,
            modifier = Modifier.fillMaxWidth().testTag("platform_voice_card_${selectedPlatform.name}"),
          ) {
            Column(
              modifier = Modifier.padding(14.dp),
              verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
              Text(
                text = stringResource(R.string.studio_platform_section_title),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
              )

              Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
              ) {
                PlatformTarget.entries.forEach { target ->
                  val isSelected = selectedPlatform == target
                  if (isSelected) {
                    Button(
                      onClick = {
                        selectedPlatform = target
                        onSelectPlatform(target)
                      },
                      enabled = !uiState.isOrchestrating,
                      colors =
                        ButtonDefaults.buttonColors(
                          containerColor = MaterialTheme.colorScheme.secondary,
                          contentColor = MaterialTheme.colorScheme.onSecondary,
                        ),
                      modifier =
                        Modifier
                          .weight(1f)
                          .minimumInteractiveComponentSize()
                          .testTag("studio_platform_tab_${target.name}"),
                    ) {
                      Text(target.displayName, style = MaterialTheme.typography.labelMedium, maxLines = 1)
                    }
                  } else {
                    OutlinedButton(
                      onClick = {
                        selectedPlatform = target
                        onSelectPlatform(target)
                      },
                      enabled = !uiState.isOrchestrating,
                      modifier =
                        Modifier
                          .weight(1f)
                          .minimumInteractiveComponentSize()
                          .testTag("studio_platform_tab_${target.name}"),
                    ) {
                      Text(target.displayName, style = MaterialTheme.typography.labelMedium, maxLines = 1)
                    }
                  }
                }
              }

              Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
              ) {
                Column(modifier = Modifier.weight(1f)) {
                  Text(
                    text = stringResource(R.string.platform_voice_section_title, selectedPlatform.displayName),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                  )
                  Text(
                    text = "${activeProfile.displayName} · ${activeProfile.aspectRatioLabel} · tope ${activeProfile.maxDurationMs / 1000L}s",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                  )
                }
                Switch(
                  checked = voiceConfig.enabled,
                  enabled = !uiState.isOrchestrating,
                  onCheckedChange = { onTogglePlatformVoiceEnabled(selectedPlatform, it) },
                  modifier = Modifier.testTag("platform_voice_switch_${selectedPlatform.name}"),
                )
              }

              Text(
                text = stringResource(R.string.platform_voice_language_label),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
              FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.fillMaxWidth(),
              ) {
                listOf(VoiceLanguage.SPANISH, VoiceLanguage.ENGLISH).forEach { lang ->
                  FilterChip(
                    selected = voiceConfig.language == lang,
                    enabled = !uiState.isOrchestrating,
                    onClick = { onSelectPlatformVoiceLanguage(selectedPlatform, lang) },
                    label = {
                      Text("${lang.shortTag} · ${lang.displayName}", style = MaterialTheme.typography.labelSmall)
                    },
                    modifier =
                      Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("voice_lang_${selectedPlatform.name}_${lang.code}"),
                  )
                }
              }

              Text(
                text = stringResource(R.string.platform_voice_mode_label),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
              FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.fillMaxWidth(),
              ) {
                listOf(VoiceNarrationMode.AUTO_CONTEXT, VoiceNarrationMode.EXPLICIT_NARRATION).forEach { mode ->
                  FilterChip(
                    selected = voiceConfig.mode == mode,
                    enabled = !uiState.isOrchestrating,
                    onClick = { onSelectPlatformVoiceMode(selectedPlatform, mode) },
                    label = { Text(mode.displayName, style = MaterialTheme.typography.labelSmall) },
                    modifier =
                      Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("voice_mode_${selectedPlatform.name}_${mode.name}"),
                  )
                }
              }

              Text(
                text = stringResource(R.string.platform_voice_style_label),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
              FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.fillMaxWidth(),
              ) {
                VoiceStyle.entries.forEach { style ->
                  FilterChip(
                    selected = selectedStyle == style,
                    enabled = !uiState.isOrchestrating,
                    onClick = { onSelectPlatformVoiceStyle(selectedPlatform, style) },
                    label = { Text(style.displayName, style = MaterialTheme.typography.labelSmall) },
                    modifier =
                      Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("voice_style_${selectedPlatform.name}_${style.name}"),
                  )
                }
              }

              Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(
                  verticalAlignment = Alignment.CenterVertically,
                  horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                  Icon(
                    imageVector = Icons.Default.GraphicEq,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.secondary,
                    modifier = Modifier.size(16.dp),
                  )
                  Text(
                    text =
                      stringResource(
                        R.string.studio_ducking_level_label,
                        (voiceConfig.duckingAttenuationFactor * 100f).toInt(),
                      ),
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.secondary,
                  )
                }
                Slider(
                  value = voiceConfig.duckingAttenuationFactor.coerceIn(0.10f, 0.70f),
                  onValueChange = { onChangePlatformVoiceDucking(selectedPlatform, it) },
                  valueRange = 0.10f..0.70f,
                  enabled = !uiState.isOrchestrating,
                  modifier =
                    Modifier
                      .fillMaxWidth()
                      .testTag("voice_ducking_slider_${selectedPlatform.name}"),
                )
              }
            }
          }
        }

        // 3. Script Preview & Word Budget Tester + Apply CTA
        item(key = "script_preview_and_apply_card") {
          GlassCard(
            elevated = true,
            accentColor = trackColors.audioTrack,
            accentBorderStrength = 0.50f,
            modifier = Modifier.fillMaxWidth(),
          ) {
            Column(
              modifier = Modifier.padding(14.dp),
              verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
              OutlinedButton(
                onClick = { onPreviewVoiceScript(selectedPlatform) },
                enabled = hasClips && !uiState.isGeneratingVoicePreview && !uiState.isOrchestrating,
                modifier =
                  Modifier
                    .fillMaxWidth()
                    .minimumInteractiveComponentSize()
                    .testTag("preview_voice_script_button_${selectedPlatform.name}"),
              ) {
                Icon(imageVector = Icons.Default.Preview, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                  text =
                    if (uiState.isGeneratingVoicePreview) {
                      stringResource(R.string.action_previewing_voice_script)
                    } else {
                      stringResource(R.string.action_preview_voice_script)
                    },
                  style = MaterialTheme.typography.labelMedium,
                )
              }

              if (uiState.isGeneratingVoicePreview || uiState.isOrchestrating) {
                LinearProgressIndicator(
                  modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(4.dp)),
                  trackColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                )
              }

              if (previewPlan != null) {
                ScriptPreviewCard(plan = previewPlan)
              } else {
                Text(
                  text = stringResource(R.string.studio_no_preview_yet),
                  style = MaterialTheme.typography.bodySmall,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
              }

              Button(
                onClick = { onApplyVoiceToPlatform(selectedPlatform) },
                enabled = hasClips && !uiState.isOrchestrating,
                modifier =
                  Modifier
                    .fillMaxWidth()
                    .minimumInteractiveComponentSize()
                    .testTag("voice_generate_button_${selectedPlatform.name}"),
              ) {
                Icon(
                  imageVector = Icons.Default.RecordVoiceOver,
                  contentDescription = null,
                  modifier = Modifier.size(18.dp),
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                  text = stringResource(R.string.action_apply_voice_to_platform, selectedPlatform.displayName),
                  style = MaterialTheme.typography.labelMedium,
                  maxLines = 1,
                  overflow = TextOverflow.Ellipsis,
                )
              }

              uiState.lastStatusMessage?.let { statusMsg ->
                Text(
                  text = statusMsg,
                  style = MaterialTheme.typography.labelSmall,
                  color = MaterialTheme.colorScheme.secondary,
                  modifier = Modifier.testTag("voice_studio_status_message"),
                )
              }

              uiState.latestRenderPlan?.let { renderPlan ->
                Row(
                  verticalAlignment = Alignment.CenterVertically,
                  horizontalArrangement = Arrangement.spacedBy(6.dp),
                  modifier = Modifier.testTag("voice_studio_renderplan_badge"),
                ) {
                  Icon(
                    imageVector = Icons.Default.Verified,
                    contentDescription = null,
                    tint = trackColors.audioTrack,
                    modifier = Modifier.size(14.dp),
                  )
                  Text(
                    text =
                      "${stringResource(R.string.platform_audit_renderplan_ready)} · Rev ${uiState.stateRevision} · ${renderPlan.totalPlannedDurationMs}ms",
                    style = StudioTabularTypography.badgeNumeric,
                    color = trackColors.audioTrack,
                  )
                }
              }
            }
          }
        }

        // 4. Verifiable Voice Audit Breakdown
        uiState.lastVoiceNarrationAudit?.let { voiceAudit ->
          item(key = "voice_audit_card") {
            VoiceNarrationAuditSection(voiceAudit = voiceAudit)
          }
        }
      }
    }
  }
}

@Composable
private fun StudioStatePill(
  title: String,
  state: EngineAvailabilityState,
  color: Color,
  modifier: Modifier = Modifier,
) {
  Surface(
    color = color.copy(alpha = 0.14f),
    shape = RoundedCornerShape(8.dp),
    border = BorderStroke(1.dp, color.copy(alpha = 0.45f)),
    modifier = modifier,
  ) {
    Row(
      modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
      Box(
        modifier =
          Modifier
            .size(7.dp)
            .clip(CircleShape)
            .background(color),
      )
      Column {
        Text(
          text = title,
          style = MaterialTheme.typography.labelSmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
          maxLines = 1,
        )
        Text(
          text = state.label,
          style = MaterialTheme.typography.labelMedium,
          fontWeight = FontWeight.SemiBold,
          color = color,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
      }
    }
  }
}

@Composable
private fun ScriptPreviewCard(plan: VoiceNarrationPlan) {
  val trackColors = LocalTrackColors.current
  val accent = if (plan.shouldSpeak) trackColors.audioTrack else trackColors.markerAmber
  Surface(
    color = ObsidianVoid.copy(alpha = 0.72f),
    shape = RoundedCornerShape(10.dp),
    border = BorderStroke(1.dp, accent.copy(alpha = 0.48f)),
    modifier = Modifier.fillMaxWidth().testTag("voice_script_preview_card"),
  ) {
    Column(
      modifier = Modifier.padding(10.dp),
      verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
      ) {
        Text(
          text = "${plan.language.shortTag} · ${plan.style.displayName}",
          style = MaterialTheme.typography.labelMedium,
          fontWeight = FontWeight.SemiBold,
          color = accent,
        )
        Text(
          text =
            stringResource(
              R.string.studio_preview_budget_badge,
              plan.generatedWordCount,
              plan.wordBudget.maxWords,
              String.format(Locale.US, "%.1fs", plan.wordBudget.effectiveDurationMs / 1000.0),
            ),
          style = StudioTabularTypography.badgeNumeric,
          color = accent,
        )
      }
      Text(
        text = plan.omissionReason ?: plan.decisionReason,
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
      )
      if (plan.manualHookPreserved) {
        Text(
          text = stringResource(R.string.platform_audit_hook_preserved),
          style = StudioTabularTypography.badgeNumeric,
          color = MaterialTheme.colorScheme.tertiary,
        )
      }
      plan.segments.forEach { seg ->
        Text(
          text =
            "[${seg.role.displayName} ${String.format(Locale.US, "%.1fs", seg.startMs / 1000.0)}–" +
              "${String.format(Locale.US, "%.1fs", seg.endMs / 1000.0)}] ${seg.text}",
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurface,
        )
      }
    }
  }
}

@Composable
private fun stateAccentColor(state: EngineAvailabilityState): Color {
  val trackColors = LocalTrackColors.current
  return when (state) {
    EngineAvailabilityState.ACTIVE -> trackColors.audioTrack
    EngineAvailabilityState.VOICE_NOT_DOWNLOADED -> trackColors.markerAmber
    EngineAvailabilityState.DISABLED -> MaterialTheme.colorScheme.onSurfaceVariant
    EngineAvailabilityState.ERROR -> MaterialTheme.colorScheme.error
  }
}
