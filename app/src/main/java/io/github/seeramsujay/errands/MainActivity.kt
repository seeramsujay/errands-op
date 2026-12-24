package io.github.seeramsujay.errands

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.seeramsujay.errands.ui.AppRoot
import io.github.seeramsujay.errands.ui.LocalController
import io.github.seeramsujay.errands.ui.theme.ErrandsTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val controller = (application as ErrandsApp).controller
        setContent {
            val settings by controller.settings.collectAsStateWithLifecycle()
            ErrandsTheme(settings.themeMode, settings.dynamicColor, settings.pureBlack) {
                CompositionLocalProvider(LocalController provides controller) {
                    AppRoot()
                }
            }
        }
    }
}
