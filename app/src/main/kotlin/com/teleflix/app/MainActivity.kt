package com.teleflix.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.teleflix.app.ui.navigation.TeleFlixNavHost
import com.teleflix.app.ui.theme.TeleFlixTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val container = (application as TeleFlixApplication).container
        setContent {
            TeleFlixTheme {
                TeleFlixNavHost(container = container)
            }
        }
    }
}
