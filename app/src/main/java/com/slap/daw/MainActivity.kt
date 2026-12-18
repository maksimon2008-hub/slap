package com.slap.daw

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.media.ToneGenerator
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.UploadFile
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.runtime.toMutableStateList
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.window.Dialog
import java.io.File
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.pow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext


private data class SlapThemePalette(
    val id: String,
    val name: String,
    val subtitle: String,
    val bg: Color,
    val panel: Color,
    val panel2: Color,
    val line: Color,
    val accent: Color,
    val muted: Color,
    val icon: Color
)

private val slapThemes = listOf(
    SlapThemePalette("default", "DEFAULT", "Текущая SLAP", Color(0xFF080D0A), Color(0xFF101A14), Color(0xFF17251C), Color(0xFF2A3D30), Color(0xFFB7F36B), Color(0xFF83938A), Color(0xFFB5E87C)),
    SlapThemePalette("solar", "SOLAR", "Тёплый солнечный свет", Color(0xFF100B08), Color(0xFF21150F), Color(0xFF2D1D13), Color(0xFF58351D), Color(0xFFFFB84D), Color(0xFFB99A7A), Color(0xFFFFD078)),
    SlapThemePalette("neptune", "NEPTUNE", "Глубокий океанический синий", Color(0xFF060D18), Color(0xFF0D1A2B), Color(0xFF13263B), Color(0xFF24445E), Color(0xFF63C9F4), Color(0xFF829CB3), Color(0xFF8EDBFA)),
    SlapThemePalette("lunar", "LUNAR", "Холодный лунный графит", Color(0xFF0A0C12), Color(0xFF171B25), Color(0xFF222938), Color(0xFF3A465A), Color(0xFFD6E0F5), Color(0xFF929FB5), Color(0xFFE6ECF8)),
    SlapThemePalette("breeze", "BREEZE", "Спокойный морской бриз", Color(0xFF071211), Color(0xFF102321), Color(0xFF18312E), Color(0xFF2C514A), Color(0xFF7FE3C1), Color(0xFF87AAA1), Color(0xFF9BF0D2))
)

private var Bg = Color(0xFF080D0A)
private var Panel = Color(0xFF101A14)
private var Panel2 = Color(0xFF17251C)
private var Line = Color(0xFF2A3D30)
private var Lime = Color(0xFFB7F36B)
private var IconLime = Color(0xFFB5E87C)
private var White = Color(0xFFF0F5EF)
private var Muted = Color(0xFF83938A)
private val RecordRed = Color(0xFFFF6570)
private var BeatColor = Color(0xFFB7F36B)
private val VocalColor = Color(0xFF72C6D9)
private val ImportColor = Color(0xFFB59BE8)
private const val KEY_BPM_URL = "https://vocalremover.org/key-bpm-finder"

private fun applySlapTheme(id: String) {
    val theme = slapThemes.firstOrNull { it.id == id } ?: slapThemes.first()
    Bg = theme.bg
    Panel = theme.panel
    Panel2 = theme.panel2
    Line = theme.line
    Lime = theme.accent
    IconLime = theme.icon
    Muted = theme.muted
    BeatColor = theme.accent
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = android.graphics.Color.rgb(8, 13, 10)
        window.navigationBarColor = android.graphics.Color.rgb(8, 13, 10)
        setContent { SlapApp() }
    }
}

@Composable
fun SlapApp() {
    val context = LocalContext.current
    val appPrefs = remember { context.getSharedPreferences("slap_app_settings", android.content.Context.MODE_PRIVATE) }
    var selectedTheme by remember { mutableStateOf(appPrefs.getString("theme", "default") ?: "default") }
    var activeProjectId by remember { mutableStateOf<String?>(null) }
    val palette = slapThemes.firstOrNull { it.id == selectedTheme } ?: slapThemes.first()
    val animatedBg by animateColorAsState(palette.bg, tween(420), label = "theme-bg")
    val animatedPanel by animateColorAsState(palette.panel, tween(420), label = "theme-panel")
    val animatedPanel2 by animateColorAsState(palette.panel2, tween(420), label = "theme-panel2")
    val animatedLine by animateColorAsState(palette.line, tween(420), label = "theme-line")
    val animatedAccent by animateColorAsState(palette.accent, tween(420), label = "theme-accent")
    val animatedIcon by animateColorAsState(palette.icon, tween(420), label = "theme-icon")
    val animatedMuted by animateColorAsState(palette.muted, tween(420), label = "theme-muted")
    SideEffect {
        Bg = animatedBg
        Panel = animatedPanel
        Panel2 = animatedPanel2
        Line = animatedLine
        Lime = animatedAccent
        IconLime = animatedIcon
        Muted = animatedMuted
        BeatColor = animatedAccent
    }
    SideEffect {
        (context as? ComponentActivity)?.window?.let { window ->
            val color = Bg.toArgb()
            window.statusBarColor = color
            window.navigationBarColor = color
        }
    }
    AnimatedContent(
        targetState = activeProjectId,
        transitionSpec = {
            (fadeIn(tween(220)) + slideInVertically(tween(260)) { it / 18 }) togetherWith
                (fadeOut(tween(160)) + slideOutVertically(tween(200)) { -it / 24 })
        },
        label = "screen-transition"
    ) { projectId ->
        if (projectId == null) {
            ProjectBrowser(
                themeId = selectedTheme,
                onOpen = { activeProjectId = it },
                onCreate = { name -> ProjectLibrary.create(context, name)?.let { activeProjectId = it.id } }
            )
        } else {
            StudioScreen(
                projectId = projectId,
                themeId = selectedTheme,
                onThemeChange = { id ->
                    selectedTheme = id
                    appPrefs.edit().putString("theme", id).apply()
                },
                onExitProject = { activeProjectId = null }
            )
        }
    }
}

