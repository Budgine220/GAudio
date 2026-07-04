package com.example

import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.ui.theme.*

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState);
        enableEdgeToEdge();
        setContent {
            MyApplicationTheme {
                Scaffold(
                    modifier = Modifier.fillMaxSize()
                ) { innerPadding ->
                    SpatialAudioScreen(
                        modifier = Modifier.padding(innerPadding)
                    )
                }
            }
        }
    }
}

@Composable
fun SpatialAudioScreen(
    modifier: Modifier = Modifier,
    viewModel: MainViewModel = viewModel()
) {
    val context = LocalContext.current

    // Observe state from ViewModel
    val selectedAudioUri by viewModel.selectedAudioUri.collectAsState()
    val audioName by viewModel.audioName.collectAsState()
    val audioDurationMs by viewModel.audioDurationMs.collectAsState()
    val currentPlaybackPos by viewModel.currentPlaybackPos.collectAsState()
    val isPlaying by viewModel.isPlaying.collectAsState()
    val isProcessing by viewModel.isProcessing.collectAsState()
    val processingProgress by viewModel.processingProgress.collectAsState()

    val roomSize by viewModel.roomSize.collectAsState()
    val reverbMix by viewModel.reverbMix.collectAsState()
    val stereoWidth by viewModel.stereoWidth.collectAsState()
    val selectedPreset by viewModel.selectedPreset.collectAsState()
    val isProcessedUpToDate by viewModel.isProcessedUpToDate.collectAsState()
    val error by viewModel.error.collectAsState()
    val exportSuccessMessage by viewModel.exportSuccessMessage.collectAsState()

    // Ensure demo synthesizer is compiled on load
    LaunchedEffect(Unit) {
        viewModel.ensureDemoReady(context)
    }

    // Launchers for importing file
    val filePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri: Uri? ->
        if (uri != null) {
            viewModel.onAudioSelected(uri, context)
        }
    }

    // Show toast for errors
    LaunchedEffect(error) {
        error?.let {
            Toast.makeText(context, it, Toast.LENGTH_LONG).show()
            viewModel.dismissError()
        }
    }

    // Show toast for exports
    LaunchedEffect(exportSuccessMessage) {
        exportSuccessMessage?.let {
            Toast.makeText(context, it, Toast.LENGTH_LONG).show()
            viewModel.dismissExportSuccess()
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(ElegantDarkBg)
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
            contentPadding = PaddingValues(bottom = 32.dp, top = 16.dp)
        ) {
            // App Title / Top Bar
            item {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 8.dp)
                ) {
                    Text(
                        text = "GAUDIO",
                        fontSize = 26.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = ElegantDarkPrimary,
                        letterSpacing = 2.5.sp,
                        fontFamily = FontFamily.SansSerif
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = "Acoustic Tuning Studio",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Normal,
                        color = ElegantDarkTextSecondary
                    )
                }
            }

            // Input File Info
            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(ElegantDarkCard, RoundedCornerShape(20.dp))
                        .border(1.dp, ElegantDarkOutline, RoundedCornerShape(20.dp))
                        .padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(48.dp)
                            .background(ElegantDarkOutline, RoundedCornerShape(12.dp)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.Audiotrack,
                            contentDescription = "Audio icon",
                            tint = ElegantDarkPrimary,
                            modifier = Modifier.size(24.dp)
                        )
                    }
                    Spacer(modifier = Modifier.width(16.dp))
                    Column(
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(
                            text = audioName,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Medium,
                            color = ElegantDarkText,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = if (selectedAudioUri == null) "Synthesizer • 12s" else "External • HQ WAV • ${(audioDurationMs/1000)}s",
                            fontSize = 11.sp,
                            color = ElegantDarkTextMuted
                        )
                    }
                    Button(
                        onClick = { filePickerLauncher.launch("audio/*") },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = ElegantDarkOutline,
                            contentColor = ElegantDarkText
                        ),
                        shape = RoundedCornerShape(12.dp),
                        contentPadding = PaddingValues(horizontal = 12.dp),
                        modifier = Modifier
                            .height(36.dp)
                            .testTag("select_file_button")
                    ) {
                        Text("Import", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }

            // Advanced DSP Configurations
            item {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(ElegantDarkCard, RoundedCornerShape(24.dp))
                        .border(1.dp, ElegantDarkOutline, RoundedCornerShape(24.dp))
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "TUNING",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            color = ElegantDarkPrimary,
                            letterSpacing = 1.5.sp
                        )
                        Icon(
                            imageVector = Icons.Default.Tune,
                            contentDescription = "DSP Settings",
                            tint = ElegantDarkTextMuted,
                            modifier = Modifier.size(16.dp)
                        )
                    }

                    // Reverb Size (Room size)
                    Column {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text("Room Dimension", fontSize = 13.sp, color = ElegantDarkTextSecondary)
                            Text("${(roomSize * 100).toInt()} m³", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = ElegantDarkPrimary)
                        }
                        Slider(
                            value = roomSize,
                            onValueChange = { viewModel.setRoomSize(it) },
                            valueRange = 0.05f..1.0f,
                            colors = SliderDefaults.colors(
                                thumbColor = ElegantDarkPrimary,
                                activeTrackColor = ElegantDarkPrimary,
                                inactiveTrackColor = ElegantDarkOutline
                            ),
                            modifier = Modifier.testTag("room_size_slider")
                        )
                    }

                    // Reverb Mix
                    Column {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text("Diffusion Intensity", fontSize = 13.sp, color = ElegantDarkTextSecondary)
                            Text("${(reverbMix * 100).toInt()}%", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = ElegantDarkPrimary)
                        }
                        Slider(
                            value = reverbMix,
                            onValueChange = { viewModel.setReverbMix(it) },
                            valueRange = 0.0f..0.9f,
                            colors = SliderDefaults.colors(
                                thumbColor = ElegantDarkPrimary,
                                activeTrackColor = ElegantDarkPrimary,
                                inactiveTrackColor = ElegantDarkOutline
                            ),
                            modifier = Modifier.testTag("reverb_mix_slider")
                        )
                    }

                    // Stereo Width
                    Column {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text("Stereo Immersion Field", fontSize = 13.sp, color = ElegantDarkTextSecondary)
                            Text("${"%.1f".format(stereoWidth)}x", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = ElegantDarkPrimary)
                        }
                        Slider(
                            value = stereoWidth,
                            onValueChange = { viewModel.setStereoWidth(it) },
                            valueRange = 0.5f..3.0f,
                            colors = SliderDefaults.colors(
                                thumbColor = ElegantDarkPrimary,
                                activeTrackColor = ElegantDarkPrimary,
                                inactiveTrackColor = ElegantDarkOutline
                            ),
                            modifier = Modifier.testTag("stereo_width_slider")
                        )
                    }
                }
            }

            // Synthesize Status & Controls
            item {
                Box(
                    modifier = Modifier.fillMaxWidth()
                ) {
                    if (isProcessing) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(ElegantDarkCard, RoundedCornerShape(20.dp))
                                .border(1.dp, ElegantDarkOutline, RoundedCornerShape(20.dp))
                                .padding(16.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text(
                                "SYNTHESIZING TUNING",
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                                color = ElegantDarkPrimary,
                                letterSpacing = 2.sp
                            )
                            Spacer(modifier = Modifier.height(12.dp))
                            LinearProgressIndicator(
                                progress = { processingProgress },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(6.dp)
                                    .clip(CircleShape),
                                color = ElegantDarkPrimary,
                                trackColor = ElegantDarkOutline,
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            Text(
                                "${(processingProgress * 100).toInt()}% completed",
                                fontSize = 11.sp,
                                color = ElegantDarkTextMuted
                            )
                        }
                    } else if (!isProcessedUpToDate) {
                        Button(
                            onClick = { viewModel.processCurrentSelection(context) },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = ElegantDarkPrimary,
                                contentColor = ElegantDarkOnPrimary
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(56.dp)
                                .testTag("synthesize_button"),
                            shape = RoundedCornerShape(20.dp)
                        ) {
                            Icon(imageVector = Icons.Default.SettingsInputComponent, contentDescription = null)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Apply Tuning", fontWeight = FontWeight.Bold, fontSize = 15.sp)
                        }
                    }
                }
            }

            // Real-Time Playback controller
            item {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(ElegantDarkCard, RoundedCornerShape(24.dp))
                        .border(1.dp, ElegantDarkOutline, RoundedCornerShape(24.dp))
                        .padding(16.dp)
                ) {
                    Text(
                        "PREVIEW",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        color = ElegantDarkTextSecondary,
                        letterSpacing = 1.5.sp
                    )
                    Spacer(modifier = Modifier.height(12.dp))

                    // Duration Seek bar
                    Slider(
                        value = currentPlaybackPos.toFloat(),
                        onValueChange = { viewModel.seekTo(it) },
                        valueRange = 0f..audioDurationMs.toFloat().coerceAtLeast(1f),
                        colors = SliderDefaults.colors(
                            thumbColor = ElegantDarkPrimary,
                            activeTrackColor = ElegantDarkPrimary,
                            inactiveTrackColor = ElegantDarkOutline
                        ),
                        modifier = Modifier.testTag("playback_progress_slider")
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = formatMs(currentPlaybackPos),
                            fontSize = 11.sp,
                            color = ElegantDarkTextMuted
                        )
                        Text(
                            text = formatMs(audioDurationMs),
                            fontSize = 11.sp,
                            color = ElegantDarkTextMuted
                        )
                    }

                    Spacer(modifier = Modifier.height(8.dp))

                    // Playback button row
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(
                            onClick = { viewModel.stopPlayback() },
                            modifier = Modifier
                                .background(ElegantDarkOutline, CircleShape)
                                .size(44.dp)
                                .testTag("stop_button")
                        ) {
                            Icon(
                                imageVector = Icons.Default.Stop,
                                contentDescription = "Stop playback",
                                tint = ElegantDarkText
                            )
                        }

                        Spacer(modifier = Modifier.width(16.dp))

                        IconButton(
                            onClick = { viewModel.playPause() },
                            modifier = Modifier
                                .background(ElegantDarkPrimary, CircleShape)
                                .size(64.dp)
                                .testTag("play_button")
                        ) {
                            Icon(
                                imageVector = if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                                contentDescription = if (isPlaying) "Pause" else "Play",
                                tint = ElegantDarkOnPrimary,
                                modifier = Modifier.size(36.dp)
                            )
                        }
                    }
                }
            }

            // Primary export functions
            item {
                Button(
                    onClick = { viewModel.exportToDeviceMusic(context) },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = ElegantDarkPrimary,
                        contentColor = ElegantDarkOnPrimary
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(56.dp)
                        .testTag("export_button"),
                    shape = RoundedCornerShape(16.dp)
                ) {
                    Icon(imageVector = Icons.Default.FileDownload, contentDescription = null)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Export MP3", fontWeight = FontWeight.Bold, fontSize = 16.sp)
                }
            }
        }
    }
}

private fun formatMs(ms: Int): String {
    val totalSeconds = ms / 1000
    val minutes = totalSeconds / 60
    val seconds = totalSeconds % 60
    return String.format("%d:%02d", minutes, seconds)
}

