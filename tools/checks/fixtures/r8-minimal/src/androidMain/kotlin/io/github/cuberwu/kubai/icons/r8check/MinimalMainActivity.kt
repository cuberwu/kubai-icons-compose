package io.github.cuberwu.kubai.icons.r8check

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.cuberwu.kubai.icons.KubaiIcon
import io.github.cuberwu.kubai.icons.duotone.Bell
import io.github.cuberwu.kubai.icons.layered.Folder
import io.github.cuberwu.kubai.icons.line.Search
import io.github.cuberwu.kubai.icons.rememberKubaiPlayHandle

/**
 * Minimal Android release entry point referencing ONLY 3 icons (1 layered, 1 duotone, 1 line)
 * across all four Kubai modules to verify R8 tree-shaking of all unreferenced icons (A7, R5).
 */
class MinimalMainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme {
                val folderPlay = rememberKubaiPlayHandle()
                val bellPlay = rememberKubaiPlayHandle()
                val searchPlay = rememberKubaiPlayHandle()

                Row(
                    modifier = Modifier.padding(24.dp),
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    Button(onClick = { folderPlay.play() }) {
                        KubaiIcon(icon = Folder, playHandle = folderPlay, contentDescription = "Folder")
                        Text("Folder")
                    }
                    Button(onClick = { bellPlay.play() }) {
                        KubaiIcon(icon = Bell, playHandle = bellPlay, contentDescription = "Bell")
                        Text("Bell")
                    }
                    Button(onClick = { searchPlay.play() }) {
                        KubaiIcon(icon = Search, playHandle = searchPlay, contentDescription = "Search")
                        Text("Search")
                    }
                }
            }
        }
    }
}
