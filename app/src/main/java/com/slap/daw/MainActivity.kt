package com.slap.daw

import android.Manifest
import android.content.pm.PackageManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.UploadFile
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.runtime.toMutableStateList
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.io.File
import kotlin.math.max
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val Bg = Color(0xFF080D0A)
private val Panel = Color(0xFF101A14)
private val Panel2 = Color(0xFF17251C)
private val Line = Color(0xFF2A3D30)
private val Lime = Color(0xFFB7F36B)
private val White = Color(0xFFF0F5EF)
private val Muted = Color(0xFF83938A)
private val RecordRed = Color(0xFFFF6570)
private val BeatColor = Color(0xFFB7F36B)
private val VocalColor = Color(0xFF72C6D9)
private val ImportColor = Color(0xFFB59BE8)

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
    val context = androidx.compose.ui.platform.LocalContext.current
    val scope = rememberCoroutineScope()
    val initialTracks = remember { VoiceProjectStore.load(context) }
    val initialAnalysis = remember { VoiceProjectStore.loadAnalysis(context) }
    val tracks = remember { initialTracks.toMutableStateList() }

    var bpm by remember { mutableIntStateOf(initialAnalysis.first) }
    var musicalKey by remember { mutableStateOf(initialAnalysis.second) }
    var keyConfidence by remember { mutableFloatStateOf(initialAnalysis.third) }
    var playing by remember { mutableStateOf(false) }
    var recording by remember { mutableStateOf(false) }
    var elapsedMs by remember { mutableLongStateOf(0L) }
    var status by remember { mutableStateOf("ИМПОРТИРУЙ БИТ ДЛЯ НАЧАЛА") }
    var busy by remember { mutableStateOf(false) }
    var takeBeforeRecording by remember { mutableStateOf<String?>(null) }

    val importLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            scope.launch {
                busy = true
                status = "ИМПОРТ АУДИО..."
                val imported = withContext(Dispatchers.IO) {
                    AudioLibrary.importAudio(context, uri)
                }
                if (imported == null) {
                    status = "ОШИБКА ИМПОРТА  /  ФОРМАТ НЕ ПОДДЕРЖИВАЕТСЯ"
                } else {
                    status = "АНАЛИЗ БИТА..."
                    val analysis = withContext(Dispatchers.Default) {
                        AudioAnalyzer.analyze(imported)
                    }
                    val role = if (tracks.none { it.role == "BEAT" }) "BEAT" else "AUDIO"
                    if (role == "BEAT") {
                        bpm = 0
                        musicalKey = "—"
                        keyConfidence = 0f
                    }
                    val title = if (role == "BEAT") "БИТ  /  " + imported.name else imported.name
                    val track = VoiceTrack.create(imported, role, title).copy(
                        durationMs = analysis?.durationMs ?: AudioAnalyzer.durationMs(imported) ?: 0L,
                        waveform = analysis?.waveform ?: ""
                    )
                    tracks.add(track)
                    if (role == "BEAT" && analysis != null) {
                        bpm = analysis.bpm
                        musicalKey = analysis.musicalKey
                        keyConfidence = analysis.confidence
                        status = "БИТ ГОТОВ  /  АНАЛИЗ ЗАВЕРШЁН"
                    } else if (role == "BEAT") {
                        status = "БИТ ИМПОРТИРОВАН  /  АНАЛИЗ НЕДОСТУПЕН"
                    } else {
                        status = "АУДИОДОРОЖКА ДОБАВЛЕНА"
                    }
                    VoiceProjectStore.save(context, tracks, bpm, musicalKey, keyConfidence)
                }
                busy = false
            }
        }
    }

    fun stopSession() {
        val wasRecording = recording
        recording = false
        playing = false
        VoiceSessionPlayer.stop()
        if (wasRecording) {
            busy = true
            status = "СОХРАНЯЮ ВОКАЛЬНЫЙ ДУБЛЬ..."
            AudioRecorder.stop()
            scope.launch {
                while (AudioRecorder.isFinalizing) delay(60L)
                val latest = AudioRecorder.latestRecording(context)
                if (latest != null && latest.absolutePath != takeBeforeRecording) {
                    status = "АНАЛИЗ ВОКАЛЬНОГО ДУБЛЯ..."
                    val analysis = withContext(Dispatchers.Default) {
                        AudioAnalyzer.analyze(latest)
                    }
                    val duration = analysis?.durationMs ?: AudioAnalyzer.durationMs(latest) ?: elapsedMs
                    tracks.add(
                        VoiceTrack.create(
                            latest,
                            "VOCAL",
                            "VOCAL " + (tracks.count { it.role == "VOCAL" } + 1).toString().padStart(2, '0')
                        ).copy(durationMs = duration, waveform = analysis?.waveform ?: "")
                    )
                    status = "ВОКАЛЬНЫЙ ДУБЛЬ СОХРАНЁН"
                    VoiceProjectStore.save(context, tracks, bpm, musicalKey, keyConfidence)
                } else {
                    status = "НОВЫЙ ДУБЛЬ НЕ СОХРАНЁН"
                }
                busy = false
            }
        } else {
            status = "ОСТАНОВЛЕНО"
        }
    }

    fun startPlayback(alsoRecord: Boolean) {
        if (busy || recording) return
        if (alsoRecord && tracks.none { it.role == "BEAT" && !it.muted }) {
            status = if (tracks.any { it.role == "BEAT" }) {
                "СНАЧАЛА ВКЛЮЧИ ДОРОЖКУ БИТА"
            } else {
                "СНАЧАЛА ИМПОРТИРУЙ БИТ"
            }
            return
        }
        if (alsoRecord) {
            takeBeforeRecording = AudioRecorder.latestRecording(context)?.absolutePath
            status = "ЗАПУСК СЕССИИ..."
        } else {
            status = "ЗАГРУЗКА ДОРОЖЕК..."
        }
        VoiceSessionPlayer.play(tracks.toList()) { ready ->
            if (!ready) {
                playing = false
                recording = false
                status = "НЕ УДАЛОСЬ ОТКРЫТЬ ДОРОЖКУ"
            } else {
                playing = true
                elapsedMs = 0L
                if (alsoRecord) {
                    val started = AudioRecorder.start(context)
                    recording = started
                    status = if (started) "ЗАПИСЬ ВОКАЛА  /  48 КГц" else "НЕ УДАЛОСЬ ЗАПУСТИТЬ МИКРОФОН"
                    if (!started) {
                        playing = false
                        VoiceSessionPlayer.stop()
                    }
                } else {
                    status = "ВОСПРОИЗВЕДЕНИЕ СЕССИИ"
                }
            }
        }
    }

    val microphonePermission = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) startPlayback(alsoRecord = true)
        else status = "НЕТ РАЗРЕШЕНИЯ НА МИКРОФОН"
    }

    LaunchedEffect(tracks.toList(), bpm, musicalKey, keyConfidence) {
        VoiceProjectStore.save(context, tracks.toList(), bpm, musicalKey, keyConfidence)
    }

    LaunchedEffect(playing, recording) {
        while (playing || recording) {
            val position = VoiceSessionPlayer.positionMs()
            if (position > 0L) elapsedMs = position
            else if (recording) elapsedMs += 100L
            delay(100L)
            val longestTrack = tracks.maxOfOrNull { it.durationMs } ?: 0L
            val mediaFinished = playing && !VoiceSessionPlayer.isPlaying()
            val durationReached = longestTrack > 0L && elapsedMs >= longestTrack
            if (playing && !recording && (mediaFinished || durationReached)) {
                VoiceSessionPlayer.stop()
                playing = false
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

    val importEnabled = !busy && !recording && !playing
    val durationMs = maxOf(
        tracks.maxOfOrNull { it.durationMs } ?: 0L,
        elapsedMs,
        30_000L
    )
    val barDurationMs = if (bpm > 0) 240_000.0 / bpm.toDouble() else 2_000.0
    val bars = ((durationMs / barDurationMs).toInt() + 2).coerceIn(8, 128)
    val timelineWidth = bars * 72

    Box(
        Modifier.fillMaxSize().background(
            Brush.linearGradient(listOf(Color(0xFF142219), Bg, Color(0xFF070C09)))
        )
    ) {
        Column(
            Modifier.fillMaxSize().padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(9.dp)
        ) {
            VoiceHeader(status, busy, tracks.size)
            VoiceTransport(
                playing = playing,
                recording = recording,
                elapsedMs = elapsedMs,
                enabled = !busy,
                onRecord = {
                    if (recording) {
                        stopSession()
                    } else if (context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
                        startPlayback(alsoRecord = true)
                    } else {
                        microphonePermission.launch(Manifest.permission.RECORD_AUDIO)
                    }
                },
                onPlay = {
                    if (playing || recording) stopSession() else startPlayback(alsoRecord = false)
                },
                onStop = { stopSession() }
            )
            BeatAnalysisCard(
                bpm = bpm,
                musicalKey = musicalKey,
                confidence = keyConfidence,
                hasBeat = tracks.any { it.role == "BEAT" },
                onImport = { if (importEnabled) importLauncher.launch(arrayOf("audio/*")) }
            )
            ArrangementTimeline(
                modifier = Modifier.weight(1f),
                tracks = tracks,
                bars = bars,
                width = timelineWidth.dp,
                bpm = bpm,
                elapsedMs = elapsedMs,
                onToggleMute = { target ->
                    val index = tracks.indexOfFirst { it.id == target.id }
                    if (index >= 0) {
                        val updated = target.copy(muted = !target.muted)
                        tracks[index] = updated
                        VoiceSessionPlayer.setTrackVolume(updated.id, updated.volume, updated.muted)
                    }
                },
                onVolumeChange = { target, value ->
                    val index = tracks.indexOfFirst { it.id == target.id }
                    if (index >= 0) {
                        val updated = target.copy(volume = value)
                        tracks[index] = updated
                        VoiceSessionPlayer.setTrackVolume(updated.id, updated.volume, updated.muted)
                    }
                },
                onDelete = { target ->
                    if (playing || recording) {
                        status = "ОСТАНОВИ СЕССИЮ ПЕРЕД УДАЛЕНИЕМ"
                    } else {
                        tracks.removeAll { it.id == target.id }
                        if (target.role == "BEAT") {
                            bpm = 0
                            musicalKey = "—"
                            keyConfidence = 0f
                        }
                        status = "ДОРОЖКА УДАЛЕНА"
                    }
                },
                onImport = { if (importEnabled) importLauncher.launch(arrayOf("audio/*")) }
            )
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "SLAP  /  СТУДИЯ ЗАПИСИ ВОКАЛА  0.7.0",
                    color = Muted,
                    fontSize = 7.sp,
                    letterSpacing = 1.sp
                )
                Spacer(Modifier.weight(1f))
                Text("ЗАПИСЬ ТРЕКОВ ПОВЕРХ ГОТОВОГО БИТА", color = Lime, fontSize = 7.sp)
            }
        }
    }
}

