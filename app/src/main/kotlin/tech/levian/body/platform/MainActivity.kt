package tech.levian.body.platform

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import tech.levian.body.di.FoundationHost
import tech.levian.body.di.GymApplication
import tech.levian.body.ui.AppRoot

class MainActivity : ComponentActivity() {
    private val restDelivery get() = (application as GymApplication).restDelivery
    override fun onStart() {
        super.onStart()
        restDelivery.setVisible(true)
    }
    override fun onResume() {
        super.onResume()
        restDelivery.checkNotifications()
    }
    override fun onStop() {
        restDelivery.setVisible(false)
        super.onStop()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent { FoundationHost { dependencies -> AppRoot(dependencies) } }
    }
}
