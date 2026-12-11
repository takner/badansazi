package tech.levian.body.ui.photos

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.view.WindowManager
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import java.io.ByteArrayOutputStream
import java.util.WeakHashMap
import kotlin.math.min
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import tech.levian.body.model.PhotoPose

/** Shared 3:4 portrait framing used by CameraX Preview, ViewPort, Ghost overlay, and saved crop. */
const val PHOTO_ASPECT_RATIO = 3f / 4f

private object SecureWindowRegistry {
    private val lock = Any()
    private val counts = WeakHashMap<Activity, Int>()
    private val previouslySecure = WeakHashMap<Activity, Boolean>()

    fun acquire(activity: Activity) = synchronized(lock) {
        val current = counts[activity] ?: 0
        if (current == 0) {
            val window = activity.window
            val hadFlag = (window.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE) != 0
            previouslySecure[activity] = hadFlag
            window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        }
        counts[activity] = current + 1
    }

    fun release(activity: Activity) {
        synchronized(lock) {
            val current = counts[activity] ?: return
            val next = (current - 1).coerceAtLeast(0)
            if (next == 0) {
                counts.remove(activity)
                val hadFlag = previouslySecure.remove(activity) == true
                if (!hadFlag) {
                    activity.window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
                }
            } else {
                counts[activity] = next
            }
        }
    }
}

internal tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

/**
 * Applies WindowManager.LayoutParams.FLAG_SECURE to the host Activity window while any photo screen
 * is mounted (PHO-02). Reference-counted so navigating between photo screens never drops protection.
 */
@Composable
fun SecurePhotoScreenEffect() {
    val context = LocalContext.current
    DisposableEffect(context) {
        val activity = context.findActivity()
        if (activity != null) {
            SecureWindowRegistry.acquire(activity)
        }
        onDispose {
            if (activity != null) {
                SecureWindowRegistry.release(activity)
            }
        }
    }
}

/** Safely decodes JPEG bytes off the main thread. Returns null if bytes are null or corrupt. */
suspend fun decodePhotoBytes(bytes: ByteArray?): ImageBitmap? {
    if (bytes == null || bytes.isEmpty()) return null
    return withContext(Dispatchers.IO) {
        runCatching {
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
        }.getOrNull()
    }
}

internal data class LoadedPhotoState(
    val loading: Boolean,
    val bitmap: ImageBitmap?,
)

@Composable
internal fun rememberLoadedPhoto(
    key: Any?,
    loadBytes: suspend () -> ByteArray?,
): LoadedPhotoState {
    var state by remember(key) { mutableStateOf(LoadedPhotoState(loading = true, bitmap = null)) }
    LaunchedEffect(key) {
        state = LoadedPhotoState(loading = true, bitmap = null)
        val bytes = withContext(Dispatchers.IO) { runCatching { loadBytes() }.getOrNull() }
        val bmp = decodePhotoBytes(bytes)
        state = LoadedPhotoState(loading = false, bitmap = bmp)
    }
    return state
}

/**
 * Normalizes a captured camera JPEG strictly in memory (never writes outside PhotoRepository):
 * 1. Applies sensor [rotationDegrees].
 * 2. Mirrors horizontally when [mirrorHorizontally] is true (front camera), so the saved photo
 *    matches the live preview AND matches the ghost overlay on future photos.
 * 3. Center-crops to [targetAspectRatio] (3:4) to match the CameraX PreviewView crop.
 * 4. Downscales to [maxLongSidePx] and re-encodes as clean JPEG (zero EXIF / location tags).
 */
