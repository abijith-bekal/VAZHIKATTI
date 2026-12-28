package com.example.ui.screens

import android.app.Activity
import android.content.Intent
import android.speech.RecognizerIntent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Cameraswitch
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.VolumeOff
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.R
import com.example.data.MonitorSettings
import com.example.data.MonitoringMode
import com.example.ui.LiveAiStatus
import com.example.ui.MonitorEntry
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LiveMonitorScreen(
    settings: MonitorSettings,
    isMonitoring: Boolean,
    aiStatus: LiveAiStatus,
    isSpeaking: Boolean,
    history: List<MonitorEntry>,
    framesSent: Int,
    onAttachFrameProvider: (() -> android.graphics.Bitmap?) -> Unit,
    onToggleMonitoring: () -> Unit,
    onDescribeNow: () -> Unit,
    onAskQuestion: (String) -> Unit,
    onSelectMode: (MonitoringMode) -> Unit,
    onFlipCamera: () -> Unit,
    onStopSpeaking: () -> Unit,
    onReplayText: (String) -> Unit,
    onIntervalChange: (Int) -> Unit,
    onAutoSpeakChange: (Boolean) -> Unit,
    onSpeechRateChange: (Float) -> Unit,
    onSkipUnchangedChange: (Boolean) -> Unit,
    onHapticChange: (Boolean) -> Unit,
    onClearHistory: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val isPreview = LocalInspectionMode.current

    var previewViewRef by remember { mutableStateOf<PreviewView?>(null) }
    var showSettingsSheet by remember { mutableStateOf(false) }
    var showHistorySheet by remember { mutableStateOf(false) }
    var typedQuestion by remember { mutableStateOf("") }

    val voiceLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val spoken = result.data
                ?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
                ?.firstOrNull()
            if (!spoken.isNullOrBlank()) {
                onAskQuestion(spoken)
            }
        }
    }

    // Expose live upright PreviewView bitmap to the ViewModel monitoring loop
    DisposableEffect(previewViewRef) {
        onAttachFrameProvider {
            try {
                previewViewRef?.bitmap
            } catch (_: Exception) {
                null
            }
        }
        onDispose {
            onAttachFrameProvider { null }
        }
    }

    // Bind / rebind CameraX Preview whenever facing flips
    LaunchedEffect(previewViewRef, settings.useBackCamera, isPreview) {
        if (isPreview) return@LaunchedEffect
        val pv = previewViewRef ?: return@LaunchedEffect
        val future = ProcessCameraProvider.getInstance(context)
        future.addListener({
            runCatching {
                val cameraProvider = future.get()
                val preview = Preview.Builder().build().also {
                    it.surfaceProvider = pv.surfaceProvider
                }
                val selector = if (settings.useBackCamera) {
                    CameraSelector.DEFAULT_BACK_CAMERA
                } else {
                    CameraSelector.DEFAULT_FRONT_CAMERA
                }
                cameraProvider.unbindAll()
                cameraProvider.bindToLifecycle(lifecycleOwner, selector, preview)
            }
        }, ContextCompat.getMainExecutor(context))
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Color.Black)
    ) {
        // Full-bleed Live Camera Preview
        if (!isPreview) {
            AndroidView(
                factory = { ctx ->
                    PreviewView(ctx).apply {
                        scaleType = PreviewView.ScaleType.FILL_CENTER
                        implementationMode = PreviewView.ImplementationMode.COMPATIBLE
                        previewViewRef = this
                    }
                },
                update = { pv ->
                    if (previewViewRef !== pv) previewViewRef = pv
                },
                modifier = Modifier.fillMaxSize()
            )
        } else {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(MaterialTheme.colorScheme.background),
                contentAlignment = Alignment.Center
            ) {
                Text("Live Camera Preview", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }

        // Top subtle scrim for crisp contrast
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(140.dp)
                .align(Alignment.TopCenter)
                .background(
                    Brush.verticalGradient(
                        listOf(Color.Black.copy(alpha = 0.72f), Color.Transparent)
                    )
                )
        )

        // Bottom subtle scrim for accessible HUD controls
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(340.dp)
                .align(Alignment.BottomCenter)
                .background(
                    Brush.verticalGradient(
                        listOf(Color.Transparent, Color.Black.copy(alpha = 0.88f))
                    )
                )
        )

        // TOP HUD BAR
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.TopCenter)
                .windowInsetsPadding(WindowInsets.statusBars)
                .padding(horizontal = 14.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            StatusPill(
                label = when {
                    aiStatus is LiveAiStatus.Analyzing -> "GEMINI LOOKING…"
                    isMonitoring -> "MONITORING • ${settings.intervalSeconds}s"
                    else -> "PAUSED"
                },
                accentColor = when {
                    aiStatus is LiveAiStatus.Error -> MaterialTheme.colorScheme.error
                    aiStatus is LiveAiStatus.Analyzing -> MaterialTheme.colorScheme.tertiary
                    isMonitoring -> MaterialTheme.colorScheme.secondary
                    else -> MaterialTheme.colorScheme.primary
                },
                isPulsing = isMonitoring || aiStatus is LiveAiStatus.Analyzing
            )

            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                OverlayIconButton(
                    icon = Icons.Default.Cameraswitch,
                    contentDescription = stringResource(R.string.cd_flip_camera),
                    testTag = "flip_camera_button",
                    onClick = onFlipCamera
                )
                OverlayIconButton(
                    icon = Icons.Default.History,
                    contentDescription = stringResource(R.string.cd_history),
                    testTag = "open_history_button",
                    onClick = { showHistorySheet = true }
                )
                OverlayIconButton(
                    icon = Icons.Default.Settings,
                    contentDescription = stringResource(R.string.cd_settings),
                    testTag = "open_settings_button",
                    onClick = { showSettingsSheet = true }
                )
            }
        }

        // BOTTOM ACCESSIBLE HUD
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.BottomCenter)
                .windowInsetsPadding(WindowInsets.navigationBars)
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Live AI Caption Card
            AnimatedVisibility(
                visible = aiStatus !is LiveAiStatus.Idle,
                enter = fadeIn(),
                exit = fadeOut()
            ) {
                val accent = when (aiStatus) {
                    is LiveAiStatus.Error -> MaterialTheme.colorScheme.error
                    is LiveAiStatus.Ready -> when (aiStatus.urgency) {
                        "CRITICAL" -> MaterialTheme.colorScheme.error
                        "HIGH" -> MaterialTheme.colorScheme.tertiary
                        else -> MaterialTheme.colorScheme.secondary
                    }
                    else -> MaterialTheme.colorScheme.primary
                }
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.90f),
                    border = BorderStroke(1.dp, accent.copy(alpha = 0.65f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .semantics { liveRegion = LiveRegionMode.Polite }
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.AutoAwesome,
                                    contentDescription = null,
                                    tint = accent,
                                    modifier = Modifier.size(16.dp)
                                )
                                Text(
                                    text = when (aiStatus) {
                                        is LiveAiStatus.Analyzing -> "Analyzing frame…"
                                        is LiveAiStatus.Streaming -> "Gemini answering…"
                                        is LiveAiStatus.Ready -> "${settings.mode.shortLabel} • ${aiStatus.urgency}"
                                        is LiveAiStatus.Skipped -> "Scene unchanged (${"%.1f".format(aiStatus.deltaPercent)}% Δ)"
                                        is LiveAiStatus.Error -> "Alert"
                                        LiveAiStatus.Idle -> ""
                                    },
                                    style = MaterialTheme.typography.labelMedium,
                                    color = accent
                                )
                            }
                            if (isSpeaking) {
                                IconButton(
                                    onClick = onStopSpeaking,
                                    modifier = Modifier.testTag("stop_tts_hud_button")
                                ) {
                                    Icon(
                                        Icons.Default.VolumeOff,
                                        contentDescription = stringResource(R.string.cd_stop_speech),
                                        tint = MaterialTheme.colorScheme.tertiary
                                    )
                                }
                            } else if (aiStatus is LiveAiStatus.Ready) {
                                IconButton(
                                    onClick = { onReplayText(aiStatus.text) },
                                    modifier = Modifier.testTag("replay_tts_hud_button")
                                ) {
                                    Icon(
                                        Icons.Default.VolumeUp,
                                        contentDescription = stringResource(R.string.cd_replay),
                                        tint = accent
                                    )
                                }
                            }
                        }

                        val displayText = when (aiStatus) {
                            is LiveAiStatus.Analyzing -> "Checking what is in front of the camera…"
                            is LiveAiStatus.Streaming -> aiStatus.text
                            is LiveAiStatus.Ready -> aiStatus.text
                            is LiveAiStatus.Skipped -> "Holding steady — no major change detected since last check."
                            is LiveAiStatus.Error -> aiStatus.message
                            LiveAiStatus.Idle -> ""
                        }
                        Text(
                            text = displayText,
                            style = MaterialTheme.typography.bodyLarge,
                            color = if (aiStatus is LiveAiStatus.Error) MaterialTheme.colorScheme.error
                            else MaterialTheme.colorScheme.onSurface
                        )
                        if (aiStatus is LiveAiStatus.Ready && aiStatus.detectedText.isNotBlank()) {
                            Text(
                                text = "Text: \"${aiStatus.detectedText}\"",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                }
            }

            // Mode Chips
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                MonitoringMode.entries.forEach { mode ->
                    val selected = settings.mode == mode
                    FilterChip(
                        selected = selected,
                        onClick = { onSelectMode(mode) },
                        label = { Text(mode.shortLabel) },
                        colors = FilterChipDefaults.filterChipColors(
                            containerColor = Color.Black.copy(alpha = 0.55f),
                            labelColor = Color.White,
                            selectedContainerColor = MaterialTheme.colorScheme.primary,
                            selectedLabelColor = MaterialTheme.colorScheme.onPrimary
                        ),
                        border = FilterChipDefaults.filterChipBorder(
                            enabled = true,
                            selected = selected,
                            borderColor = Color.White.copy(alpha = 0.25f)
                        ),
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("mode_${mode.name.lowercase()}")
                    )
                }
            }

            // Primary Action Controls
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Button(
                    onClick = onToggleMonitoring,
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 58.dp)
                        .testTag("toggle_live_monitor_button"),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (isMonitoring) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                        contentColor = if (isMonitoring) MaterialTheme.colorScheme.onError else MaterialTheme.colorScheme.onPrimary
                    )
                ) {
                    Icon(
                        imageVector = if (isMonitoring) Icons.Default.Pause else Icons.Default.PlayArrow,
                        contentDescription = null,
                        modifier = Modifier.size(24.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = if (isMonitoring) stringResource(R.string.btn_pause) else stringResource(R.string.btn_start),
                        style = MaterialTheme.typography.titleMedium
                    )
                }

                // Instant Describe Button
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.secondary.copy(alpha = 0.6f))
                ) {
                    IconButton(
                        onClick = onDescribeNow,
                        modifier = Modifier
                            .size(58.dp)
                            .testTag("describe_now_button")
                    ) {
                        Icon(
                            Icons.Default.AutoAwesome,
                            contentDescription = stringResource(R.string.btn_describe),
                            tint = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.size(26.dp)
                        )
                    }
                }

                // Voice Ask Button
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.tertiaryContainer,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.tertiary.copy(alpha = 0.6f))
                ) {
                    IconButton(
                        onClick = {
                            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                                putExtra(RecognizerIntent.EXTRA_PROMPT, "Ask Gemini about what you see…")
                            }
                            runCatching { voiceLauncher.launch(intent) }.onFailure {
                                onDescribeNow()
                            }
                        },
                        modifier = Modifier
                            .size(58.dp)
                            .testTag("ask_voice_button")
                    ) {
                        Icon(
                            Icons.Default.Mic,
                            contentDescription = stringResource(R.string.btn_ask_voice),
                            tint = MaterialTheme.colorScheme.onTertiaryContainer,
                            modifier = Modifier.size(26.dp)
                        )
                    }
                }
            }
        }
    }

    // Settings Modal Sheet
    if (showSettingsSheet) {
        ModalBottomSheet(
            onDismissRequest = { showSettingsSheet = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = MaterialTheme.colorScheme.surface
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Text(
                    text = "Monitoring Settings",
                    style = MaterialTheme.typography.headlineSmall,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = "Frames analyzed this session: $framesSent",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary
                )

                Text(
                    text = "Check Interval: every ${settings.intervalSeconds} seconds",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Slider(
                    value = settings.intervalSeconds.toFloat(),
                    onValueChange = { onIntervalChange(it.roundToInt()) },
                    valueRange = 3f..20f,
                    steps = 16,
                    modifier = Modifier.testTag("interval_slider")
                )

                Text(
                    text = "Speech Speed: ${"%.1f".format(settings.speechRate)}×",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Slider(
                    value = settings.speechRate,
                    onValueChange = onSpeechRateChange,
                    valueRange = 0.7f..1.6f,
                    modifier = Modifier.testTag("speech_speed_slider")
                )

                SheetToggleRow("Speak answers aloud", "Reads descriptions via speaker or Bluetooth earbuds", settings.autoSpeak, onAutoSpeakChange)
                SheetToggleRow("Skip unchanged scenes", "Saves data and stops repetitive announcements", settings.skipUnchangedScenes, onSkipUnchangedChange)
                SheetToggleRow("Haptic pulse on hazards", "Vibrates on CRITICAL safety alerts", settings.hapticOnHazard, onHapticChange)

                Spacer(Modifier.height(16.dp))
            }
        }
    }

    // History & Ask Text Sheet
    if (showHistorySheet) {
        ModalBottomSheet(
            onDismissRequest = { showHistorySheet = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = MaterialTheme.colorScheme.surface
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Recent Help & Q&A",
                        style = MaterialTheme.typography.headlineSmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    if (history.isNotEmpty()) {
                        IconButton(onClick = onClearHistory) {
                            Icon(Icons.Default.DeleteOutline, contentDescription = "Clear history")
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = typedQuestion,
                        onValueChange = { typedQuestion = it },
                        label = { Text("Ask about what's on camera") },
                        singleLine = true,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("ask_text_input")
                    )
                    Button(
                        onClick = {
                            if (typedQuestion.isNotBlank()) {
                                onAskQuestion(typedQuestion)
                                typedQuestion = ""
                                showHistorySheet = false
                            }
                        },
                        modifier = Modifier
                            .heightIn(min = 52.dp)
                            .testTag("send_question_button")
                    ) {
                        Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "Ask Gemini")
                    }
                }

                if (history.isEmpty()) {
                    Text(
                        text = "No descriptions yet. Start monitoring or tap the sparkle button to describe what is in front of your camera.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(vertical = 20.dp)
                    )
                } else {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 360.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        items(history, key = { it.id }) { entry ->
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    modifier = Modifier.padding(12.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = "${entry.modeLabel} • ${formatTime(entry.timestampMs)}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.primary
                                        )
                                        IconButton(onClick = { onReplayText(entry.response) }) {
                                            Icon(
                                                Icons.Default.VolumeUp,
                                                contentDescription = "Replay",
                                                modifier = Modifier.size(18.dp)
                                            )
                                        }
                                    }
                                    if (entry.question.isNotBlank()) {
                                        Text(
                                            text = "You: ${entry.question}",
                                            style = MaterialTheme.typography.labelMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    Text(
                                        text = entry.response,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = if (entry.isError) MaterialTheme.colorScheme.error
                                        else MaterialTheme.colorScheme.onSurface
                                    )
                                }
                            }
                        }
                    }
                }
                Spacer(Modifier.height(16.dp))
            }
        }
    }
}

@Composable
private fun OverlayIconButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    contentDescription: String,
    testTag: String,
    onClick: () -> Unit
) {
    Surface(
        shape = CircleShape,
        color = Color.Black.copy(alpha = 0.55f),
        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.2f))
    ) {
        IconButton(
            onClick = onClick,
            modifier = Modifier.testTag(testTag)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                tint = Color.White
            )
        }
    }
}

@Composable
private fun SheetToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(text = title, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface)
            Text(text = subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

private fun formatTime(tsMs: Long): String =
    SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date(tsMs))
