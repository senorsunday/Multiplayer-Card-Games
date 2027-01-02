@file:OptIn(ExperimentalLayoutApi::class)

package com.cardgames.app.ui

import com.cardgames.app.ui.theme.keyboardFocusRing
import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.ImageFormat
import android.graphics.SurfaceTexture
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.media.ImageReader
import android.os.Handler
import android.os.HandlerThread
import android.view.Surface
import android.view.TextureView
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.core.content.ContextCompat
import com.cardgames.core.catalog.GameplayLocalization
import com.cardgames.core.model.QrCodeDecoder
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Zero-dependency in-app QR Code scanner built on Android Camera2 + [ImageReader] + pure-Kotlin
 * [QrCodeDecoder] (Issue #53). Supports `mcg://join?...` room invites and `MCG1:...` house-rule codes,
 * with graceful camera-permission denial and instant paste fallback.
 */
@Composable
fun QrScannerDialog(
    title: String,
    subtitle: String,
    localeTag: String = "en",
    onCodeScanned: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    var hasCameraPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
        )
    }
    var permissionDenied by remember { mutableStateOf(false) }
    var manualFallback by remember { mutableStateOf("") }
    var cameraError by remember { mutableStateOf<String?>(null) }
    val delivered = remember { AtomicBoolean(false) }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasCameraPermission = granted
        permissionDenied = !granted
    }

    LaunchedEffect(Unit) {
        if (!hasCameraPermission) {
            permissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 8.dp,
            modifier = Modifier.fillMaxWidth().keyboardFocusRing()
        ) {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()).padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(
                            imageVector = AppIcons.QrCode2,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Text(
                            text = title,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Filled.Close, contentDescription = GameplayLocalization.ui("close", localeTag))
                    }
                }

                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                if (hasCameraPermission && cameraError == null) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(240.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .background(Color.Black),
                        contentAlignment = Alignment.Center
                    ) {
                        Camera2QrPreview(
                            onDecoded = { payload ->
                                if (delivered.compareAndSet(false, true)) {
                                    onCodeScanned(payload)
                                }
                            },
                            onCameraError = { err -> cameraError = err }
                        )
                        // Viewfinder framing overlay
                        Canvas(modifier = Modifier.fillMaxSize()) {
                            val boxSize = minOf(size.width, size.height) * 0.68f
                            val left = (size.width - boxSize) / 2f
                            val top = (size.height - boxSize) / 2f
                            drawRect(
                                color = Color(0xFF4ADE80),
                                topLeft = Offset(left, top),
                                size = Size(boxSize, boxSize),
                                style = Stroke(width = 3.dp.toPx())
                            )
                        }
                    }
                } else {
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = cameraError?.let { GameplayLocalization.status(it, localeTag) }
                                    ?: if (permissionDenied) {
                                        GameplayLocalization.ui("qrCameraPermissionDenied", localeTag)
                                    } else {
                                        GameplayLocalization.ui("qrCameraPrompt", localeTag)
                                    },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            if (!hasCameraPermission) {
                                OutlinedButton(
                                    onClick = { permissionLauncher.launch(Manifest.permission.CAMERA) },
                                    shape = RoundedCornerShape(12.dp)
                                ) {
                                    Text(GameplayLocalization.ui("qrGrantCamera", localeTag))
                                }
                            }
                        }
                    }
                }

                HorizontalDivider()

                Text(
                    text = GameplayLocalization.ui("qrPasteFallbackLabel", localeTag),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = manualFallback,
                    onValueChange = { manualFallback = it },
                    singleLine = true,
                    placeholder = { Text("mcg://join?room=... / MCG1:...") },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp)
                )
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                ) {
                    TextButton(onClick = onDismiss) {
                        Text(GameplayLocalization.ui("cancel", localeTag))
                    }
                    Spacer(Modifier.width(8.dp))
                    Button(
                        enabled = manualFallback.trim().isNotEmpty(),
                        onClick = {
                            val clean = manualFallback.trim()
                            if (clean.isNotEmpty() && delivered.compareAndSet(false, true)) {
                                onCodeScanned(clean)
                            }
                        },
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text(GameplayLocalization.ui("qrUseCode", localeTag))
                    }
                }
            }
        }
    }
}

