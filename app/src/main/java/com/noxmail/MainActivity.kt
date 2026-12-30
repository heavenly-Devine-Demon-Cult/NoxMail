package com.noxmail

import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.noxmail.navigation.NoxMailRoot
import com.noxmail.presentation.theme.NoxMailTheme

class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        // NoxMail is light-only: always ask for dark system-bar icons over the warm background.
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT),
        )
        super.onCreate(savedInstanceState)

        val container = (application as NoxMailApp).container
        setContent {
            NoxMailTheme {
                NoxMailRoot(container = container)
            }
        }
    }
}
