package com.vectora.ai.ui.screens

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.widget.MediaController
import android.widget.VideoView
import android.provider.Settings
import android.util.Log
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.Preview
import androidx.camera.video.Recorder
import androidx.camera.video.VideoCapture
import androidx.camera.video.Quality
import androidx.camera.video.QualitySelector
import androidx.camera.video.FileOutputOptions
import androidx.camera.video.VideoRecordEvent
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.vectora.ai.data.local.db.SubmissionDao
import com.vectora.ai.data.local.db.SubmissionEntity
import com.vectora.ai.data.remote.ServerClientManager
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.RequestBody.Companion.asRequestBody
import com.vectora.ai.ui.theme.*
import com.vectora.ai.video.VideoRecordingRules
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LarvaeCaptureScreen(
    submissionDao: SubmissionDao,
    serverClientManager: ServerClientManager? = null,
    onBack: () -> Unit,
    onVideoRecorded: (submissionId: String) -> Unit
) {
    val context = LocalContext.current
    val activity = context as? Activity
    val lifecycleOwner = LocalLifecycleOwner.current
    val coroutineScope = rememberCoroutineScope()

    var cameraPermissionGranted by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
        )
    }
    var permissionRequestedOnce by remember { mutableStateOf(false) }

    val cameraLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { isGranted ->
        cameraPermissionGranted = isGranted
        permissionRequestedOnce = true
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                cameraPermissionGranted = ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(Unit) {
        if (!cameraPermissionGranted) {
            cameraLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    val isPermanentlyDenied = remember(cameraPermissionGranted, permissionRequestedOnce) {
        if (!cameraPermissionGranted && permissionRequestedOnce && activity != null) {
            !ActivityCompat.shouldShowRequestPermissionRationale(activity, Manifest.permission.CAMERA)
        } else {
            false
        }
    }

    var isRecording by remember { mutableStateOf(false) }
    var elapsedSeconds by remember { mutableStateOf(0.0f) }
    var recordedDuration by remember { mutableStateOf<Float?>(null) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var isSaving by remember { mutableStateOf(false) }
    var cameraAvailable by remember { mutableStateOf(true) }
    var detectionBusy by remember { mutableStateOf(false) }
    var detectionSummary by remember { mutableStateOf<String?>(null) }
    var detectionVideoPath by remember { mutableStateOf<String?>(null) }
    var recording by remember { mutableStateOf<androidx.camera.video.Recording?>(null) }
    var videoCapture by remember { mutableStateOf<VideoCapture<Recorder>?>(null) }
    var processedVideoUrl by remember { mutableStateOf<String?>(null) }
    val videoPicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) coroutineScope.launch {
            try {
                val file = File(context.cacheDir, "selected_${UUID.randomUUID()}.mp4")
                withContext(Dispatchers.IO) {
                    context.contentResolver.openInputStream(uri)?.use { input -> file.outputStream().use { output -> input.copyTo(output) } }
                        ?: throw IllegalStateException("Unable to read selected video")
                }
                detectionVideoPath = file.absolutePath
                recordedDuration = 0f
                uploadMessage = "Selected video ready"
            } catch (e: Exception) { errorMessage = e.message ?: "Could not open selected video" }
        }
    }

    // Recording timer with strict 5-second automatic stop
    LaunchedEffect(isRecording) {
        if (isRecording) {
            elapsedSeconds = 0.0f
            errorMessage = null
            while (isRecording && elapsedSeconds < VideoRecordingRules.MAX_DURATION_SECONDS) {
                delay(100)
                elapsedSeconds += 0.1f
                if (VideoRecordingRules.mustStopAutomatically(elapsedSeconds)) {
                    // Strict auto-stop at 5.0 seconds
                    elapsedSeconds = VideoRecordingRules.MAX_DURATION_SECONDS
                    recording?.stop()
                    break
                }
            }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Larvae Video Capture", fontSize = 18.sp, fontWeight = FontWeight.Bold) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.Default.ArrowBack, contentDescription = "Back")
                    }
                }
            )
        }
    ) { paddingValues ->
        if (!cameraPermissionGranted) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(paddingValues)
                    .background(MaterialTheme.colorScheme.background),
                contentAlignment = Alignment.Center
            ) {
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(24.dp),
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(56.dp)
                                .background(VectoraTealContainer, CircleShape),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Default.Videocam,
                                contentDescription = null,
                                tint = VectoraTeal,
                                modifier = Modifier.size(28.dp)
                            )
                        }

                        Text(
                            text = "Camera Permission Required",
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Bold,
                            color = VectoraSlate900
                        )

                        Text(
                            text = "Camera access is needed to record larvae locomotion videos (3.0s – 5.0s) for research.",
                            fontSize = 13.sp,
                            color = VectoraSlate700,
                            lineHeight = 18.sp,
                            textAlign = TextAlign.Center
                        )

                        Spacer(modifier = Modifier.height(4.dp))

                        if (isPermanentlyDenied) {
                            Button(
                                onClick = {
                                    val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                                        data = Uri.fromParts("package", context.packageName, null)
                                    }
                                    context.startActivity(intent)
                                },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(48.dp),
                                shape = RoundedCornerShape(10.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = VectoraTeal)
                            ) {
                                Text("Open Settings", fontWeight = FontWeight.SemiBold)
                            }
                        } else {
                            Button(
                                onClick = { cameraLauncher.launch(Manifest.permission.CAMERA) },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(48.dp),
                                shape = RoundedCornerShape(10.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = VectoraTeal)
                            ) {
                                Text("Grant Camera Permission", fontWeight = FontWeight.SemiBold)
                            }
                        }

                        OutlinedButton(
                            onClick = onBack,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp),
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Text("Go Back")
                        }
                    }
                }
            }
        } else {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(paddingValues)
                    .background(Color.Black)
            ) {
            // CameraX Preview with graceful fallback
            if (cameraAvailable) {
                AndroidView(
                    factory = { ctx ->
                        val previewView = PreviewView(ctx)
                        val cameraProviderFuture = ProcessCameraProvider.getInstance(ctx)
                        cameraProviderFuture.addListener({
                            try {
                                val cameraProvider = cameraProviderFuture.get()
                                val preview = Preview.Builder().build().also {
                                    it.setSurfaceProvider(previewView.surfaceProvider)
                                }
                                val recorder = Recorder.Builder().setQualitySelector(QualitySelector.from(Quality.SD)).build()
                                val capture = VideoCapture.withOutput(recorder)
                                videoCapture = capture
                                val cameraSelector = CameraSelector.DEFAULT_BACK_CAMERA
                                cameraProvider.unbindAll()
                                cameraProvider.bindToLifecycle(
                                    lifecycleOwner,
                                    cameraSelector,
                                    preview,
                                    capture
                                )
                            } catch (e: Exception) {
                                Log.w("LarvaeCapture", "Camera preview unavailable: ${e.message}")
                                cameraAvailable = false
                            }
                        }, ContextCompat.getMainExecutor(ctx))
                        previewView
                    },
                    modifier = Modifier.fillMaxSize()
                )
            }

            // Meniscus Alignment Guide
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .align(Alignment.Center),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                // Water Meniscus Horizontal Alignment Line
                Box(
                    modifier = Modifier
                        .fillMaxWidth(0.85f)
                        .height(2.dp)
                        .background(Color.Cyan.copy(alpha = 0.8f))
                )
                Text(
                    "Align water meniscus along this line",
                    color = Color.Cyan.copy(alpha = 0.8f),
                    fontSize = 11.sp,
                    modifier = Modifier.padding(top = 4.dp)
                )

                Spacer(modifier = Modifier.height(32.dp))

                // Larvae Observation Box
                Box(
                    modifier = Modifier
                        .size(260.dp, 180.dp)
                        .border(1.dp, Color.White.copy(alpha = 0.5f), MaterialTheme.shapes.small)
                ) {
                    Text(
                        "Subsurface Larvae Observation Area",
                        color = Color.White.copy(alpha = 0.6f),
                        fontSize = 10.sp,
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .padding(6.dp)
                    )
                }
            }

            // Top Status & Timer
            Row(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 16.dp)
                    .background(Color.Black.copy(alpha = 0.7f), MaterialTheme.shapes.medium)
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (isRecording) {
                    Box(
                        modifier = Modifier
                            .size(10.dp)
                            .background(Color.Red, CircleShape)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        String.format("REC %.1fs / 5.0s", elapsedSeconds),
                        color = Color.White,
                        fontWeight = FontWeight.Bold,
                        fontSize = 14.sp
                    )
                } else if (recordedDuration != null) {
                    Text(
                        String.format("Recorded: %.1fs (Target: 3.0s – 5.0s)", recordedDuration),
                        color = Color.White,
                        fontSize = 13.sp
                    )
                } else {
                    Text(
                        "Duration limit: 3.0s – 5.0s strictly",
                        color = Color.White.copy(alpha = 0.8f),
                        fontSize = 12.sp
                    )
                }
            }

            // Error display
            errorMessage?.let { error ->
                Surface(
                    color = MaterialTheme.colorScheme.errorContainer,
                    shape = MaterialTheme.shapes.small,
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(top = 64.dp, start = 16.dp, end = 16.dp)
                ) {
                    Text(
                        error,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        fontSize = 12.sp,
                        modifier = Modifier.padding(10.dp)
                    )
                }
            }

            // Bottom Controls
            Column(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .background(Color.Black.copy(alpha = 0.7f))
                    .padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                if (recordedDuration != null) {
                    OutlinedButton(
                        enabled = !detectionBusy && serverClientManager != null,
                        onClick = {
                            detectionBusy = true
                            detectionSummary = null
                            coroutineScope.launch {
                                try {
                                    val videoFile = detectionVideoPath?.let(::File)
                                        ?: throw IllegalStateException("Recorded video file was not found")
                                    val part = MultipartBody.Part.createFormData("file", videoFile.name, videoFile.asRequestBody("video/mp4".toMediaType()))
                                    val response = withContext(Dispatchers.IO) { serverClientManager!!.getService().detectVideo(part) }
                                    if (!response.isSuccessful) throw IllegalStateException("Detection failed (HTTP ${response.code()})")
                                    val result = response.body() ?: throw IllegalStateException("Detection returned no result")
                                    val relative = result.processed_video["url"] ?: throw IllegalStateException("Processed video URL missing")
                                    processedVideoUrl = if (relative.startsWith("http")) relative else serverClientManager!!.baseUrl.trimEnd('/') + relative
                                    detectionSummary = "${result.processed_frames} sampled frames · " +
                                        (result.total_detection_counts.entries.joinToString { "${it.key}: ${it.value}" }.ifBlank { "No objects detected" })
                                } catch (e: Exception) {
                                    detectionSummary = e.message ?: "Video detection failed"
                                } finally {
                                    detectionBusy = false
                                }
                            }
                        }
                    ) {
                        if (detectionBusy) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                        else Icon(Icons.Default.Search, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(if (detectionBusy) "Processing video…" else "Detect objects with YOLO")
                    }
                    detectionVideoPath?.let { path ->
                        AndroidView(factory = { ctx -> VideoView(ctx).apply {
                            setVideoURI(Uri.fromFile(File(path)))
                            setMediaController(MediaController(ctx).also { it.setAnchorView(this) })
                            setOnPreparedListener { start() }
                        } }, modifier = Modifier.fillMaxWidth().height(160.dp))
                    }
                    OutlinedButton(onClick = { videoPicker.launch("video/*") }, enabled = !detectionBusy) { Text("Select video") }
                    processedVideoUrl?.let { url ->
                        AndroidView(factory = { ctx -> VideoView(ctx).apply {
                            setVideoURI(Uri.parse(url))
                            setMediaController(MediaController(ctx).also { it.setAnchorView(this) })
                            setOnPreparedListener { start() }
                            setOnErrorListener { _, _, _ -> uploadMessage = "Processed video playback failed"; true }
                        } }, modifier = Modifier.fillMaxWidth().height(200.dp))
                    }
                    detectionSummary?.let { Text(it, color = Color.White, fontSize = 12.sp) }
                    // Review mode
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceEvenly
                    ) {
                        OutlinedButton(
                            onClick = {
                                recordedDuration = null
                                detectionVideoPath = null
                                elapsedSeconds = 0.0f
                                errorMessage = null
                            },
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = Color.White)
                        ) {
                            Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Retake")
                        }

                        Button(
                            onClick = {
                                val duration = recordedDuration ?: 0.0f
                                val validation = VideoRecordingRules.validateDuration(duration)
                                if (!validation.isValid) {
                                    errorMessage = validation.message ?: "Video duration invalid."
                                    return@Button
                                }

                                isSaving = true
                                coroutineScope.launch {
                                    val subId = UUID.randomUUID().toString()
                                    val entity = SubmissionEntity(
                                        id = subId,
                                        type = "larvae",
                                        imagePath = null,
                                        videoPath = "larvae_$subId.mp4",
                                        predictedGenus = null, // Larvae unvalidated
                                        confidence = null,
                                        isUncertain = true,
                                        modelVersion = "1.0.0",
                                        processingTimeMs = null,
                                        createdAt = System.currentTimeMillis(),
                                        synced = false
                                    )
                                    withContext(Dispatchers.IO) {
                                        submissionDao.insert(entity)
                                    }
                                    isSaving = false
                                    onVideoRecorded(subId)
                                }
                            },
                            enabled = !isSaving,
                            colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary)
                        ) {
                            Text(if (isSaving) "Saving..." else "Submit Clip")
                            Spacer(modifier = Modifier.width(6.dp))
                            Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(16.dp))
                        }
                    }
                } else if (isRecording) {
                    // Recording active: Stop button enabled only after 3.0s!
                    val canStopManually = VideoRecordingRules.canStopManually(elapsedSeconds)

                    Button(
                        onClick = {
                            if (canStopManually) {
                                recording?.stop()
                            }
                        },
                        enabled = canStopManually,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (canStopManually) Color.Red else Color.Gray
                        ),
                        modifier = Modifier.size(72.dp),
                        shape = CircleShape
                    ) {
                        Box(
                            modifier = Modifier
                                .size(24.dp)
                                .background(Color.White, MaterialTheme.shapes.extraSmall)
                        )
                    }

                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        if (canStopManually) "Tap to stop recording (or auto-stops at 5s)" else "Recording... Min 3s required to stop",
                        color = Color.White,
                        fontSize = 11.sp
                    )
                } else {
                    // Ready to record
                    IconButton(
                        onClick = {
                            val capture = videoCapture
                            if (capture == null) { errorMessage = "Camera is not ready"; return@IconButton }
                            val output = File(context.cacheDir, "yolo_${UUID.randomUUID()}.mp4")
                            recording = capture.output.prepareRecording(context, FileOutputOptions.Builder(output).build())
                                .start(ContextCompat.getMainExecutor(context)) { event ->
                                    when (event) {
                                        is VideoRecordEvent.Start -> { isRecording = true; elapsedSeconds = 0f }
                                        is VideoRecordEvent.Finalize -> {
                                            recording = null
                                            isRecording = false
                                            if (event.hasError()) { output.delete(); errorMessage = "Recording failed (${event.error})" }
                                            else { detectionVideoPath = output.absolutePath; recordedDuration = elapsedSeconds }
                                        }
                                    }
                                }
                        },
                        modifier = Modifier
                            .size(72.dp)
                            .background(Color.Red, CircleShape)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(28.dp)
                                .background(Color.White, CircleShape)
                        )
                    }

                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        "Tap to start 3–5s recording",
                        color = Color.White.copy(alpha = 0.8f),
                        fontSize = 12.sp
                    )
                }
            }
        }
        }
    }
}
