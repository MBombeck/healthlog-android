package dev.healthlog.android.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.text.BasicText
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import dev.healthlog.android.R
import dev.healthlog.android.designsystem.HLEnvironment

/** Shows the name until the shell is transferred. */
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            HLEnvironment {
                Box(Modifier.fillMaxSize(), Alignment.Center) {
                    BasicText(stringResource(R.string.app_name))
                }
            }
        }
    }
}
