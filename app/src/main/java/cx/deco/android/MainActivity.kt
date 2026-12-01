package cx.deco.android

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import cx.deco.android.designsystem.DecoTheme
import cx.deco.android.navigation.DecoNavHost

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            DecoTheme {
                DecoNavHost()
            }
        }
    }
}
