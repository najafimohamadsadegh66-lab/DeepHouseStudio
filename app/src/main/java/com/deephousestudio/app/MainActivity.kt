package com.deephousestudio.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.deephousestudio.app.ui.navigation.DeepHouseNavHost
import com.deephousestudio.app.ui.theme.DeepHouseStudioTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            DeepHouseStudioTheme {
                DeepHouseNavHost()
            }
        }
    }
}
