package com.beforov.zthconverter

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.mutableStateOf
import com.beforov.zthconverter.ui.MainScreen
import com.beforov.zthconverter.ui.theme.ZthConverterTheme

class MainActivity : ComponentActivity() {

    private val incomingUriState = mutableStateOf<Uri?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        handleIntentUri(intent)

        setContent {
            ZthConverterTheme {
                MainScreen(initialUri = incomingUriState.value)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntentUri(intent)
    }

    private fun handleIntentUri(intent: Intent?) {
        val uri = intent?.data
        if (uri != null) {
            incomingUriState.value = uri
        }
    }
}
