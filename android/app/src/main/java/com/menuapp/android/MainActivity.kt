package com.menuapp.android

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.produceState
import androidx.compose.runtime.getValue
import androidx.compose.ui.graphics.Color
import androidx.core.view.WindowCompat
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import com.menuapp.android.menu.MenuApp
import com.menuapp.android.menu.MenuViewModel
import com.menuapp.android.imageimport.ImportScreen
import com.menuapp.android.imageimport.ImportViewModel
import com.menuapp.android.recognition.RecognitionScreen
import com.menuapp.android.recognition.RecognitionViewModel

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.getInsetsController(window, window.decorView).isAppearanceLightStatusBars = true
        val menu = ViewModelProvider(this, object : ViewModelProvider.Factory {
            override fun <T : ViewModel> create(modelClass: Class<T>): T =
                modelClass.cast(MenuViewModel(createMenuRepository(), getSharedPreferences("menu-context", MODE_PRIVATE),
                    cacheDir.resolve("reference-export")))!!
        })[MenuViewModel::class.java]
        val imports = ViewModelProvider(this)[ImportViewModel::class.java]
        val recognition = ViewModelProvider(this, object : ViewModelProvider.Factory {
            override fun <T : ViewModel> create(modelClass: Class<T>): T =
                modelClass.cast(RecognitionViewModel(createRecognitionApi()))!!
        })[RecognitionViewModel::class.java]
        setContent {
            MaterialTheme(colorScheme = lightColorScheme(
                primary = Color(0xff176b50), onPrimary = Color.White, primaryContainer = Color(0xffe8f3ed),
                onPrimaryContainer = Color(0xff164a38), background = Color(0xfff3f6f4), onBackground = Color(0xff152b25),
                surface = Color.White, onSurface = Color(0xff152b25), onSurfaceVariant = Color(0xff52645c),
                outline = Color(0xff81938a), outlineVariant = Color(0xffe1e8e4), error = Color(0xffad3730),
            )) {
                val intake by imports.ui.collectAsState()
                val review by recognition.ui.collectAsState()
                val recent by recognition.recent.collectAsState()
                val menuState by menu.state.collectAsState()
                LaunchedEffect(menuState.menus.map { it.id }) { recognition.refreshRecent() }
                LaunchedEffect(Unit) { menu.refresh() }
                LaunchedEffect(review.session, intake.page) {
                    if (review.session == null && intake.page == null) {
                        recognition.refreshRecent()
                        menu.refreshMenuList()
                    }
                }
                val session = review.session
                if (session != null) {
                    val images by produceState(emptyList<com.menuapp.android.imageimport.ImportImage>(), session) {
                        value = imports.taskImages(session)
                    }
                    RecognitionScreen(recognition, review, images.filter { it.sessionId == session }, imports::file,
                        openMenu = { target ->
                            menu.openMenu(target)
                            imports.open(null)
                            recognition.close()
                        }, openPhotos = { target ->
                            menu.openPhotoQueue(target)
                            imports.open(null)
                            recognition.close()
                        })
                } else {
                    if (intake.page == null) MenuApp(menu, imports, intake, recent, recognition::openRecent) { HealthPanel() }
                    ImportScreen(imports, intake, if (recognition.available) recognition::open else null)
                }
            }
        }
    }
}
