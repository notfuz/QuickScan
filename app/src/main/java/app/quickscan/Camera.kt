package app.quickscan

import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.opencv.android.OpenCVLoader
import java.io.File
import java.util.concurrent.Executors
import kotlin.math.abs

private fun newPhoto(activity: ComponentActivity): File =
    File(activity.cacheDir, "capture").apply { mkdirs() }.let { File(it, "${System.nanoTime()}.jpg") }

private fun draftFor(file: File) = Draft(file, detectCorners(loadPhoto(file, 1000)) ?: fullPage)

@Composable
private fun CamChip(on: Boolean, label: String, onClick: () -> Unit) {
    FilterChip(
        selected = on,
        onClick = onClick,
        label = { Text(label) },
        colors = FilterChipDefaults.filterChipColors(
            labelColor = Color.White,
            selectedContainerColor = Color(0xFF5B4BE1),
            selectedLabelColor = Color.White,
        ),
    )
}

/** Camera, then review. Manual single-page capture is the default. */
@Composable
fun ScanFlow(activity: ComponentActivity, onCancel: () -> Unit, onDone: (List<Draft>) -> Unit) {
    var drafts by remember { mutableStateOf(emptyList<Draft>()) }
    var reviewing by remember { mutableStateOf(false) }
    var batch by remember { mutableStateOf(false) }
    var auto by remember { mutableStateOf(false) }
    var confirmExit by remember { mutableStateOf(false) }
    remember { OpenCVLoader.initLocal() }
    BackHandler {
        if (reviewing) reviewing = false else if (drafts.isEmpty()) onCancel() else confirmExit = true
    }

    if (reviewing && drafts.isNotEmpty()) {
        Review(drafts, onChange = { drafts = it }, onAdd = { batch = true; reviewing = false }, onSave = { onDone(drafts) })
    } else {
        CameraScreen(
            activity = activity,
            count = drafts.size,
            batch = batch,
            auto = auto,
            onBatch = { batch = it },
            onAuto = { auto = it },
            onPages = { added ->
                drafts = drafts + added
                if (!batch || added.size > 1) reviewing = true
            },
            onReview = { reviewing = true },
        )
    }

    if (confirmExit) {
        AlertDialog(
            onDismissRequest = { confirmExit = false },
            title = { Text("Discard these pages?") },
            confirmButton = { TextButton({ drafts.forEach { it.file.delete() }; onCancel() }) { Text("Discard") } },
            dismissButton = { TextButton({ confirmExit = false }) { Text("Keep") } },
        )
    }
}