@SuppressLint("MissingPermission")
@Composable
private fun Camera2QrPreview(
    onDecoded: (String) -> Unit,
    onCameraError: (String) -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    val currentOnDecoded by rememberUpdatedState(onDecoded)
    val currentOnError by rememberUpdatedState(onCameraError)

    val holder = remember { Camera2Holder() }
    var activeTextureView by remember { mutableStateOf<TextureView?>(null) }

    DisposableEffect(lifecycleOwner) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            when (event) {
                androidx.lifecycle.Lifecycle.Event.ON_PAUSE,
                androidx.lifecycle.Lifecycle.Event.ON_STOP -> holder.close()
                androidx.lifecycle.Lifecycle.Event.ON_RESUME -> {
                    val tv = activeTextureView
                    val st = tv?.surfaceTexture
                    if (tv != null && tv.isAvailable && st != null && !holder.isActive()) {
                        holder.start(
                            context = context,
                            surfaceTexture = st,
                            onDecoded = { payload, gen -> tv.post { if (holder.isCurrent(gen)) currentOnDecoded(payload) } },
                            onError = { msg, gen -> tv.post { if (holder.isLatest(gen)) currentOnError(msg) } }
                        )
                    }
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            holder.close()
        }
    }

    AndroidView(
        modifier = Modifier.fillMaxSize(),
        factory = { ctx ->
            TextureView(ctx).apply {
                activeTextureView = this
                surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                    override fun onSurfaceTextureAvailable(surface: SurfaceTexture, width: Int, height: Int) {
                        holder.start(
                            context = context,
                            surfaceTexture = surface,
                            onDecoded = { payload, gen -> post { if (holder.isCurrent(gen)) currentOnDecoded(payload) } },
                            onError = { msg, gen -> post { if (holder.isLatest(gen)) currentOnError(msg) } }
                        )
                    }

                    override fun onSurfaceTextureSizeChanged(surface: SurfaceTexture, width: Int, height: Int) = Unit
                    override fun onSurfaceTextureDestroyed(surface: SurfaceTexture): Boolean {
                        holder.close()
                        return true
                    }

                    override fun onSurfaceTextureUpdated(surface: SurfaceTexture) = Unit
                }
            }
        }
    )
}

private class Camera2Holder {
    private val lock = Any()
    private val sessionGen = java.util.concurrent.atomic.AtomicInteger(0)
    @Volatile private var active: Boolean = false
    private var thread: HandlerThread? = null
    private var handler: Handler? = null
    private var cameraDevice: CameraDevice? = null
    private var captureSession: CameraCaptureSession? = null
    private var imageReader: ImageReader? = null
    private var lastScanMs: Long = 0L

    fun isActive(): Boolean = active

    /** True while the scan session [gen] is still the live one (not paused, closed or restarted). */
    fun isCurrent(gen: Int): Boolean = active && sessionGen.get() == gen

    /** Whether [gen] is still the latest session (an ended one included), for its own error report. */
    fun isLatest(gen: Int): Boolean = sessionGen.get() == gen

