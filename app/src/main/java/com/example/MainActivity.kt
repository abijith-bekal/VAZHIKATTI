package com.example

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.ai.configureAppCheck
import com.example.ui.LiveMonitorViewModel
import com.example.ui.screens.CameraPermissionScreen
import com.example.ui.screens.LiveMonitorScreen
import com.example.ui.theme.PiSightTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // STEP 1: Configure App Check with launch intent before UI, ViewModels, or Firebase calls
        configureAppCheck(this, intent)

        enableEdgeToEdge()
        setContent {
            val vm: LiveMonitorViewModel = viewModel()
            val settings by vm.settings.collectAsStateWithLifecycle()
            val isMonitoring by vm.isMonitoring.collectAsStateWithLifecycle()
            val aiStatus by vm.aiStatus.collectAsStateWithLifecycle()
            val isSpeaking by vm.isSpeaking.collectAsStateWithLifecycle()
            val history by vm.history.collectAsStateWithLifecycle()
            val framesSent by vm.framesSent.collectAsStateWithLifecycle()

            var hasCameraPermission by remember {
                mutableStateOf(
                    ContextCompat.checkSelfPermission(
                        this,
                        Manifest.permission.CAMERA
                    ) == PackageManager.PERMISSION_GRANTED
                )
            }
            var permanentlyDenied by remember { mutableStateOf(false) }

            val permissionLauncher = rememberLauncherForActivityResult(
                ActivityResultContracts.RequestMultiplePermissions()
            ) { results ->
                val granted = results[Manifest.permission.CAMERA] == true
                hasCameraPermission = granted
                permanentlyDenied = !granted && !ActivityCompat.shouldShowRequestPermissionRationale(
                    this,
                    Manifest.permission.CAMERA
                )
            }

            PiSightTheme(highContrastDark = true) {
                if (hasCameraPermission) {
                    LiveMonitorScreen(
                        settings = settings,
                        isMonitoring = isMonitoring,
                        aiStatus = aiStatus,
                        isSpeaking = isSpeaking,
                        history = history,
                        framesSent = framesSent,
                        onAttachFrameProvider = { vm.attachFrameProvider(it) },
                        onToggleMonitoring = { vm.toggleMonitoring() },
                        onDescribeNow = { vm.describeNow() },
                        onAskQuestion = { vm.askQuestionWithCamera(it) },
                        onSelectMode = { vm.selectMode(it) },
                        onFlipCamera = { vm.toggleCameraFacing() },
                        onStopSpeaking = { vm.stopSpeaking() },
                        onReplayText = { vm.replayText(it) },
                        onIntervalChange = { vm.setIntervalSeconds(it) },
                        onAutoSpeakChange = { vm.setAutoSpeak(it) },
                        onSpeechRateChange = { vm.setSpeechRate(it) },
                        onSkipUnchangedChange = { vm.setSkipUnchangedScenes(it) },
                        onHapticChange = { vm.setHapticOnHazard(it) },
                        onClearHistory = { vm.clearHistory() },
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    CameraPermissionScreen(
                        permanentlyDenied = permanentlyDenied,
                        onRequestPermission = {
                            permissionLauncher.launch(
                                arrayOf(
                                    Manifest.permission.CAMERA,
                                    Manifest.permission.RECORD_AUDIO
                                )
                            )
                        },
                        onOpenSettings = {
                            startActivity(
                                Intent(
                                    Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                    Uri.fromParts("package", packageName, null)
                                )
                            )
                        },
                        modifier = Modifier.fillMaxSize()
                    )
                }
            }
        }
    }
}
