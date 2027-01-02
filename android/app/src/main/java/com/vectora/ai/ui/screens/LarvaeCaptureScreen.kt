package com.vectora.ai.ui.screens

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.widget.MediaController
import android.widget.VideoView
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.video.FileOutputOptions
import androidx.camera.video.Quality
import androidx.camera.video.QualitySelector
import androidx.camera.video.Recorder
import androidx.camera.video.Recording
import androidx.camera.video.VideoCapture
import androidx.camera.video.VideoRecordEvent
import androidx.camera.view.PreviewView
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.vectora.ai.data.local.db.SubmissionDao
import com.vectora.ai.data.local.db.SubmissionEntity
import com.vectora.ai.data.remote.ServerClientManager
import com.vectora.ai.data.remote.dto.LarvaeLabelRequest
import com.vectora.ai.data.remote.dto.YoloVideoResponse
import com.vectora.ai.video.VideoPreprocessor
import com.vectora.ai.video.VideoRecordingRules
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.RequestBody.Companion.asRequestBody
import java.io.File
import java.util.UUID

private data class Analysis(val response: YoloVideoResponse, val annotated: File)

private val Labels = listOf(
    "aedes" to "Aedes",
    "anopheles" to "Anopheles",
    "culex" to "Culex",
    "not_larva" to "Not a larva",
    "unsure" to "Unsure"
)

