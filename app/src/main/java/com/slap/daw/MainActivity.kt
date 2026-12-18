package com.slap.daw

import android.Manifest
import android.content.pm.PackageManager
import android.os.Bundle
import java.io.File
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.runtime.toMutableStateList
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val Bg = Color(0xFF070C09)
private val Panel = Color(0xFF0D1711)
private val Panel2 = Color(0xFF14231A)
private val Line = Color(0xFF294333)
private val Green = Color(0xFFB7F36B)
private val Muted = Color(0xFF8A9B8F)
private val White = Color(0xFFF0F5EF)
private val Red = Color(0xFFFF6B70)

private fun <T : Any> snapshotStateListSaver() = listSaver<SnapshotStateList<T>, T>(
    save = { stateList -> stateList.toList() },
    restore = { restored -> restored.toMutableStateList() }
)

private fun buildMidiSequence(notes: List<String>, velocities: List<Int>): List<MidiSequenceNote> =
    notes.mapNotNull { encoded ->
        val parts = encoded.split(":")
        val row = parts.getOrNull(0)?.toIntOrNull() ?: return@mapNotNull null
        val step = parts.getOrNull(1)?.toIntOrNull() ?: return@mapNotNull null
        if (row !in 0..11 || step !in 0..15) return@mapNotNull null
        MidiSequenceNote(
            midiNote = 84 - row,
            step = step,
            velocity = velocities.getOrElse(step) { 92 }
        )
    }

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = android.graphics.Color.rgb(8,13,11)
        window.navigationBarColor = android.graphics.Color.rgb(8,13,11)
        setContent { SlapApp() }
    }
}

@Composable
fun SlapApp() {
    val context = LocalContext.current
    val initialProject = remember { ProjectPreferences.load(context) }
    val screenStateHolder = rememberSaveableStateHolder()
    val coroutineScope = rememberCoroutineScope()

    var page by rememberSaveable { mutableStateOf("ARRANGEMENT") }
    var playing by rememberSaveable { mutableStateOf(false) }
    var recording by rememberSaveable { mutableStateOf(false) }
    var selectedTrack by rememberSaveable { mutableIntStateOf(0) }
    var projectName by rememberSaveable { mutableStateOf(initialProject.name) }
    var bpm by rememberSaveable { mutableIntStateOf(initialProject.bpm) }
    var meter by rememberSaveable { mutableStateOf(initialProject.meter) }
    var keySignature by rememberSaveable { mutableStateOf(initialProject.keySignature) }
    var showSettings by rememberSaveable { mutableStateOf(false) }
    var elapsedSeconds by rememberSaveable { mutableIntStateOf(0) }
    var recordingStatus by rememberSaveable { mutableStateOf("MIC READY") }
    val microphonePermission = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            playing = false
            recording = true
            recordingStatus = "MIC STARTING"
        } else {
            recording = false
            recordingStatus = "MIC PERMISSION DENIED"
        }
    }
    val midiNotes = rememberSaveable(saver = snapshotStateListSaver<String>()) {
        initialProject.midiNotes.toMutableStateList()
    }
    val midiVelocities = rememberSaveable(saver = snapshotStateListSaver<Int>()) {
        initialProject.midiVelocities.toMutableStateList()
    }
    val audioClips = rememberSaveable(saver = snapshotStateListSaver<String>()) {
        initialProject.audioClips.toMutableStateList()
    }

    LaunchedEffect(projectName, bpm, meter, keySignature, midiNotes.toList(), midiVelocities.toList(), audioClips.toList()) {
        ProjectPreferences.save(
            context,
            ProjectMetadata(
                projectName,
                bpm,
                meter,
                keySignature,
                midiNotes.toList(),
                midiVelocities.toList(),
                audioClips.toList()
            )
        )
    }
    LaunchedEffect(playing, recording, bpm, meter) {
        if (playing) {
            val descriptors = audioClips.mapNotNull { AudioClipDescriptor.parse(it) }
            val decodedClips = withContext(Dispatchers.IO) {
                descriptors.mapNotNull { descriptor ->
                    AudioClipWave.decode(
                        File(descriptor.path),
                        descriptor.trackIndex,
                        descriptor.startStep,
                        descriptor.gain
                    )
                }
            }
            AudioEngine.setAudioClips(decodedClips)
            AudioEngine.startSequencer(buildMidiSequence(midiNotes, midiVelocities), bpm, meter)
            AudioEngine.startMetronome(bpm, meter)
        } else {
            AudioEngine.stopSequencer()
            AudioEngine.setAudioClips(emptyList())
            if (recording) AudioEngine.startMetronome(bpm, meter)
            else AudioEngine.stopMetronome()
        }
        while (playing || recording) {
            delay(1000L)
            elapsedSeconds += 1
        }
    }
    LaunchedEffect(recording) {
        if (recording) {
            val started = AudioRecorder.start(context)
            if (started) {
                recordingStatus = "REC  /  48 KHZ MONO"
                while (recording && AudioRecorder.isRecording) delay(200L)
                if (recording && !AudioRecorder.isRecording) {
                    recording = false
                    recordingStatus = "MIC STOPPED"
                }
            } else {
                recording = false
                recordingStatus = "MIC START FAILED"
            }
        } else if (AudioRecorder.isFinalizing) {
            AudioRecorder.stop()
            while (AudioRecorder.isFinalizing) delay(100L)
            recordingStatus = if (AudioRecorder.latestRecording(context) != null) {
                "TAKE SAVED  /  WAV"
            } else {
                "NO AUDIO CAPTURED"
            }
        }
    }
    LaunchedEffect(midiNotes.toList(), midiVelocities.toList()) {
        if (playing) AudioEngine.updateSequence(buildMidiSequence(midiNotes, midiVelocities))
    }
    DisposableEffect(Unit) {
        onDispose {
            AudioEngine.stopAll()
            AudioRecorder.stop()
        }
    }

    val addAudioClip: (File, (String) -> Unit) -> Unit = { source, report ->
        if (playing) {
            report("STOP PLAYBACK BEFORE INSERTING A CLIP")
        } else {
            coroutineScope.launch {
                val track = selectedTrack.coerceIn(0, 31)
                val existing = audioClips.mapNotNull { AudioClipDescriptor.parse(it) }
                val occupiedSlots = existing
                    .filter { it.trackIndex == track }
                    .map { it.startStep / 64 }
                    .toSet()
                val slot = (0..7).firstOrNull { it !in occupiedSlots }
                if (slot == null) {
                    report("SELECT ANOTHER TRACK  /  THIS TRACK IS FULL")
                } else {
                    val decoded = withContext(Dispatchers.IO) {
                        AudioClipWave.decode(source, track, slot * 64)
                    }
                    if (decoded == null) {
                        report("NEED PCM16 WAV  /  MAX 2:46 PER CLIP")
                    } else {
                        audioClips.add(decoded.descriptor.encode())
                        report("AUDIO CLIP ADDED  /  TRACK " + (track + 1) + "  /  BAR " + (slot * 4 + 1))
                    }
                }
            }
        }
    }

    val pages = listOf("ARRANGEMENT", "SESSION", "PIANO ROLL", "MIXER", "INSTRUMENTS", "EFFECTS", "BROWSER")
    BoxWithConstraints(
        Modifier.fillMaxSize().background(
            Brush.linearGradient(
                listOf(Color(0xFF111D15), Bg, Color(0xFF080D0A))
            )
        )
    ) {
        val wide = maxWidth > maxHeight
        Column(
            Modifier.fillMaxSize().padding(if (wide) 14.dp else 8.dp),
            verticalArrangement = Arrangement.spacedBy(if (wide) 10.dp else 7.dp)
        ) {
            Header(wide, projectName) { showSettings = true }
            Transport(
                playing, recording, recordingStatus,
                {
                    if (playing) {
                        playing = false
                    } else {
                        if (recording) {
                            AudioRecorder.stop()
                            recording = false
                        }
                        playing = true
                    }
                },
                {
                    if (recording) {
                        AudioRecorder.stop()
                        recording = false
                    } else if (AudioRecorder.isFinalizing) {
                        recordingStatus = "FINALIZING TAKE"
                    } else if (context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
                        playing = false
                        recording = true
                    } else {
                        microphonePermission.launch(Manifest.permission.RECORD_AUDIO)
                    }
                },
                {
                    AudioRecorder.stop()
                    playing = false
                    recording = false
                    elapsedSeconds = 0
                },
                {
                    AudioRecorder.stop()
                    playing = false
                    recording = false
                },
                bpm, meter, keySignature, elapsedSeconds, wide
            ) { showSettings = true }

            if (wide) {
                Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                    NavigationVertical(pages, page, { page = it }, Modifier.width(150.dp).fillMaxHeight())
                    Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        ProjectInfo(projectName, meter, keySignature)
                        screenStateHolder.SaveableStateProvider(page) {
                            WorkspacePage(
                            page, selectedTrack, keySignature, midiNotes, midiVelocities,
                            audioClips, recordingStatus, Modifier.weight(1f),
                            onTrackSelect = { selectedTrack = it },
                            onAddAudioClip = addAudioClip
                        )
                        }
                    }
                }
            } else {
                Navigation(pages, page, { page = it }, Modifier.fillMaxWidth())
                ProjectInfo(projectName, meter, keySignature)
                screenStateHolder.SaveableStateProvider(page) {
                    WorkspacePage(
                            page, selectedTrack, keySignature, midiNotes, midiVelocities,
                            audioClips, recordingStatus, Modifier.weight(1f),
                            onTrackSelect = { selectedTrack = it },
                            onAddAudioClip = addAudioClip
                        )
                }
            }
            Footer(wide)
        }
        if (showSettings) {
            ProjectSettingsDialog(
                projectName = projectName,
                onNameChange = { projectName = it },
                bpm = bpm,
                onBpmChange = { bpm = it },
                meter = meter,
                onMeterChange = { meter = it },
                keySignature = keySignature,
                onKeyChange = { keySignature = it },
                onClose = { showSettings = false }
            )
        }
    }
}

