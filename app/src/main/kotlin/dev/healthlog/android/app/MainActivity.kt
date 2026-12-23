package dev.healthlog.android.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import dev.healthlog.android.designsystem.HLEnvironment

/** The one window. Everything in it is drawn by [RootView]. */
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val container = (application as HealthLogApplication).container
        setContent { HLEnvironment { RootView(container) } }
    }
}
