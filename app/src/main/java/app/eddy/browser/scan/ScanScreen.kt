package app.eddy.browser.scan

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material3.Button
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.google.zxing.BinaryBitmap
import com.google.zxing.MultiFormatReader
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.common.HybridBinarizer
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import app.eddy.browser.R
import app.eddy.browser.ui.animation.effectSpring
import app.eddy.browser.util.str

/**
 * Live camera preview with QR decoding. The first entry asks for the camera permission; a denial shows a
 * short explanation instead of a black screen. Decoding runs on a single background thread and stops at the
 * first hit so the same code cannot fire twice while the screen is closing.
 */
@Composable
fun ScanScreen(onResult: (String) -> Unit, onClose: () -> Unit) {
    val context = LocalContext.current
    var granted by remember {
        mutableStateOf(ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED)
    }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted = it }
    // Picking a still image needs no camera permission, so the entry stays available in both states.
    val pickImage = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) {
            runCatching { decodeImage(context, uri) }.getOrNull()?.let(onResult)
        }
    }

    LaunchedEffect(Unit) { if (!granted) ask.launch(Manifest.permission.CAMERA) }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        if (granted) CameraPreview(onResult = onResult)
        else Column(
            Modifier.fillMaxSize().padding(32.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                str(R.string.scan_needs_camera),
                style = MaterialTheme.typography.bodyLarge,
                textAlign = TextAlign.Center,
            )
            Button(onClick = { ask.launch(Manifest.permission.CAMERA) }, Modifier.fillMaxWidth()) {
                Text(str(R.string.grant_camera_access))
            }
            Button(onClick = onClose, Modifier.fillMaxWidth()) { Text(str(R.string.cancel)) }
        }
        FilledIconButton(
            onClick = { pickImage.launch("image/*") },
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .navigationBarsPadding()
                .padding(24.dp)
                .size(56.dp),
            shape = CircleShape,
        ) {
            Icon(
                Icons.Rounded.PhotoLibrary,
                contentDescription = str(R.string.choose_image),
                modifier = Modifier.size(26.dp),
            )
        }
    }
}

/** Decodes a QR code from a still image the user picked from the gallery. */
private fun decodeImage(context: Context, uri: Uri): String? {
    val bitmap = context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it) } ?: return null
    val width = bitmap.width
    val height = bitmap.height
    val pixels = IntArray(width * height)
    bitmap.getPixels(pixels, 0, width, 0, 0, width, height)
    bitmap.recycle()
    if (width <= 0 || height <= 0) return null
    val source = RGBLuminanceSource(width, height, pixels)
    val reader = MultiFormatReader()
    return runCatching {
        reader.decodeWithState(BinaryBitmap(HybridBinarizer(source))).text?.trim()?.ifEmpty { null }
    }.getOrNull().also { runCatching { reader.reset() } }
}

@Composable
private fun CameraPreview(onResult: (String) -> Unit) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val executor = remember { Executors.newSingleThreadExecutor() }
    val done = remember { AtomicBoolean(false) }
    val reader = remember { MultiFormatReader() }
    // The analyzer outlives recomposition, so it must not capture a stale callback.
    val latestResult by rememberUpdatedState(onResult)
    // Set once the provider resolves, so onDispose can unbind without blocking on the future.
    var providerRef by remember { mutableStateOf<ProcessCameraProvider?>(null) }
    val view = remember {
        PreviewView(context).apply { scaleType = PreviewView.ScaleType.FILL_CENTER }
    }
    // CameraX binds asynchronously, so the first frames arrive after this composes. Fade the preview in
    // once it is bound instead of the dark surface snapping to a bright scene mid-animation.
    var ready by remember { mutableStateOf(false) }
    val contentAlpha by animateFloatAsState(if (ready) 1f else 0f, effectSpring(), label = "cam-fade")

    DisposableEffect(Unit) {
        val future = ProcessCameraProvider.getInstance(context)
        val main = ContextCompat.getMainExecutor(context)
        future.addListener({
            val provider = runCatching { future.get() }.getOrNull() ?: return@addListener
            val preview = Preview.Builder().build().also { it.surfaceProvider = view.surfaceProvider }
            val analysis = ImageAnalysis.Builder()
                .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                .build()
            analysis.setAnalyzer(executor) { image ->
                try {
                    if (!done.get()) {
                        val text = synchronized(reader) { decode(image, reader) }
                        if (text != null && done.compareAndSet(false, true)) {
                            main.execute { latestResult(text) }
                        }
                    }
                } finally {
                    image.close()
                }
            }
            runCatching {
                provider.unbindAll()
                provider.bindToLifecycle(lifecycleOwner, CameraSelector.DEFAULT_BACK_CAMERA, preview, analysis)
            }
            providerRef = provider
            ready = true
        }, main)

        onDispose {
            done.set(true)
            // Unbind only what we bound; the provider instance is already resolved by now in practice.
            runCatching { providerRef?.unbindAll() }
            executor.shutdown()
        }
    }

    AndroidView(factory = { view }, modifier = Modifier.fillMaxSize().graphicsLayer { alpha = contentAlpha })
}

/** Rotates the YUV luma plane upright, then hands it to ZXing as a plain luminance bitmap. */
private fun decode(image: ImageProxy, reader: MultiFormatReader): String? = runCatching {
    val plane = image.planes[0]
    val buffer = plane.buffer
    val width = image.width
    val height = image.height
    val rowStride = plane.rowStride
    val pixelStride = plane.pixelStride

    val src = ByteArray(buffer.remaining())
    buffer.get(src)

    val luma = if (pixelStride == 1) {
        // Already one byte per pixel; just trim the row padding when the stride is wider than the image.
        if (rowStride == width) src
        else ByteArray(width * height).also { out ->
            for (row in 0 until height) {
                System.arraycopy(src, row * rowStride, out, row * width, width)
            }
        }
    } else {
        // Packed formats: sample the luma byte of each pixel.
        ByteArray(width * height).also { out ->
            for (row in 0 until height) {
                val base = row * rowStride
                for (col in 0 until width) out[row * width + col] = src[base + col * pixelStride]
            }
        }
    }

    // Camera sensors are landscape while the phone is portrait, so the frame needs a quarter turn.
    val rotated = rotate(luma, width, height, image.imageInfo.rotationDegrees)
    val source = PlanarYUVLuminanceSource(rotated.data, rotated.width, rotated.height, 0, 0, rotated.width, rotated.height, false)
    reader.decodeWithState(BinaryBitmap(HybridBinarizer(source)))?.text?.trim()?.ifEmpty { null }
}.getOrNull().also {
    // Must run even when decoding threw NotFoundException, or the reader keeps the last frame's state.
    runCatching { reader.reset() }
}

private class Frame(val data: ByteArray, val width: Int, val height: Int)

/** Rotates a single-channel image by 0/90/180/270 degrees, returning the new buffer and dimensions. */
private fun rotate(src: ByteArray, width: Int, height: Int, degrees: Int): Frame = when (degrees % 360) {
    90 -> Frame(ByteArray(src.size).also { out ->
        for (y in 0 until height) for (x in 0 until width) {
            out[x * height + (height - 1 - y)] = src[y * width + x]
        }
    }, height, width)
    180 -> Frame(ByteArray(src.size).also { out ->
        for (i in src.indices) out[src.size - 1 - i] = src[i]
    }, width, height)
    270 -> Frame(ByteArray(src.size).also { out ->
        for (y in 0 until height) for (x in 0 until width) {
            out[(width - 1 - x) * height + y] = src[y * width + x]
        }
    }, height, width)
    else -> Frame(src, width, height)
}
