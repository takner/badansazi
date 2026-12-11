package tech.levian.body.platform

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.view.Window
import android.view.WindowManager.LayoutParams.FLAG_SECURE
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.window.DialogWindowProvider
import java.util.WeakHashMap

/** Call from each capture, gallery, comparison or photo dialog while it is in composition. */
@Composable
fun SecurePhotoScreen() {
    val view = LocalView.current
    val window = (view.parent as? DialogWindowProvider)?.window ?: view.context.activity().window
    DisposableEffect(window) {
        val release = protectPhotoWindow(window)
        onDispose { release() }
    }
}

private tailrec fun Context.activity(): Activity = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.activity()
    else -> error("Photo screens need an Activity window")
}

private data class Protection(var users: Int, val previouslySecure: Boolean)
private val protectedWindows = WeakHashMap<Window, Protection>()

/** Main-thread leases allow overlapping screens during navigation transitions. */
internal fun protectPhotoWindow(window: Window): () -> Unit {
    val state = protectedWindows.getOrPut(window) {
        Protection(0, window.attributes.flags and FLAG_SECURE != 0)
    }
    state.users++
    window.addFlags(FLAG_SECURE)
    return {
        if (--state.users == 0) {
            protectedWindows.remove(window)
            if (!state.previouslySecure) window.clearFlags(FLAG_SECURE)
        }
    }
}