@Composable
private fun StudioScreen(projectId: String, themeId: String, onThemeChange: (String) -> Unit, onExitProject: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val studioPrefs = remember(projectId) { context.getSharedPreferences("slap_app_settings", android.content.Context.MODE_PRIVATE) }
    val tracks = remember(projectId) { VoiceProjectStore.load(context, projectId).toMutableStateList() }

    var tempo by remember(projectId) { mutableIntStateOf(VoiceProjectStore.loadTempo(context, projectId)) }
    var mixer by remember(projectId) { mutableStateOf(MixerStore.load(context, projectId)) }
    var cursorMs by remember { mutableLongStateOf(0L) }
    var playheadMs by remember { mutableLongStateOf(0L) }
    var playing by remember { mutableStateOf(false) }
    var recording by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("ИМПОРТИРУЙ БИТ ДЛЯ НАЧАЛА") }
    var selectedClipId by remember { mutableStateOf<String?>(null) }
    var showTempoDialog by remember { mutableStateOf(false) }
    var showMixerDialog by remember { mutableStateOf(false) }
    var showChannelDialog by remember { mutableStateOf(false) }
    var showClipActions by remember { mutableStateOf(false) }
    var livePeaks by remember { mutableStateOf<List<Float>>(emptyList()) }
    var liveInputPeak by remember { mutableFloatStateOf(0f) }
    var showSettingsDialog by remember { mutableStateOf(false) }
    var zoom by remember { mutableFloatStateOf(1f) }
    var takeStartMs by remember { mutableLongStateOf(0L) }
    var recordingLaneId by remember { mutableStateOf<String?>(null) }
    var takeBeforeRecording by remember { mutableStateOf<String?>(null) }
    var splitMode by remember { mutableStateOf(false) }
    var countInEnabled by remember { mutableStateOf(studioPrefs.getBoolean("count_in_enabled", false)) }
    var metronomeEnabled by remember { mutableStateOf(studioPrefs.getBoolean("metronome_enabled", false)) }
    var countInActive by remember { mutableStateOf(false) }
    var countInBeat by remember { mutableIntStateOf(0) }
    var countInJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    val clickGenerator = remember { ToneGenerator(AudioManager.STREAM_MUSIC, 82) }
    DisposableEffect(clickGenerator) {
        onDispose { clickGenerator.release() }
    }

    val importLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            scope.launch {
                busy = true
                status = "ИМПОРТ АУДИО..."
                val imported = withContext(Dispatchers.IO) { AudioLibrary.importAudio(context, uri) }
                if (imported == null) {
                    status = "ОШИБКА ИМПОРТА / ФОРМАТ НЕ ПОДДЕРЖИВАЕТСЯ"
                } else {
                    status = "ПОДГОТОВКА ВОЛНОВОЙ ФОРМЫ..."
                    val analysis = withContext(Dispatchers.Default) { AudioWaveformAnalyzer.analyze(imported) }
                    val role = if (tracks.none { it.role == "BEAT" }) "BEAT" else "AUDIO"
                    val title = if (role == "BEAT") "БИТ / " + imported.name else imported.name
                    val track = VoiceTrack.create(imported, role, title).copy(
                        durationMs = analysis?.durationMs ?: AudioWaveformAnalyzer.durationMs(imported) ?: 0L,
                        sourceDurationMs = analysis?.durationMs ?: AudioWaveformAnalyzer.durationMs(imported) ?: 0L,
                        waveform = analysis?.waveform ?: ""
                    )
                    tracks.add(track)
                    status = if (role == "BEAT") "БИТ ДОБАВЛЕН" else "АУДИОДОРОЖКА ДОБАВЛЕНА"
                    VoiceProjectStore.save(context, projectId, tracks, tempo)
                    ProjectLibrary.update(context, projectId, tracks, tempo)
                }
                busy = false
            }
        }
    }

    fun stopSession() {
        if (countInActive) {
            countInJob?.cancel()
            countInJob = null
            countInActive = false
            countInBeat = 0
            status = "ОТСЧЁТ ОТМЕНЁН"
            return
        }
        val wasRecording = recording
        val stoppedAt = if (playing || recording) VoiceSessionPlayer.positionMs() else cursorMs
        if (stoppedAt > 0L) {
            cursorMs = stoppedAt
            playheadMs = stoppedAt
        }
        recording = false
        playing = false
        VoiceSessionPlayer.stop()
        if (wasRecording) {
            busy = true
            status = "СОХРАНЯЮ ВОКАЛЬНЫЙ КЛИП..."
            AudioRecorder.stop()
            scope.launch {
                while (AudioRecorder.isFinalizing) delay(50L)
                val latest = AudioRecorder.latestRecording(context)
                if (latest != null && latest.absolutePath != takeBeforeRecording) {
                    status = "СТРОЮ ВОЛНОВУЮ ФОРМУ..."
                    val analysis = withContext(Dispatchers.Default) { AudioWaveformAnalyzer.analyze(latest) }
                    val duration = analysis?.durationMs ?: AudioWaveformAnalyzer.durationMs(latest) ?: (stoppedAt - takeStartMs)
                    val clipEnd = takeStartMs + duration.coerceAtLeast(1L)
                    val vocalLanes = tracks.filter { it.role == "VOCAL" }.groupBy { it.laneId }
                    val freeLane = vocalLanes.entries.firstOrNull { entry ->
                        entry.key == recordingLaneId && entry.value.none { existing ->
                            val existingEnd = existing.startMs + existing.durationMs
                            takeStartMs < existingEnd && clipEnd > existing.startMs
                        }
                    } ?: vocalLanes.entries.firstOrNull { entry ->
                        entry.value.none { existing ->
                            val existingEnd = existing.startMs + existing.durationMs
                            takeStartMs < existingEnd && clipEnd > existing.startMs
                        }
                    }
                    val laneId = freeLane?.key ?: ("vocal_lane_" + System.nanoTime().toString())
                    val laneNumber = if (freeLane != null) {
                        vocalLanes.keys.indexOf(freeLane.key) + 1
                    } else {
                        vocalLanes.size + 1
                    }
                    val clip = VoiceTrack.create(
                        latest,
                        "VOCAL",
                        "ВОКАЛ " + laneNumber.toString().padStart(2, '0')
                    ).copy(
                        durationMs = duration,
                        sourceDurationMs = duration,
                        waveform = analysis?.waveform ?: "",
                        startMs = takeStartMs,
                        laneId = laneId
                    )
                    tracks.add(clip)
                    selectedClipId = clip.id
                    status = if (freeLane == null && vocalLanes.isNotEmpty()) {
                        "КЛИП СОХРАНЁН НА НОВОЙ ДОРОЖКЕ: КОНФЛИКТ ПО ВРЕМЕНИ"
                    } else {
                        "ВОКАЛЬНЫЙ КЛИП СОХРАНЁН В ДОРОЖКУ"
                    }
                    VoiceProjectStore.save(context, projectId, tracks, tempo)
                    ProjectLibrary.update(context, projectId, tracks, tempo)
                } else {
                    status = "НОВЫЙ КЛИП НЕ СОХРАНЁН"
                }
                busy = false
            }
        } else {
            status = "ОСТАНОВЛЕНО"
        }
    }

    fun startSession(alsoRecord: Boolean) {
        if (busy || recording) return
        if (alsoRecord && tracks.none { it.role == "BEAT" && !it.muted }) {
            status = if (tracks.any { it.role == "BEAT" }) "ВКЛЮЧИ ДОРОЖКУ БИТА" else "СНАЧАЛА ИМПОРТИРУЙ БИТ"
            return
        }
        if (alsoRecord) {
            takeBeforeRecording = AudioRecorder.latestRecording(context)?.absolutePath
            takeStartMs = cursorMs
            val vocalGroups = tracks.filter { it.role == "VOCAL" }.groupBy { it.laneId }
            recordingLaneId = vocalGroups.entries.firstOrNull { entry ->
                entry.value.none { clip -> cursorMs >= clip.startMs && cursorMs < clip.startMs + clip.durationMs }
            }?.key ?: ("vocal_lane_" + System.nanoTime().toString())
            status = "ПОДГОТОВКА К ЗАПИСИ..."
        } else {
            status = "ЗАГРУЗКА СЕССИИ..."
        }
        VoiceSessionPlayer.play(context, tracks.toList(), cursorMs, { ready ->
            if (!ready) {
                playing = false
                recording = false
                status = "НЕ УДАЛОСЬ ОТКРЫТЬ АУДИОДОРОЖКУ"
            } else {
                playing = true
                playheadMs = cursorMs
                if (alsoRecord) {
                    val started = AudioRecorder.start(context, AudioRouteManager.selectedInputId(context))
                    recording = started
                    status = if (started) "ЗАПИСЬ ВОКАЛА / 48 КГЦ" else "НЕ УДАЛОСЬ ЗАПУСТИТЬ МИКРОФОН"
                    if (!started) {
                        recordingLaneId = null
                        playing = false
                        VoiceSessionPlayer.stop()
                    }
                } else {
                    status = "ВОСПРОИЗВЕДЕНИЕ С ПОЗИЦИИ КУРСОРА"
                }
            }
        }, mixer)
    }

    fun startRecordingWithCountIn() {
        if (!countInEnabled) {
            startSession(alsoRecord = true)
            return
        }
        if (busy || recording || countInActive) return
        countInActive = true
        countInBeat = 0
        status = "ПОДГОТОВКА · COUNT-IN"
        countInJob?.cancel()
        countInJob = scope.launch {
            val beatMs = (60_000.0 / tempo.toDouble()).roundToInt().toLong().coerceAtLeast(120L)
            repeat(3) { index ->
                countInBeat = index + 1
                status = "ОТСЧЁТ ${index + 1} / 3"
                clickGenerator.startTone(ToneGenerator.TONE_PROP_BEEP, 65)
                delay(beatMs)
            }
            countInActive = false
            countInBeat = 0
            countInJob = null
            startSession(alsoRecord = true)
        }
    }

    LaunchedEffect(playing, metronomeEnabled, tempo, countInActive) {
        if (playing && metronomeEnabled && !countInActive) {
            val beatMs = (60_000.0 / tempo.toDouble()).roundToInt().toLong().coerceAtLeast(120L)
            var beat = 0
            while (playing && metronomeEnabled && !countInActive) {
                clickGenerator.startTone(
                    if (beat % 4 == 0) ToneGenerator.TONE_PROP_ACK else ToneGenerator.TONE_PROP_BEEP,
                    if (beat % 4 == 0) 70 else 45
                )
                beat++
                delay(beatMs)
            }
        }
    }

    val microphonePermission = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) startRecordingWithCountIn()
        else status = "НЕТ РАЗРЕШЕНИЯ НА МИКРОФОН"
    }

    LaunchedEffect(projectId) {
        var lastTick = android.os.SystemClock.elapsedRealtime()
        while (true) {
            delay(10_000L)
            val now = android.os.SystemClock.elapsedRealtime()
            ProjectLibrary.addWorkTime(context, projectId, now - lastTick)
            lastTick = now
        }
    }

    LaunchedEffect(tracks.toList(), tempo) {
        VoiceProjectStore.save(context, projectId, tracks.toList(), tempo)
        ProjectLibrary.update(context, projectId, tracks.toList(), tempo)
    }

    LaunchedEffect(mixer) {
        MixerStore.save(context, projectId, mixer)
        VoiceSessionPlayer.updateMix(playheadMs, tracks.toList(), mixer)
    }

    LaunchedEffect(playing, recording, mixer) {
        while (playing || recording) {
            val position = VoiceSessionPlayer.positionMs()
            playheadMs = position
            if (playing) VoiceSessionPlayer.updateMix(position, tracks.toList(), mixer)
            if (playing) cursorMs = position
            if (recording) {
                livePeaks = AudioRecorder.liveWaveform()
                liveInputPeak = AudioRecorder.inputPeak()
            }
            delay(20L)
            val endMs = tracks.maxOfOrNull { it.startMs + it.durationMs } ?: 0L
            if (playing && !recording && endMs > 0L && position >= endMs) {
                VoiceSessionPlayer.stop()
                playing = false
                cursorMs = endMs
                playheadMs = endMs
                status = "ВОСПРОИЗВЕДЕНИЕ ЗАВЕРШЕНО"
            }
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            AudioRecorder.stop()
            VoiceSessionPlayer.stop()
        }
    }

    val audioManager = remember { context.getSystemService(AudioManager::class.java) }
    var deviceRevision by remember { mutableIntStateOf(0) }
    DisposableEffect(audioManager) {
        val callback = object : AudioDeviceCallback() {
            override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>) {
                deviceRevision++
            }
            override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>) {
                deviceRevision++
            }
        }
        audioManager.registerAudioDeviceCallback(callback, Handler(Looper.getMainLooper()))
        onDispose { audioManager.unregisterAudioDeviceCallback(callback) }
    }

    fun moveCursorTo(positionMs: Long) {
        val safe = positionMs.coerceAtLeast(0L)
        cursorMs = safe
        playheadMs = safe
        if (playing && !recording) VoiceSessionPlayer.seekToPosition(safe)
    }

    fun splitClipAt(positionMs: Long) {
        if (playing || recording || busy) { status = "ОСТАНОВИ ВОСПРОИЗВЕДЕНИЕ ПЕРЕД РАЗРЕЗАНИЕМ"; return }
        val clip = tracks.firstOrNull { it.id == selectedClipId }
        if (clip == null) { status = "СНАЧАЛА ВЫБЕРИ КЛИП"; return }
        val local = positionMs - clip.startMs
        if (local < 80L || local > clip.durationMs - 80L) { status = "КУРСОР ДОЛЖЕН БЫТЬ ВНУТРИ КЛИПА"; return }
        val right = clip.copy(
            id = java.util.UUID.randomUUID().toString(), title = clip.title + " · 2",
            startMs = positionMs, durationMs = clip.durationMs - local,
            sourceOffsetMs = clip.sourceOffsetMs + local
        )
        val index = tracks.indexOfFirst { it.id == clip.id }
        if (index >= 0) {
            tracks[index] = clip.copy(durationMs = local)
            tracks.add(index + 1, right)
            selectedClipId = right.id
            status = "КЛИП РАЗРЕЗАН НА ДВЕ ЧАСТИ"
        }
        splitMode = false
    }

    val onRecord = {
        if (recording || countInActive) {
            stopSession()
        } else if (context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
            startRecordingWithCountIn()
        } else {
            microphonePermission.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    Box(
        Modifier.fillMaxSize().background(
            Brush.linearGradient(listOf(Panel2, Bg, Bg))
        )
    ) {
        Column(
            Modifier.fillMaxSize().padding(horizontal = 12.dp, vertical = 9.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            ProjectSessionHeader(
                projectName = ProjectLibrary.get(context, projectId)?.name ?: "МОЙ ПРОЕКТ",
                onProjects = {
                    if (playing || recording || busy) status = "СНАЧАЛА ОСТАНОВИ ЗАПИСЬ ИЛИ ВОСПРОИЗВЕДЕНИЕ"
                    else {
                        VoiceProjectStore.save(context, projectId, tracks.toList(), tempo)
                        ProjectLibrary.update(context, projectId, tracks.toList(), tempo)
                        onExitProject()
                    }
                }
            )
            TopToolbar(
                tempo = tempo,
                onTempo = { showTempoDialog = true },
                onBpmKey = {
                    try {
                        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(KEY_BPM_URL)))
                    } catch (_: Exception) {
                        status = "НЕ НАЙДЕН БРАУЗЕР ДЛЯ ССЫЛКИ"
                    }
                },
                onMixer = { showMixerDialog = true },
                onSettings = { showSettingsDialog = true },
                trackCount = tracks.size,
                status = status
            )
            VoiceTransport(
                playing = playing,
                recording = recording,
                busy = busy,
                positionMs = playheadMs,
                countInActive = countInActive,
                countInBeat = countInBeat,
                countInEnabled = countInEnabled,
                metronomeEnabled = metronomeEnabled,
                onToggleCountIn = {
                    countInEnabled = !countInEnabled
                    studioPrefs.edit().putBoolean("count_in_enabled", countInEnabled).apply()
                },
                onToggleMetronome = {
                    metronomeEnabled = !metronomeEnabled
                    studioPrefs.edit().putBoolean("metronome_enabled", metronomeEnabled).apply()
                },
                onRecord = onRecord,
                onPlay = { if (playing || recording) stopSession() else startSession(alsoRecord = false) },
                onStop = { stopSession() },
                onBack = {
                    val barMs = 240_000.0 / tempo.toDouble()
                    if (playing || recording) stopSession()
                    cursorMs = (cursorMs - barMs.roundToInt()).coerceAtLeast(0L)
                    playheadMs = cursorMs
                },
                onForward = {
                    val barMs = 240_000.0 / tempo.toDouble()
                    if (playing || recording) stopSession()
                    cursorMs += barMs.roundToInt().toLong()
                    playheadMs = cursorMs
                }
            )
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                    .background(Panel).border(1.dp, Line, RoundedCornerShape(12.dp))
                    .padding(horizontal = 11.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("PINCH ZOOM", color = Lime, fontSize = 8.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.width(9.dp))
                Text("РАЗВЕДИ / СВЕДИ ДВА ПАЛЬЦА", color = Muted, fontSize = 8.sp)
                Spacer(Modifier.weight(1f))
                Text("−", Modifier.size(24.dp).clip(RoundedCornerShape(6.dp)).background(Panel2).clickable { zoom = (zoom / 1.35f).coerceIn(.20f, 24f) }.padding(vertical = 3.dp), color = Lime, textAlign = androidx.compose.ui.text.style.TextAlign.Center, fontSize = 13.sp, fontWeight = FontWeight.Black)
                Text((zoom * 100).roundToInt().toString() + "%", color = White, fontSize = 9.sp, fontWeight = FontWeight.Bold)
                Text("+", Modifier.size(24.dp).clip(RoundedCornerShape(6.dp)).background(Panel2).clickable { zoom = (zoom * 1.35f).coerceIn(.20f, 24f) }.padding(vertical = 3.dp), color = Lime, textAlign = androidx.compose.ui.text.style.TextAlign.Center, fontSize = 13.sp, fontWeight = FontWeight.Black)
                Spacer(Modifier.width(8.dp))
                Text("СЕТКА 1/16", color = Muted, fontSize = 7.sp)
            }
            ArrangementTimeline(
                modifier = Modifier.weight(1f),
                tracks = tracks,
                tempo = tempo,
                zoom = zoom,
                onZoomChange = { zoom = it },
                cursorMs = cursorMs,
                playheadMs = playheadMs,
                selectedClipId = selectedClipId,
                recording = recording,
                recordingLaneId = recordingLaneId,
                livePeaks = livePeaks,
                takeStartMs = takeStartMs,
                onCursorChange = { moveCursorTo(it) },
                onGainPointChange = { clip, db ->
                    val index = tracks.indexOfFirst { it.id == clip.id }
                    if (index >= 0) tracks[index] = clip.copy(gainPointDb = db.coerceIn(-12f, 6f))
                },
                splitMode = splitMode,
                onToggleSplit = { splitMode = !splitMode },
                onSplit = { splitClipAt(it) },
                onTrimLeft = { clip, delta ->
                    if (!playing && !recording) {
                        val applied = delta.coerceIn(-clip.sourceOffsetMs, (clip.durationMs - 100L).coerceAtLeast(0L))
                        val index = tracks.indexOfFirst { it.id == clip.id }
                        if (index >= 0) tracks[index] = clip.copy(startMs = (clip.startMs + applied).coerceAtLeast(0L), durationMs = (clip.durationMs - applied).coerceAtLeast(100L), sourceOffsetMs = (clip.sourceOffsetMs + applied).coerceAtLeast(0L))
                    }
                },
                onTrimRight = { clip, delta ->
                    if (!playing && !recording) {
                        val index = tracks.indexOfFirst { it.id == clip.id }
                        val maxDuration = (clip.sourceDurationMs.coerceAtLeast(clip.durationMs + clip.sourceOffsetMs) - clip.sourceOffsetMs).coerceAtLeast(100L)
                        val newDuration = (clip.durationMs + delta).coerceIn(100L, maxDuration)
                        if (index >= 0) tracks[index] = clip.copy(durationMs = newDuration)
                    }
                },
                onSelectClip = { selectedClipId = it },
                onOpenChannel = { selectedClipId = it; showClipActions = true },
                onMoveClip = { clip, deltaMs ->
                    val snapMs = (60_000.0 / tempo.toDouble() / 4.0).roundToInt().coerceAtLeast(1)
                    val moved = (clip.startMs + deltaMs).coerceAtLeast(0L)
                    val snapped = ((moved.toDouble() / snapMs).roundToInt() * snapMs).toLong()
                    val index = tracks.indexOfFirst { it.id == clip.id }
                    if (index >= 0) tracks[index] = clip.copy(startMs = snapped)
                    status = "КЛИП ПЕРЕМЕЩЁН ПО СЕТКЕ 1/16"
                },
                onToggleMute = { lane ->
                    lane.forEach { clip ->
                        val index = tracks.indexOfFirst { it.id == clip.id }
                        if (index >= 0) {
                            val updated = clip.copy(muted = !clip.muted)
                            tracks[index] = updated
                            VoiceSessionPlayer.setTrackVolume(updated.id, updated.volume, updated.muted)
                        }
                    }
                },
                onDelete = { clip ->
                    if (playing || recording) {
                        status = "ОСТАНОВИ СЕССИЮ ПЕРЕД УДАЛЕНИЕМ"
                    } else {
                        tracks.removeAll { it.id == clip.id }
                        status = "КЛИП УДАЛЁН"
                    }
                },
                onImport = { if (!busy && !playing && !recording) importLauncher.launch(arrayOf("audio/*")) }
            )
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("SLAP  /  VOICE STUDIO  0.9.7", color = Muted, fontSize = 7.sp, letterSpacing = .8.sp)
                Spacer(Modifier.weight(1f))
                Text("КУРСОР → REC → НОВЫЙ КЛИП", color = Lime, fontSize = 7.sp)
            }
        }
    }

    if (showTempoDialog) {
        TempoDialog(
            tempo = tempo,
            onDismiss = { showTempoDialog = false },
            onSave = {
                tempo = it.coerceIn(40, 240)
                VoiceProjectStore.save(context, projectId, tracks, tempo)
                showTempoDialog = false
            }
        )
    }
    if (showMixerDialog) {
        MixerDialog(
            mixer = mixer,
            onMixerChange = { mixer = it },
            onDismiss = { showMixerDialog = false }
        )
    }
    if (showChannelDialog) {
        val clip = tracks.firstOrNull { it.id == selectedClipId }
        InfoDialog(
            title = "КАНАЛ МИКШЕРА",
            message = (clip?.title ?: "Клип") + "\n\nКанал: MASTER (пока без назначения).\nНазначение INSERT-каналов появится вместе с микшером.",
            onDismiss = { showChannelDialog = false }
        )
    }
    if (showClipActions) {
        val clip = tracks.firstOrNull { it.id == selectedClipId }
        if (clip != null) {
            ClipActionsDialog(
                clip = clip,
                canUndo = AudioNormalizer.canUndo(File(clip.path)),
                onClipChange = { updated ->
                    val index = tracks.indexOfFirst { it.id == updated.id }
                    if (index >= 0) tracks[index] = updated
                },
                onDismiss = { showClipActions = false },
                onNormalize = {
                    showClipActions = false
                    busy = true
                    status = "NORMALIZE: ОБРАБОТКА..."
                    scope.launch {
                        val file = File(clip.path)
                        val success = withContext(Dispatchers.IO) { AudioNormalizer.normalize(file) }
                        if (success) {
                            val wave = withContext(Dispatchers.Default) { AudioWaveformAnalyzer.analyze(file) }
                            val index = tracks.indexOfFirst { it.id == clip.id }
                            if (index >= 0 && wave != null) tracks[index] = clip.copy(waveform = wave.waveform, durationMs = wave.durationMs)
                            status = "NORMALIZE ГОТОВ · ПИК -1 DBFS"
                        } else status = "NORMALIZE НЕ НУЖЕН / ФОРМАТ НЕ ПОДДЕРЖИВАЕТСЯ"
                        busy = false
                    }
                },
                onUndo = {
                    showClipActions = false
                    busy = true
                    scope.launch {
                        val file = File(clip.path)
                        val success = withContext(Dispatchers.IO) { AudioNormalizer.undo(file) }
                        if (success) {
                            val wave = withContext(Dispatchers.Default) { AudioWaveformAnalyzer.analyze(file) }
                            val index = tracks.indexOfFirst { it.id == clip.id }
                            if (index >= 0 && wave != null) tracks[index] = clip.copy(waveform = wave.waveform, durationMs = wave.durationMs)
                            status = "ОРИГИНАЛ ВОССТАНОВЛЕН"
                        } else status = "НЕТ РЕЗЕРВНОЙ КОПИИ"
                        busy = false
                    }
                }
            )
        }
    }
    if (showSettingsDialog) {
        AudioSettingsDialog(
            themeId = themeId,
            selectedTheme = themeId,
            onThemeChange = onThemeChange,
            deviceRevision = deviceRevision,
            onDeviceChanged = { deviceRevision++ },
            onDismiss = { showSettingsDialog = false },
            onOutputChanged = { id ->
                AudioRouteManager.saveOutput(context, id)
                VoiceSessionPlayer.setOutputDevice(context, id)
                status = "ВЫХОДНОЕ УСТРОЙСТВО ОБНОВЛЕНО"
            },
            onInputChanged = { id ->
                AudioRouteManager.saveInput(context, id)
                status = "МИКРОФОН ОБНОВЛЁН"
            }
        )
    }
}

