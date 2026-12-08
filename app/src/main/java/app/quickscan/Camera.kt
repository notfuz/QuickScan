package app.quickscan

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.media.MediaActionSound
import android.net.Uri
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.common.InputImage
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

/** Copies a picked image or PDF into the cache and turns it into page drafts. */
private fun importUri(activity: ComponentActivity, uri: Uri): List<Draft> {
    val type = activity.contentResolver.getType(uri).orEmpty()
    val file = newPhoto(activity)
    activity.contentResolver.openInputStream(uri)?.use { source -> file.outputStream().use { source.copyTo(it) } }
        ?: error("Cannot read file")
    if (type == "application/pdf") {
        try {
            return (0 until pageCount(file)).map { i ->
                val page = newPhoto(activity)
                val bitmap = renderPage(file, i, 1654)
                page.outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, 92, it) }
                bitmap.recycle()
                Draft(page, fullPage, Filter.ORIGINAL)
            }
        } finally {
            file.delete()
        }
    }
    return listOf(draftFor(file))
}

/** Camera, then review. The last mode and camera settings are remembered. */
@Composable
fun ScanFlow(
    activity: ComponentActivity,
    onCancel: () -> Unit,
    onDone: (List<Draft>, Post) -> Unit,
    modes: List<Mode> = Mode.entries,
    persist: Boolean = true,
    start: String? = null,
    onPair: ((String) -> Unit)? = null,
) {
    val prefs = remember { activity.getSharedPreferences("camera", Context.MODE_PRIVATE) }
    val scope = rememberCoroutineScope()
    var drafts by remember { mutableStateOf(emptyList<Draft>()) }
    var idPending by remember { mutableStateOf(emptyList<Draft>()) }
    var reviewing by remember { mutableStateOf(false) }
    var confirmExit by remember { mutableStateOf(false) }
    var mode by remember { mutableStateOf(modes.firstOrNull { it.name == prefs.getString("mode", null) } ?: modes.first()) }
    var pillBatch by remember { mutableStateOf(prefs.getBoolean("pill", false)) }
    var cam by remember { mutableStateOf(loadCam(prefs)) }
    remember { OpenCVLoader.initLocal() }
    val batch = mode.fixedBatch ?: pillBatch

    fun exit() { if (drafts.isEmpty() && idPending.isEmpty()) onCancel() else confirmExit = true }
    BackHandler { if (reviewing) reviewing = false else exit() }

    if (reviewing && drafts.isNotEmpty()) {
        Review(drafts, onChange = { drafts = it }, onAdd = { reviewing = false }, onSave = { onDone(drafts, mode.post) })
    } else {
        CameraScreen(
            activity = activity,
            modes = modes,
            mode = mode,
            onMode = {
                idPending.forEach { p -> p.file.delete() }
                idPending = emptyList()
                mode = it
                if (persist) prefs.edit().putString("mode", it.name).apply()
            },
            pillBatch = batch,
            onPill = { pillBatch = it; if (persist) prefs.edit().putBoolean("pill", it).apply() },
            cam = cam,
            onCam = { cam = it; if (persist) saveCam(prefs, it) },
            count = drafts.size,
            hint = if (mode == Mode.ID) (if (idPending.isEmpty()) "Front of the card" else "Now the back") else null,
            start = start,
            onPair = onPair,
            onPages = { added0 ->
                val added = if (mode.timestamp) added0.map { it.copy(timestamp = true) } else added0
                if (mode == Mode.ID) {
                    val all = idPending + added
                    if (all.size >= 2) {
                        idPending = emptyList()
                        all.drop(2).forEach { it.file.delete() }
                        scope.launch {
                            try {
                                val sheet = withContext(Dispatchers.IO) { composeId(activity, all[0], all[1]) }
                                drafts = drafts + sheet
                                reviewing = true
                            } catch (e: Exception) {
                                Toast.makeText(activity, "ID page failed: ${e.message}", Toast.LENGTH_LONG).show()
                            }
                        }
                    } else {
                        idPending = all
                    }
                } else {
                    drafts = drafts + added
                    if (!batch || added.size > 1) reviewing = true
                }
            },
            onReview = { reviewing = true },
            onClose = { exit() },
        )
    }

    if (confirmExit) {
        AlertDialog(
            onDismissRequest = { confirmExit = false },
            title = { Text("Discard these pages?") },
            confirmButton = {
                TextButton({
                    drafts.forEach { it.file.delete() }
                    idPending.forEach { it.file.delete() }
                    onCancel()
                }) { Text("Discard") }
            },
            dismissButton = { TextButton({ confirmExit = false }) { Text("Keep") } },
        )
    }
}

