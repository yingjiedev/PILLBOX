package com.pillbox.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import com.pillbox.core.designsystem.theme.PillboxTheme

/**
 * 唯一的 Activity。
 *
 * 启用 edge-to-edge，内容自行处理系统栏安全区域。
 */
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val pillboxApplication = application as PillboxApplication
        setContent {
            PillboxTheme {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background,
                ) {
                    PillboxApp(
                        storage = pillboxApplication.storage,
                        pillbox = pillboxApplication.pillbox,
                        period = pillboxApplication.period,
                        medicationClock = pillboxApplication.medicationClock,
                    )
                }
            }
        }
    }
}