@Composable
private fun ProjectSessionHeader(projectName: String, onProjects: () -> Unit) {
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Panel).border(1.dp, Line, RoundedCornerShape(12.dp)).padding(horizontal = 12.dp, vertical = 5.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
        Column(Modifier.weight(1f)) {
            Text("ТЕКУЩИЙ ПРОЕКТ", color = Muted, fontSize = 7.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
            Text(projectName, color = Lime, fontSize = 13.sp, fontWeight = FontWeight.Black, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        TextButton(onClick = onProjects) { Text("ПРОЕКТЫ  ▤", color = White, fontSize = 10.sp, fontWeight = FontWeight.Bold) }
    }
}

@Composable
private fun ProjectBrowser(themeId: String, onOpen: (String) -> Unit, onCreate: (String) -> Unit) {
    val context = LocalContext.current
    val projects = remember { mutableStateListOf<SlapProject>().apply { addAll(ProjectLibrary.list(context)) } }
    var showCreate by remember { mutableStateOf(false) }
    var newName by remember { mutableStateOf("") }
    var pendingDelete by remember { mutableStateOf<SlapProject?>(null) }
    fun reload() { projects.clear(); projects.addAll(ProjectLibrary.list(context)) }
    Box(Modifier.fillMaxSize().background(Brush.linearGradient(listOf(Panel2, Bg, Bg)))) {
        Column(Modifier.fillMaxSize().padding(24.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("SLAP", color = Lime, fontSize = 30.sp, fontWeight = FontWeight.Black, letterSpacing = 2.sp)
                    Text("ТВОИ ПРОЕКТЫ", color = White, fontSize = 13.sp, fontWeight = FontWeight.Bold, letterSpacing = 2.sp)
                }
                Text("VOICE STUDIO", color = Muted, fontSize = 9.sp)
            }
            Button(onClick = { newName = ""; showCreate = true }, colors = ButtonDefaults.buttonColors(containerColor = Lime, contentColor = Bg), shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth().height(52.dp)) {
                Text("＋  СОЗДАТЬ НОВЫЙ ПРОЕКТ", fontWeight = FontWeight.Black, letterSpacing = .7.sp)
            }
            Text("СОХРАНЁННЫЕ ПРОЕКТЫ  ·  ${projects.size}", color = Muted, fontSize = 9.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
            if (projects.isEmpty()) {
                Box(Modifier.fillMaxWidth().weight(1f).clip(RoundedCornerShape(16.dp)).background(Panel).border(1.dp, Line, RoundedCornerShape(16.dp)), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("♫", color = Lime, fontSize = 36.sp)
                        Text("ЗДЕСЬ ПОКА ПУСТО", color = White, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                        Text("Создай проект, чтобы начать записывать.", color = Muted, fontSize = 10.sp)
                    }
                }
            } else {
                Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                    projects.forEach { project ->
                        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Panel).border(1.dp, Line, RoundedCornerShape(14.dp)).padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f).clickable { onOpen(project.id) }.padding(vertical = 3.dp)) {
                                Text(project.name, color = White, fontSize = 14.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Spacer(Modifier.height(4.dp))
                                Text("${project.trackCount} клипов   ·   ${project.tempo} BPM   ·   ${formatTime(project.audioDurationMs)}", color = Muted, fontSize = 9.sp)
                                Text("Создан: " + java.text.SimpleDateFormat("dd.MM.yyyy", java.util.Locale.getDefault()).format(java.util.Date(project.createdAt)) + "   ·   Изменён: " + java.text.SimpleDateFormat("dd.MM.yyyy HH:mm", java.util.Locale.getDefault()).format(java.util.Date(project.updatedAt)), color = Muted, fontSize = 8.sp)
                                Text("Время в проекте: " + formatWorkTime(project.totalWorkMs), color = Lime, fontSize = 8.sp, fontWeight = FontWeight.Bold)
                            }
                            TextButton(onClick = { onOpen(project.id) }) { Text("ОТКРЫТЬ", color = Lime, fontSize = 9.sp) }
                            TextButton(onClick = { pendingDelete = project }) { Text("УДАЛИТЬ", color = RecordRed, fontSize = 9.sp) }
                        }
                    }
                }
            }
            Text("Проекты сохраняются автоматически на этом устройстве.", color = Muted, fontSize = 9.sp)
        }
    if (showCreate) {
        AlertDialog(onDismissRequest = { showCreate = false }, containerColor = Panel2,
            title = { Text("НОВЫЙ ПРОЕКТ", color = Lime, fontWeight = FontWeight.Black) },
            text = { OutlinedTextField(value = newName, onValueChange = { newName = it.take(48) }, singleLine = true, label = { Text("Название проекта") }, placeholder = { Text("Например, ETERNAL PAIN") }, colors = OutlinedTextFieldDefaults.colors(focusedTextColor = White, unfocusedTextColor = White, focusedBorderColor = Lime, unfocusedBorderColor = Line, focusedLabelColor = Lime, unfocusedLabelColor = Muted)) },
            confirmButton = { TextButton(onClick = { if (newName.isNotBlank()) { onCreate(newName); showCreate = false; reload() } }) { Text("СОЗДАТЬ", color = Lime) } },
            dismissButton = { TextButton(onClick = { showCreate = false }) { Text("ОТМЕНА", color = Muted) } })
    }
    }
    pendingDelete?.let { project ->
        AlertDialog(onDismissRequest = { pendingDelete = null }, containerColor = Panel2,
            title = { Text("УДАЛИТЬ ПРОЕКТ?", color = RecordRed, fontWeight = FontWeight.Black) },
            text = { Text("Ты точно уверен, что хочешь удалить «${project.name}»? Дорожки, настройки и принадлежащие проекту аудиофайлы будут удалены, если они не используются другими проектами. Это действие нельзя отменить.", color = White, fontSize = 12.sp) },
            confirmButton = { TextButton(onClick = { ProjectLibrary.delete(context, project.id); pendingDelete = null; reload() }) { Text("ДА, УДАЛИТЬ", color = RecordRed) } },
            dismissButton = { TextButton(onClick = { pendingDelete = null }) { Text("ОСТАВИТЬ", color = Lime) } })
    }
}

