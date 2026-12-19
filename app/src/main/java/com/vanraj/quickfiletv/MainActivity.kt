package com.vanraj.quickfiletv

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.*

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val defaultTv = NetworkUtils.isTvDevice(this)

        setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                var isTvMode by remember { mutableStateOf(defaultTv) }

                if (isTvMode) {
                    TvFileManagerScreen(onSwitchToPhone = { isTvMode = false })
                } else {
                    PhoneServerScreen(onSwitchToTv = { isTvMode = true })
                }
            }
        }
    }
}