@Composable
private fun CameraScreen(
    activity: ComponentActivity,
    count: Int,
    batch: Boolean,
    auto: Boolean,
    onBatch: (Boolean) -> Unit,
    onAuto: (Boolean) -> Unit,
    onPages: (List<Draft>) -> Unit,
    onReview: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    var allowed by remember {
        mutableStateOf(ContextCompat.checkSelfPermission(activity, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED)
    }
    var busy by remember { mutableStateOf(false) }
    var torch by remember { mutableStateOf(false) }
    var outline by remember { mutableStateOf<List<Float>?>(null) }
    var camera by remember { mutableStateOf<androidx.camera.core.Camera?>(null) }
    val capture = remember {
        ImageCapture.Builder().setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY).build()
    }
    val previewView = remember { PreviewView(activity).apply { scaleType = PreviewView.ScaleType.FIT_CENTER } }
    val worker = remember { Executors.newSingleThreadExecutor() }

    fun fail(message: String?) = Toast.makeText(activity, "Camera: $message", Toast.LENGTH_LONG).show()

    fun take() {
        if (busy) return
        busy = true
        val file = newPhoto(activity)
        capture.takePicture(
            ImageCapture.OutputFileOptions.Builder(file).build(),
            ContextCompat.getMainExecutor(activity),
            object : ImageCapture.OnImageSavedCallback {
                override fun onImageSaved(output: ImageCapture.OutputFileResults) {
                    scope.launch {
                        try {
                            onPages(listOf(withContext(Dispatchers.IO) { draftFor(file) }))
                        } catch (e: Exception) {
                            fail(e.message)
                        } finally {
                            busy = false
                        }
                    }
                }

                override fun onError(exception: ImageCaptureException) {
                    busy = false
                    fail(exception.message)
                }
            },
        )
    }

    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { allowed = it }
    val gallery = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia()) { uris: List<Uri> ->
        if (uris.isEmpty()) return@rememberLauncherForActivityResult
        busy = true
        scope.launch {
            try {
                onPages(withContext(Dispatchers.IO) {
                    uris.map { uri ->
                        val file = newPhoto(activity)
                        val input = activity.contentResolver.openInputStream(uri) ?: error("Cannot read image")
                        input.use { source -> file.outputStream().use { source.copyTo(it) } }
                        draftFor(file)
                    }
                })
            } catch (e: Exception) {
                fail(e.message)
            } finally {
                busy = false
            }
        }
    }
    LaunchedEffect(Unit) { if (!allowed) permission.launch(Manifest.permission.CAMERA) }

    val autoNow by rememberUpdatedState(auto)
    val takeNow by rememberUpdatedState(::take)

    DisposableEffect(allowed) {
        var provider: ProcessCameraProvider? = null
        var disposed = false
        if (allowed) {
            val future = ProcessCameraProvider.getInstance(activity)
            future.addListener({
                if (disposed) return@addListener
                try {
                    val preview = Preview.Builder().build()
                    preview.setSurfaceProvider(previewView.surfaceProvider)
                    val analysis = ImageAnalysis.Builder()
                        .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_RGBA_8888)
                        .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                        .build()
                    var last: List<Float>? = null
                    var steady = 0
                    var armed = true
                    var smooth: List<Float>? = null
                    var missed = 0
                    analysis.setAnalyzer(worker) { image: ImageProxy ->
                        val found = image.use {
                            detectCorners(rotate(it.toBitmap(), it.imageInfo.rotationDegrees / 90))
                        }
                        val previous = last
                        val still = found != null && previous != null &&
                            found.indices.all { abs(found[it] - previous[it]) < 0.025f }
                        steady = if (still) steady + 1 else 0
                        // After an auto shot, wait for the page to move away before the next one.
                        if (!still) armed = true
                        last = found
                        val shoot = armed && steady >= 8
                        // Display only: ease towards new corners and ride out short dropouts.
                        val shownBefore = smooth
                        if (found != null) {
                            missed = 0
                            val jumped = shownBefore == null ||
                                found.indices.any { abs(found[it] - shownBefore[it]) > 0.12f }
                            smooth = if (jumped) found else
                                found.indices.map { shownBefore!![it] + (found[it] - shownBefore[it]) * 0.35f }
                        } else if (++missed > 6) {
                            smooth = null
                        }
                        val display = smooth
                        ContextCompat.getMainExecutor(activity).execute {
                            if (!disposed) {
                                outline = display
                                if (shoot && autoNow) takeNow()
                            }
                        }
                        if (shoot) armed = false
                    }
                    provider = future.get().also {
                        it.unbindAll()
                        camera = it.bindToLifecycle(activity, CameraSelector.DEFAULT_BACK_CAMERA, preview, capture, analysis)
                    }
                } catch (e: Exception) {
                    fail(e.message)
                }
            }, ContextCompat.getMainExecutor(activity))
        }
        onDispose {
            disposed = true
            provider?.unbindAll()
        }
    }
    DisposableEffect(Unit) { onDispose { worker.shutdown() } }

    Column(
        Modifier.fillMaxSize().background(Color.Black).systemBarsPadding(),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Row(Modifier.padding(8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            CamChip(auto, "Auto capture") { onAuto(!auto) }
            CamChip(batch, "Batch pages") { onBatch(!batch) }
            CamChip(torch, "Light") { torch = !torch; camera?.cameraControl?.enableTorch(torch) }
        }
        Box(Modifier.weight(1f).fillMaxWidth(), Alignment.Center) {
            if (allowed) {
                Box(Modifier.aspectRatio(3f / 4f)) {
                    AndroidView(factory = { previewView }, modifier = Modifier.fillMaxSize())
                    Canvas(Modifier.fillMaxSize()) {
                        outline?.let { c ->
                            val points = List(4) { Offset(c[it * 2] * size.width, c[it * 2 + 1] * size.height) }
                            for (i in 0..3) drawLine(Color(0xFF2BD4A8), points[i], points[(i + 1) % 4], 6f)
                        }
                    }
                }
            } else {
                Button({ permission.launch(Manifest.permission.CAMERA) }) { Text("Allow camera") }
            }
            if (busy) CircularProgressIndicator()
        }
        Row(
            Modifier.fillMaxWidth().padding(16.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TextButton(
                { gallery.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                enabled = !busy,
            ) { Text("Gallery", color = Color.White) }
            Box(
                Modifier.size(76.dp).clip(CircleShape).border(4.dp, Color.White, CircleShape).padding(7.dp)
                    .clip(CircleShape).background(if (allowed && !busy) Color.White else Color.Gray)
                    .clickable(enabled = allowed && !busy) { take() }
            )
            TextButton(onReview, enabled = count > 0 && !busy) {
                Text(if (count > 0) "Review ($count)" else "Review", color = if (count > 0 && !busy) Color.White else Color.Gray)
            }
        }
    }
}