@Composable
private fun TopToolbar(
    tempo: Int,
    onTempo: () -> Unit,
    onBpmKey: () -> Unit,
    onMixer: () -> Unit,
    onSettings: () -> Unit,
    trackCount: Int,
    status: String
) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp))
            .background(Brush.horizontalGradient(listOf(Panel2, Panel, Bg)))
            .border(1.dp, Line, RoundedCornerShape(16.dp))
            .padding(horizontal = 11.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Box(
            Modifier.size(39.dp).clip(RoundedCornerShape(11.dp))
                .background(Panel2).border(1.dp, Line, RoundedCornerShape(11.dp)),
            contentAlignment = Alignment.Center
        ) {
            Text("S", color = IconLime, fontSize = 16.sp, fontWeight = FontWeight.Medium)
        }
        Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
            Text("SLAP", color = White, fontSize = 19.sp, fontWeight = FontWeight.Black, letterSpacing = 2.5.sp)
            Text(trackCount.toString() + " ДОРОЖЕК  /  " + status, color = Muted, fontSize = 7.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Spacer(Modifier.weight(1f))
        ToolbarButton("BPM " + tempo, onTempo, active = true)
        ToolbarButton("BPM/KEY", onBpmKey)
        ToolbarButton("MIXER", onMixer)
        IconButton(onClick = onSettings, modifier = Modifier.size(38.dp)) {
            Icon(Icons.Default.Settings, contentDescription = "Настройки аудио", tint = Lime)
        }
    }
}

@Composable
private fun ToolbarButton(label: String, onClick: () -> Unit, active: Boolean = false) {
    Text(
        label,
        Modifier.clip(RoundedCornerShape(8.dp))
            .background(Panel2)
            .border(1.dp, if (active) Lime.copy(alpha = .45f) else Line, RoundedCornerShape(8.dp))
            .clickable { onClick() }
            .padding(horizontal = 10.dp, vertical = 9.dp),
        color = if (active) Lime else White,
        fontSize = 8.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = .4.sp
    )
}

@Composable
private fun VoiceTransport(
    playing: Boolean,
    recording: Boolean,
    busy: Boolean,
    positionMs: Long,
    countInActive: Boolean,
    countInBeat: Int,
    countInEnabled: Boolean,
    metronomeEnabled: Boolean,
    onToggleCountIn: () -> Unit,
    onToggleMetronome: () -> Unit,
    onRecord: () -> Unit,
    onPlay: () -> Unit,
    onStop: () -> Unit,
    onBack: () -> Unit,
    onForward: () -> Unit
) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(15.dp))
            .background(Panel).border(1.dp, Line, RoundedCornerShape(15.dp))
            .padding(8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(7.dp)
    ) {
        TransportButton("⏮", "ТАКТ", onBack, enabled = !busy)
        TransportButton(if (recording) "■" else "●", if (recording) "STOP REC" else "REC", onRecord, RecordRed, recording, !busy)
        TransportButton(if (playing && !recording) "Ⅱ" else "▶", if (playing && !recording) "PLAYING" else "PLAY", onPlay, Lime, playing && !recording, !busy)
        TransportButton("■", "STOP", onStop, Muted, false, !busy)
        TransportButton("⏭", "ТАКТ", onForward, enabled = !busy)
        TransportButton(if (countInEnabled) "1·2·3" else "123", "COUNT", onToggleCountIn, Lime, countInEnabled, !busy && !recording && !countInActive)
        TransportButton(if (metronomeEnabled) "♩" else "♪", "METRO", onToggleMetronome, Color(0xFF80C8FF), metronomeEnabled, !busy)
        Spacer(Modifier.width(5.dp))
        Box(Modifier.width(1.dp).height(40.dp).background(Line))
        Column(Modifier.padding(start = 4.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(if (countInActive) "$countInBeat / 3" else formatTime(positionMs), color = if (countInActive) Lime else White, fontSize = 19.sp, fontWeight = FontWeight.SemiBold)
            Text(if (countInActive) "COUNT-IN" else if (recording) "ЗАПИСЬ / 48 КГЦ" else if (playing) "СЕССИЯ ИДЁТ" else "КУРСОР", color = if (recording) RecordRed else if (countInActive) Lime else Muted, fontSize = 7.sp)
        }
        Spacer(Modifier.weight(1f))
        Row(horizontalArrangement = Arrangement.spacedBy(3.dp), verticalAlignment = Alignment.Bottom) {
            listOf(7, 13, 9, 17, 11, 19, 8, 14, 6, 16, 10, 18, 8).forEach { h ->
                Box(
                    Modifier.width(4.dp).height((if (playing) h else 5).dp)
                        .clip(CircleShape).background(if (recording) RecordRed else if (playing) Lime else Line)
                )
            }
        }
    }
}

