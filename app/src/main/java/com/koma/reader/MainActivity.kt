package com.koma.reader

import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import com.koma.reader.ui.KomaApp
import com.koma.reader.ui.theme.KomaTheme
import com.koma.reader.viewmodel.KomaViewModel

class MainActivity : ComponentActivity() {

    private val viewModel: KomaViewModel by viewModels()

    private val openFolderLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocumentTree()
    ) { treeUri ->
        if (treeUri != null) {
            try {
                contentResolver.takePersistableUriPermission(
                    treeUri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            } catch (_: SecurityException) {
                // Some providers may not grant persistable flags; still load for active session
            }
            viewModel.onRootFolderSelected(treeUri)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.parseColor("#14151E")),
            navigationBarStyle = SystemBarStyle.dark(Color.parseColor("#1C1D28"))
        )

        setContent {
            KomaTheme {
                KomaApp(
                    viewModel = viewModel,
                    onPickRootFolder = {
                        openFolderLauncher.launch(null)
                    }
                )
            }
        }
    }
}