private class SignInRequired : Exception("Sign in to analyse clips.")

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LarvaeCaptureScreen(
    submissionDao: SubmissionDao,
    serverClientManager: ServerClientManager,
    onBack: () -> Unit,
    onNavigateToAuth: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var clip by remember { mutableStateOf<File?>(null) }
    var analysis by remember { mutableStateOf<Analysis?>(null) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var needsSignIn by remember { mutableStateOf(false) }
    var savedLabel by remember { mutableStateOf<String?>(null) }

    fun reset() {
        clip = null
        analysis = null
        error = null
        needsSignIn = false
        savedLabel = null
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            reset()
            try {
                val file = withContext(Dispatchers.IO) { copyToCache(context, uri) }
                val check = withContext(Dispatchers.IO) { VideoPreprocessor.validateVideoFile(file) }
                if (check.isValid) clip = file else error = check.message
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = "Could not open that video"
            }
        }
    }

    fun analyse(file: File) {
        busy = true
        error = null
        needsSignIn = false
        scope.launch {
            try {
                val result = withContext(Dispatchers.IO) { runDetection(context, serverClientManager, file) }
                analysis = result
                withContext(Dispatchers.IO) { submissionDao.insert(historyEntry(result)) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: SignInRequired) {
                needsSignIn = true
                error = e.message
            } catch (e: Exception) {
                error = e.message ?: "Analysis failed"
            } finally {
                busy = false
            }
        }
    }

    fun label(result: Analysis, value: String) {
        scope.launch {
            try {
                val response = withContext(Dispatchers.IO) {
                    serverClientManager.getService()
                        .labelDetection(result.response.detectionId, LarvaeLabelRequest(value))
                }
                check(response.isSuccessful) { "Could not save label (HTTP ${response.code()})" }
                savedLabel = value
                error = null
                withContext(Dispatchers.IO) { submissionDao.insert(historyEntry(result, value)) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = e.message ?: "Could not save label"
            }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Larvae clip") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            error?.let {
                Surface(color = MaterialTheme.colorScheme.errorContainer, shape = MaterialTheme.shapes.medium) {
                    Column(Modifier.fillMaxWidth().padding(12.dp)) {
                        Text(it, color = MaterialTheme.colorScheme.onErrorContainer)
                        if (needsSignIn) TextButton(onClick = onNavigateToAuth) { Text("Sign in") }
                    }
                }
            }

            val current = clip
            val result = analysis
            if (current == null) {
                Recorder(onRecorded = { reset(); clip = it }, onError = { error = it })
                OutlinedButton(onClick = { picker.launch("video/*") }, modifier = Modifier.fillMaxWidth()) {
                    Icon(Icons.Default.VideoLibrary, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text("Choose a saved video")
                }
            } else {
                // Keyed so the player reloads when the annotated video replaces the raw clip.
                key(result?.annotated ?: current) { Player(result?.annotated ?: current) }

                if (result == null) {
                    Button(
                        onClick = { analyse(current) },
                        enabled = !busy,
                        modifier = Modifier.fillMaxWidth().height(56.dp)
                    ) {
                        Text(if (busy) "Analysing…" else "Analyse clip")
                    }
                    if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                } else {
                    DetectionSummary(result.response)
                    Text("Your identification", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    Text(
                        "Saved with the clip on your server for fine-tuning. See the Guide tab for larva traits.",
                        style = MaterialTheme.typography.bodySmall
                    )
                    @OptIn(ExperimentalLayoutApi::class)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Labels.forEach { (value, title) ->
                            FilterChip(
                                selected = savedLabel == value,
                                onClick = { label(result, value) },
                                label = { Text(title) }
                            )
                        }
                    }
                }
                OutlinedButton(onClick = ::reset, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
                    Text("New clip")
                }
            }
        }
    }
}

@Composable
private fun DetectionSummary(response: YoloVideoResponse) {
    ElevatedCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("Detector: ${response.model}", style = MaterialTheme.typography.labelLarge)
            Text(summarise(response), style = MaterialTheme.typography.titleMedium)
            Text(
                "A general-purpose model does not know mosquito larvae. Treat these labels as a pipeline test only.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun Player(file: File) {
    AndroidView(
        factory = { context ->
            VideoView(context).apply {
                setVideoURI(Uri.fromFile(file))
                setMediaController(MediaController(context).also { it.setAnchorView(this) })
                setOnPreparedListener { it.isLooping = true; start() }
            }
        },
        modifier = Modifier.fillMaxWidth().height(360.dp).background(Color.Black)
    )
}

@Composable
private fun Recorder(onRecorded: (File) -> Unit, onError: (String) -> Unit) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var granted by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
        )
    }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted = it }
    LaunchedEffect(Unit) { if (!granted) permission.launch(Manifest.permission.CAMERA) }

    if (!granted) {
        Button(onClick = { permission.launch(Manifest.permission.CAMERA) }, modifier = Modifier.fillMaxWidth()) {
            Text("Allow camera to record")
        }
        return
    }

    var capture by remember { mutableStateOf<VideoCapture<androidx.camera.video.Recorder>?>(null) }
    var recording by remember { mutableStateOf<Recording?>(null) }
    var seconds by remember { mutableFloatStateOf(0f) }
    val preview = remember { PreviewView(context) }

    DisposableEffect(lifecycleOwner) {
        val future = ProcessCameraProvider.getInstance(context)
        var provider: ProcessCameraProvider? = null
        var disposed = false
        future.addListener({
            if (disposed) return@addListener
            try {
                val recorder = androidx.camera.video.Recorder.Builder()
                    .setQualitySelector(QualitySelector.from(Quality.SD))
                    .build()
                val video = VideoCapture.withOutput(recorder)
                val view = Preview.Builder().build().also { it.setSurfaceProvider(preview.surfaceProvider) }
                provider = future.get().also {
                    it.unbindAll()
                    it.bindToLifecycle(lifecycleOwner, CameraSelector.DEFAULT_BACK_CAMERA, view, video)
                }
                capture = video
            } catch (e: Exception) {
                onError("Camera unavailable. You can still choose a saved video.")
            }
        }, ContextCompat.getMainExecutor(context))
        onDispose {
            disposed = true
            recording?.stop()
            provider?.unbindAll()
        }
    }

    Box(Modifier.fillMaxWidth().height(420.dp).clip(MaterialTheme.shapes.large)) {
        AndroidView(factory = { preview }, modifier = Modifier.fillMaxSize())
        Surface(
            color = Color.Black.copy(alpha = 0.6f),
            shape = MaterialTheme.shapes.small,
            modifier = Modifier.align(Alignment.TopCenter).padding(12.dp)
        ) {
            Text(
                if (recording != null) String.format("REC %.1fs / 5s", seconds) else "Record 1–5 seconds",
                color = Color.White,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
            )
        }
        val isRecording = recording != null
        LargeFloatingActionButton(
            onClick = {
                val active = recording
                if (active != null) {
                    if (VideoRecordingRules.canStopManually(seconds)) active.stop()
                } else {
                    val video = capture ?: return@LargeFloatingActionButton
                    val file = File(context.cacheDir, "larvae_${UUID.randomUUID()}.mp4")
                    val options = FileOutputOptions.Builder(file)
                        .setDurationLimitMillis((VideoRecordingRules.MAX_DURATION_SECONDS * 1000).toLong())
                        .build()
                    seconds = 0f
                    recording = video.output.prepareRecording(context, options)
                        .start(ContextCompat.getMainExecutor(context)) { event ->
                            seconds = event.recordingStats.recordedDurationNanos / 1_000_000_000f
                            if (event is VideoRecordEvent.Finalize) {
                                recording = null
                                // Hitting the 5s limit is reported as an "error" but the file is complete.
                                val complete = !event.hasError() ||
                                    event.error == VideoRecordEvent.Finalize.ERROR_DURATION_LIMIT_REACHED
                                val check = VideoRecordingRules.validateDuration(seconds)
                                when {
                                    complete && check.isValid -> onRecorded(file)
                                    else -> {
                                        file.delete()
                                        onError(check.message ?: "Recording failed (${event.error})")
                                    }
                                }
                            }
                        }
                }
            },
            containerColor = if (isRecording) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primaryContainer,
            modifier = Modifier.align(Alignment.BottomCenter).padding(16.dp)
        ) {
            Icon(
                if (isRecording) Icons.Default.Stop else Icons.Default.Videocam,
                contentDescription = if (isRecording) "Stop recording" else "Start recording"
            )
        }
    }
}

