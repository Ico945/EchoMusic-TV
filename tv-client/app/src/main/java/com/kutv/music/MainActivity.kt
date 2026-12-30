package com.kutv.music

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import com.kutv.music.ui.KutvApp
import com.kutv.music.ui.NativeMusicViewModel
import com.kutv.music.ui.theme.LiquidGlassTheme

class MainActivity : ComponentActivity() {
    private val model: NativeMusicViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { LiquidGlassTheme { KutvApp(model, onExit = ::finish) } }
    }
}