@Composable
private fun TransportButton(
    symbol: String,
    label: String,
    onClick: () -> Unit,
    tint: Color = White,
    active: Boolean = false,
    enabled: Boolean = true
) {
    Column(
        Modifier.widthIn(min = 48.dp).height(52.dp).clip(RoundedCornerShape(9.dp))
            .background(if (active) tint else Panel2)
            .border(1.dp, if (active) tint else Line, RoundedCornerShape(9.dp))
            .clickable(enabled = enabled) { onClick() }
            .padding(horizontal = 8.dp, vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Text(symbol, color = if (active) Bg else tint, fontSize = 17.sp, fontWeight = FontWeight.Black)
        Text(label, color = if (active) Bg else tint, fontSize = 6.sp, fontWeight = FontWeight.Bold, maxLines = 1)
    }
}

@Composable
private fun ArrangementTimeline(
    modifier: Modifier,
    tracks: SnapshotStateList<VoiceTrack>,
    tempo: Int,
    zoom: Float,
    onZoomChange: (Float) -> Unit,
    cursorMs: Long,
    playheadMs: Long,
    selectedClipId: String?,
    recording: Boolean,
    recordingLaneId: String?,
    livePeaks: List<Float>,
    takeStartMs: Long,
    onCursorChange: (Long) -> Unit,
    onGainPointChange: (VoiceTrack, Float) -> Unit,
    splitMode: Boolean,
    onToggleSplit: () -> Unit,
    onSplit: (Long) -> Unit,
    onTrimLeft: (VoiceTrack, Long) -> Unit,
    onTrimRight: (VoiceTrack, Long) -> Unit,
    onSelectClip: (String) -> Unit,
    onOpenChannel: (String) -> Unit,
    onMoveClip: (VoiceTrack, Long) -> Unit,
    onToggleMute: (List<VoiceTrack>) -> Unit,
    onDelete: (VoiceTrack) -> Unit,
    onImport: () -> Unit
) {
    val scroll = rememberScrollState()
    val density = LocalDensity.current
    val zoomScope = rememberCoroutineScope()
    val basePxPerSecond = 42f * zoom
    val maxEnd = tracks.maxOfOrNull { it.startMs + it.durationMs } ?: 0L
    val timelineMs = maxOf(60_000L, maxEnd + 30_000L, cursorMs + 30_000L)
    val widthDp = (timelineMs / 1000f * basePxPerSecond).coerceIn(1600f, 20_000f).dp
    val groups = tracks.groupBy { it.laneId }.values.toList()
    val scrollTimeMs = (scroll.value / density.density / basePxPerSecond * 1000f).toLong()

    Column(
        modifier.fillMaxWidth().clip(RoundedCornerShape(15.dp))
            .background(Panel).border(1.dp, Line, RoundedCornerShape(15.dp))
            .padding(8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column {
                Text("ПЛЕЙЛИСТ", color = White, fontSize = 12.sp, fontWeight = FontWeight.Black, letterSpacing = 1.sp)
                Text(if (splitMode) "CUT: НАЖМИ НА КЛИП В МЕСТЕ РАЗРЕЗА" else "ТАП — КУРСОР · ДВОЙНОЙ ТАП — КАНАЛ", color = if (splitMode) Lime else Muted, fontSize = 7.sp)
            }
            Spacer(Modifier.weight(1f))
            Text(if (splitMode) "ОТМЕНА CUT" else "✂ CUT", Modifier.clip(RoundedCornerShape(7.dp)).background(if (splitMode) Lime else Panel2).clickable { onToggleSplit() }.padding(horizontal = 9.dp, vertical = 7.dp), color = if (splitMode) Bg else Lime, fontSize = 7.sp, fontWeight = FontWeight.Bold)
            Text(groups.size.toString() + " ДОРОЖЕК", color = Lime, fontSize = 8.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.width(7.dp))
            Text(
                "+ ИМПОРТ",
                Modifier.clip(RoundedCornerShape(7.dp)).background(Panel2).clickable { onImport() }
                    .padding(horizontal = 9.dp, vertical = 7.dp),
                color = Lime, fontSize = 7.sp, fontWeight = FontWeight.Bold
            )
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.width(142.dp)) { Text("КАНАЛ", color = Muted, fontSize = 7.sp) }
            Box(
                Modifier.weight(1f).horizontalScroll(scroll).width(widthDp).height(24.dp)
                    .pointerInput(zoom) {
                        detectTransformGestures { centroid, _, zoomChange, _ ->
                            if (zoomChange != 1f) {
                                val nextZoom = (zoom * zoomChange.pow(1.7f)).coerceIn(.20f, 24f)
                                if (kotlin.math.abs(nextZoom - zoom) > .0005f) {
                                    val ratio = nextZoom / zoom
                                    val target = ((scroll.value + centroid.x) * ratio - centroid.x).roundToInt()
                                    onZoomChange(nextZoom)
                                    zoomScope.launch {
                                        delay(16L)
                                        scroll.scrollTo(target.coerceAtLeast(0))
                                    }
                                }
                            }
                        }
                    }
            ) {
                Canvas(Modifier.fillMaxSize().pointerInput(widthDp, tempo) {
                    detectTapGestures { offset ->
                        val px = offset.x
                        val ms = (px / density.density / basePxPerSecond * 1000f).toLong()
                        onCursorChange(ms)
                    }
                }) {
                    val measureMs = 240_000.0 / tempo.toDouble()
                    val measurePx = (measureMs / 1000.0 * basePxPerSecond * density.density).toFloat()
                    var measure = 0
                    var x = 0f
                    while (x <= size.width) {
                        drawLine(
                            color = if (measure % 4 == 0) Lime.copy(alpha = .75f) else Line,
                            start = Offset(x, 2f),
                            end = Offset(x, size.height - 2f),
                            strokeWidth = if (measure % 4 == 0) 1.5f else 1f
                        )
                        x += measurePx
                        measure++
                    }
                }
                Row(Modifier.align(Alignment.CenterStart)) {
                    val count = (widthDp.value / (240f / tempo.toFloat() * basePxPerSecond)).toInt().coerceAtMost(300)
                    repeat(count) { index ->
                        Box(Modifier.width((240f / tempo.toFloat() * basePxPerSecond).dp), contentAlignment = Alignment.CenterStart) {
                            Text((index + 1).toString().padStart(2, '0'), color = if (index % 4 == 0) Lime else Muted, fontSize = 7.sp)
                        }
                    }
                }
                Canvas(Modifier.fillMaxSize()) {
                    val x = playheadMs / 1000f * basePxPerSecond * density.density
                    drawLine(Lime.copy(alpha = .8f), Offset(x, 0f), Offset(x, size.height), 2f)
                    val cursorX = cursorMs / 1000f * basePxPerSecond * density.density
                    drawLine(Color.Black.copy(alpha = .98f), Offset(cursorX, 0f), Offset(cursorX, size.height), 8f)
                    drawLine(Color.White, Offset(cursorX, 0f), Offset(cursorX, size.height), 4.5f)
                    drawLine(Lime, Offset(cursorX, 0f), Offset(cursorX, size.height), 2.2f)
                }
                Box(
                    Modifier.offset { IntOffset((cursorMs / 1000f * basePxPerSecond * density.density).roundToInt() - 7, 0) }
                        .width(14.dp).fillMaxHeight().draggable(
                            orientation = Orientation.Horizontal,
                            state = rememberDraggableState { delta ->
                                val next = (cursorMs + (delta / density.density / basePxPerSecond * 1000f).roundToInt()).coerceAtLeast(0L)
                                onCursorChange(next)
                            }
                        ).background(Lime.copy(alpha = .14f))
                )
            }
        }

        if (tracks.isEmpty()) {
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Default.LibraryMusic, null, tint = Muted, modifier = Modifier.size(32.dp))
                    Text("СЕССИЯ ПОКА ПУСТА", color = White, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                    Text("Импортируй бит, нажми REC и записывай вокал.", color = Muted, fontSize = 8.sp)
                    Text(
                        "＋ ИМПОРТ БИТА",
                        Modifier.clip(RoundedCornerShape(8.dp)).background(Lime).clickable { onImport() }
                            .padding(horizontal = 13.dp, vertical = 9.dp),
                        color = Bg, fontSize = 8.sp, fontWeight = FontWeight.Black
                    )
                }
            }
        } else {
            Column(
                Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                groups.forEachIndexed { index, lane ->
                    VoiceLane(
                        laneNumber = index + 1,
                        clips = lane,
                        timelineWidth = widthDp,
                        pxPerSecond = basePxPerSecond,
                        tempo = tempo,
                        cursorMs = cursorMs,
                        playheadMs = playheadMs,
                        selectedClipId = selectedClipId,
                        scrollState = scroll,
                        zoom = zoom,
                        onZoomChange = onZoomChange,
                        onCursorChange = onCursorChange,
                        onGainPointChange = onGainPointChange,
                        splitMode = splitMode,
                        onSplit = onSplit,
                        onTrimLeft = onTrimLeft,
                        onTrimRight = onTrimRight,
                        onSelectClip = onSelectClip,
                        onOpenChannel = onOpenChannel,
                        onMoveClip = onMoveClip,
                        onToggleMute = { onToggleMute(lane) },
                        onDelete = onDelete,
                        isRecordingLane = recording && lane.first().laneId == recordingLaneId && lane.first().role == "VOCAL",
                        livePeaks = livePeaks,
                        takeStartMs = takeStartMs
                    )
                }
                if (recording && (recordingLaneId == null || groups.none { it.first().laneId == recordingLaneId })) {
                    LiveRecordingLane(
                        timelineWidth = widthDp,
                        pxPerSecond = basePxPerSecond,
                        tempo = tempo,
                        scrollState = scroll,
                        takeStartMs = takeStartMs,
                        peaks = livePeaks
                    )
                }
            }
        }
    }
}