@Composable
private fun WorkspacePage(
    page: String,
    selectedTrack: Int,
    keySignature: String,
    notes: SnapshotStateList<String>,
    velocities: SnapshotStateList<Int>,
    audioClips: SnapshotStateList<String>,
    recordingStatus: String,
    modifier: Modifier = Modifier,
    onTrackSelect: (Int) -> Unit,
    onAddAudioClip: (File, (String) -> Unit) -> Unit
) {
    when (page) {
        "ARRANGEMENT" -> ArrangementView(selectedTrack, audioClips, modifier) { onTrackSelect(it) }
        "SESSION" -> SessionView(modifier)
        "PIANO ROLL" -> PianoRollView(keySignature, notes, velocities, modifier)
        "MIXER" -> MixerView(modifier)
        "INSTRUMENTS" -> InstrumentsView(modifier)
        "EFFECTS" -> EffectsView(modifier)
        else -> BrowserView(recordingStatus, modifier, onAddAudioClip)
    }
}

@Composable
private fun ProjectSettingsDialog(
    projectName: String,
    onNameChange: (String) -> Unit,
    bpm: Int,
    onBpmChange: (Int) -> Unit,
    meter: String,
    onMeterChange: (String) -> Unit,
    keySignature: String,
    onKeyChange: (String) -> Unit,
    onClose: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onClose,
        containerColor = Panel,
        titleContentColor = White,
        textContentColor = Muted,
        title = {
            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text("PROJECT SETTINGS", fontSize = 14.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
                Text("EDIT SESSION DETAILS", color = Muted, fontSize = 8.sp)
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = projectName,
                    onValueChange = onNameChange,
                    label = { Text("PROJECT NAME") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = White,
                        unfocusedTextColor = White,
                        focusedBorderColor = Green,
                        unfocusedBorderColor = Line,
                        focusedLabelColor = Green,
                        cursorColor = Green
                    )
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("TEMPO", color = White, fontSize = 9.sp, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.weight(1f))
                    Text(bpm.toString() + " BPM", color = Green, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }
                Slider(
                    value = bpm.toFloat(),
                    onValueChange = { onBpmChange(it.toInt()) },
                    valueRange = 60f..200f,
                    colors = SliderDefaults.colors(thumbColor = Green, activeTrackColor = Green, inactiveTrackColor = Line)
                )
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("60", color = Muted, fontSize = 7.sp)
                    Spacer(Modifier.weight(1f))
                    Text("200 BPM", color = Muted, fontSize = 7.sp)
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    SettingsSelector(
                        Modifier.weight(1f),
                        "TIME SIGNATURE",
                        meter,
                        listOf("4/4", "3/4", "6/8", "5/4", "7/8"),
                        onMeterChange
                    )
                    SettingsSelector(
                        Modifier.weight(1f),
                        "KEY",
                        keySignature,
                        listOf("C MAJ", "C MIN", "D MAJ", "D MIN", "E MAJ", "E MIN", "F MAJ", "F MIN", "G MAJ", "G MIN", "A MAJ", "A MIN"),
                        onKeyChange
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onClose) { Text("DONE", color = Green, fontWeight = FontWeight.Bold) }
        }
    )
}

@Composable
private fun SettingsSelector(
    modifier: Modifier = Modifier,
    label: String,
    value: String,
    options: List<String>,
    onSelected: (String) -> Unit
) {
    var expanded by remember { mutableStateOf(false) }
    Column(modifier) {
        Text(label, color = Muted, fontSize = 7.sp, letterSpacing = .8.sp)
        Box {
            Text(
                value + "  ▾",
                modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(6.dp))
                    .background(Panel2).clickable { expanded = true }
                    .padding(horizontal = 10.dp, vertical = 9.dp),
                color = Green,
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold
            )
            DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                options.forEach { option ->
                    DropdownMenuItem(
                        text = { Text(option, color = if (option == value) Green else White, fontSize = 11.sp) },
                        onClick = {
                            onSelected(option)
                            expanded = false
                        }
                    )
                }
            }
        }
    }
}

@Composable
private fun Header(wide: Boolean, projectName: String, onSettings: () -> Unit) {
    Row(
        Modifier.fillMaxWidth()
            .heightIn(min = if (wide) 62.dp else 56.dp)
            .clip(RoundedCornerShape(18.dp))
            .background(Brush.horizontalGradient(listOf(Color(0xFF18291D), Panel, Color(0xFF101A14))))
            .border(1.dp, Line.copy(alpha = .8f), RoundedCornerShape(18.dp))
            .padding(horizontal = if (wide) 16.dp else 11.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier.size(if (wide) 40.dp else 36.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(Green),
            contentAlignment = Alignment.Center
        ) {
            Text("S", color = Color(0xFF10170D), fontWeight = FontWeight.Black, fontSize = 27.sp)
        }
        Spacer(Modifier.width(12.dp))
        Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
            Text("SLAP", color = White, fontWeight = FontWeight.Black, letterSpacing = 3.sp, fontSize = 20.sp)
            Text("AUDIO WORKSTATION", color = Muted, fontSize = 8.sp, letterSpacing = 1.5.sp)
        }
        Spacer(Modifier.weight(1f))
        Column(
            modifier = Modifier.widthIn(max = if (wide) 230.dp else 118.dp),
            horizontalAlignment = Alignment.End,
            verticalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                Box(Modifier.size(6.dp).clip(CircleShape).background(Green))
                Text("STUDIO WORKSPACE", color = Green, fontSize = 7.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
            }
            Text(
                projectName.uppercase(),
                modifier = Modifier.fillMaxWidth(),
                color = White,
                fontSize = if (wide) 11.sp else 9.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                textAlign = androidx.compose.ui.text.style.TextAlign.End
            )
        }
        Spacer(Modifier.width(if (wide) 12.dp else 5.dp))
        Box(
            Modifier.size(if (wide) 40.dp else 36.dp)
                .clip(RoundedCornerShape(11.dp))
                .background(Panel2)
                .border(1.dp, Line, RoundedCornerShape(11.dp)),
            contentAlignment = Alignment.Center
        ) {
            IconButton(onClick = onSettings, modifier = Modifier.size(40.dp)) {
                Icon(Icons.Default.Tune, null, tint = Green, modifier = Modifier.size(19.dp))
            }
        }
    }
}