    @SuppressLint("MissingPermission")
    fun start(
        context: Context,
        surfaceTexture: SurfaceTexture,
        onDecoded: (payload: String, gen: Int) -> Unit,
        /** Carries the session it came from, so the UI can drop an error from a session already replaced. */
        onError: (message: String, gen: Int) -> Unit
    ) {
        close()
        val myGen: Int
        synchronized(lock) {
            myGen = sessionGen.incrementAndGet()
            active = true
        }
        runCatching {
            val manager = context.getSystemService(Context.CAMERA_SERVICE) as? CameraManager
            val cameraId = manager?.cameraIdList?.firstOrNull { id ->
                val chars = manager.getCameraCharacteristics(id)
                chars.get(CameraCharacteristics.LENS_FACING) == CameraCharacteristics.LENS_FACING_BACK
            } ?: manager?.cameraIdList?.firstOrNull()
            if (manager == null || cameraId == null) {
                synchronized(lock) { if (sessionGen.get() == myGen) active = false }
                onError("No camera available on this device.", myGen)
                return
            }

            val bgThread = HandlerThread("MCG-QrCamera").apply { start() }
            val bgHandler = Handler(bgThread.looper)
            val reader = ImageReader.newInstance(640, 480, ImageFormat.YUV_420_888, 2)
            reader.setOnImageAvailableListener({ r ->
                // The reader can be closed on the main thread while a frame is in flight: drop that frame.
                val image = runCatching { r.acquireLatestImage() }.getOrNull() ?: return@setOnImageAvailableListener
                try {
                    if (sessionGen.get() != myGen) return@setOnImageAvailableListener
                    val now = System.currentTimeMillis()
                    if (now - lastScanMs < 180L) return@setOnImageAvailableListener
                    lastScanMs = now
                    val yPlane = image.planes[0]
                    val w = image.width
                    val h = image.height
                    val rowStride = yPlane.rowStride
                    val buf = yPlane.buffer
                    val luma = ByteArray(w * h)
                    if (rowStride == w) {
                        buf.get(luma)
                    } else {
                        val row = ByteArray(rowStride)
                        for (y in 0 until h) {
                            val remaining = buf.remaining()
                            val toRead = minOf(rowStride, remaining)
                            buf.get(row, 0, toRead)
                            System.arraycopy(row, 0, luma, y * w, minOf(w, toRead))
                        }
                    }
                    val decoded = QrCodeDecoder.decodeGrayscale(luma, w, h)
                    // Re-check after decoding: the scanner may have paused or closed meanwhile.
                    if (!decoded.isNullOrBlank() && sessionGen.get() == myGen) {
                        onDecoded(decoded, myGen)
                    }
                } catch (_: IllegalStateException) {
                    // The reader closed while this frame was being read. Drop the frame.
                } finally {
                    runCatching { image.close() }
                }
            }, bgHandler)

            val published = synchronized(lock) {
                if (sessionGen.get() != myGen) {
                    false
                } else {
                    thread = bgThread
                    handler = bgHandler
                    imageReader = reader
                    true
                }
            }
            if (!published) {
                runCatching { reader.close() }
                runCatching { bgThread.quitSafely() }
                return
            }

            manager.openCamera(cameraId, object : CameraDevice.StateCallback() {
                override fun onOpened(device: CameraDevice) {
                    val accepted = synchronized(lock) {
                        if (sessionGen.get() != myGen) {
                            false
                        } else {
                            cameraDevice = device
                            true
                        }
                    }
                    if (!accepted) {
                        // Dialog was closed or app backgrounded while camera was opening; release immediately.
                        runCatching { device.close() }
                        return
                    }
                    runCatching {
                        surfaceTexture.setDefaultBufferSize(640, 480)
                        val previewSurface = Surface(surfaceTexture)
                        val readerSurface = reader.surface
                        val reqBuilder = device.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW).apply {
                            addTarget(previewSurface)
                            addTarget(readerSurface)
                        }
                        @Suppress("DEPRECATION")
                        device.createCaptureSession(
                            listOf(previewSurface, readerSurface),
                            object : CameraCaptureSession.StateCallback() {
                                override fun onConfigured(session: CameraCaptureSession) {
                                    val sessionAccepted = synchronized(lock) {
                                        if (sessionGen.get() != myGen) {
                                            false
                                        } else {
                                            captureSession = session
                                            true
                                        }
                                    }
                                    if (!sessionAccepted) {
                                        runCatching { session.close() }
                                        runCatching { device.close() }
                                        return
                                    }
                                    runCatching {
                                        session.setRepeatingRequest(reqBuilder.build(), null, bgHandler)
                                    }.onFailure { err ->
                                        // Without a repeating request the preview never delivers frames: report it
                                        // so the dialog shows its camera-error fallback (manual entry stays available).
                                        val report = synchronized(lock) {
                                            if (sessionGen.get() == myGen) {
                                                active = false
                                                true
                                            } else {
                                                false
                                            }
                                        }
                                        if (report) {
                                            onError(err.message?.let { "Unable to start the camera: $it" } ?: "Unable to start the camera.", myGen)
                                        }
                                    }
                                }

                                override fun onConfigureFailed(session: CameraCaptureSession) {
                                    if (sessionGen.get() == myGen) {
                                        onError("Unable to configure camera preview.", myGen)
                                    }
                                }
                            },
                            bgHandler
                        )
                    }.onFailure { err ->
                        if (sessionGen.get() == myGen) {
                            onError(err.message ?: "Camera preview failed.", myGen)
                        }
                    }
                }

                override fun onDisconnected(device: CameraDevice) {
                    val report = synchronized(lock) {
                        if (cameraDevice === device) cameraDevice = null
                        if (sessionGen.get() == myGen) {
                            active = false
                            true
                        } else {
                            false
                        }
                    }
                    runCatching { device.close() }
                    // Only the current session reports; an old device must not interrupt a newer one.
                    if (report) onError("The camera was disconnected. Close and reopen the scanner, or type the code instead.", myGen)
                }

                override fun onError(device: CameraDevice, error: Int) {
                    val report = synchronized(lock) {
                        if (cameraDevice === device) cameraDevice = null
                        if (sessionGen.get() == myGen) {
                            active = false
                            true
                        } else {
                            false
                        }
                    }
                    runCatching { device.close() }
                    if (report) {
                        onError("Camera error ($error).", myGen)
                    }
                }
            }, bgHandler)
        }.onFailure { err ->
            synchronized(lock) { if (sessionGen.get() == myGen) active = false }
            onError(err.message ?: "Camera unavailable.", myGen)
        }
    }

    fun close() {
        val oldSession: CameraCaptureSession?
        val oldDevice: CameraDevice?
        val oldReader: ImageReader?
        val oldThread: HandlerThread?
        synchronized(lock) {
            sessionGen.incrementAndGet()
            active = false
            oldSession = captureSession
            oldDevice = cameraDevice
            oldReader = imageReader
            oldThread = thread
            captureSession = null
            cameraDevice = null
            imageReader = null
            handler = null
            thread = null
        }
        runCatching { oldSession?.close() }
        runCatching { oldDevice?.close() }
        runCatching { oldReader?.close() }
        runCatching { oldThread?.quitSafely() }
    }
}