@Composable
private fun VoiceHeader(status: String, busy: Boolean, trackCount: Int) {
    Row(
        Modifier.fillMaxWidth()
            .clip(RoundedCornerShape(17.dp))
            .background(Brush.horizontalGradient(listOf(Color(0xFF1B3021), Panel, Color(0xFF0D1711))))
            .border(1.dp, Line, RoundedCornerShape(17.dp))
            .padding(horizontal = 15.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier.size(42.dp).clip(RoundedCornerShape(12.dp)).background(Lime),
            contentAlignment = Alignment.Center
        ) {
            Text("S", color = Bg, fontSize = 28.sp, fontWeight = FontWeight.Black)
        }
        Spacer(Modifier.width(11.dp))
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text("SLAP", color = White, fontSize = 20.sp, fontWeight = FontWeight.Black, letterSpacing = 3.sp)
            Text("СТУДИЯ ЗАПИСИ ВОКАЛА", color = Muted, fontSize = 8.sp, letterSpacing = 1.4.sp)
        }
        Spacer(Modifier.weight(1f))
        Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(
                if (busy) "ОБРАБОТКА" else trackCount.toString() + " АУДИОДОРОЖЕК",
                color = Lime,
                fontSize = 8.sp,
                fontWeight = FontWeight.Bold
            )
            Text(status, color = Muted, fontSize = 7.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun VoiceTransport(
    playing: Boolean,
    recording: Boolean,
    elapsedMs: Long,
    enabled: Boolean,
    onRecord: () -> Unit,
    onPlay: () -> Unit,
    onStop: () -> Unit
) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp))
            .background(Panel).border(1.dp, Line, RoundedCornerShape(16.dp))
            .padding(9.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        TransportPad(
            label = if (recording) "СТОП REC" else "REC",
            tint = RecordRed,
            active = recording,
            enabled = enabled,
            onClick = onRecord,
            symbol = "●"
        )
        TransportPad(
            label = if (playing && !recording) "ИГРАЕТ" else "PLAY",
            tint = Lime,
            active = playing && !recording,
            enabled = enabled,
            onClick = onPlay,
            symbol = "▶"
        )
        TransportPad(
            label = "СТОП",
            tint = Muted,
            active = false,
            enabled = enabled,
            onClick = onStop,
            symbol = "■"
        )
        Spacer(Modifier.width(5.dp))
        Box(Modifier.width(1.dp).height(38.dp).background(Line))
        Column(Modifier.padding(start = 5.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(formatTime(elapsedMs), color = White, fontSize = 19.sp, fontWeight = FontWeight.SemiBold)
            Text(
                if (recording) "МИКРОФОН  /  48 КГц" else if (playing) "СЕССИЯ ИДЁТ" else "ГОТОВО",
                color = if (recording) RecordRed else Muted,
                fontSize = 7.sp,
                letterSpacing = .8.sp
            )
        }
        Spacer(Modifier.weight(1f))
        Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(3.dp), verticalAlignment = Alignment.Bottom) {
                listOf(7, 13, 9, 17, 11, 19, 8, 14, 6, 16, 10, 18, 8, 13, 6).forEach { h ->
                    Box(
                        Modifier.width(4.dp).height((if (playing) h else 5).dp)
                            .clip(CircleShape)
                            .background(if (recording) RecordRed else if (playing) Lime else Line)
                    )
                }
            }
            Text("СЕССИЯ", color = Muted, fontSize = 6.sp, letterSpacing = 1.sp)
        }
    }
}

