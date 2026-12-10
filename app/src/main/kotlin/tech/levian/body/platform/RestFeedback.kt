package tech.levian.body.platform

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import tech.levian.body.contract.FeedbackSettings
import android.content.Context
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.*
import androidx.core.content.edit

internal class RestFeedback(private val context: Context) {
    private val settings = context.getSharedPreferences("rest-feedback", Context.MODE_PRIVATE)
    var sound: Boolean
        get() = settings.getBoolean("sound", true)
        set(value) {
            settings.edit { putBoolean("sound", value) }
            changes.value = FeedbackSettings(sound, vibration)
        }
    var vibration: Boolean
        get() = settings.getBoolean("vibration", true)
        set(value) {
            settings.edit { putBoolean("vibration", value) }
            changes.value = FeedbackSettings(sound, vibration)
        }

    private val changes = MutableStateFlow(FeedbackSettings(sound, vibration))
    val choices = changes.asStateFlow()

    var askedForNotifications: Boolean
        get() = settings.getBoolean("asked", false)
        set(value) = settings.edit { putBoolean("asked", value) }

    fun play() {
        if (vibration) {
            @Suppress("DEPRECATION")
            val vibrator = if (Build.VERSION.SDK_INT >= 31) context.getSystemService(VibratorManager::class.java).defaultVibrator
                else context.getSystemService(Vibrator::class.java)
            vibrator.vibrate(VibrationEffect.createOneShot(350, VibrationEffect.DEFAULT_AMPLITUDE))
        }
        if (sound) {
            // Some audio routes cannot allocate a tone generator. The timer has already ended.
            val tone = try { ToneGenerator(AudioManager.STREAM_NOTIFICATION, 80) } catch (_: RuntimeException) { return }
            tone.startTone(ToneGenerator.TONE_PROP_ACK, 350)
            Handler(Looper.getMainLooper()).postDelayed({ tone.release() }, 500)
        }
    }
}
