package dev.undertone

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import dev.undertone.ui.MusicApp
import dev.undertone.ui.MusicViewModel

class MainActivity : ComponentActivity() {
    private val model by viewModels<MusicViewModel>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent { MusicApp(model) }
    }

    override fun onStop() {
        model.stopListeningInBackground()
        super.onStop()
    }
}