@Composable
private fun TransportPad(
    label: String,
    tint: Color,
    active: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
    symbol: String
) {
    Column(
        Modifier.widthIn(min = 60.dp).height(54.dp).clip(RoundedCornerShape(11.dp))
            .background(if (active) tint else Panel2)
            .border(1.dp, if (active) tint else Line, RoundedCornerShape(11.dp))
            .clickable(enabled = enabled) { onClick() }
            .padding(horizontal = 11.dp, vertical = 5.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Text(symbol, color = if (active) Bg else tint, fontSize = 18.sp, fontWeight = FontWeight.Black)
        Text(
            label,
            color = if (active) Bg else tint,
            fontSize = 7.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = .5.sp,
            maxLines = 1
        )
    }
}

@Composable
private fun BeatAnalysisCard(
    bpm: Int,
    musicalKey: String,
    confidence: Float,
    hasBeat: Boolean,
    onImport: () -> Unit
) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(15.dp))
            .background(Panel2).border(1.dp, Line, RoundedCornerShape(15.dp))
            .padding(horizontal = 13.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text("АНАЛИЗ БИТА", color = Muted, fontSize = 7.sp, letterSpacing = 1.1.sp, fontWeight = FontWeight.Bold)
            Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(13.dp)) {
                Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                    Text("BPM", color = Muted, fontSize = 7.sp)
                    Text(if (bpm > 0) bpm.toString() else "—", color = Lime, fontSize = 21.sp, fontWeight = FontWeight.Black)
                }
                Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                    Text("ТОНАЛЬНОСТЬ", color = Muted, fontSize = 7.sp)
                    Text(musicalKey, color = White, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                }
                if (hasBeat && confidence > 0f) {
                    Text(
                        "ТОНАЛЬНОСТЬ " + (confidence * 100).roundToInt().toString() + "%",
                        color = Muted,
                        fontSize = 7.sp,
                        modifier = Modifier.padding(bottom = 3.dp)
                    )
                }
            }
        }
        Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Text(
                if (hasBeat) "БИТ ЗАГРУЖЕН" else "БИТ НЕ ЗАГРУЖЕН",
                color = if (hasBeat) Lime else Muted,
                fontSize = 7.sp,
                fontWeight = FontWeight.Bold
            )
            Row(
                Modifier.clip(RoundedCornerShape(9.dp)).background(Lime)
                    .clickable { onImport() }
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Icon(Icons.Default.UploadFile, null, tint = Bg, modifier = Modifier.size(15.dp))
                Text(if (hasBeat) "ИМПОРТ АУДИО" else "ИМПОРТ БИТА", color = Bg, fontSize = 8.sp, fontWeight = FontWeight.Black)
            }
        }
    }
}

