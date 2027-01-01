package com.chessvision

import android.content.Intent
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= 33) requestPermissions(arrayOf("android.permission.POST_NOTIFICATIONS"), 1)
        val engine = Engine(applicationContext)
        setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                Surface(Modifier.fillMaxSize()) {
                    val scope = rememberCoroutineScope()
                    var fen by remember { mutableStateOf("rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1") }
                    var result by remember { mutableStateOf("") }
                    val capture = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
                        if (it.resultCode == RESULT_OK) startForegroundService(
                            Intent(this, CaptureService::class.java)
                                .putExtra("code", it.resultCode).putExtra("data", it.data))
                    }
                    Column(Modifier.safeDrawingPadding().padding(16.dp), Arrangement.spacedBy(12.dp)) {
                        Text("ChessVision AI", style = MaterialTheme.typography.headlineMedium)
                        Button(onClick = {
                            if (!Settings.canDrawOverlays(this@MainActivity)) startActivity(Intent(
                                Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
                            else capture.launch(getSystemService(MediaProjectionManager::class.java).createScreenCaptureIntent())
                        }) { Text("Start analysis") }
                        OutlinedButton(onClick = { stopService(Intent(this@MainActivity, CaptureService::class.java)) }) { Text("Stop") }
                        OutlinedTextField(fen, { fen = it }, label = { Text("FEN (legal positions only)") })
                        Button(onClick = {
                            result = "Thinking..."
                            scope.launch { result = withContext(Dispatchers.IO) { engine.analyze(fen.trim()) } }
                        }) { Text("Analyze position") }
                        Text(result)
                    }
                }
            }
        }
    }
}
