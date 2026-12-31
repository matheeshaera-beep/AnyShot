package com.anyshot.app.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import com.anyshot.app.service.NativeStitcher
import com.anyshot.rust.AnyShotNative
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import com.anyshot.app.ScreenshotApplication
import com.anyshot.app.data.DeletionStrategy
import com.anyshot.app.data.ScreenshotEntity
import com.anyshot.app.service.ScreenshotActions
import com.anyshot.app.ui.theme.AnyShotTheme
import kotlinx.coroutines.*
import java.io.File
import kotlin.math.roundToInt

class LongCaptureActivity : ComponentActivity() {
    private lateinit var draft: File
    private val app get() = application as ScreenshotApplication

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val name = intent.getStringExtra("draft") ?: return finish()
        if (!name.matches(Regex("capture-[0-9]+[.]png"))) return finish()
        draft = File(cacheDir, name)
        enableEdgeToEdge()
        setContent {
            val settings by app.userPreferences.settings.collectAsState()
            AnyShotTheme(themeMode = settings.themeMode, liquidGlassEnabled = false) {
                Surface { Preview() }
            }
        }
    }

    override fun onDestroy() {
        if (isFinishing && ::draft.isInitialized) draft.delete()
        super.onDestroy()
    }

    @Composable
    private fun Preview() {
        var preview by remember { mutableStateOf<Bitmap?>(null) }
        var reset by remember { mutableIntStateOf(0) }
        var width by remember { mutableIntStateOf(0) }
        var height by remember { mutableIntStateOf(0) }
        var top by rememberSaveable { mutableFloatStateOf(0f) }
        var bottom by rememberSaveable { mutableFloatStateOf(1f) }
        var busy by remember { mutableStateOf(false) }
        val scope = rememberCoroutineScope()
        val progress = remember { Animatable(0f) }
        LaunchedEffect(Unit) {
            val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            preview = withContext(Dispatchers.IO) {
                BitmapFactory.decodeFile(draft.path, options)
                options.inJustDecodeBounds = false
                options.inSampleSize = 1
                while (options.outHeight / options.inSampleSize > 3800) options.inSampleSize *= 2
                val fullWidth = options.outWidth
                val fullHeight = options.outHeight
                val image = BitmapFactory.decodeFile(draft.path, options)
                options.outWidth = fullWidth
                options.outHeight = fullHeight
                image
            }
            width = options.outWidth
            height = options.outHeight
            if (preview == null) {
                Toast.makeText(this@LongCaptureActivity, "Preview unavailable", Toast.LENGTH_SHORT).show()
                finish()
            } else progress.animateTo(1f, spring(dampingRatio = .9f, stiffness = 360f))
        }
        BackHandler(enabled = busy) { /* Keep the draft alive while export reads it. */ }
        fun submit(action: String) {
            if (busy || height <= 0) return
            busy = true
            scope.launch {
                try {
                    val start = (height * top).roundToInt().coerceIn(0, height - 1)
                    val end = (height * bottom).roundToInt().coerceIn(start + 1, height)
                    export(action, height, start, end)
                    finish()
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    Toast.makeText(this@LongCaptureActivity, "Could not export. Try a shorter crop.", Toast.LENGTH_SHORT).show()
                    busy = false
                }
            }
        }
        Column(Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = { finish() }, enabled = !busy) { Text("Cancel") }
                Spacer(Modifier.weight(1f))
                Text("Capture More", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.weight(1f))
                Button(onClick = { submit("Save") }, enabled = !busy && preview != null) { Text("Save") }
            }
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                val bitmap = preview
                if (bitmap == null) CircularProgressIndicator()
                else key(reset) {
                    Box(Modifier.fillMaxSize().graphicsLayer { alpha = progress.value }) {
                        LongCaptureCanvas(draft, bitmap, width, height, busy, top, bottom) { a, b ->
                            top = a
                            bottom = b
                        }
                    }
                }
            }
            Box(Modifier.fillMaxWidth().height(4.dp)) {
                if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                TextButton(enabled = !busy, onClick = { top = 0f; bottom = 1f; reset++ }) { Text("Reset") }
                for (action in listOf("Copy", "Share", "Save & edit")) {
                    TextButton(enabled = !busy && preview != null, onClick = { submit(action) }) { Text(action) }
                }
            }
        }
    }

    private suspend fun export(action: String, height: Int, top: Int, bottom: Int) {
        val name = "AnyShot_Long_${System.currentTimeMillis()}.png"
        val file = File(File(cacheDir, "sanitized_share").apply { mkdirs() }, name)
        val save = action.startsWith("Save")
        try {
            val id = withContext(Dispatchers.IO) {
                if (top == 0 && bottom == height) draft.copyTo(file)
                else check(AnyShotNative.isLoaded && NativeStitcher.nativeCrop(draft.path, file.path, top, bottom) == 1)
                if (!save) return@withContext 0L
                val source = app.repository.getScreenshotById(intent.getLongExtra("source", -1L))
                val written = checkNotNull(DeletionStrategy.writeFileBackToScreenshotsGallery(this@LongCaptureActivity, file, name))
                app.repository.insertScreenshot(ScreenshotEntity(
                    uriString = written.first, filePath = written.second, fileName = name,
                    capturedTime = System.currentTimeMillis(), deletionTime = -1, status = "KEPT",
                    fileSizeBytes = file.length(), sourcePackage = source?.sourcePackage,
                    sourceAppLabel = source?.sourceAppLabel, collectionId = source?.collectionId
                ))
            }
            if (save) {
                if (action == "Save & edit") ScreenshotActions.openEditor(this, id)
                else Toast.makeText(this, "Long screenshot saved", Toast.LENGTH_SHORT).show()
            } else {
                val uri = FileProvider.getUriForFile(this, "$packageName.fileprovider", file)
                if (action == "Copy") getSystemService(ClipboardManager::class.java)
                    .setPrimaryClip(ClipData.newUri(contentResolver, name, uri))
                else check(ScreenshotActions.shareUri(this, uri, "image/png"))
            }
        } finally {
            if (save) file.delete()
        }
    }
}