@Composable
private fun Transport(playing: Boolean, recording: Boolean, recordingStatus: String, onPlay: () -> Unit, onRecord: () -> Unit, onStop: () -> Unit, onPause: () -> Unit, bpm: Int, meter: String, keySignature: String, elapsedSeconds: Int, wide: Boolean, onSettings: () -> Unit) {
    Row(
        Modifier.fillMaxWidth()
            .clip(RoundedCornerShape(17.dp))
            .background(Panel)
            .border(1.dp, Line.copy(alpha = .85f), RoundedCornerShape(17.dp))
            .padding(if (wide) 10.dp else 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(if (wide) 8.dp else 4.dp)
    ) {
        TransportButton("●", "REC", recording, Red, onRecord, wide)
        TransportButton(if (playing) "Ⅱ" else "▶", if (playing) "PLAYING" else "PLAY", playing, Green, onPlay, wide)
        TransportButton("Ⅱ", "PAUSE", false, Muted, onPause, wide)
        TransportButton("■", "STOP", false, Muted, onStop, wide)
        Spacer(Modifier.width(if (wide) 5.dp else 1.dp))
        Box(Modifier.width(1.dp).height(if (wide) 38.dp else 30.dp).background(Line))
        Spacer(Modifier.width(if (wide) 7.dp else 3.dp))
        val hours = (elapsedSeconds / 3600).toString().padStart(2, '0')
        val minutes = ((elapsedSeconds % 3600) / 60).toString().padStart(2, '0')
        val seconds = (elapsedSeconds % 60).toString().padStart(2, '0')
        val totalBeats = (elapsedSeconds * bpm / 60f).toInt()
        val meterParts = meter.split("/")
        val numerator = meterParts.getOrNull(0)?.toIntOrNull()?.coerceAtLeast(1) ?: 4
        val denominator = meterParts.getOrNull(1)?.toIntOrNull()?.coerceAtLeast(1) ?: 4
        val beatsPerBar = (numerator * 4f / denominator).roundToInt().coerceAtLeast(1)
        val bar = totalBeats / beatsPerBar + 1
        val beat = totalBeats % beatsPerBar + 1
        Column(
            Modifier.widthIn(min = if (wide) 116.dp else 72.dp),
            verticalArrangement = Arrangement.spacedBy(1.dp)
        ) {
            Text(
                hours + ":" + minutes + ":" + seconds,
                color = White,
                fontSize = if (wide) 17.sp else 12.sp,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = .5.sp
            )
            if (wide) {
                Text(
                    "BAR " + bar.toString().padStart(2, '0') + "  /  BEAT " + beat.toString().padStart(2, '0'),
                    color = Muted, fontSize = 8.sp, letterSpacing = .7.sp
                )
            }
            Text(
                recordingStatus,
                color = if (recording || recordingStatus.startsWith("TAKE SAVED")) Green else Muted,
                fontSize = if (wide) 7.sp else 6.sp,
                letterSpacing = .4.sp,
                maxLines = 1,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
            )
        }
        Spacer(Modifier.weight(1f))
        Metric("BPM", bpm.toString(), wide)
        if (wide) {
            Metric("METER", meter, true)
            Metric("KEY", keySignature, true)
        }
        Box(
            Modifier.size(if (wide) 40.dp else 34.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(Panel2)
                .border(1.dp, Line, RoundedCornerShape(10.dp)),
            contentAlignment = Alignment.Center
        ) {
            IconButton(onClick = onSettings, modifier = Modifier.size(40.dp)) {
                Icon(Icons.Default.Tune, null, tint = Green, modifier = Modifier.size(18.dp))
            }
        }
    }
}

@Composable
private fun TransportButton(
    symbol: String,
    label: String,
    active: Boolean,
    tint: Color,
    onClick: () -> Unit,
    wide: Boolean
) {
    val filled = active
    Column(
        Modifier.width(if (wide) 62.dp else 47.dp)
            .height(if (wide) 48.dp else 42.dp)
            .clip(RoundedCornerShape(11.dp))
            .background(if (filled) tint else Panel2)
            .border(
                1.dp,
                if (filled) tint else if (tint == Red) Red.copy(alpha = .42f) else Line,
                RoundedCornerShape(11.dp)
            )
            .clickable { onClick() }
            .padding(vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Text(symbol, color = if (filled) Color(0xFF10170D) else tint, fontSize = if (wide) 17.sp else 15.sp, fontWeight = FontWeight.Black)
        Text(
            label,
            color = if (filled) Color(0xFF10170D) else Muted,
            fontSize = if (wide) 7.sp else 6.sp,
            letterSpacing = .45.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1
        )
    }
}

@Composable
private fun Metric(label: String, value: String, wide: Boolean) {
    Column(
        Modifier.clip(RoundedCornerShape(10.dp))
            .background(Panel2)
            .border(1.dp, Line.copy(alpha = .65f), RoundedCornerShape(10.dp))
            .padding(horizontal = if (wide) 12.dp else 7.dp, vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Text(label, color = Muted, fontSize = 7.sp, letterSpacing = .8.sp, fontWeight = FontWeight.Bold)
        Text(value, color = Green, fontSize = if (wide) 12.sp else 10.sp, fontWeight = FontWeight.Black)
    }
}

@Composable
private fun NavigationVertical(pages: List<String>, selected: String, onSelect: (String) -> Unit, modifier: Modifier) {
    Column(
        modifier.clip(RoundedCornerShape(18.dp))
            .background(Panel)
            .border(1.dp, Line.copy(alpha = .8f), RoundedCornerShape(18.dp))
            .padding(9.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("WORKSPACE", color = Muted, fontSize = 8.sp, letterSpacing = 1.5.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.weight(1f))
            Box(Modifier.size(6.dp).clip(CircleShape).background(Green))
        }
        pages.forEachIndexed { index, item ->
            val active = item == selected
            val glyph = when (item) {
                "ARRANGEMENT" -> "▤"
                "SESSION" -> "▦"
                "PIANO ROLL" -> "⌁"
                "MIXER" -> "≋"
                "INSTRUMENTS" -> "◈"
                "EFFECTS" -> "✳"
                else -> "▣"
            }
            Row(
                Modifier.fillMaxWidth()
                    .clip(RoundedCornerShape(11.dp))
                    .background(if (active) Color(0xFF1D3322) else Color.Transparent)
                    .border(1.dp, if (active) Green.copy(alpha = .28f) else Color.Transparent, RoundedCornerShape(11.dp))
                    .clickable { onSelect(item) }
                    .padding(horizontal = 8.dp, vertical = if (active) 12.dp else 11.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    Modifier.size(30.dp).clip(RoundedCornerShape(9.dp))
                        .background(if (active) Green else Panel2),
                    contentAlignment = Alignment.Center
                ) {
                    Text(glyph, color = if (active) Color(0xFF10170D) else Muted, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                }
                Spacer(Modifier.width(9.dp))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                    Text(
                        item,
                        color = if (active) White else Muted,
                        fontSize = 9.sp,
                        fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                        maxLines = 1
                    )
                    if (active) Text("ACTIVE VIEW", color = Green, fontSize = 6.sp, letterSpacing = .9.sp)
                }
                if (active) Text("●", color = Green, fontSize = 7.sp)
            }
        }
        Spacer(Modifier.weight(1f))
        Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                .background(Color(0xFF111F16)).padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("SLAP", color = White, fontSize = 11.sp, fontWeight = FontWeight.Black, letterSpacing = 1.5.sp)
                Spacer(Modifier.weight(1f))
                Text("0.5.3", color = Green, fontSize = 8.sp, fontWeight = FontWeight.Bold)
            }
            Text("LOCAL AUDIO ENGINE", color = Muted, fontSize = 7.sp, letterSpacing = .8.sp)
            Row(Modifier.fillMaxWidth().height(13.dp), horizontalArrangement = Arrangement.spacedBy(3.dp), verticalAlignment = Alignment.Bottom) {
                listOf(5, 9, 7, 12, 8, 11, 6, 10, 4, 9, 12, 7, 10, 5, 8, 11).forEach { h ->
                    Box(Modifier.weight(1f).height(h.dp).clip(CircleShape).background(Green.copy(alpha = .75f)))
                }
            }
        }
    }
}

@Composable
private fun Navigation(pages: List<String>, selected: String, onSelect: (String) -> Unit, modifier: Modifier) {
    Row(
        modifier.horizontalScroll(rememberScrollState())
            .clip(RoundedCornerShape(13.dp))
            .background(Panel)
            .border(1.dp, Line, RoundedCornerShape(13.dp))
            .padding(5.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        pages.forEach { item ->
            val active = item == selected
            Text(
                item,
                modifier = Modifier.clip(RoundedCornerShape(9.dp))
                    .background(if (active) Green else Color.Transparent)
                    .clickable { onSelect(item) }
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                color = if (active) Color(0xFF10170D) else Muted,
                fontSize = 8.sp,
                fontWeight = if (active) FontWeight.Black else FontWeight.SemiBold,
                letterSpacing = .65.sp,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun ProjectInfo(projectName: String, meter: String, keySignature: String) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(13.dp))
            .background(Panel2)
            .border(1.dp, Line.copy(alpha = .7f), RoundedCornerShape(13.dp))
            .padding(horizontal = 13.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
            Text("CURRENT PROJECT", color = Muted, fontSize = 7.sp, letterSpacing = 1.1.sp, fontWeight = FontWeight.Bold)
            Text(
                projectName.uppercase(),
                color = White,
                fontSize = 11.sp,
                fontWeight = FontWeight.Black,
                maxLines = 1,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
            )
        }
        Spacer(Modifier.weight(1f))
        InfoPill("120 BARS", Muted)
        InfoPill(meter, White)
        InfoPill(keySignature, Green)
    }
}

@Composable
private fun InfoPill(label: String, tint: Color) {
    Text(
        label,
        Modifier.padding(start = 5.dp).clip(RoundedCornerShape(7.dp))
            .background(Color(0xFF0B140E))
            .border(1.dp, Line.copy(alpha = .55f), RoundedCornerShape(7.dp))
            .padding(horizontal = 8.dp, vertical = 6.dp),
        color = tint,
        fontSize = 7.sp,
        fontWeight = FontWeight.Bold
    )
}

@Composable
private fun ArrangementView(
    selected: Int,
    audioClips: SnapshotStateList<String>,
    modifier: Modifier = Modifier,
    onSelect: (Int) -> Unit
) {
    val audioDescriptors = audioClips.mapNotNull { AudioClipDescriptor.parse(it) }
    val names = rememberSaveable(saver = snapshotStateListSaver<String>()) { mutableStateListOf("DRUM BUS", "MAIN VOCAL", "VOCAL DOUBLE", "BASS / SUB", "KEYS TEXTURE", "FX & ATMOS") }
    val colors = listOf(Green, Color(0xFF76B7D7), Color(0xFF9B8BD0), Color(0xFFD49A68), Color(0xFF6FB8A0), Color(0xFFB58B9B))
    val muted = rememberSaveable(saver = snapshotStateListSaver<Boolean>()) { mutableStateListOf(false, false, false, false, false, false) }
    val solo = rememberSaveable(saver = snapshotStateListSaver<Boolean>()) { mutableStateListOf(false, false, false, false, false, false) }
    val armed = rememberSaveable(saver = snapshotStateListSaver<Boolean>()) { mutableStateListOf(false, false, false, false, false, false) }
    val volumes = rememberSaveable(saver = snapshotStateListSaver<Float>()) { mutableStateListOf(.78f, .72f, .68f, .82f, .64f, .58f) }
    val clipKeys = rememberSaveable(saver = snapshotStateListSaver<String>()) { mutableStateListOf("0:0", "0:4", "1:1", "1:2", "2:0", "3:4", "4:2", "5:0") }
    var selectedClip by rememberSaveable { mutableStateOf("0:0") }
    var snap by rememberSaveable { mutableStateOf("1/16") }
    var status by rememberSaveable { mutableStateOf("READY  /  SELECT A CLIP") }

    Column(modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Panel)
        .border(1.dp, Line, RoundedCornerShape(14.dp)).padding(11.dp)) {
        Row(Modifier.fillMaxWidth().padding(bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.width(142.dp)) {
                Text("TRACK / MIX", color = Muted, fontSize = 9.sp, letterSpacing = 1.2.sp, fontWeight = FontWeight.Bold)
                Text(names.size.toString() + " TRACKS  /  8 CLIP SLOTS", color = Green, fontSize = 7.sp)
            }
            listOf("01", "05", "09", "13", "17", "21", "25", "29").forEachIndexed { i, bar ->
                Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                    if (i == 0) Box(Modifier.size(5.dp).clip(CircleShape).background(Green))
                    Text(bar, color = if (i == 0) Green else Muted, fontSize = 7.sp)
                }
            }
        }
        Box(Modifier.fillMaxWidth().height(2.dp).background(Line))
        names.forEachIndexed { index, name ->
            val tint = colors[index % colors.size]
            Row(Modifier.weight(1f).fillMaxWidth().padding(vertical = 2.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(if (selected == index) Panel2 else Color(0xFF0C130F))
                .clickable {
                    onSelect(index)
                    status = "TRACK SELECTED  /  " + name
                }.padding(6.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.width(142.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(name, color = White, fontSize = 9.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                    Row(horizontalArrangement = Arrangement.spacedBy(3.dp), verticalAlignment = Alignment.CenterVertically) {
                        TrackToggle("M", muted[index], { muted[index] = !muted[index] })
                        TrackToggle("S", solo[index], { solo[index] = !solo[index] })
                        TrackToggle("R", armed[index], { armed[index] = !armed[index] }, armed[index])
                        Text((volumes[index] * 100).toInt().toString() + "%", color = Muted, fontSize = 6.sp,
                            modifier = Modifier.clickable {
                                volumes[index] = if (volumes[index] > .9f) .25f else (volumes[index] + .15f).coerceAtMost(1f)
                            })
                    }
                    Box(Modifier.fillMaxWidth(.82f).height(3.dp).clip(CircleShape)
                        .background(Color(0xFF26382D)).clickable {
                            volumes[index] = if (volumes[index] > .9f) .25f else (volumes[index] + .15f).coerceAtMost(1f)
                        }) {
                        Box(Modifier.fillMaxWidth(volumes[index]).fillMaxHeight().clip(CircleShape)
                            .background(if (muted[index]) Muted else tint))
                    }
                }
                Row(Modifier.weight(1f).fillMaxHeight(), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                    repeat(8) { beat ->
                        val key = index.toString() + ":" + beat.toString()
                        val audioClip = audioDescriptors.firstOrNull {
                            it.trackIndex == index && it.startStep / 64 == beat
                        }
                        val hasClip = clipKeys.contains(key) || audioClip != null
                        val selectedClipCell = selectedClip == key
                        Box(
                            Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(4.dp))
                                .background(if (hasClip) tint.copy(alpha = if (selectedClipCell) .34f else .20f) else Color(0xFF17231C))
                                .border(if (selectedClipCell) 1.5.dp else if (hasClip) 1.dp else 0.dp,
                                    if (selectedClipCell) Green else if (hasClip) tint.copy(alpha = .55f) else Color.Transparent,
                                    RoundedCornerShape(4.dp))
                                .clickable {
                                    onSelect(index)
                                    selectedClip = key
                                    if (!hasClip) {
                                        clipKeys.add(key)
                                        status = "NEW CLIP CREATED  /  " + name
                                    } else {
                                        status = "CLIP SELECTED  /  " + name
                                    }
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            if (hasClip) {
                                Column(Modifier.fillMaxSize().padding(horizontal = 3.dp, vertical = 4.dp),
                                    verticalArrangement = Arrangement.Center) {
                                    Text(
                                        audioClip?.name?.substringBeforeLast(".")?.take(8)?.uppercase()
                                            ?: if (index == 0) "DRUM" else if (index == 1 || index == 2) "VOCAL" else "CLIP",
                                        color = if (audioClip != null) Green else tint,
                                        fontSize = 6.sp,
                                        maxLines = 1
                                    )
                                    Spacer(Modifier.height(3.dp))
                                    Row(Modifier.fillMaxWidth().height(12.dp), horizontalArrangement = Arrangement.spacedBy(1.dp),
                                        verticalAlignment = Alignment.CenterVertically) {
                                        repeat(9) { wave ->
                                            Box(Modifier.weight(1f).height((4 + ((wave * 7 + index * 3 + beat) % 9)).dp)
                                                .clip(CircleShape).background(tint.copy(alpha = .85f)))
                                        }
                                    }
                                }
                            } else {
                                Text("+", color = Muted.copy(alpha = .6f), fontSize = 12.sp)
                            }
                        }
                    }
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(top = 5.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            Text(status, modifier = Modifier.weight(1f), color = Green, fontSize = 6.sp, maxLines = 1,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
            Text("+ TRACK", modifier = Modifier.clip(RoundedCornerShape(6.dp))
                .background(Green.copy(alpha = .13f)).clickable {
                    val next = names.size
                    names.add("AUDIO " + (next + 1).toString().padStart(2, '0'))
                    muted.add(false)
                    solo.add(false)
                    armed.add(false)
                    volumes.add(.75f)
                    onSelect(next)
                    status = "TRACK ADDED"
                }.padding(horizontal = 7.dp, vertical = 7.dp),
                color = Green, fontSize = 7.sp, fontWeight = FontWeight.Bold)
            Text("DUP", modifier = Modifier.clip(RoundedCornerShape(6.dp)).background(Panel2)
                .clickable {
                    val parts = selectedClip.split(":")
                    val trackIndex = parts.getOrNull(0)?.toIntOrNull() ?: 0
                    val beatIndex = parts.getOrNull(1)?.toIntOrNull() ?: 0
                    val selectedAudio = audioDescriptors.firstOrNull {
                        it.trackIndex == trackIndex && it.startStep / 64 == beatIndex
                    }
                    val occupied = (
                        audioDescriptors.filter { it.trackIndex == trackIndex }.map { it.startStep / 64 } +
                            clipKeys.filter { it.substringBefore(":").toIntOrNull() == trackIndex }
                                .mapNotNull { it.substringAfter(":").toIntOrNull() }
                        ).toSet()
                    val nextBeat = (0..7).firstOrNull { it !in occupied }
                    if (nextBeat != null && selectedAudio != null) {
                        audioClips.add(selectedAudio.copy(startStep = nextBeat * 64).encode())
                        selectedClip = trackIndex.toString() + ":" + nextBeat
                        status = "AUDIO CLIP DUPLICATED"
                    } else if (nextBeat != null) {
                        val duplicate = trackIndex.toString() + ":" + nextBeat
                        clipKeys.add(duplicate)
                        selectedClip = duplicate
                        status = "CLIP DUPLICATED"
                    } else status = "NO EMPTY SLOT ON TRACK"
                }.padding(horizontal = 8.dp, vertical = 7.dp),
                color = Muted, fontSize = 7.sp, fontWeight = FontWeight.Bold)
            Text("DEL", modifier = Modifier.clip(RoundedCornerShape(6.dp)).background(Panel2)
                .clickable {
                    val parts = selectedClip.split(":")
                    val trackIndex = parts.getOrNull(0)?.toIntOrNull() ?: 0
                    val beatIndex = parts.getOrNull(1)?.toIntOrNull() ?: 0
                    val selectedAudio = audioDescriptors.firstOrNull {
                        it.trackIndex == trackIndex && it.startStep / 64 == beatIndex
                    }
                    if (selectedAudio != null) {
                        audioClips.remove(selectedAudio.encode())
                        status = "AUDIO CLIP REMOVED"
                    } else {
                        clipKeys.remove(selectedClip)
                        status = "CLIP DELETED"
                    }
                    selectedClip = clipKeys.firstOrNull() ?: audioClips.mapNotNull { AudioClipDescriptor.parse(it) }
                        .firstOrNull()?.let { it.trackIndex.toString() + ":" + (it.startStep / 64) } ?: ""
                }.padding(horizontal = 8.dp, vertical = 7.dp),
                color = Red, fontSize = 7.sp, fontWeight = FontWeight.Bold)
            Text(snap, modifier = Modifier.clip(RoundedCornerShape(6.dp)).background(Panel2)
                .clickable { snap = if (snap == "1/16") "1/8" else "1/16"; status = "SNAP " + snap }
                .padding(horizontal = 7.dp, vertical = 7.dp),
                color = Muted, fontSize = 7.sp, fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
private fun TrackToggle(label: String, active: Boolean, onClick: () -> Unit, record: Boolean = false) {
    Text(label, modifier = Modifier.clip(RoundedCornerShape(4.dp))
        .background(if (active) (if (record) Red else Green).copy(alpha = .2f) else Color(0xFF202C25))
        .clickable { onClick() }
        .padding(horizontal = 5.dp, vertical = 2.dp),
        color = if (active) (if (record) Red else Green) else Muted,
        fontSize = 7.sp, fontWeight = FontWeight.Bold)
}

@Composable
private fun Section(title: String, subtitle: String = "") {
    Row(Modifier.fillMaxWidth().padding(bottom = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.width(3.dp).height(22.dp).clip(CircleShape).background(Green))
        Spacer(Modifier.width(9.dp))
        Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
            Text(title, color = White, fontSize = 13.sp, fontWeight = FontWeight.Black, letterSpacing = 1.1.sp)
            if (subtitle.isNotBlank()) {
                Text(subtitle, color = Muted, fontSize = 7.sp, letterSpacing = .8.sp)
            }
        }
        Spacer(Modifier.weight(1f))
        Text("SLAP", color = Green.copy(alpha = .55f), fontSize = 7.sp, fontWeight = FontWeight.Black, letterSpacing = 1.5.sp)
    }
}

@Composable
private fun SessionView(modifier: Modifier = Modifier) {
    val tracks = listOf("DRUMS", "BASS", "CHORDS", "VOCALS")
    val trackColors = listOf(Green, Color(0xFFD49A68), Color(0xFF76B7D7), Color(0xFFB58B9B))
    val clips = rememberSaveable(saver = snapshotStateListSaver<String>()) { mutableStateListOf("0:0", "0:2", "1:1", "2:0", "2:3", "3:2") }
    var selectedClip by remember { mutableStateOf("0:0") }
    var launchedScene by rememberSaveable { mutableIntStateOf(0) }

    Column(
        modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Panel)
            .border(1.dp, Line, RoundedCornerShape(14.dp)).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column {
                Text("SESSION MATRIX", color = White, fontSize = 13.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
                Text("CLIP LAUNCHER  /  4 TRACKS · 4 SCENES", color = Muted, fontSize = 7.sp, letterSpacing = .8.sp)
            }
            Spacer(Modifier.weight(1f))
            Text("STOP ALL", modifier = Modifier.clip(RoundedCornerShape(6.dp)).background(Panel2)
                .clickable { launchedScene = -1 }.padding(horizontal = 9.dp, vertical = 7.dp),
                color = Muted, fontSize = 8.sp, fontWeight = FontWeight.Bold)
        }

        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Box(Modifier.width(72.dp).height(34.dp), contentAlignment = Alignment.CenterStart) {
                Text("TRACK", color = Muted, fontSize = 8.sp, letterSpacing = 1.sp)
            }
            repeat(4) { scene ->
                val active = launchedScene == scene
                Column(
                    Modifier.weight(1f).clip(RoundedCornerShape(7.dp))
                        .background(if (active) Green.copy(alpha = .14f) else Panel2)
                        .border(1.dp, if (active) Green.copy(alpha = .55f) else Line, RoundedCornerShape(7.dp))
                        .clickable { launchedScene = scene }.padding(vertical = 5.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text("SCENE 0" + (scene + 1), color = if (active) Green else Muted, fontSize = 7.sp, fontWeight = FontWeight.Bold)
                    Text(if (active) "PLAYING" else "▶ LAUNCH", color = if (active) Green else White, fontSize = 7.sp)
                }
            }
        }

        tracks.forEachIndexed { row, track ->
            Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Column(Modifier.width(72.dp).fillMaxHeight(), verticalArrangement = Arrangement.Center) {
                    Text(track, color = White, fontSize = 8.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                    Text("CH 0" + (row + 1), color = Muted, fontSize = 7.sp)
                }
                repeat(4) { col ->
                    val key = row.toString() + ":" + col.toString()
                    val exists = clips.contains(key)
                    val selected = selectedClip == key
                    val tint = trackColors[row]
                    Box(
                        Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(8.dp))
                            .background(if (exists) tint.copy(alpha = if (selected) .22f else .12f) else Color(0xFF0B120E))
                            .border(if (selected) 1.5.dp else 1.dp, if (selected) Green else if (exists) tint.copy(alpha = .5f) else Line, RoundedCornerShape(8.dp))
                            .clickable {
                                selectedClip = key
                                if (!exists) clips.add(key)
                            }.padding(6.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        if (exists) {
                            Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.SpaceBetween) {
                                Text("CLIP 0" + (col + 1), color = tint, fontSize = 7.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                                Row(Modifier.fillMaxWidth().height(16.dp), horizontalArrangement = Arrangement.spacedBy(2.dp), verticalAlignment = Alignment.CenterVertically) {
                                    repeat(9) { bar ->
                                        Box(Modifier.weight(1f).height((5 + ((bar * 5 + row * 3 + col) % 12)).dp)
                                            .clip(CircleShape).background(tint.copy(alpha = .8f)))
                                    }
                                }
                                Text(if (selected) "SELECTED" else "READY", color = if (selected) Green else Muted, fontSize = 6.sp)
                            }
                        } else {
                            Text("+", color = Muted, fontSize = 18.sp, fontWeight = FontWeight.Light)
                        }
                    }
                }
            }
        }

        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("SELECTED  " + selectedClip.replace(":", " / "), color = Green, fontSize = 7.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.weight(1f))
            Text("+ EMPTY CLIP", modifier = Modifier.clip(RoundedCornerShape(6.dp)).background(Green.copy(alpha = .13f))
                .clickable {
                    val empty = (0..3).flatMap { r -> (0..3).map { col -> r.toString() + ":" + col.toString() } }
                        .firstOrNull { !clips.contains(it) }
                    if (empty != null) {
                        clips.add(empty)
                        selectedClip = empty
                    }
                }.padding(horizontal = 8.dp, vertical = 7.dp), color = Green, fontSize = 7.sp, fontWeight = FontWeight.Bold)
            Text("DELETE", modifier = Modifier.clip(RoundedCornerShape(6.dp)).background(Panel2)
                .clickable { clips.remove(selectedClip) }.padding(horizontal = 8.dp, vertical = 7.dp),
                color = Muted, fontSize = 7.sp, fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
private fun PianoRollView(
    keySignature: String,
    notes: SnapshotStateList<String>,
    velocities: SnapshotStateList<Int>,
    modifier: Modifier = Modifier
) {
    val pitchNames = listOf("C6", "B5", "A#5", "A5", "G#5", "G5", "F#5", "F5", "E5", "D#5", "D5", "C#5")
    val blackKeys = setOf(1, 2, 4, 6, 7, 9, 10)
    var selectedNote by rememberSaveable { mutableStateOf("2:1") }
    var selectedVelocityStep by rememberSaveable { mutableIntStateOf(0) }
    var drawMode by rememberSaveable { mutableStateOf(true) }
    var snap by rememberSaveable { mutableStateOf("1/16") }
    val velocity = velocities[selectedVelocityStep.coerceIn(0, velocities.lastIndex)]

    Column(
        modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Panel)
            .border(1.dp, Line, RoundedCornerShape(14.dp)).padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column {
                Text("PIANO ROLL", color = White, fontSize = 13.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
                Text("MIDI EDITOR  /  " + keySignature + "  /  1 BAR LOOP", color = Muted, fontSize = 7.sp, letterSpacing = .8.sp)
            }
            Spacer(Modifier.weight(1f))
            Text(if (drawMode) "DRAW" else "SELECT",
                modifier = Modifier.clip(RoundedCornerShape(5.dp))
                    .background(Green.copy(alpha = .13f)).clickable { drawMode = !drawMode }
                    .padding(horizontal = 9.dp, vertical = 6.dp),
                color = Green, fontSize = 8.sp, fontWeight = FontWeight.Bold)
            Text("SNAP " + snap, color = Muted, fontSize = 8.sp,
                modifier = Modifier.padding(start = 8.dp).clickable { snap = when (snap) {
                    "1/16" -> "1/8"
                    "1/8" -> "1/32"
                    else -> "1/16"
                } })
        }

        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("PITCH", color = Muted, fontSize = 7.sp, modifier = Modifier.width(34.dp))
            repeat(16) { step ->
                Text((step + 1).toString().padStart(2, '0'), modifier = Modifier.weight(1f),
                    color = if (step % 4 == 0) Green else Muted, fontSize = 6.sp,
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center)
            }
        }

        Column(Modifier.weight(1f).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            pitchNames.forEachIndexed { row, pitch ->
                Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                    Box(Modifier.width(34.dp).fillMaxHeight().clip(RoundedCornerShape(3.dp))
                        .background(if (blackKeys.contains(row)) Color(0xFF202B24) else Color(0xFFCBD4CC)),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(pitch, color = if (blackKeys.contains(row)) White else Color(0xFF18221B),
                            fontSize = 7.sp, fontWeight = FontWeight.Bold)
                    }
                    repeat(16) { col ->
                        val key = row.toString() + ":" + col.toString()
                        val isNote = notes.contains(key)
                        val selected = selectedNote == key
                        Box(
                            Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(2.dp))
                                .background(if (isNote) Green.copy(alpha = .88f) else if (col % 4 == 0) Panel2 else if (blackKeys.contains(row)) Color(0xFF0A100D) else Color(0xFF111B15))
                                .border(if (selected) 1.5.dp else .4.dp, if (selected) White else Line.copy(alpha = .55f), RoundedCornerShape(2.dp))
                                .clickable {
                                    selectedNote = key
                                    selectedVelocityStep = col
                                    AudioEngine.auditionNote(84 - row, 260)
                                    if (drawMode) {
                                        if (isNote) notes.remove(key) else notes.add(key)
                                    }
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            if (isNote) Box(Modifier.fillMaxWidth(.82f).fillMaxHeight(.58f).clip(RoundedCornerShape(3.dp))
                                .background(if (selected) Color(0xFFE7F7E9) else Color(0xFF5EBE7A)))
                        }
                    }
                }
            }
        }

        Row(Modifier.fillMaxWidth().height(40.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.width(54.dp)) {
                Text("VELOCITY", color = Muted, fontSize = 7.sp, fontWeight = FontWeight.Bold)
                Text(velocity.toString(), color = Green, fontSize = 9.sp, fontWeight = FontWeight.Bold)
            }
            Spacer(Modifier.width(3.dp))
            repeat(16) { step ->
                val level = velocities[step]
                val stepHasNote = notes.any { it.substringAfter(":").toIntOrNull() == step }
                Box(Modifier.weight(1f).fillMaxHeight()
                    .clickable {
                        selectedVelocityStep = step
                        velocities[step] = if (level >= 120) 40 else (level + 12).coerceAtMost(127)
                    }.padding(horizontal = 2.dp, vertical = 3.dp), contentAlignment = Alignment.BottomCenter) {
                    Box(Modifier.fillMaxWidth().fillMaxHeight(if (stepHasNote) (level / 127f).coerceIn(.12f, 1f) else .12f)
                        .clip(RoundedCornerShape(topStart = 3.dp, topEnd = 3.dp))
                        .background(if (step == selectedVelocityStep) Green else if (stepHasNote) Green.copy(alpha = .62f) else Panel2))
                }
            }
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("NOTES  " + notes.size, color = Green, fontSize = 7.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.weight(1f))
            Text("STEP  " + (selectedVelocityStep + 1).toString().padStart(2, '0'),
                color = Muted, fontSize = 7.sp)
            Text("CLEAR", modifier = Modifier.padding(start = 10.dp).clickable { notes.clear() },
                color = Muted, fontSize = 7.sp, fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
private fun MixerView(modifier: Modifier = Modifier) {
    val channels = listOf("DRUMS", "VOCAL", "DOUBLE", "BASS", "KEYS", "MASTER")
    val levels = rememberSaveable(saver = snapshotStateListSaver<Float>()) { mutableStateListOf(0.78f, 0.68f, 0.55f, 0.72f, 0.62f, 0.84f) }
    val muted = rememberSaveable(saver = snapshotStateListSaver<Boolean>()) { mutableStateListOf(false, false, false, false, false, false) }
    val solo = rememberSaveable(saver = snapshotStateListSaver<Boolean>()) { mutableStateListOf(false, false, false, false, false, false) }
    val panPositions = rememberSaveable(saver = snapshotStateListSaver<Int>()) { mutableStateListOf(1, 1, 1, 1, 1, 1) }

    Column(modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Panel)
        .border(1.dp, Line, RoundedCornerShape(14.dp)).padding(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Section("MIXER", "MASTER OUTPUT  •  STEREO")
            Spacer(Modifier.width(6.dp))
            Text("6 CH", color = Green, fontSize = 7.sp, fontWeight = FontWeight.Bold)
        }
        Spacer(Modifier.height(8.dp))
        Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            channels.forEachIndexed { channel, name ->
                Column(
                    Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(8.dp))
                        .background(if (channel == 5) Color(0xFF1C3024) else Panel2)
                        .padding(horizontal = 5.dp, vertical = 7.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Text(name, color = if (channel == 5) Green else White, fontSize = 7.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                    Text("IN 0" + (channel + 1), color = Muted, fontSize = 6.sp)
                    Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(3.dp), verticalAlignment = Alignment.Bottom) {
                        repeat(4) { meter ->
                            val height = (levels[channel] * (0.48f + meter * 0.12f)).coerceIn(.08f, .98f)
                            Box(Modifier.weight(1f).fillMaxHeight(height).clip(RoundedCornerShape(topStart = 2.dp, topEnd = 2.dp))
                                .background(if (muted[channel]) Muted.copy(alpha = .35f) else if (channel == 5) Green.copy(alpha = .8f) else Color(0xFF5C9B72)))
                        }
                    }
                    Text(((levels[channel] * 24f) - 18f).toInt().toString() + " dB", color = White, fontSize = 8.sp, fontWeight = FontWeight.Bold)
                    Slider(
                        value = levels[channel],
                        onValueChange = { levels[channel] = it },
                        modifier = Modifier.fillMaxWidth().height(26.dp),
                        colors = SliderDefaults.colors(thumbColor = Green, activeTrackColor = Green, inactiveTrackColor = Line)
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("M", modifier = Modifier.clip(RoundedCornerShape(4.dp))
                            .background(if (muted[channel]) Red.copy(alpha = .2f) else Color(0xFF0B120E))
                            .clickable { muted[channel] = !muted[channel] }.padding(horizontal = 7.dp, vertical = 4.dp),
                            color = if (muted[channel]) Red else Muted, fontSize = 7.sp, fontWeight = FontWeight.Bold)
                        Text("S", modifier = Modifier.clip(RoundedCornerShape(4.dp))
                            .background(if (solo[channel]) Green.copy(alpha = .2f) else Color(0xFF0B120E))
                            .clickable { solo[channel] = !solo[channel] }.padding(horizontal = 7.dp, vertical = 4.dp),
                            color = if (solo[channel]) Green else Muted, fontSize = 7.sp, fontWeight = FontWeight.Bold)
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(2.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("PAN", color = Muted, fontSize = 6.sp, modifier = Modifier.padding(end = 1.dp))
                        listOf("L", "C", "R").forEachIndexed { position, label ->
                            val active = panPositions[channel] == position
                            Text(label, modifier = Modifier.weight(1f).clip(RoundedCornerShape(3.dp))
                                .background(if (active) Green.copy(alpha = .15f) else Color(0xFF0B120E))
                                .clickable { panPositions[channel] = position }
                                .padding(vertical = 3.dp),
                                color = if (active) Green else Muted, fontSize = 6.sp,
                                fontWeight = FontWeight.Bold,
                                textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                        }
                    }
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(top = 7.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("MASTER PEAK", color = Muted, fontSize = 7.sp, letterSpacing = 1.sp)
            Spacer(Modifier.width(8.dp))
            Box(Modifier.weight(1f).height(5.dp).clip(CircleShape).background(Line)) {
                Box(Modifier.fillMaxWidth(levels[5]).fillMaxHeight().clip(CircleShape).background(Green))
            }
            Text(" -0.8 dB", color = Green, fontSize = 8.sp, fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
private fun InstrumentsView(modifier: Modifier = Modifier) {
    val instruments = listOf("SUBTRACTIVE SYNTH", "SINE PLUCK", "PULSE SYNTH", "ELECTRIC PIANO")
    var selected by rememberSaveable { mutableIntStateOf(0) }
    val params = rememberSaveable(saver = snapshotStateListSaver<Float>()) { mutableStateListOf(0.62f, 0.38f, 0.74f) }
    LaunchedEffect(selected, params.toList()) {
        AudioEngine.setProgram(selected)
        params.forEachIndexed { index, value -> AudioEngine.setParameter(index, value) }
    }

    Column(modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Panel)
        .border(1.dp, Line, RoundedCornerShape(14.dp)).padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Section("INSTRUMENTS", "SOUND GENERATORS  /  SLOT 01")
        Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                instruments.forEachIndexed { index, name ->
                    Row(Modifier.weight(1f).fillMaxWidth().clip(RoundedCornerShape(8.dp))
                        .background(if (selected == index) Panel2 else Color(0xFF0C130F))
                        .border(1.dp, if (selected == index) Green.copy(alpha = .5f) else Line, RoundedCornerShape(8.dp))
                        .clickable { selected = index }.padding(horizontal = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("0" + (index + 1), color = if (selected == index) Green else Muted, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.width(10.dp))
                        Text(name, color = if (selected == index) White else Muted, fontSize = 8.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                        Spacer(Modifier.weight(1f))
                        if (selected == index) Text("●", color = Green, fontSize = 8.sp)
                    }
                }
            }
            Column(Modifier.weight(1.15f).fillMaxHeight().clip(RoundedCornerShape(9.dp)).background(Color(0xFF0B130E)).padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(7.dp)) {
                Text(instruments[selected], color = Green, fontSize = 9.sp, fontWeight = FontWeight.Bold)
                Text("DEVICE PARAMETERS", color = Muted, fontSize = 7.sp, letterSpacing = 1.sp)
                listOf("CUTOFF", "RESONANCE", "OUTPUT").forEachIndexed { index, label ->
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(label, color = White, fontSize = 7.sp)
                            Spacer(Modifier.weight(1f))
                            Text((params[index] * 100).toInt().toString() + "%", color = Green, fontSize = 7.sp)
                        }
                        Slider(value = params[index], onValueChange = { params[index] = it },
                            modifier = Modifier.fillMaxWidth().height(24.dp),
                            colors = SliderDefaults.colors(thumbColor = Green, activeTrackColor = Green, inactiveTrackColor = Line))
                    }
                }
                Spacer(Modifier.weight(1f))
                Text("PRESET  /  INIT PATCH", color = Muted, fontSize = 7.sp)
            }
        }
    }
}

@Composable
private fun EffectsView(modifier: Modifier = Modifier) {
    val catalog = listOf("CHORUS", "ECHO DELAY", "PHASER", "GATE")
    val names = rememberSaveable(saver = snapshotStateListSaver<String>()) {
        mutableStateListOf("PARAMETRIC EQ", "STUDIO COMPRESSOR", "PLATE REVERB", "TAPE SATURATION")
    }
    val enabled = rememberSaveable(saver = snapshotStateListSaver<Boolean>()) {
        mutableStateListOf(true, false, false, false)
    }
    val mix = rememberSaveable(saver = snapshotStateListSaver<Float>()) {
        mutableStateListOf(0.65f, 0.42f, 0.28f, 0.58f)
    }
    var rackStatus by rememberSaveable { mutableStateOf("INSERT CHAIN READY") }

    LaunchedEffect(names.toList(), enabled.toList(), mix.toList()) {
        AudioEngine.setEffects(
            names.mapIndexed { index, name ->
                AudioEffectSetting(name, enabled.getOrElse(index) { false }, mix.getOrElse(index) { 0f })
            }
        )
    }

    Column(modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Panel)
        .border(1.dp, Line, RoundedCornerShape(14.dp)).padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Section("EFFECTS RACK", "INSERT CHAIN  /  " + names.size + " SLOTS")
        names.forEachIndexed { index, name ->
            Row(Modifier.weight(1f).fillMaxWidth().clip(RoundedCornerShape(9.dp))
                .background(if (enabled[index]) Panel2 else Color(0xFF0C130F))
                .border(1.dp, if (enabled[index]) Green.copy(alpha = .35f) else Line, RoundedCornerShape(9.dp))
                .padding(horizontal = 10.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                Box(Modifier.size(8.dp).clip(CircleShape).background(if (enabled[index]) Green else Muted))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(name, color = if (enabled[index]) White else Muted, fontSize = 8.sp, fontWeight = FontWeight.Bold)
                    Text(if (enabled[index]) "INSERT ACTIVE" else "BYPASSED", color = Muted, fontSize = 6.sp, letterSpacing = .8.sp)
                }
                Column(Modifier.width(105.dp), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                    Text("WET  " + (mix[index] * 100).toInt().toString() + "%", color = Green, fontSize = 7.sp)
                    Slider(value = mix[index], onValueChange = { mix[index] = it },
                        modifier = Modifier.fillMaxWidth().height(23.dp),
                        colors = SliderDefaults.colors(thumbColor = Green, activeTrackColor = Green, inactiveTrackColor = Line))
                }
                Text(if (enabled[index]) "ON" else "OFF",
                    modifier = Modifier.clip(RoundedCornerShape(5.dp))
                        .background(if (enabled[index]) Green.copy(alpha = .15f) else Panel)
                        .clickable {
                            enabled[index] = !enabled[index]
                            rackStatus = name + if (enabled[index]) " ENABLED" else " BYPASSED"
                        }.padding(horizontal = 9.dp, vertical = 7.dp),
                    color = if (enabled[index]) Green else Muted, fontSize = 7.sp, fontWeight = FontWeight.Bold)
            }
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(rackStatus, color = Muted, fontSize = 7.sp, modifier = Modifier.weight(1f), maxLines = 1,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
            Text("＋ ADD EFFECT", color = Green, fontSize = 8.sp, fontWeight = FontWeight.Bold,
                modifier = Modifier.clip(RoundedCornerShape(6.dp)).background(Green.copy(alpha = .12f))
                    .clickable {
                        val next = catalog.firstOrNull { !names.contains(it) }
                        if (next != null && names.size < 8) {
                            names.add(next)
                            enabled.add(false)
                            mix.add(.35f)
                            rackStatus = next + " ADDED TO RACK"
                        } else {
                            rackStatus = "MAXIMUM EFFECT SLOTS REACHED"
                        }
                    }.padding(horizontal = 10.dp, vertical = 7.dp))
        }
    }
}

@Composable
private fun BrowserView(
    recordingStatus: String,
    modifier: Modifier = Modifier,
    onAddAudioClip: (File, (String) -> Unit) -> Unit
) {
    val context = LocalContext.current
    val userFiles = AudioLibrary.listUserAudio(context)
    val categories = listOf("KICKS & SNARES", "VOCAL ONE SHOTS", "SYNTH LOOPS", "ATMOSPHERES", "USER IMPORTS")
    var selected by rememberSaveable { mutableIntStateOf(0) }
    var query by rememberSaveable { mutableStateOf("") }
    var selectedAsset by rememberSaveable { mutableStateOf("808_KICK_DEEP.wav") }
    var browserMessage by rememberSaveable { mutableStateOf("SELECT A SAMPLE") }
    var pendingExportName by rememberSaveable { mutableStateOf("") }
    val importLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            val imported = AudioLibrary.importAudio(context, uri)
            if (imported != null) {
                selectedAsset = imported.name
                browserMessage = "IMPORTED  /  " + imported.name
            } else {
                browserMessage = "IMPORT FAILED  /  CHECK AUDIO FORMAT"
            }
        }
    }
    val exportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("audio/*")
    ) { uri ->
        val source = userFiles.firstOrNull { it.name == pendingExportName }
        if (uri != null && source != null) {
            val exported = try {
                val output = context.contentResolver.openOutputStream(uri)
                    ?: throw IllegalStateException("Cannot open destination")
                output.use { destination ->
                    source.inputStream().use { input -> input.copyTo(destination) }
                }
                true
            } catch (_: Exception) {
                false
            }
            browserMessage = if (exported) "EXPORTED  /  " + source.name else "EXPORT FAILED"
        } else {
            browserMessage = "EXPORT CANCELLED"
        }
    }
    DisposableEffect(Unit) {
        onDispose { TakePlayer.stop() }
    }
    val selectedTake = userFiles.firstOrNull { it.name == selectedAsset }
    val takeIsPlaying = selectedTake?.let { TakePlayer.isActive(it) } == true
    val sourceAssets = when (selected) {
        0 -> listOf("808_KICK_DEEP.wav", "SNARE_DUST_04.wav", "CLAP_TIGHT_02.wav", "HAT_OPEN_07.wav")
        1 -> listOf("VOCAL_AH_01.wav", "BREATH_FX_03.wav", "CHOP_HIGH_02.wav", "ADLIB_TEXTURE.wav")
        2 -> listOf("ACID_LINE_124.wav", "DARK_PLUCK_08.wav", "ARP_MINOR_02.wav", "KEYS_LOOP_04.wav")
        3 -> listOf("ROOM_TONE.wav", "TAPE_HISS.wav", "NIGHT_WIND.wav", "REVERSE_WASH.wav")
        else -> userFiles.map { it.name }.ifEmpty { listOf("NO AUDIO FILES", "RECORD OR IMPORT A TAKE") }
    }
    val assets = sourceAssets.filter { it.contains(query, ignoreCase = true) }

    Column(modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Panel)
        .border(1.dp, Line, RoundedCornerShape(14.dp)).padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column {
                Text("BROWSER", color = White, fontSize = 13.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
                Text(if (selected == 4) recordingStatus else "LIBRARY / LOCAL",
                    color = if (selected == 4) Green else Muted, fontSize = 7.sp, letterSpacing = .8.sp,
                    maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
            }
            Spacer(Modifier.weight(1f))
            Text("＋ IMPORT", color = Green, fontSize = 7.sp, fontWeight = FontWeight.Bold,
                modifier = Modifier.clip(RoundedCornerShape(5.dp)).background(Green.copy(alpha = .12f))
                    .clickable { importLauncher.launch(arrayOf("audio/*")) }
                    .padding(horizontal = 8.dp, vertical = 9.dp))
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                placeholder = { Text("SEARCH SAMPLES", color = Muted, fontSize = 8.sp) },
                leadingIcon = { Icon(Icons.Default.Search, null, tint = Muted, modifier = Modifier.size(15.dp)) },
                singleLine = true,
                modifier = Modifier.widthIn(min = 130.dp, max = 190.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedTextColor = White,
                    unfocusedTextColor = White,
                    focusedBorderColor = Green,
                    unfocusedBorderColor = Line,
                    cursorColor = Green
                )
            )
        }
        Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Column(Modifier.weight(.9f).fillMaxHeight().clip(RoundedCornerShape(8.dp)).background(Color(0xFF0B130E)).padding(6.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("LIBRARY", color = Muted, fontSize = 7.sp, letterSpacing = 1.sp, modifier = Modifier.padding(6.dp))
                categories.forEachIndexed { index, category ->
                    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(6.dp))
                        .background(if (selected == index) Panel2 else Color.Transparent)
                        .clickable {
                            selected = index
                            selectedAsset = ""
                            query = ""
                            browserMessage = if (index == 4) {
                                if (userFiles.isEmpty()) "NO USER AUDIO FILES" else userFiles.size.toString() + " AUDIO FILE(S)"
                            } else category + " SELECTED"
                        }.padding(horizontal = 7.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.FolderOpen, null, tint = if (selected == index) Green else Muted, modifier = Modifier.size(13.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(category, color = if (selected == index) White else Muted, fontSize = 7.sp, maxLines = 1)
                    }
                }
            }
            Column(Modifier.weight(1.35f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Text(categories[selected], color = White, fontSize = 9.sp, fontWeight = FontWeight.Bold)
                if (assets.isEmpty()) {
                    Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                        Text("NO MATCHING SAMPLES", color = Muted, fontSize = 8.sp)
                    }
                } else {
                    assets.forEach { asset ->
                        Row(Modifier.weight(1f).fillMaxWidth().clip(RoundedCornerShape(7.dp))
                            .background(if (selectedAsset == asset) Green.copy(alpha = .12f) else Panel2)
                            .border(1.dp, if (selectedAsset == asset) Green.copy(alpha = .45f) else Line, RoundedCornerShape(7.dp))
                            .clickable {
                                selectedAsset = asset
                                browserMessage = asset + " SELECTED"
                            }.padding(horizontal = 9.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.GraphicEq, null, tint = if (selectedAsset == asset) Green else Muted, modifier = Modifier.size(15.dp))
                            Spacer(Modifier.width(8.dp))
                            Column(Modifier.weight(1f)) {
                                Text(asset, color = White, fontSize = 7.sp, fontWeight = FontWeight.Medium, maxLines = 1)
                                Text(if (selected == 4) selectedTake?.let { AudioLibrary.typeLabel(it) } ?: "USER AUDIO" else "SAMPLE LIBRARY  /  PREVIEW PENDING", color = Muted, fontSize = 6.sp)
                            }
                            Text(if (selectedAsset == asset) "✓" else "＋", color = Green, fontSize = 10.sp)
                        }
                    }
                }
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(browserMessage, color = Muted, fontSize = 6.sp, modifier = Modifier.weight(1f), maxLines = 1,
                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                    Text(if (takeIsPlaying) "STOP" else "PREVIEW", color = Green, fontSize = 7.sp, fontWeight = FontWeight.Bold,
                        modifier = Modifier.clip(RoundedCornerShape(5.dp)).background(Green.copy(alpha = .12f))
                            .clickable {
                                if (selected == 4 && selectedTake != null) {
                                    if (takeIsPlaying) {
                                        TakePlayer.stop()
                                        browserMessage = "PLAYBACK STOPPED"
                                    } else {
                                        browserMessage = if (TakePlayer.play(selectedTake)) {
                                            "PLAYING  /  " + selectedTake.name
                                        } else {
                                            "WAV PLAYBACK FAILED"
                                        }
                                    }
                                } else {
                                    browserMessage = "SAMPLE PREVIEW NOT CONNECTED YET"
                                }
                            }.padding(horizontal = 10.dp, vertical = 7.dp))
                    Text("ADD TO TRACK",
                        color = if (selected == 4 && selectedTake != null) Green else Muted,
                        fontSize = 7.sp, fontWeight = FontWeight.Bold,
                        modifier = Modifier.clip(RoundedCornerShape(5.dp))
                            .background(if (selected == 4) Green.copy(alpha = .12f) else Panel2)
                            .clickable {
                                if (selected == 4 && selectedTake != null) {
                                    TakePlayer.stop()
                                    onAddAudioClip(selectedTake) { message -> browserMessage = message }
                                } else if (selected == 4) {
                                    browserMessage = "SELECT A RECORDED OR IMPORTED AUDIO FILE"
                                } else {
                                    browserMessage = "IMPORT A REAL AUDIO FILE TO CREATE A CLIP"
                                }
                            }.padding(horizontal = 8.dp, vertical = 7.dp))
                    if (selected == 4) {
                        Text("EXPORT",
                            color = Muted, fontSize = 7.sp, fontWeight = FontWeight.Bold,
                            modifier = Modifier.clip(RoundedCornerShape(5.dp)).background(Panel2)
                                .clickable {
                                    if (selectedTake != null) {
                                        pendingExportName = selectedTake.name
                                        exportLauncher.launch(selectedTake.name)
                                    } else {
                                        browserMessage = "SELECT A RECORDED TAKE"
                                    }
                                }.padding(horizontal = 8.dp, vertical = 7.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun Footer(wide: Boolean) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 1.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("SLAP  /  AUDIO CLIP ENGINE 0.6.0", color = Muted, fontSize = 7.sp, letterSpacing = 1.sp, fontWeight = FontWeight.Medium)
        Spacer(Modifier.weight(1f))
        Text(if (wide) "TABLET STUDIO  •  LANDSCAPE" else "TOUCH STUDIO  •  PORTRAIT", color = Green, fontSize = 7.sp, letterSpacing = .8.sp, fontWeight = FontWeight.Bold)
    }
}
