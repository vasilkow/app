package com.rezsixx.app

import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import kotlinx.coroutines.launch
import java.io.File

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                Surface(modifier = Modifier.fillMaxSize(), color = Color(0xFF0E0E12)) {
                    var selectedClip by remember { mutableStateOf<TwitchClip?>(null) }
                    if (selectedClip == null) {
                        ClipsFeedScreen { selectedClip = it }
                    } else {
                        WebcamEditorScreen(selectedClip!!) { selectedClip = null }
                    }
                }
            }
        }
    }
}

@Composable
fun ClipsFeedScreen(onClipSelect: (TwitchClip) -> Unit) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    var streamer by remember { mutableStateOf("bratishkinoff") }
    var period by remember { mutableStateOf("LAST_DAY") }
    var clips by remember { mutableStateOf<List<TwitchClip>>(emptyList()) }
    var loading by remember { mutableStateOf(false) }

    fun load() {
        scope.launch {
            loading = true
            try {
                clips = TwitchApi.getTopClips(streamer, period)
                if (clips.isEmpty()) Toast.makeText(context, "Клипы не найдены", Toast.LENGTH_SHORT).show()
            } catch (e: Exception) {
                Toast.makeText(context, "Ошибка: ${e.message}", Toast.LENGTH_SHORT).show()
            } finally {
                loading = false
            }
        }
    }

    LaunchedEffect(Unit) { load() }

    Column(modifier = Modifier.fillMaxSize().padding(16.dp)) {
        Text("REZSIXX // TWITCH CLIPPER", color = Color(0xFF9146FF), fontWeight = FontWeight.Bold, fontSize = 20.sp)
        Spacer(Modifier.height(10.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = streamer,
                onValueChange = { streamer = it },
                label = { Text("Ник стримера") },
                singleLine = true,
                modifier = Modifier.weight(1f)
            )
            Spacer(Modifier.width(8.dp))
            Button(
                onClick = { load() },
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF9146FF)),
                modifier = Modifier.height(56.dp)
            ) { Icon(Icons.Default.Search, null) }
        }
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("LAST_DAY" to "24ч", "LAST_WEEK" to "Неделя", "LAST_MONTH" to "Месяц").forEach { (k, label) ->
                FilterChip(selected = period == k, onClick = { period = k; load() }, label = { Text(label) })
            }
        }
        Spacer(Modifier.height(10.dp))
        if (loading) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = Color(0xFF9146FF)) }
        } else {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(clips) { clip ->
                    Card(
                        colors = CardDefaults.cardColors(containerColor = Color(0xFF18181F)),
                        modifier = Modifier.fillMaxWidth().clickable { onClipSelect(clip) }
                    ) {
                        Row(Modifier.padding(10.dp)) {
                            AsyncImage(
                                model = clip.thumbnailUrl,
                                contentDescription = null,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.width(120.dp).height(68.dp).clip(RoundedCornerShape(8.dp))
                            )
                            Spacer(Modifier.width(10.dp))
                            Column(Modifier.weight(1f)) {
                                Text(clip.title, color = Color.White, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis, fontSize = 14.sp)
                                Spacer(Modifier.height(4.dp))
                                Text("👁 ${clip.viewCount} • ${clip.durationSeconds}с", color = Color(0xFF00F0FF), fontSize = 12.sp)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun WebcamEditorScreen(clip: TwitchClip, onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var camX by remember { mutableFloatStateOf(0.02f) }
    var camY by remember { mutableFloatStateOf(0.65f) }
    var camW by remember { mutableFloatStateOf(0.25f) }
    var camH by remember { mutableFloatStateOf(0.30f) }
    var useWebcam by remember { mutableStateOf(true) }
    var rendering by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("Настрой режим и рамку") }

    Column(modifier = Modifier.fillMaxSize().padding(16.dp)) {
        // Шапка с кнопкой назад
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack, enabled = !rendering) {
                Icon(Icons.Default.ArrowBack, null, tint = Color.White)
            }
            Text(
                text = clip.title,
                color = Color.White,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.weight(1f)
            )
        }

        // Переключатель режима (С вебкой / Без вебки)
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)
        ) {
            Text(
                text = if (useWebcam) "Режим: Вебка сверху + Игра" else "Режим: Только игра (без вебки)",
                color = Color.White,
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
                modifier = Modifier.weight(1f)
            )
            Switch(
                checked = useWebcam,
                onCheckedChange = { useWebcam = it },
                enabled = !rendering
            )
        }

        Spacer(Modifier.height(6.dp))

        // Превью 16:9 (синяя рамка показывается только если useWebcam == true)
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 9f)
                .clip(RoundedCornerShape(8.dp))
                .background(Color.Black)
        ) {
            AsyncImage(
                model = clip.thumbnailUrl,
                contentDescription = null,
                contentScale = ContentScale.FillBounds,
                modifier = Modifier.fillMaxSize()
            )
            if (useWebcam) {
                Box(
                    modifier = Modifier
                        .offset(x = maxWidth * camX, y = maxHeight * camY)
                        .size(width = maxWidth * camW, height = maxHeight * camH)
                        .border(BorderStroke(2.dp, Color(0xFF00F0FF)))
                        .background(Color(0x3300F0FF))
                )
            }
        }

        Spacer(Modifier.height(8.dp))

        // Кнопки углов и ползунки (показываются только если включена вебка)
        if (useWebcam) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedButton(onClick = { camX = 0.02f; camY = 0.65f }, modifier = Modifier.weight(1f)) {
                    Text("Низ-Лево", fontSize = 11.sp)
                }
                OutlinedButton(onClick = { camX = 0.73f; camY = 0.65f }, modifier = Modifier.weight(1f)) {
                    Text("Низ-Право", fontSize = 11.sp)
                }
                OutlinedButton(onClick = { camX = 0.02f; camY = 0.05f }, modifier = Modifier.weight(1f)) {
                    Text("Верх-Лево", fontSize = 11.sp)
                }
            }
            Text("X: ${(camX * 100).toInt()}% | Y: ${(camY * 100).toInt()}%", color = Color.LightGray, fontSize = 12.sp)
            Slider(value = camX, onValueChange = { camX = it.coerceIn(0f, 1f - camW) })
            Slider(value = camY, onValueChange = { camY = it.coerceIn(0f, 1f - camH) })

            Text("Ширина: ${(camW * 100).toInt()}% | Высота: ${(camH * 100).toInt()}%", color = Color.LightGray, fontSize = 12.sp)
            Slider(value = camW, onValueChange = { camW = it.coerceIn(0.1f, 0.8f) })
            Slider(value = camH, onValueChange = { camH = it.coerceIn(0.1f, 0.8f) })
        } else {
            Spacer(Modifier.height(12.dp))
            Text(
                text = "Вебка отключена — игра займет весь вертикальный экран 1080×1920.",
                color = Color.Gray,
                fontSize = 13.sp
            )
        }

        Spacer(Modifier.weight(1f))
        Text(status, color = Color(0xFF00F0FF), fontSize = 13.sp)
        Spacer(Modifier.height(8.dp))

        // Кнопка рендера с передачей параметра useWebcam
        Button(
            onClick = {
                scope.launch {
                    rendering = true
                    try {
                        status = "1/3 Получаем MP4..."
                        val url = TwitchApi.getDirectMp4Url(clip.slug) ?: throw Exception("Нет ссылки MP4")
                        status = "2/3 Скачиваем клип..."
                        val raw = File(context.cacheDir, "raw_${clip.id}.mp4")
                        if (!TwitchApi.downloadClip(url, raw)) throw Exception("Ошибка скачивания")
                        status = "3/3 Рендерим 1080x1920..."
                        val ok = VideoRenderer.renderAndSaveToGallery(
                            context = context,
                            inputFile = raw,
                            webcam = WebcamCropRect(camX, camY, camW, camH),
                            useWebcam = useWebcam,
                            outputName = "REZ_${clip.id}"
                        )
                        raw.delete()
                        status = if (ok) "Готово! Сохранено в Movies/REZSIXX" else "Ошибка сохранения"
                    } catch (e: Exception) {
                        status = "Ошибка: ${e.message}"
                    } finally {
                        rendering = false
                    }
                }
            },
            enabled = !rendering,
            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF9146FF)),
            modifier = Modifier.fillMaxWidth().height(50.dp)
        ) {
            Icon(Icons.Default.Movie, null)
            Spacer(Modifier.width(8.dp))
            Text(if (rendering) "Рендер идет..." else "Собрать и сохранить")
        }
    }
}
