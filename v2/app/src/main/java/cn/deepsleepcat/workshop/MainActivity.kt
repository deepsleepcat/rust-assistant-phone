package cn.deepsleepcat.workshop

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.lifecycle.viewmodel.compose.viewModel

class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        // Android 16（targetSdk 36）默认全面屏，这里显式启用以保证行为一致。
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContent {
            WorkshopTheme {
                Surface(modifier = Modifier, color = androidx.compose.material3.MaterialTheme.colorScheme.background) {
                    val viewModel: WorkshopViewModel = viewModel()
                    WorkshopApp(viewModel = viewModel)
                }
            }
        }
    }
}
