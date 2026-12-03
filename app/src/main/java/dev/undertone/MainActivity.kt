package dev.undertone

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.core.content.IntentCompat
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import dev.undertone.navigation.AppShortcut
import dev.undertone.transfer.TransferViewModel
import dev.undertone.ui.MusicApp
import dev.undertone.ui.MusicViewModel

class MainActivity : ComponentActivity() {
    private val model by viewModels<MusicViewModel>()
    private val transfer by viewModels<TransferViewModel>()

    override fun onCreate(savedInstanceState: Bundle?) {
        val splash = installSplashScreen()
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        splash.setOnExitAnimationListener { screen ->
            if (android.animation.ValueAnimator.areAnimatorsEnabled()) {
                screen.view.animate().alpha(0f).setDuration(150).withEndAction(screen::remove).start()
            } else screen.remove()
        }
        if (savedInstanceState == null) handleIntent(intent)
        setContent { MusicApp(model, transfer) }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(intent: Intent) {
        AppShortcut.from(intent.action)?.let(model::requestShortcut)
        if (intent.action == Intent.ACTION_SEND && intent.type == "text/plain") {
            model.receiveSharedLink(intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString().orEmpty())
            return
        }
        if (intent.type?.startsWith("audio/") != true) return
        val files = when (intent.action) {
            Intent.ACTION_SEND -> listOfNotNull(IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java))
            Intent.ACTION_SEND_MULTIPLE -> IntentCompat.getParcelableArrayListExtra(intent, Intent.EXTRA_STREAM, Uri::class.java).orEmpty()
            else -> emptyList()
        }
        if (files.isNotEmpty()) {
            model.importFiles(files)
            model.requestShortcut(AppShortcut.Downloads)
        }
    }

    override fun onStop() {
        model.stopPreview()
        super.onStop()
    }
}