@Composable
private fun LiveRecordingLane(
    timelineWidth: Dp,
    pxPerSecond: Float,
    tempo: Int,
    scrollState: androidx.compose.foundation.ScrollState,
    takeStartMs: Long,
    peaks: List<Float>
) {
    val density = LocalDensity.current
    Row(
        Modifier.fillMaxWidth().height(83.dp).clip(RoundedCornerShape(9.dp))
            .background(VocalColor.copy(alpha = .055f))
            .border(1.dp, RecordRed.copy(alpha = .58f), RoundedCornerShape(9.dp)),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(
            Modifier.width(142.dp).fillMaxHeight().padding(horizontal = 7.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Text("● ВОКАЛ · REC", color = RecordRed, fontSize = 8.sp, fontWeight = FontWeight.Black)
            Text("LIVE TAKE", color = VocalColor, fontSize = 7.sp, fontWeight = FontWeight.Bold)
            Text("ЗАПИСЫВАЕТСЯ", color = Muted, fontSize = 6.sp)
        }
        Box(
            Modifier.weight(1f).fillMaxHeight().horizontalScroll(scrollState),
            contentAlignment = Alignment.CenterStart
        ) {
            Canvas(Modifier.width(timelineWidth).fillMaxHeight()) {
                val measureMs = 240_000.0 / tempo.toDouble()
                val measurePx = (measureMs / 1000.0 * pxPerSecond * density.density).toFloat()
                var gx = 0f
                var measure = 0
                while (gx <= size.width) {
                    drawLine(
                        if (measure % 4 == 0) Line.copy(alpha = .75f) else Line.copy(alpha = .3f),
                        Offset(gx, 0f), Offset(gx, size.height),
                        if (measure % 4 == 0) 1.3f else .7f
                    )
                    gx += measurePx
                    measure++
                }
                val startX = takeStartMs / 1000f * pxPerSecond * density.density
                val chunkMs = 85.3f
                val cell = chunkMs / 1000f * pxPerSecond * density.density
                if (peaks.isNotEmpty()) {
                    val visibleCount = minOf(peaks.size, 6000)
                    peaks.take(visibleCount).forEachIndexed { index, peak ->
                        val x = startX + index * cell + cell / 2f
                        if (x >= 0f && x <= size.width) {
                            val h = (peak.coerceIn(0f, 1f) * size.height * .76f).coerceAtLeast(2f)
                            drawLine(VocalColor.copy(alpha = .20f), Offset(x, (size.height - h) / 2f), Offset(x, (size.height + h) / 2f), cell.coerceAtLeast(2f) * 1.8f, StrokeCap.Round)
                            drawLine(VocalColor.copy(alpha = .68f), Offset(x, (size.height - h) / 2f), Offset(x, (size.height + h) / 2f), cell.coerceAtLeast(1.5f) * .68f, StrokeCap.Round)
                        }
                    }
                    val endX = startX + visibleCount * cell
                    drawLine(RecordRed, Offset(endX, 3f), Offset(endX, size.height - 3f), 1.8f)
                }
            }
        }
    }
}

@Composable
private fun VoiceLane(
    laneNumber: Int,
    clips: List<VoiceTrack>,
    timelineWidth: Dp,
    pxPerSecond: Float,
    tempo: Int,
    cursorMs: Long,
    playheadMs: Long,
    selectedClipId: String?,
    scrollState: androidx.compose.foundation.ScrollState,
    zoom: Float,
    onZoomChange: (Float) -> Unit,
    onCursorChange: (Long) -> Unit,
    onGainPointChange: (VoiceTrack, Float) -> Unit,
    splitMode: Boolean,
    onSplit: (Long) -> Unit,
    onTrimLeft: (VoiceTrack, Long) -> Unit,
    onTrimRight: (VoiceTrack, Long) -> Unit,
    onSelectClip: (String) -> Unit,
    onOpenChannel: (String) -> Unit,
    onMoveClip: (VoiceTrack, Long) -> Unit,
    onToggleMute: () -> Unit,
    onDelete: (VoiceTrack) -> Unit,
    isRecordingLane: Boolean,
    livePeaks: List<Float>,
    takeStartMs: Long
) {
    val density = LocalDensity.current
    val zoomScope = rememberCoroutineScope()
    val first = clips.first()
    val roleColor = when (first.role) {
        "BEAT" -> BeatColor
        "VOCAL" -> VocalColor
        else -> ImportColor
    }
    val allMuted = clips.all { it.muted }
    Row(
        Modifier.fillMaxWidth().height(83.dp).clip(RoundedCornerShape(9.dp))
            .background(Bg.copy(alpha = .55f)).border(1.dp, Line, RoundedCornerShape(9.dp)),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(
            Modifier.width(142.dp).fillMaxHeight().padding(horizontal = 7.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(6.dp).clip(CircleShape).background(roleColor))
                Spacer(Modifier.width(5.dp))
                Text(
                    if (first.role == "BEAT") "БИТ" else if (first.role == "VOCAL") "ВОКАЛ " + laneNumber else "АУДИО",
                    color = roleColor, fontSize = 7.sp, fontWeight = FontWeight.Bold
                )
                Spacer(Modifier.weight(1f))
                Text("×", Modifier.clickable { clips.forEach(onDelete) }.padding(horizontal = 3.dp), color = Muted, fontSize = 13.sp)
            }
            Text(first.title, color = White, fontSize = 8.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    if (allMuted) "M" else "MUTE",
                    Modifier.clip(RoundedCornerShape(4.dp)).background(if (allMuted) RecordRed.copy(alpha = .18f) else Panel2)
                        .clickable { onToggleMute() }.padding(horizontal = 5.dp, vertical = 3.dp),
                    color = if (allMuted) RecordRed else Muted, fontSize = 6.sp, fontWeight = FontWeight.Bold
                )
                Spacer(Modifier.width(6.dp))
                Text(clips.size.toString() + " КЛИП.", color = Muted, fontSize = 6.sp)
            }
        }
        Box(
            Modifier.weight(1f).fillMaxHeight()
                .pointerInput(zoom) {
                    detectTransformGestures { centroid, _, zoomChange, _ ->
                        if (zoomChange != 1f) {
                            val nextZoom = (zoom * zoomChange.pow(1.7f)).coerceIn(.20f, 24f)
                            if (kotlin.math.abs(nextZoom - zoom) > .0005f) {
                                val ratio = nextZoom / zoom
                                val target = ((scrollState.value + centroid.x) * ratio - centroid.x).roundToInt()
                                onZoomChange(nextZoom)
                                zoomScope.launch {
                                    delay(16L)
                                    scrollState.scrollTo(target.coerceAtLeast(0))
                                }
                            }
                        }
                    }
                }
                .horizontalScroll(scrollState),
            contentAlignment = Alignment.CenterStart
        ) {
            Box(Modifier.width(timelineWidth).fillMaxHeight()) {
                Canvas(
                    Modifier.fillMaxSize().pointerInput(timelineWidth, pxPerSecond, tempo) {
                        detectTapGestures { offset ->
                            val px = offset.x
                            val ms = (px / density.density / pxPerSecond * 1000f).toLong()
                            if (splitMode) onSplit(ms) else onCursorChange(ms)
                        }
                    }
                ) {
                    val measureMs = 240_000.0 / tempo.toDouble()
                    val measurePx = (measureMs / 1000.0 * pxPerSecond * density.density).toFloat()
                    var x = 0f
                    var measure = 0
                    while (x <= size.width) {
                        drawLine(
                            color = if (measure % 4 == 0) Line.copy(alpha = .9f) else Line.copy(alpha = .36f),
                            start = Offset(x, 0f), end = Offset(x, size.height),
                            strokeWidth = if (measure % 4 == 0) 1.4f else .8f
                        )
                        x += measurePx
                        measure++
                    }
                    val playX = playheadMs / 1000f * pxPerSecond * density.density
                    drawLine(Lime.copy(alpha = .78f), Offset(playX, 0f), Offset(playX, size.height), 2f)
                    val cursorX = cursorMs / 1000f * pxPerSecond * density.density
                    drawLine(Color.Black.copy(alpha = .98f), Offset(cursorX, 0f), Offset(cursorX, size.height), 8f)
                    drawLine(Color.White, Offset(cursorX, 0f), Offset(cursorX, size.height), 4.5f)
                    drawLine(Lime, Offset(cursorX, 0f), Offset(cursorX, size.height), 2.2f)
                }
                clips.forEach { clip ->
                    ClipBlock(
                        clip = clip,
                        pxPerSecond = pxPerSecond,
                        selected = clip.id == selectedClipId,
                        onTap = { onSelectClip(clip.id) },
                        onDoubleTap = { onOpenChannel(clip.id) },
                        onMove = { delta -> onMoveClip(clip, delta) },
                        onTrimLeft = { delta -> onTrimLeft(clip, delta) },
                        onTrimRight = { delta -> onTrimRight(clip, delta) },
                        onGainPointChange = { db -> onGainPointChange(clip, db) },
                        splitMode = splitMode,
                        onSplitAt = onSplit
                    )
                }
                if (isRecordingLane && livePeaks.isNotEmpty()) {
                    Canvas(Modifier.fillMaxSize()) {
                        val startX = takeStartMs / 1000f * pxPerSecond * density.density
                        val cell = 85.3f / 1000f * pxPerSecond * density.density
                        livePeaks.take(6000).forEachIndexed { index, peak ->
                            val x = startX + index * cell + cell / 2f
                            if (x >= 0f && x <= size.width) {
                                val h = (peak.coerceIn(0f, 1f) * size.height * .78f).coerceAtLeast(2f)
                                drawLine(VocalColor.copy(alpha = .18f), Offset(x, (size.height - h) / 2f), Offset(x, (size.height + h) / 2f), cell.coerceAtLeast(2f) * 1.8f, StrokeCap.Round)
                                drawLine(VocalColor.copy(alpha = .78f), Offset(x, (size.height - h) / 2f), Offset(x, (size.height + h) / 2f), cell.coerceAtLeast(1.5f) * .75f, StrokeCap.Round)
                            }
                        }
                        val endX = startX + livePeaks.size * cell
                        drawLine(RecordRed, Offset(endX, 3f), Offset(endX, size.height - 3f), 2f)
                    }
                }
                Canvas(Modifier.fillMaxSize()) {
                    val cursorX = cursorMs / 1000f * pxPerSecond * density.density
                    drawLine(Color.Black.copy(alpha = .98f), Offset(cursorX, 0f), Offset(cursorX, size.height), 8f)
                    drawLine(Color.White, Offset(cursorX, 0f), Offset(cursorX, size.height), 4.5f)
                    drawLine(Lime, Offset(cursorX, 0f), Offset(cursorX, size.height), 2.2f)
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ClipBlock(
    clip: VoiceTrack,
    pxPerSecond: Float,
    selected: Boolean,
    onTap: () -> Unit,
    onDoubleTap: () -> Unit,
    onMove: (Long) -> Unit,
    onTrimLeft: (Long) -> Unit,
    onTrimRight: (Long) -> Unit,
    onGainPointChange: (Float) -> Unit,
    splitMode: Boolean,
    onSplitAt: (Long) -> Unit
) {
    val density = LocalDensity.current
    var dragPx by remember(clip.id, clip.startMs) { mutableFloatStateOf(0f) }
    val duration = clip.durationMs.coerceAtLeast(700L)
    val width = (duration / 1000f * pxPerSecond).coerceAtLeast(34f).dp
    val left = (clip.startMs / 1000f * pxPerSecond).dp
    val color = when (clip.role) {
        "BEAT" -> BeatColor
        "VOCAL" -> VocalColor
        else -> ImportColor
    }
    Box(
        Modifier.offset { IntOffset(with(density) { (left + dragPx.toDp()).roundToPx() }, with(density) { 8.dp.roundToPx() }) }
            .width(width).height(76.dp)
            .clip(RoundedCornerShape(7.dp))
            .background(
                Brush.verticalGradient(
                    listOf(color.copy(alpha = if (clip.role == "BEAT") .30f else .24f), color.copy(alpha = .10f))
                )
            )
            .border(if (selected) 2.dp else 1.dp, if (selected) Lime else color.copy(alpha = .68f), RoundedCornerShape(7.dp))
            .pointerInput(splitMode, clip.id, pxPerSecond) {
                detectTapGestures(onTap = { offset ->
                    if (splitMode) {
                        onTap()
                        onSplitAt(clip.startMs + (offset.x / density.density / pxPerSecond * 1000f).toLong())
                    } else onTap()
                }, onDoubleTap = { onDoubleTap() })
            }
                        .draggable(
                orientation = Orientation.Horizontal,
                state = rememberDraggableState { delta -> if (clip.role == "VOCAL") dragPx += delta },
                onDragStopped = {
                    if (clip.role == "VOCAL" && abs(dragPx) > 2f) {
                        val deltaMs = (dragPx / density.density / pxPerSecond * 1000f).roundToInt().toLong()
                        onMove(deltaMs)
                    }
                    dragPx = 0f
                },
                enabled = clip.role == "VOCAL"
            )
            .padding(horizontal = 5.dp, vertical = 4.dp)
    ) {
        Box(Modifier.align(Alignment.CenterStart).width(9.dp).fillMaxHeight().background(Lime.copy(alpha = if (selected) .95f else .30f)).draggable(orientation = Orientation.Horizontal, state = rememberDraggableState { delta -> onTrimLeft((delta / density.density / pxPerSecond * 1000f).roundToInt().toLong()) }, enabled = selected))
        Box(Modifier.align(Alignment.CenterEnd).width(9.dp).fillMaxHeight().background(Lime.copy(alpha = if (selected) .95f else .30f)).draggable(orientation = Orientation.Horizontal, state = rememberDraggableState { delta -> onTrimRight((delta / density.density / pxPerSecond * 1000f).roundToInt().toLong()) }, enabled = selected))
        Column(Modifier.fillMaxSize().padding(horizontal = 9.dp), verticalArrangement = Arrangement.SpaceBetween) {
            Text(clip.title, color = color, fontSize = 7.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Canvas(Modifier.fillMaxWidth().weight(1f)) {
                drawLine(color.copy(alpha = .22f), Offset(0f, size.height / 2f), Offset(size.width, size.height / 2f), 1f)
                val peaks = clip.visiblePeaks()
                if (peaks.isNotEmpty()) {
                    val bins = minOf(peaks.size, (size.width / 2.2f).roundToInt().coerceAtLeast(1))
                    val cell = size.width / bins
                    repeat(bins) { index ->
                        val from = (index.toLong() * peaks.size / bins).toInt()
                        val to = (((index + 1L) * peaks.size / bins).toInt()).coerceAtLeast(from + 1).coerceAtMost(peaks.size)
                        val peak = peaks.subList(from, to).maxOrNull() ?: 0f
                        val h = max(2f, peak * size.height * .90f)
                        val x = index * cell + cell / 2f
                        drawLine(color.copy(alpha = if (clip.muted) .10f else .18f), Offset(x, (size.height - h) / 2f), Offset(x, (size.height + h) / 2f), max(5.5f, cell * 1.9f), StrokeCap.Round)
                        drawLine(color.copy(alpha = if (clip.muted) .28f else .48f), Offset(x, (size.height - h) / 2f), Offset(x, (size.height + h) / 2f), max(3.2f, cell * 1.05f), StrokeCap.Round)
                        drawLine(color.copy(alpha = if (clip.muted) .35f else .98f), Offset(x, (size.height - h) / 2f), Offset(x, (size.height + h) / 2f), max(1.5f, minOf(3.2f, cell * .55f)), StrokeCap.Round)
                    }
                } else {
                    drawLine(color.copy(alpha = .65f), Offset(0f, size.height / 2f), Offset(size.width, size.height / 2f), 1.5f)
                }
                if (clip.role == "VOCAL") {
                    val baselineY = size.height * .78f
                    val centerY = (baselineY - (clip.gainPointDb.coerceIn(-12f, 6f) / 18f) * size.height * .45f).coerceIn(2f, size.height - 2f)
                    drawLine(Lime.copy(alpha = .9f), Offset(0f, baselineY), Offset(size.width / 2f, centerY), 1.6f)
                    drawLine(Lime.copy(alpha = .9f), Offset(size.width / 2f, centerY), Offset(size.width, baselineY), 1.6f)
                }
                if (clip.fadeInMs > 0L) {
                    val fadeX = (clip.fadeInMs.toFloat() / clip.durationMs.coerceAtLeast(1L)).coerceIn(0f, 1f) * size.width
                    drawLine(White.copy(alpha = .85f), Offset(0f, size.height), Offset(fadeX, 0f), 1.2f)
                }
                if (clip.fadeOutMs > 0L) {
                    val fadeX = size.width * (1f - (clip.fadeOutMs.toFloat() / clip.durationMs.coerceAtLeast(1L)).coerceIn(0f, 1f))
                    drawLine(White.copy(alpha = .85f), Offset(fadeX, 0f), Offset(size.width, size.height), 1.2f)
                }
            }
        }
        if (selected) {
            Box(
                    Modifier.align(Alignment.BottomCenter).offset(y = (-14f - clip.gainPointDb * .75f).dp)
                        .size(13.dp).clip(CircleShape).background(Lime)
                        .border(1.dp, Bg, CircleShape)
                        .draggable(
                            orientation = Orientation.Vertical,
                            state = rememberDraggableState { delta ->
                                val next = (clip.gainPointDb - delta / density.density * .9f).coerceIn(-12f, 6f)
                                onGainPointChange(next)
                            }
                        )
                )
        }
    }
}

@Composable
private fun ClipActionsDialog(
    clip: VoiceTrack,
    canUndo: Boolean,
    onClipChange: (VoiceTrack) -> Unit,
    onDismiss: () -> Unit,
    onNormalize: () -> Unit,
    onUndo: () -> Unit
) {
    var channelExpanded by remember(clip.id) { mutableStateOf(false) }
    val maxFade = (clip.durationMs / 2L).coerceIn(1L, 8000L).toFloat()
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Panel2,
        title = { Text(clip.title, color = Lime, fontWeight = FontWeight.Black) },
        text = {
            Column(
                Modifier.fillMaxWidth().heightIn(max = 520.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(7.dp)
            ) {
                Text("FADE IN  ·  ${clip.fadeInMs} ms", color = White, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                Slider(
                    value = clip.fadeInMs.coerceIn(0L, maxFade.toLong()).toFloat(),
                    onValueChange = { onClipChange(clip.copy(fadeInMs = it.roundToInt().toLong())) },
                    valueRange = 0f..maxFade,
                    colors = SliderDefaults.colors(thumbColor = Lime, activeTrackColor = Lime, inactiveTrackColor = Line)
                )
                Text("FADE OUT  ·  ${clip.fadeOutMs} ms", color = White, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                Slider(
                    value = clip.fadeOutMs.coerceIn(0L, maxFade.toLong()).toFloat(),
                    onValueChange = { onClipChange(clip.copy(fadeOutMs = it.roundToInt().toLong())) },
                    valueRange = 0f..maxFade,
                    colors = SliderDefaults.colors(thumbColor = Lime, activeTrackColor = Lime, inactiveTrackColor = Line)
                )
                Text("ЦЕНТРАЛЬНАЯ ТОЧКА  ·  ${"%.1f".format(java.util.Locale.US, clip.gainPointDb)} dB", color = Lime, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                Slider(
                    value = clip.gainPointDb.coerceIn(-12f, 6f),
                    onValueChange = { onClipChange(clip.copy(gainPointDb = it.coerceIn(-12f, 6f))) },
                    valueRange = -12f..6f,
                    colors = SliderDefaults.colors(thumbColor = Lime, activeTrackColor = Lime, inactiveTrackColor = Line)
                )
                Text("Точку также можно двигать прямо на клипе: вверх — громче, вниз — тише. Положительное усиление ограничено запасом громкости Android.", color = Muted, fontSize = 9.sp)
                Text("КАНАЛ МИКШЕРА", color = Muted, fontSize = 9.sp, fontWeight = FontWeight.Bold)
                Box {
                    Text(
                        "INSERT ${clip.mixerChannel + 1}  ▾",
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(Panel)
                            .border(1.dp, Line, RoundedCornerShape(8.dp)).clickable { channelExpanded = true }
                            .padding(11.dp),
                        color = White, fontSize = 11.sp
                    )
                    DropdownMenu(expanded = channelExpanded, onDismissRequest = { channelExpanded = false }) {
                        (0 until 10).forEach { index ->
                            DropdownMenuItem(
                                text = { Text("INSERT ${index + 1}") },
                                onClick = {
                                    onClipChange(clip.copy(mixerChannel = index))
                                    channelExpanded = false
                                }
                            )
                        }
                    }
                }
                Divider(color = Line)
                Text("NORMALIZE поднимет вокал до пика −1 dBFS и сохранит исходник для отмены.", color = Muted, fontSize = 10.sp)
            }
        },
        confirmButton = {
            Row {
                TextButton(onClick = onDismiss) { Text("ГОТОВО", color = Lime) }
                TextButton(onClick = onNormalize, enabled = clip.role == "VOCAL") { Text("NORMALIZE", color = Lime) }
                TextButton(onClick = onUndo, enabled = canUndo) { Text("UNDO", color = if (canUndo) White else Muted) }
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("ЗАКРЫТЬ", color = Muted) } }
    )
}

@Composable
private fun TempoDialog(tempo: Int, onDismiss: () -> Unit, onSave: (Int) -> Unit) {
    var value by remember(tempo) { mutableStateOf(tempo.toString()) }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Panel2,
        title = { Text("ТЕМП ПРОЕКТА", color = White, fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                Text("BPM влияет на сетку перемещения клипов 1/16.", color = Muted, fontSize = 12.sp)
                OutlinedTextField(
                    value = value,
                    onValueChange = { value = it.filter(Char::isDigit).take(3) },
                    singleLine = true,
                    label = { Text("BPM") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number)
                )
            }
        },
        confirmButton = { TextButton(onClick = { value.toIntOrNull()?.let(onSave) }) { Text("СОХРАНИТЬ", color = Lime) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("ОТМЕНА", color = Muted) } }
    )
}

@Composable
private fun InfoDialog(title: String, message: String, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Panel2,
        title = { Text(title, color = Lime, fontWeight = FontWeight.Black) },
        text = { Text(message, color = White, fontSize = 12.sp) },
        confirmButton = { TextButton(onClick = onDismiss) { Text("ПОНЯТНО", color = Lime) } }
    )
}

@Composable
private fun MixerDialog(
    mixer: MixerSettings,
    onMixerChange: (MixerSettings) -> Unit,
    onDismiss: () -> Unit
) {
    Dialog(onDismissRequest = onDismiss) {
        Surface(
            Modifier.fillMaxWidth().widthIn(max = 1120.dp).heightIn(max = 620.dp),
            shape = RoundedCornerShape(18.dp),
            color = Panel2,
            border = androidx.compose.foundation.BorderStroke(1.dp, Line)
        ) {
            Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("SLAP MIXER", color = Lime, fontSize = 18.sp, fontWeight = FontWeight.Black, letterSpacing = 1.2.sp)
                        Text("10 INSERT CHANNELS  /  MASTER", color = Muted, fontSize = 8.sp, letterSpacing = 1.sp)
                    }
                    TextButton(onClick = onDismiss) { Text("ГОТОВО", color = Lime, fontWeight = FontWeight.Bold) }
                }
                Row(
                    Modifier.weight(1f, fill = false).fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    mixer.channels.sortedBy { it.index }.forEach { channel ->
                        MixerChannelStrip(channel = channel, onChange = { changed ->
                            onMixerChange(mixer.copy(channels = mixer.channels.map { if (it.index == changed.index) changed else it }))
                        })
                    }
                    MasterChannelStrip(
                        volume = mixer.masterVolume,
                        muted = mixer.masterMuted,
                        onVolume = { onMixerChange(mixer.copy(masterVolume = it)) },
                        onMute = { onMixerChange(mixer.copy(masterMuted = !mixer.masterMuted)) }
                    )
                }
                Text("Слоты эффектов зарезервированы. Подключение VST/плагинов добавим отдельным этапом.", color = Muted, fontSize = 9.sp)
            }
        }
    }
}

@Composable
private fun MixerChannelStrip(channel: MixerChannel, onChange: (MixerChannel) -> Unit) {
    Column(
        Modifier.width(108.dp).height(430.dp).clip(RoundedCornerShape(11.dp))
            .background(Panel).border(1.dp, if (channel.solo) Lime.copy(alpha = .65f) else Line, RoundedCornerShape(11.dp))
            .padding(7.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Text(channel.name, color = Lime, fontSize = 9.sp, fontWeight = FontWeight.Black, maxLines = 1)
        Box(Modifier.fillMaxWidth().height(5.dp).clip(CircleShape).background(Line)) {
            Box(Modifier.fillMaxWidth((channel.volume / 1.5f).coerceIn(0f, 1f)).fillMaxHeight().background(Lime))
        }
        Text("${(channel.volume * 100).roundToInt()}%", color = White, fontSize = 11.sp, fontWeight = FontWeight.Bold)
        Box(Modifier.fillMaxWidth().height(126.dp), contentAlignment = Alignment.Center) {
            Slider(
                value = channel.volume.coerceIn(0f, 1.5f),
                onValueChange = { onChange(channel.copy(volume = it)) },
                valueRange = 0f..1.5f,
                modifier = Modifier.width(124.dp).height(30.dp).rotate(270f),
                colors = SliderDefaults.colors(thumbColor = Lime, activeTrackColor = Lime, inactiveTrackColor = Line)
            )
        }
        Text("PAN", color = Muted, fontSize = 7.sp, fontWeight = FontWeight.Bold)
        Slider(
            value = channel.pan,
            onValueChange = { onChange(channel.copy(pan = it)) },
            valueRange = -1f..1f,
            colors = SliderDefaults.colors(thumbColor = Lime, activeTrackColor = Lime, inactiveTrackColor = Line)
        )
        Text(if (channel.pan < -.05f) "L ${(kotlin.math.abs(channel.pan) * 100).roundToInt()}" else if (channel.pan > .05f) "R ${(channel.pan * 100).roundToInt()}" else "CENTER", color = Muted, fontSize = 7.sp)
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("M", Modifier.weight(1f).clip(RoundedCornerShape(5.dp)).background(if (channel.muted) RecordRed else Panel2).clickable { onChange(channel.copy(muted = !channel.muted)) }.padding(vertical = 6.dp), color = if (channel.muted) Color.White else Muted, textAlign = androidx.compose.ui.text.style.TextAlign.Center, fontSize = 9.sp, fontWeight = FontWeight.Black)
            Text("S", Modifier.weight(1f).clip(RoundedCornerShape(5.dp)).background(if (channel.solo) Lime else Panel2).clickable { onChange(channel.copy(solo = !channel.solo)) }.padding(vertical = 6.dp), color = if (channel.solo) Bg else Muted, textAlign = androidx.compose.ui.text.style.TextAlign.Center, fontSize = 9.sp, fontWeight = FontWeight.Black)
        }
        Divider(color = Line)
        Text("EFFECT SLOTS", color = Muted, fontSize = 7.sp, fontWeight = FontWeight.Bold)
        repeat(4) { slot ->
            Box(
                Modifier.fillMaxWidth().weight(1f).clip(RoundedCornerShape(5.dp))
                    .background(Panel2).border(1.dp, Line, RoundedCornerShape(5.dp)),
                contentAlignment = Alignment.Center
            ) { Text("+ SLOT ${slot + 1}", color = Muted, fontSize = 7.sp) }
        }
    }
}

@Composable
private fun MasterChannelStrip(volume: Float, muted: Boolean, onVolume: (Float) -> Unit, onMute: () -> Unit) {
    Column(
        Modifier.width(116.dp).height(430.dp).clip(RoundedCornerShape(11.dp))
            .background(Panel).border(1.dp, Lime.copy(alpha = .55f), RoundedCornerShape(11.dp)).padding(8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(7.dp)
    ) {
        Text("MASTER", color = Lime, fontSize = 10.sp, fontWeight = FontWeight.Black)
        Box(Modifier.fillMaxWidth().height(8.dp).clip(CircleShape).background(Line)) {
            Box(Modifier.fillMaxWidth((volume / 1.5f).coerceIn(0f, 1f)).fillMaxHeight().background(Lime))
        }
        Text("${(volume * 100).roundToInt()}%", color = White, fontSize = 12.sp, fontWeight = FontWeight.Bold)
        Box(Modifier.fillMaxWidth().height(138.dp), contentAlignment = Alignment.Center) {
            Slider(value = volume.coerceIn(0f, 1.5f), onValueChange = onVolume, valueRange = 0f..1.5f, modifier = Modifier.width(130.dp).height(30.dp).rotate(270f), colors = SliderDefaults.colors(thumbColor = Lime, activeTrackColor = Lime, inactiveTrackColor = Line))
        }
        Text("OUTPUT", color = Muted, fontSize = 8.sp)
        Text(if (muted) "MUTED" else "STEREO", color = if (muted) RecordRed else Lime, fontSize = 9.sp, fontWeight = FontWeight.Bold)
        Text("M", Modifier.fillMaxWidth().clip(RoundedCornerShape(5.dp)).background(if (muted) RecordRed else Panel2).clickable { onMute() }.padding(8.dp), color = if (muted) Color.White else Muted, textAlign = androidx.compose.ui.text.style.TextAlign.Center, fontWeight = FontWeight.Black)
        Divider(color = Line)
        Text("MASTER OUT", color = Muted, fontSize = 8.sp)
        Spacer(Modifier.weight(1f))
        Text("FX SLOTS", color = Muted, fontSize = 8.sp)
        repeat(4) { slot ->
            Box(Modifier.fillMaxWidth().weight(1f).clip(RoundedCornerShape(5.dp)).background(Panel2).border(1.dp, Line, RoundedCornerShape(5.dp)), contentAlignment = Alignment.Center) {
                Text("+ SLOT ${slot + 1}", color = Muted, fontSize = 7.sp)
            }
        }
    }
}

@Composable
private fun AudioSettingsDialog(
    themeId: String,
    selectedTheme: String,
    onThemeChange: (String) -> Unit,
    deviceRevision: Int,
    onDeviceChanged: () -> Unit,
    onDismiss: () -> Unit,
    onOutputChanged: (Int?) -> Unit,
    onInputChanged: (Int?) -> Unit
) {
    val context = LocalContext.current
    val inputs = remember(deviceRevision) { AudioRouteManager.inputDevices(context) }
    val outputs = remember(deviceRevision) { AudioRouteManager.outputDevices(context) }
    var selectedInput by remember(deviceRevision) { mutableIntStateOf(AudioRouteManager.selectedInputId(context) ?: 0) }
    var selectedOutput by remember(deviceRevision) { mutableIntStateOf(AudioRouteManager.selectedOutputId(context) ?: 0) }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Panel2,
        title = { Text("НАСТРОЙКИ SLAP", color = Lime, fontWeight = FontWeight.Black) },
        text = {
            Column(
                Modifier.fillMaxWidth().heightIn(max = 560.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(11.dp)
            ) {
                Text("ОФОРМЛЕНИЕ  ·  ${themeId.uppercase()}", color = Lime, fontSize = 9.sp, fontWeight = FontWeight.Black, letterSpacing = 1.sp)
                Row(
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(9.dp)
                ) {
                    slapThemes.forEach { theme ->
                        ThemePreviewCard(
                            theme = theme,
                            selected = theme.id == selectedTheme,
                            onClick = { onThemeChange(theme.id) }
                        )
                    }
                }
                Divider(color = Line)
                Text("ВХОД / МИКРОФОН", color = Muted, fontSize = 9.sp, fontWeight = FontWeight.Bold)
                DeviceDropdown(
                    selectedId = selectedInput,
                    devices = inputs,
                    onSelect = {
                        selectedInput = it
                        onInputChanged(if (it == 0) null else it)
                    }
                )
                Text("ВЫХОД / НАУШНИКИ ИЛИ КОЛОНКА", color = Muted, fontSize = 9.sp, fontWeight = FontWeight.Bold)
                DeviceDropdown(
                    selectedId = selectedOutput,
                    devices = outputs,
                    onSelect = {
                        selectedOutput = it
                        onOutputChanged(if (it == 0) null else it)
                    }
                )
                Text(
                    "Показываются только устройства, которые Android сейчас видит. Bluetooth и USB-маршрутизация зависит от версии Android и самого устройства.",
                    color = Muted, fontSize = 10.sp
                )
                TextButton(onClick = onDeviceChanged) { Text("ОБНОВИТЬ СПИСОК УСТРОЙСТВ", color = Lime) }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("ГОТОВО", color = Lime) } }
    )
}

@Composable
private fun ThemePreviewCard(theme: SlapThemePalette, selected: Boolean, onClick: () -> Unit) {
    val scale by animateFloatAsState(if (selected) 1.025f else 1f, tween(220), label = "theme-card-scale")
    Column(
        Modifier.width(142.dp).graphicsLayer { scaleX = scale; scaleY = scale }.clip(RoundedCornerShape(12.dp))
            .background(theme.panel)
            .border(
                1.dp,
                animateColorAsState(if (selected) theme.accent else theme.line, tween(240), label = "theme-card-border").value,
                RoundedCornerShape(12.dp)
            )
            .clickable { onClick() }.padding(8.dp),
        verticalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Box(
            Modifier.fillMaxWidth().height(66.dp).clip(RoundedCornerShape(8.dp))
                .background(Brush.linearGradient(listOf(theme.bg, theme.panel2, theme.panel)))
                .padding(7.dp)
        ) {
            Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.SpaceBetween) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(13.dp).clip(RoundedCornerShape(4.dp)).background(theme.accent), contentAlignment = Alignment.Center) {
                        Text("S", color = theme.bg, fontSize = 8.sp, fontWeight = FontWeight.Black)
                    }
                    Spacer(Modifier.width(5.dp))
                    Text("SLAP", color = Color(0xFFF4F6F5), fontSize = 10.sp, fontWeight = FontWeight.Black, letterSpacing = 1.sp)
                }
                Row(Modifier.fillMaxWidth().height(22.dp), horizontalArrangement = Arrangement.spacedBy(3.dp), verticalAlignment = Alignment.Bottom) {
                    listOf(.35f, .8f, .52f, .95f, .42f, .7f, .28f, .62f, .88f).forEachIndexed { index, value ->
                        Box(Modifier.weight(1f).fillMaxHeight(value).clip(RoundedCornerShape(2.dp)).background(if (index % 3 == 0) theme.accent else theme.accent.copy(alpha = .46f)))
                    }
                }
            }
        }
        Text(theme.name, color = theme.accent, fontSize = 10.sp, fontWeight = FontWeight.Black, letterSpacing = .7.sp)
        Text(theme.subtitle, color = theme.muted, fontSize = 8.sp, maxLines = 2, minLines = 2)
        Text(if (selected) "✓ АКТИВНА" else "ВЫБРАТЬ", color = if (selected) theme.accent else Color(0xFFCDD4D1), fontSize = 8.sp, fontWeight = FontWeight.Bold)
    }
}
@Composable
private fun DeviceDropdown(
    selectedId: Int,
    devices: List<AudioDeviceInfo>,
    onSelect: (Int) -> Unit
) {
    var expanded by remember { mutableStateOf(false) }
    val selected = if (selectedId == 0) "Автоматически (Android)" else {
        devices.firstOrNull { it.id == selectedId }?.let { AudioRouteManager.deviceName(it) } ?: "Устройство отключено"
    }
    Box {
        Text(
            selected + "  ▾",
            Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(Panel)
                .border(1.dp, Line, RoundedCornerShape(8.dp)).clickable { expanded = true }
                .padding(horizontal = 10.dp, vertical = 11.dp),
            color = White, fontSize = 11.sp
        )
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            DropdownMenuItem(
                text = { Text("Автоматически (Android)") },
                onClick = { onSelect(0); expanded = false }
            )
            devices.forEach { device ->
                DropdownMenuItem(
                    text = { Text(AudioRouteManager.deviceName(device)) },
                    onClick = { onSelect(device.id); expanded = false }
                )
            }
        }
    }
}

private fun formatWorkTime(milliseconds: Long): String {
    val totalMinutes = (milliseconds / 60_000L).coerceAtLeast(0L)
    val hours = totalMinutes / 60L
    val minutes = totalMinutes % 60L
    return if (hours > 0) "${hours} ч ${minutes} мин" else "${minutes} мин"
}

private fun formatTime(milliseconds: Long): String {
    val totalSeconds = (milliseconds / 1000L).coerceAtLeast(0L)
    val minutes = (totalSeconds / 60L).toString().padStart(2, '0')
    val seconds = (totalSeconds % 60L).toString().padStart(2, '0')
    val millis = ((milliseconds % 1000L) / 100L).coerceIn(0L, 9L)
    return minutes + ":" + seconds + "." + millis
}