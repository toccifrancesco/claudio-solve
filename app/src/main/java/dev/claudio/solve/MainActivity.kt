package dev.claudio.solve

import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import dev.claudio.design.ClaudioTheme
import dev.claudio.solve.ui.CalcModel
import dev.claudio.solve.ui.CalcScreen

class MainActivity : ComponentActivity() {
    private val model: CalcModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.BLACK),
            navigationBarStyle = SystemBarStyle.dark(Color.BLACK),
        )
        super.onCreate(savedInstanceState)
        setContent { ClaudioTheme { CalcScreen(model) } }
    }

    override fun onStop() {
        super.onStop()
        model.save()
    }
}
