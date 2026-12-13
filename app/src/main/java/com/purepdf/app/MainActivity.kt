package com.purepdf.app

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.purepdf.app.ui.PurePdfApp
import com.purepdf.app.ui.theme.PurePdfTheme

class MainActivity : ComponentActivity() {

    private var pendingUri by mutableStateOf<Uri?>(null)
    private var pendingMimeType by mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        extractIncomingIntent(intent)

        val container = (application as PurePdfApplication).container
        setContent {
            PurePdfTheme {
                PurePdfApp(
                    container = container,
                    incomingUri = pendingUri,
                    incomingMimeType = pendingMimeType,
                    onConsumeIncomingIntent = {
                        pendingUri = null
                        pendingMimeType = null
                    }
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        extractIncomingIntent(intent)
    }

    @Suppress("DEPRECATION")
    private fun extractIncomingIntent(intent: Intent?) {
        if (intent == null) return
        when (intent.action) {
            Intent.ACTION_VIEW -> {
                pendingUri = intent.data
                pendingMimeType = intent.type
            }
            Intent.ACTION_SEND -> {
                val streamUri: Uri? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
                } else {
                    intent.getParcelableExtra(Intent.EXTRA_STREAM)
                }
                pendingUri = streamUri
                pendingMimeType = intent.type
            }
        }
    }
}
