package com.pixelwebdev.pulse

import android.graphics.Bitmap
import android.os.Bundle
import android.util.Log
import android.view.View
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.lifecycle.lifecycleScope
import com.pixelwebdev.pulse.domain.CaptureNames
import com.pixelwebdev.pulse.ui.nav.PulseRoot
import com.pixelwebdev.pulse.ui.theme.PulseTheme
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import java.io.File

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(0xFF05070C.toInt()),
            navigationBarStyle = SystemBarStyle.dark(0xFF05070C.toInt()),
        )
        val graph = (application as PulseApp).graph
        val debugLaunch = if (BuildConfig.DEBUG) readDebugLaunch() else DebugLaunch()
        if (debugLaunch.capture != null) {
            // Headless emulator GPUs often present a blank framebuffer. Software
            // rendering lets the debug capture draw the Compose tree into a bitmap.
            window.setFlags(0, WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED)
        }
        if (debugLaunch.simulate || debugLaunch.seed) {
            runBlocking {
                if (debugLaunch.simulate) graph.settings.setSimulator(true)
                if (debugLaunch.seed) graph.seeder.seed()
            }
        }
        lifecycleScope.launch { graph.recorder.finalizeAbandoned() }
        setContent {
            PulseTheme {
                PulseRoot(graph = graph, startScreen = debugLaunch.screen)
            }
        }
        debugLaunch.capture?.let { name -> scheduleCapture(name) }
    }

    private fun readDebugLaunch(): DebugLaunch {
        val requested = intent.getStringExtra(EXTRA_SCREEN) ?: "live"
        val screen = if (requested in SCREENS) requested else "live"
        return DebugLaunch(
            simulate = intent.getBooleanExtra(EXTRA_SIMULATE, false),
            seed = intent.getBooleanExtra(EXTRA_SEED, false),
            screen = screen,
            capture = CaptureNames.safe(intent.getStringExtra(EXTRA_CAPTURE)),
        )
    }

    /** Debug hook so a headless emulator can save the rendered window. */
    private fun scheduleCapture(name: String) {
        val view = window.decorView
        view.setLayerType(View.LAYER_TYPE_SOFTWARE, null)
        view.postDelayed({
            if (view.width == 0 || view.height == 0) return@postDelayed
            val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
            val canvas = android.graphics.Canvas(bitmap)
            view.draw(canvas)
            val file = File(getExternalFilesDir(null), "$name.png")
            file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
            Log.i(TAG, "capture bytes=${file.length()} path=${file.absolutePath}")
        }, 1800)
    }

    companion object {
        const val EXTRA_SIMULATE = "simulate"
        const val EXTRA_SEED = "seed"
        const val EXTRA_SCREEN = "screen"
        const val EXTRA_CAPTURE = "capture"
        private const val TAG = "Pulse"
        private val SCREENS = setOf("live", "log", "history", "settings")
    }
}

private data class DebugLaunch(
    val simulate: Boolean = false,
    val seed: Boolean = false,
    val screen: String = "live",
    val capture: String? = null,
)