private fun copyToCache(context: Context, uri: Uri): File {
    val file = File(context.cacheDir, "selected_${UUID.randomUUID()}.mp4")
    context.contentResolver.openInputStream(uri).use { input ->
        requireNotNull(input)
        file.outputStream().use { input.copyTo(it) }
    }
    return file
}

private suspend fun runDetection(context: Context, server: ServerClientManager, clip: File): Analysis {
    val part = MultipartBody.Part.createFormData("file", clip.name, clip.asRequestBody("video/mp4".toMediaType()))
    val response = server.getService().detectLarvae(part)
    if (response.code() == 401) throw SignInRequired()
    val body = response.body()
    check(response.isSuccessful && body != null) {
        when (response.code()) {
            422 -> "The server rejected this clip. Use a 1–5 second video."
            503 -> "The detection service is not running."
            else -> "Analysis failed (HTTP ${response.code()})"
        }
    }
    val video = server.getService().detectionVideo(body.detectionId)
    val stream = video.body()
    check(video.isSuccessful && stream != null) { "Could not download the annotated video" }
    val file = File(context.filesDir, "detection_${body.detectionId}.mp4")
    stream.byteStream().use { input -> file.outputStream().use { input.copyTo(it) } }
    return Analysis(body, file)
}

private fun summarise(response: YoloVideoResponse): String {
    val found = response.totalDetectionCounts.entries.joinToString { "${it.key} ×${it.value}" }
    return "${response.processedFrames} frames checked · " + found.ifBlank { "nothing detected" }
}

private fun historyEntry(analysis: Analysis, label: String? = null) = SubmissionEntity(
    id = analysis.response.detectionId,
    type = "larvae",
    imagePath = null,
    videoPath = analysis.annotated.absolutePath,
    predictedGenus = label?.takeIf { it in setOf("aedes", "anopheles", "culex") },
    confidence = null,
    isUncertain = true,
    modelVersion = analysis.response.model,
    processingTimeMs = null,
    createdAt = analysis.annotated.lastModified(),
    synced = true,
    remoteId = analysis.response.detectionId,
    aiExplanation = summarise(analysis.response)
)
