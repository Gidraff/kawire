package com.github.ka_wire

import android.Manifest
import android.content.pm.PackageManager
import android.os.Bundle
import android.widget.Toast
import be.tarsos.dsp.io.android.AudioDispatcherFactory
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Button
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
//import be.tarsos.dsp.io.jvm.AudioDispatcherFactory
import be.tarsos.dsp.pitch.PitchDetectionHandler
import be.tarsos.dsp.pitch.PitchProcessor
import com.github.ka_wire.ui.theme.KawireTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch


data class KawireUiState(
    val frequency: Float = 0f,
    val noteName: String = "-",
    val centerOffset: Float = 0f,
    val isPermissionGranted: Boolean = false,
)


class KawireViewModel: ViewModel() {
    private val _uiState = MutableStateFlow(KawireUiState())
    val uiState = _uiState.asStateFlow()

    fun startListening() {
        val sampleRate = 44100
        val bufferSize = 1024
        val overlap = 0

        val dispatcher = AudioDispatcherFactory.fromDefaultMicrophone(
            sampleRate,
            bufferSize,
            overlap
        )

        val pdh = PitchDetectionHandler{ result, _ ->
            val pitch = result.pitch
            if (pitch != -1f) {
                updateKawireState(pitch)
            }
        }

        val pitchProcessor = PitchProcessor(
            PitchProcessor.PitchEstimationAlgorithm.YIN,
            sampleRate.toFloat(),
            bufferSize,
            pdh
        )

        dispatcher.addAudioProcessor(pitchProcessor)

        viewModelScope.launch(Dispatchers.Default) {
            dispatcher.run()
        }

    }
    private fun updateKawireState(frequency: Float) {
        if (frequency < 20f || frequency > 2000f) return
        val noteNames = arrayOf("C", "C#", "D", "D#", "E", "F", "F#", "G", "G#", "A", "A#", "B")

        val midNote = 12 * (Math.log((frequency / 440.0)) / Math.log(2.0)) + 69
        val roundedMidi = Math.round(midNote).toInt()

        val noteName = noteNames[roundedMidi % 12]
        val octave = (roundedMidi / 12) - 1

        // Calculate 'cents'
        val targetFreq = 440.0 * Math.pow(2.0, (roundedMidi - 69) / 12.0)
        val cents = (1200 * (Math.log(frequency / targetFreq) / Math.log(2.0))).toFloat()


        _uiState.update { it.copy(
            frequency = frequency,
            noteName = "$noteName$octave",
            centerOffset = cents
        ) }
    }
}


class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val viewModel by viewModels<KawireViewModel>()

        setContent {
            KawireTheme {
                val state by viewModel.uiState.collectAsState()
                val context = LocalContext.current

                val launcher = rememberLauncherForActivityResult(
                    ActivityResultContracts.RequestPermission()
                ){ isGranted ->
                    if (isGranted) {
                        println("DEBUG: Permission already granted, starting...")
                        viewModel.startListening()
                    } else {
                        println("DEBUG: Permission not granted, launching dialog...")
                        Toast.makeText(context, "Microphone permission is required to tune", Toast.LENGTH_SHORT).show()
                    }
                }

                Scaffold(modifier = Modifier.fillMaxSize()) { innerPadding ->
                    KawireScreen(
                        state = state,
                        onStartClick = {
                            val check = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO)
                            if (check == PackageManager.PERMISSION_GRANTED) {
                                viewModel.startListening()
                            } else {
                                launcher.launch(Manifest.permission.RECORD_AUDIO)
                            }
                                       },
                        modifier = Modifier.padding(innerPadding)
                    )
                }
            }
        }
    }
}


@Composable
fun KawireGauge(offset: Float, modifier: Modifier = Modifier) {
    val animatedOffset by animateFloatAsState(targetValue= offset, label="needle")
    Box(contentAlignment=  Alignment.Center, modifier = modifier.size(300.dp)){
        Canvas(modifier = Modifier.fillMaxSize()) {
            val center = Offset(size.width / 2, size.height / 2)
            val radius = size.width / 2

            drawArc(
                color = Color.LightGray,
                startAngle = 180f,
                sweepAngle = 180f,
                useCenter = false,
                style = androidx.compose.ui.graphics.drawscope.Stroke(width = 10f)
            )

            drawLine(
                color = Color.Green,
                start = Offset(size.width / 2, size.height - radius),
                end = Offset(size.width / 2, size.height - (radius * 0.8f)),
                strokeWidth = 8f
            )

            val rotationAngle = (animatedOffset).coerceIn(-50f, 50f)

            rotate(degrees = rotationAngle, pivot = center) {
                drawLine(
                    color = if (Math.abs(offset) < 3) Color.Green else Color.Red,
                    start = center,
                    end = Offset(size.width / 2, size.height - (radius * 0.9f)),
                    strokeWidth = 6f,
                    cap = StrokeCap.Round
                )
            }

        }
    }
}

@Composable
fun KawireScreen(
    state: KawireUiState,
    onStartClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column (
        modifier = modifier.fillMaxSize().padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.SpaceEvenly
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(text = state.noteName, style = androidx.compose.material3.MaterialTheme.typography.displayLarge)
            Text(text = "${"%.2f".format(state.frequency)} Hz")
        }
        KawireGauge(offset = state.centerOffset)
        Button(onClick = onStartClick, modifier = Modifier.fillMaxWidth().height(56.dp)) {
            Text("Start Tuning")
        }
    }
}

@Preview(showBackground = true)
@Composable
fun KawireScreenPreview() {
    KawireTheme {
        KawireScreen(
            state = KawireUiState(),
            onStartClick = {}
        )
    }
}