@Composable
private fun Pill(text: String, on: Boolean, glyph: Glyph? = null, onClick: () -> Unit) {
    Row(
        Modifier.clip(RoundedCornerShape(50)).background(if (on) LocalQs.current.accent else Color(0x33FFFFFF))
            .clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (glyph != null) {
            GlyphIcon(glyph, size = 16.dp, tint = Color.White)
            Spacer(Modifier.width(4.dp))
        }
        Text(text, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun SpiritLevel(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    var tilt by remember { mutableStateOf(Offset.Zero) }
    DisposableEffect(Unit) {
        val manager = context.getSystemService(SensorManager::class.java)
        val sensor = manager?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        val listener = object : SensorEventListener {
            override fun onSensorChanged(event: SensorEvent) { tilt = Offset(event.values[0], -event.values[1]) }
            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}
        }
        if (manager != null && sensor != null) manager.registerListener(listener, sensor, SensorManager.SENSOR_DELAY_UI)
        onDispose { manager?.unregisterListener(listener) }
    }
    val level = tilt.getDistance() < 0.7f
    Canvas(modifier.size(84.dp)) {
        val r = size.minDimension / 2
        drawCircle(Color.White.copy(alpha = 0.7f), r, center, style = Stroke(3f))
        drawCircle(Color.White.copy(alpha = 0.4f), r / 4, center, style = Stroke(2f))
        var d = tilt * (r / 5f)
        if (d.getDistance() > r * 0.8f) d = d * (r * 0.8f / d.getDistance())
        drawCircle(if (level) Color(0xFF2BD4A8) else Color(0xFFFFB020), r / 5, center + d)
    }
}

@Composable
private fun CameraScreen(
    activity: ComponentActivity,
    modes: List<Mode>,
    mode: Mode,
    onMode: (Mode) -> Unit,
    pillBatch: Boolean,
    onPill: (Boolean) -> Unit,
    cam: CamPrefs,
    onCam: (CamPrefs) -> Unit,
    count: Int,
    hint: String?,
    start: String?,
    onPair: ((String) -> Unit)?,
    onPages: (List<Draft>) -> Unit,
    onReview: () -> Unit,
    onClose: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    var allowed by remember {
        mutableStateOf(ContextCompat.checkSelfPermission(activity, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED)
    }
    var busy by remember { mutableStateOf(false) }
    var outline by remember { mutableStateOf<List<Float>?>(null) }
    var code by remember { mutableStateOf<String?>(null) }
    var camera by remember { mutableStateOf<androidx.camera.core.Camera?>(null) }
    var torchMenu by remember { mutableStateOf(false) }
    var qualityMenu by remember { mutableStateOf(false) }
    var settingsMenu by remember { mutableStateOf(false) }
    val capture = remember(cam.quality) {
        ImageCapture.Builder().setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY).apply {
            val size = cam.quality.size
            setResolutionSelector(
                ResolutionSelector.Builder().setResolutionStrategy(
                    if (size == null) ResolutionStrategy.HIGHEST_AVAILABLE_STRATEGY
                    else ResolutionStrategy(size, ResolutionStrategy.FALLBACK_RULE_CLOSEST_LOWER_THEN_HIGHER)
                ).build()
            )
        }.build()
    }
    val previewView = remember { PreviewView(activity).apply { scaleType = PreviewView.ScaleType.FIT_CENTER } }
    val worker = remember { Executors.newSingleThreadExecutor() }
    val barcodes = remember { BarcodeScanning.getClient() }
    val sound = remember { MediaActionSound() }
    val clipboard = LocalClipboardManager.current

    fun fail(message: String?) = Toast.makeText(activity, "Camera: $message", Toast.LENGTH_LONG).show()

    val autoNow by rememberUpdatedState(cam.auto && mode != Mode.CODE)
    val modeNow by rememberUpdatedState(mode)
    val codeNow by rememberUpdatedState(code)
    val soundNow by rememberUpdatedState(cam.sound)
    val pairNow by rememberUpdatedState(onPair)

    fun take() {
        if (busy) return
        busy = true
        if (soundNow) sound.play(MediaActionSound.SHUTTER_CLICK)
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
    val takeNow by rememberUpdatedState(::take)

    fun importAll(uris: List<Uri>) {
        if (uris.isEmpty()) return
        busy = true
        scope.launch {
            try {
                onPages(withContext(Dispatchers.IO) { uris.flatMap { importUri(activity, it) } })
            } catch (e: Exception) {
                fail(e.message)
            } finally {
                busy = false
            }
        }
    }

    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { allowed = it }
    val images = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia()) { importAll(it) }
    val files = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { importAll(it) }
    fun pickImages() = images.launch(androidx.activity.result.PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
    fun pickFiles() = files.launch(arrayOf("application/pdf", "image/*"))

    LaunchedEffect(Unit) {
        if (!allowed) permission.launch(Manifest.permission.CAMERA)
        when (start) {
            "images" -> pickImages()
            "files" -> pickFiles()
        }
    }
    LaunchedEffect(cam.torch, capture, camera) {
        capture.flashMode = when (cam.torch) {
            Torch.ON -> ImageCapture.FLASH_MODE_ON
            Torch.AUTO -> ImageCapture.FLASH_MODE_AUTO
            else -> ImageCapture.FLASH_MODE_OFF
        }
        camera?.cameraControl?.enableTorch(cam.torch == Torch.STAY)
    }

    DisposableEffect(allowed, capture) {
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
                    var handled = false
                    var missed = 0
                    analysis.setAnalyzer(worker) { image: ImageProxy ->
                        if (modeNow == Mode.CODE) {
                            if (codeNow != null) {
                                image.close()
                                return@setAnalyzer
                            }
                            val value = try {
                                image.use {
                                    val bitmap = rotate(it.toBitmap(), it.imageInfo.rotationDegrees / 90)
                                    Tasks.await(barcodes.process(InputImage.fromBitmap(bitmap, 0))).firstOrNull()?.rawValue
                                }
                            } catch (e: Exception) {
                                null
                            }
                            ContextCompat.getMainExecutor(activity).execute {
                                outline = null
                                if (!disposed && value != null && codeNow == null) {
                                    val pair = pairNow
                                    if (pair != null && value.startsWith("quickscan://pair")) {
                                        if (!handled) { handled = true; pair(value) }
                                    } else {
                                        code = value
                                    }
                                }
                            }
                            return@setAnalyzer
                        }
                        val found = image.use {
                            detectCorners(rotate(it.toBitmap(), it.imageInfo.rotationDegrees / 90))
                        }
                        val previous = last
                        val still = found != null && previous != null &&
                            found.indices.all { abs(found[it] - previous[it]) < 0.025f }
                        steady = if (still) steady + 1 else 0
                        if (!still) armed = true
                        last = found
                        val shoot = armed && steady >= 8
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
    DisposableEffect(Unit) {
        onDispose {
            worker.shutdown()
            barcodes.close()
            sound.release()
        }
    }

    Column(
        Modifier.fillMaxSize().background(Color.Black).systemBarsPadding(),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClose) { Icon(Icons.Default.Close, "Close", tint = Color.White) }
            Spacer(Modifier.weight(1f))
            Box {
                Pill(cam.torch.label, cam.torch != Torch.OFF, Glyph.BOLT) { torchMenu = true }
                DropdownMenu(torchMenu, { torchMenu = false }) {
                    Torch.entries.forEach { t ->
                        DropdownMenuItem({ Text(t.label, fontWeight = if (t == cam.torch) FontWeight.Bold else null) }, { torchMenu = false; onCam(cam.copy(torch = t)) })
                    }
                }
            }
            Spacer(Modifier.width(8.dp))
            Box {
                Pill(cam.quality.label, false) { qualityMenu = true }
                DropdownMenu(qualityMenu, { qualityMenu = false }) {
                    Quality.entries.forEach { q ->
                        DropdownMenuItem({ Text(q.label, fontWeight = if (q == cam.quality) FontWeight.Bold else null) }, { qualityMenu = false; onCam(cam.copy(quality = q)) })
                    }
                }
            }
            Box {
                IconButton({ settingsMenu = true }) { Icon(Icons.Default.MoreVert, "Settings", tint = Color.White) }
                DropdownMenu(settingsMenu, { settingsMenu = false }) {
                    @Composable
                    fun option(label: String, on: Boolean, change: (Boolean) -> Unit) {
                        DropdownMenuItem({
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(label, Modifier.weight(1f))
                                Switch(on, null)
                            }
                        }, { change(!on) })
                    }
                    option("Auto capture", cam.auto) { onCam(cam.copy(auto = it)) }
                    option("Grid", cam.grid) { onCam(cam.copy(grid = it)) }
                    option("Sound", cam.sound) { onCam(cam.copy(sound = it)) }
                    option("Spirit level", cam.spirit) { onCam(cam.copy(spirit = it)) }
                }
            }
        }
        Box(Modifier.weight(1f).fillMaxWidth(), Alignment.Center) {
            if (allowed) {
                Box(Modifier.aspectRatio(3f / 4f)) {
                    AndroidView(factory = { previewView }, modifier = Modifier.fillMaxSize())
                    Canvas(Modifier.fillMaxSize()) {
                        if (cam.grid) {
                            for (n in 1..2) {
                                drawLine(Color.White.copy(alpha = 0.5f), Offset(size.width * n / 3, 0f), Offset(size.width * n / 3, size.height), 2f)
                                drawLine(Color.White.copy(alpha = 0.5f), Offset(0f, size.height * n / 3), Offset(size.width, size.height * n / 3), 2f)
                            }
                        }
                        if (mode != Mode.CODE) outline?.let { c ->
                            val points = List(4) { Offset(c[it * 2] * size.width, c[it * 2 + 1] * size.height) }
                            for (i in 0..3) drawLine(Color(0xFF2BD4A8), points[i], points[(i + 1) % 4], 6f)
                        }
                    }
                    if (cam.spirit) SpiritLevel(Modifier.align(Alignment.TopCenter).padding(top = 12.dp))
                    val text = hint ?: if (mode == Mode.CODE) "Point at a QR code or barcode" else null
                    if (text != null) {
                        Text(
                            text, color = Color.White, fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.align(Alignment.BottomCenter).padding(12.dp)
                                .clip(RoundedCornerShape(50)).background(Color(0x99000000)).padding(horizontal = 16.dp, vertical = 8.dp),
                        )
                    }
                }
            } else {
                Button({ permission.launch(Manifest.permission.CAMERA) }) { Text("Allow camera") }
            }
            if (busy) CircularProgressIndicator()
        }
        if (mode.pill) {
            Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Pill("Single", !pillBatch) { onPill(false) }
                Pill("Batch", pillBatch) { onPill(true) }
            }
        }
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            modes.forEach { m ->
                Box(
                    Modifier.clip(RoundedCornerShape(50)).then(if (m == mode) Modifier.background(Color(0x33FFFFFF)) else Modifier)
                        .clickable { onMode(m) }.padding(horizontal = 14.dp, vertical = 8.dp)
                ) {
                    Text(m.label, color = if (m == mode) Color.White else Color(0xAAFFFFFF), fontWeight = if (m == mode) FontWeight.Bold else FontWeight.Normal)
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f), Alignment.CenterStart) {
                TextButton(onReview, enabled = count > 0 && !busy) {
                    Text(if (count > 0) "Review ($count)" else "Review", color = if (count > 0 && !busy) Color.White else Color.Gray)
                }
            }
            if (mode == Mode.CODE) {
                Spacer(Modifier.size(76.dp))
            } else {
                Box(
                    Modifier.size(76.dp).clip(CircleShape).border(4.dp, Color.White, CircleShape).padding(7.dp)
                        .clip(CircleShape).background(if (allowed && !busy) Color.White else Color.Gray)
                        .clickable(enabled = allowed && !busy) { take() }
                )
            }
            Row(Modifier.weight(1f), Arrangement.End) {
                TextButton({ pickImages() }, enabled = !busy) { Text("Import\nImages", color = Color.White, fontSize = 12.sp, textAlign = TextAlign.Center) }
                TextButton({ pickFiles() }, enabled = !busy) { Text("Import\nFiles", color = Color.White, fontSize = 12.sp, textAlign = TextAlign.Center) }
            }
        }
    }

    code?.let { value ->
        AlertDialog(
            onDismissRequest = { code = null },
            title = { Text("Code found") },
            text = { Text(value) },
            confirmButton = {
                Row {
                    TextButton({ clipboard.setText(AnnotatedString(value)) }) { Text("Copy") }
                    if (value.startsWith("http://") || value.startsWith("https://")) {
                        TextButton({
                            try {
                                activity.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(value)))
                            } catch (e: Exception) {
                                fail("No app can open this link")
                            }
                        }) { Text("Open") }
                    }
                    TextButton({ code = null }) { Text("Close") }
                }
            },
        )
    }
}