@Composable
private fun ArrangementTimeline(
    modifier: Modifier = Modifier,
    tracks: SnapshotStateList<VoiceTrack>,
    bars: Int,
    width: Dp,
    bpm: Int,
    elapsedMs: Long,
    onToggleMute: (VoiceTrack) -> Unit,
    onVolumeChange: (VoiceTrack, Float) -> Unit,
    onDelete: (VoiceTrack) -> Unit,
    onImport: () -> Unit
) {
    val scroll = rememberScrollState()
    val barWidth = 72.dp
    val timelineDuration = if (bpm > 0) 240_000.0 / bpm.toDouble() * bars else 2_000.0 * bars

    Column(
        modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp))
            .background(Panel).border(1.dp, Line, RoundedCornerShape(16.dp))
            .padding(9.dp),
        verticalArrangement = Arrangement.spacedBy(7.dp)
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column {
                Text("ДОРОЖКИ", color = White, fontSize = 13.sp, fontWeight = FontWeight.Black, letterSpacing = 1.sp)
                Text("НЕПРЕРЫВНЫЕ АУДИОДОРОЖКИ", color = Muted, fontSize = 7.sp, letterSpacing = .8.sp)
            }
            Spacer(Modifier.weight(1f))
            Text(tracks.size.toString() + " ДОРОЖКАS", color = Lime, fontSize = 8.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.width(8.dp))
            Text(
                "+ ИМПОРТ",
                Modifier.clip(RoundedCornerShape(7.dp)).background(Panel2)
                    .clickable { onImport() }.padding(horizontal = 9.dp, vertical = 7.dp),
                color = Lime,
                fontSize = 7.sp,
                fontWeight = FontWeight.Bold
            )
        }

        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.width(126.dp)) {
                Text("ДОРОЖКА", color = Muted, fontSize = 7.sp, letterSpacing = 1.sp)
            }
            Row(
                Modifier.weight(1f).horizontalScroll(scroll).width(width).height(22.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                repeat(bars) { bar ->
                    Box(Modifier.width(barWidth).fillMaxHeight(), contentAlignment = Alignment.CenterStart) {
                        Text(
                            (bar + 1).toString().padStart(2, '0'),
                            color = if (bar % 4 == 0) Lime else Muted,
                            fontSize = 7.sp,
                            fontWeight = if (bar % 4 == 0) FontWeight.Bold else FontWeight.Normal
                        )
                    }
                }
            }
        }

        if (tracks.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(7.dp)) {
                    Icon(Icons.Default.LibraryMusic, null, tint = Muted, modifier = Modifier.size(32.dp))
                    Text("СЕССИЯ ПОКА ПУСТА", color = White, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                    Text("Импортируй бит и нажми REC, чтобы записать вокал.", color = Muted, fontSize = 8.sp)
                    Text(
                        "＋ ИМПОРТ БИТА",
                        Modifier.clip(RoundedCornerShape(8.dp)).background(Lime)
                            .clickable { onImport() }.padding(horizontal = 13.dp, vertical = 9.dp),
                        color = Bg,
                        fontSize = 8.sp,
                        fontWeight = FontWeight.Black
                    )
                }
            }
        } else {
            Column(
                Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                tracks.forEach { track ->
                    VoiceTrackLane(
                        track = track,
                        bars = bars,
                        timelineWidth = width,
                        totalDurationMs = timelineDuration,
                        elapsedMs = elapsedMs,
                        onToggleMute = { onToggleMute(track) },
                        onVolumeChange = { onVolumeChange(track, it) },
                        onDelete = { onDelete(track) },
                        scrollState = scroll
                    )
                }
            }
        }
    }
}