fun normalizeCapturedPhoto(
    rawJpeg: ByteArray,
    rotationDegrees: Int,
    mirrorHorizontally: Boolean,
    targetAspectRatio: Float = PHOTO_ASPECT_RATIO,
    maxLongSidePx: Int = 1440,
): ByteArray? {
    if (rawJpeg.isEmpty()) return null
    val decoded = BitmapFactory.decodeByteArray(rawJpeg, 0, rawJpeg.size) ?: return null
    try {
        val matrix = Matrix()
        val normalizedRot = ((rotationDegrees % 360) + 360) % 360
        if (normalizedRot != 0) {
            matrix.postRotate(normalizedRot.toFloat())
        }
        val rotated = if (normalizedRot != 0) {
            Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, matrix, true)
        } else {
            decoded
        }

        try {
            // Center-crop to exact targetAspectRatio (width / height)
            val srcW = rotated.width
            val srcH = rotated.height
            val srcRatio = srcW.toFloat() / srcH.toFloat()
            val cropW: Int
            val cropH: Int
            if (srcRatio > targetAspectRatio) {
                cropH = srcH
                cropW = (srcH * targetAspectRatio).roundToInt().coerceIn(1, srcW)
            } else {
                cropW = srcW
                cropH = (srcW / targetAspectRatio).roundToInt().coerceIn(1, srcH)
            }
            val cropX = ((srcW - cropW) / 2).coerceAtLeast(0)
            val cropY = ((srcH - cropH) / 2).coerceAtLeast(0)

            val transform = Matrix()
            val longSide = maxOf(cropW, cropH)
            val scale = if (longSide > maxLongSidePx) maxLongSidePx.toFloat() / longSide.toFloat() else 1f
            val sx = if (mirrorHorizontally) -scale else scale
            transform.setScale(sx, scale)

            val finalBitmap = Bitmap.createBitmap(rotated, cropX, cropY, cropW, cropH, transform, true)
            try {
                val out = ByteArrayOutputStream()
                finalBitmap.compress(Bitmap.CompressFormat.JPEG, 90, out)
                return out.toByteArray()
            } finally {
                if (finalBitmap !== rotated && finalBitmap !== decoded) {
                    finalBitmap.recycle()
                }
            }
        } finally {
            if (rotated !== decoded) {
                rotated.recycle()
            }
        }
    } finally {
        decoded.recycle()
    }
}

/**
 * Fixed framing guide line rendered over the camera preview when taking the first photo of a pose (PHO-01).
 */
@Composable
fun FirstPhotoGuideOverlay(
    pose: PhotoPose,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val dash = PathEffect.dashPathEffect(floatArrayOf(12f, 10f), 0f)
        val lineColor = Color.White.copy(alpha = 0.78f)
        val softColor = Color.White.copy(alpha = 0.45f)
        val stroke = Stroke(width = 3f, pathEffect = dash)
        val solidStroke = Stroke(width = 2.5f)

        // Vertical center axis
        drawLine(
            color = softColor,
            start = Offset(w * 0.5f, h * 0.06f),
            end = Offset(w * 0.5f, h * 0.94f),
            strokeWidth = 2f,
            pathEffect = dash,
        )

        // Head oval guide
        val headW = if (pose == PhotoPose.SIDE) w * 0.16f else w * 0.18f
        val headH = min(w * 0.22f, h * 0.15f)
        drawOval(
            color = lineColor,
            topLeft = Offset((w - headW) / 2f, h * 0.09f),
            size = Size(headW, headH),
            style = solidStroke,
        )

        // Shoulder line
        val shoulderHalf = if (pose == PhotoPose.SIDE) w * 0.14f else w * 0.28f
        val shoulderY = h * 0.28f
        drawLine(
            color = lineColor,
            start = Offset(w * 0.5f - shoulderHalf, shoulderY),
            end = Offset(w * 0.5f + shoulderHalf, shoulderY),
            strokeWidth = 3f,
            pathEffect = dash,
        )

        // Waist / hip line
        val waistHalf = if (pose == PhotoPose.SIDE) w * 0.12f else w * 0.22f
        val waistY = h * 0.52f
        drawLine(
            color = softColor,
            start = Offset(w * 0.5f - waistHalf, waistY),
            end = Offset(w * 0.5f + waistHalf, waistY),
            strokeWidth = 2.5f,
            pathEffect = dash,
        )

        // Floor / feet baseline
        drawLine(
            color = lineColor,
            start = Offset(w * 0.22f, h * 0.90f),
            end = Offset(w * 0.78f, h * 0.90f),
            strokeWidth = 3f,
        )

        // Corner framing brackets
        val pad = w * 0.06f
        val arm = w * 0.08f
        val corners = listOf(
            Pair(Offset(pad, pad), Offset(pad + arm, pad)),
            Pair(Offset(pad, pad), Offset(pad, pad + arm)),
            Pair(Offset(w - pad, pad), Offset(w - pad - arm, pad)),
            Pair(Offset(w - pad, pad), Offset(w - pad, pad + arm)),
            Pair(Offset(pad, h - pad), Offset(pad + arm, h - pad)),
            Pair(Offset(pad, h - pad), Offset(pad, h - pad - arm)),
            Pair(Offset(w - pad, h - pad), Offset(w - pad - arm, h - pad)),
            Pair(Offset(w - pad, h - pad), Offset(w - pad, h - pad - arm)),
        )
        corners.forEach { (start, end) ->
            drawLine(color = lineColor, start = start, end = end, strokeWidth = 3f)
        }
        // Keep stroke referenced cleanly
        drawRect(
            color = softColor.copy(alpha = 0.15f),
            topLeft = Offset(pad, pad),
            size = Size(w - 2 * pad, h - 2 * pad),
            style = stroke,
        )
    }
}