@Composable
private fun VoiceTrackLane(
    track: VoiceTrack,
    bars: Int,
    timelineWidth: Dp,
    totalDurationMs: Double,
    elapsedMs: Long,
    onToggleMute: () -> Unit,
    onVolumeChange: (Float) -> Unit,
    onDelete: () -> Unit,
    scrollState: androidx.compose.foundation.ScrollState
) {
    val color = when (track.role) {
        "BEAT" -> BeatColor
        "VOCAL" -> VocalColor
        else -> ImportColor
    }
    val peaks = track.peaks()

    Row(
        Modifier.fillMaxWidth().height(80.dp).clip(RoundedCornerShape(10.dp))
            .background(Color(0xFF0B130E)).border(1.dp, Line, RoundedCornerShape(10.dp)),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(
            Modifier.width(126.dp).fillMaxHeight().padding(horizontal = 7.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(6.dp).clip(CircleShape).background(color))
                Spacer(Modifier.width(5.dp))
                Text(
                    when (track.role) {
                        "BEAT" -> "БИТ"
                        "VOCAL" -> "ВОКАЛ"
                        else -> "АУДИО"
                    },
                    color = color,
                    fontSize = 7.sp,
                    fontWeight = FontWeight.Bold
                )
                Spacer(Modifier.weight(1f))
                Text("×", Modifier.clickable { onDelete() }.padding(horizontal = 3.dp), color = Muted, fontSize = 13.sp)
            }
            Text(
                track.title,
                color = White,
                fontSize = 8.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    if (track.muted) "M" else "MUTE",
                    Modifier.clip(RoundedCornerShape(4.dp))
                        .background(if (track.muted) RecordRed.copy(alpha = .18f) else Panel2)
                        .clickable { onToggleMute() }
                        .padding(horizontal = 5.dp, vertical = 3.dp),
                    color = if (track.muted) RecordRed else Muted,
                    fontSize = 6.sp,
                    fontWeight = FontWeight.Bold
                )
                Spacer(Modifier.width(4.dp))
                Text("ГРОМ.", color = Muted, fontSize = 6.sp)
                Slider(
                    value = track.volume,
                    onValueChange = onVolumeChange,
                    valueRange = 0f..1f,
                    modifier = Modifier.weight(1f).height(18.dp),
                    colors = SliderDefaults.colors(thumbColor = color, activeTrackColor = color, inactiveTrackColor = Line)
                )
            }
        }
        Box(
            Modifier.weight(1f).fillMaxHeight().horizontalScroll(scrollState),
            contentAlignment = Alignment.CenterStart
        ) {
            Canvas(Modifier.width(timelineWidth).fillMaxHeight()) {
                val barPx = size.width / bars.coerceAtLeast(1)
                for (bar in 0..bars) {
                    val x = bar * barPx
                    drawLine(
                        color = if (bar % 4 == 0) Line.copy(alpha = .9f) else Line.copy(alpha = .38f),
                        start = Offset(x, 0f),
                        end = Offset(x, size.height),
                        strokeWidth = if (bar % 4 == 0) 1.5f else 1f
                    )
                }
                if (peaks.isNotEmpty()) {
                    val trackWidth = (track.durationMs.toDouble() / totalDurationMs).coerceIn(0.02, 1.0).toFloat() * size.width
                    val cellWidth = trackWidth / peaks.size
                    peaks.forEachIndexed { index, peak ->
                        val height = max(3f, peak * size.height * .78f)
                        val x = index * cellWidth + cellWidth / 2f
                        drawLine(
                            color = color.copy(alpha = if (track.muted) .20f else .88f),
                            start = Offset(x, (size.height - height) / 2f),
                            end = Offset(x, (size.height + height) / 2f),
                            strokeWidth = max(1.5f, cellWidth * .46f),
                            cap = StrokeCap.Round
                        )
                    }
                } else {
                    drawLine(
                        color = color.copy(alpha = .55f),
                        start = Offset(0f, size.height / 2f),
                        end = Offset(size.width * .42f, size.height / 2f),
                        strokeWidth = 1.5f
                    )
                }

                if (elapsedMs > 0L) {
                    val playheadX = (elapsedMs.toDouble() / totalDurationMs).toFloat() * size.width
                    drawLine(
                        color = Lime,
                        start = Offset(playheadX, 0f),
                        end = Offset(playheadX, size.height),
                        strokeWidth = 2f
                    )
                }
            }
        }
    }
}

private fun formatTime(milliseconds: Long): String {
    val totalSeconds = (milliseconds / 1000L).coerceAtLeast(0L)
    val minutes = (totalSeconds / 60L).toString().padStart(2, '0')
    val seconds = (totalSeconds % 60L).toString().padStart(2, '0')
    val millis = ((milliseconds % 1000L) / 100L).coerceIn(0L, 9L)
    return minutes + ":" + seconds + "." + millis
}
