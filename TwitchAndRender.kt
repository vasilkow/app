package com.rezsixx.app
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.Crop
import androidx.media3.effect.Presentation
import androidx.media3.transformer.Composition
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.EditedMediaItemSequence
import androidx.media3.transformer.Effects
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.Transformer
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import androidx.media3.common.Effect
import androidx.media3.effect.ScaleAndRotateTransformation
import androidx.media3.effect.OverlaySettings
import androidx.media3.effect.VideoCompositorSettings
import androidx.media3.transformer.DefaultEncoderFactory
import androidx.media3.transformer.VideoEncoderSettings

import android.content.ContentValues
import android.content.Context
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream

data class TwitchClip(
    val id: String,
    val slug: String,
    val title: String,
    val broadcasterName: String,
    val viewCount: Int,
    val durationSeconds: Int,
    val thumbnailUrl: String
)

data class WebcamCropRect(
    val x: Float = 0.02f,
    val y: Float = 0.65f,
    val width: Float = 0.25f,
    val height: Float = 0.30f
)

object TwitchApi {
    private val client = OkHttpClient.Builder()
        .connectTimeout(15, java.util.concurrent.TimeUnit.SECONDS)
        .readTimeout(20, java.util.concurrent.TimeUnit.SECONDS)
        .writeTimeout(15, java.util.concurrent.TimeUnit.SECONDS)
        .build()

    private const val GQL_URL = "https://gql.twitch.tv/gql"
    private const val CLIENT_ID = "kimne78kx3ncx6brgo4mv6wki5h1ko"

    suspend fun getTopClips(channelLogin: String, period: String = "LAST_DAY"): List<TwitchClip> =
        withContext(Dispatchers.IO) {
            val cleanLogin = channelLogin.lowercase().trim()
            if (cleanLogin.isEmpty()) return@withContext emptyList()

            val query = """
                query {
                  user(login: "$cleanLogin") {
                    clips(first: 20, criteria: { period: $period }) {
                      edges {
                        node {
                          id
                          slug
                          title
                          viewCount
                          durationSeconds
                          thumbnailURL
                          broadcaster { displayName }
                        }
                      }
                    }
                  }
                }
            """.trimIndent()

            val bodyJson = JSONObject().put("query", query).toString()
            val request = Request.Builder()
                .url(GQL_URL)
                .addHeader("Client-ID", CLIENT_ID)
                .addHeader("X-Device-Id", "1234567890abcdef1234567890abcdef")
                .addHeader("Accept", "application/json")
                .addHeader("Accept-Language", "ru-RU,ru;q=0.9,en-US;q=0.8")
                .addHeader(
                    "User-Agent",
                    "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
                )
                .addHeader("Origin", "https://www.twitch.tv")
                .addHeader("Referer", "https://www.twitch.tv/")
                .post(bodyJson.toRequestBody("application/json".toMediaType()))
                .build()

            val response = client.newCall(request).execute()
            val responseText = response.body?.string() ?: return@withContext emptyList()
            if (!responseText.trim().startsWith("{")) {
                val preview = responseText.take(120).replace("\n", " ")
                throw Exception("Код ${response.code}: $preview")
            }

            val edges = JSONObject(responseText)

                .optJSONObject("data")
                ?.optJSONObject("user")
                ?.optJSONObject("clips")
                ?.optJSONArray("edges") ?: JSONArray()

            val result = mutableListOf<TwitchClip>()
            for (i in 0 until edges.length()) {
                val node = edges.getJSONObject(i).getJSONObject("node")
                result.add(
                    TwitchClip(
                        id = node.getString("id"),
                        slug = node.getString("slug"),
                        title = node.getString("title"),
                        broadcasterName = node.getJSONObject("broadcaster")
                            .getString("displayName"),
                        viewCount = node.getInt("viewCount"),
                        durationSeconds = node.getInt("durationSeconds"),
                        thumbnailUrl = node.getString("thumbnailURL")
                    )
                )
            }
            result.sortedByDescending { it.viewCount }
        }

    suspend fun getDirectMp4Url(slug: String): String? = withContext(Dispatchers.IO) {
        val query = """
            query {
              clip(slug: "$slug") {
                videoQualities {
                  quality
                  sourceURL
                }
                playbackAccessToken(params: {platform: "web", playerBackend: "mediaplayer", playerType: "site"}) {
                  signature
                  value
                }
              }
            }
        """.trimIndent()

        val bodyJson = JSONObject().put("query", query).toString()
        val request = Request.Builder()
            .url(GQL_URL)
            .addHeader("Client-ID", CLIENT_ID)
            .post(bodyJson.toRequestBody("application/json".toMediaType()))
            .build()

        val response = client.newCall(request).execute()
        val clipObj = JSONObject(response.body?.string() ?: return@withContext null)
            .optJSONObject("data")?.optJSONObject("clip") ?: return@withContext null

        val qualities = clipObj.optJSONArray("videoQualities") ?: return@withContext null
        if (qualities.length() == 0) return@withContext null

        var bestSourceUrl = qualities.getJSONObject(0).getString("sourceURL")
        var maxQuality = 0
        for (i in 0 until qualities.length()) {
            val qObj = qualities.getJSONObject(i)
            val qNum = qObj.optString("quality").filter { it.isDigit() }.toIntOrNull() ?: 0
            if (qNum > maxQuality) {
                maxQuality = qNum
                bestSourceUrl = qObj.getString("sourceURL")
            }
        }

        val tokenObj = clipObj.getJSONObject("playbackAccessToken")
        val sig = tokenObj.getString("signature")
        val token = java.net.URLEncoder.encode(tokenObj.getString("value"), "UTF-8")

        "$bestSourceUrl?sig=$sig&token=$token"
    }

    suspend fun downloadClip(mp4Url: String, targetFile: File): Boolean =
        withContext(Dispatchers.IO) {
            val request = Request.Builder()
                .url(mp4Url)
                .addHeader(
                    "User-Agent",
                    "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
                )
                .addHeader("Referer", "https://" + "www." + "twitch.tv/")
                .build()

            val response = client.newCall(request).execute()
            if (!response.isSuccessful) {
                throw Exception("Сервер видео вернул код ${response.code}")
            }

            response.body?.byteStream()?.use { input ->
                FileOutputStream(targetFile).use { output ->
                    input.copyTo(output)
                }
            }
            targetFile.exists() && targetFile.length() > 10_000
        }


    object VideoRenderer {
        @OptIn(UnstableApi::class)
        suspend fun renderAndSaveToGallery(
            context: Context,
            inputFile: File,
            webcam: WebcamCropRect,
            useWebcam: Boolean,
            outputName: String
        ): Boolean {
            val tempOut = File(context.cacheDir, "rendered_$outputName.mp4")
            if (tempOut.exists()) tempOut.delete()

            // Создаем отдельную копию файла для второй дорожки, чтобы MediaCodec не блокировал поток
            val camInputFile = File(context.cacheDir, "cam_${inputFile.name}")
            if (useWebcam) {
                withContext(Dispatchers.IO) {
                    inputFile.copyTo(camInputFile, overwrite = true)
                }
            }

            val gameMediaItem = MediaItem.fromUri(Uri.fromFile(inputFile))

            val composition: Composition = if (!useWebcam) {
                val gameOnlyItem = EditedMediaItem.Builder(gameMediaItem)
                    .setEffects(
                        Effects(
                            emptyList(),
                            listOf(
                                Presentation.createForWidthAndHeight(
                                    1080,
                                    1920,
                                    Presentation.LAYOUT_SCALE_TO_FIT_WITH_CROP
                                )
                            )
                        )
                    )
                    .build()
                Composition.Builder(listOf(EditedMediaItemSequence(listOf(gameOnlyItem)))).build()
            } else {
                val camMediaItem = MediaItem.fromUri(Uri.fromFile(camInputFile))

                // 1. Нижний слой: Игра (1080x1248, занимает нижние 65% экрана)
                val gameItem = EditedMediaItem.Builder(gameMediaItem)
                    .setEffects(
                        Effects(
                            emptyList(),
                            listOf(
                                Presentation.createForWidthAndHeight(
                                    1080,
                                    1248,
                                    Presentation.LAYOUT_SCALE_TO_FIT_WITH_CROP
                                )
                            )
                        )
                    )
                    .build()

                // 2. Верхний слой: Вебка (вырезаем рамку и приводим к 1080x672 — верхние 35% экрана)
                val leftNdc = (webcam.x * 2f) - 1f
                val rightNdc = ((webcam.x + webcam.width) * 2f) - 1f
                val topNdc = 1f - (webcam.y * 2f)
                val bottomNdc = 1f - ((webcam.y + webcam.height) * 2f)

                val webcamCrop = Crop(
                    leftNdc.coerceIn(-1f, 0.9f),
                    rightNdc.coerceIn(leftNdc + 0.05f, 1f),
                    bottomNdc.coerceIn(-1f, 0.9f),
                    topNdc.coerceIn(bottomNdc + 0.05f, 1f)
                )

                val webcamItem = EditedMediaItem.Builder(camMediaItem)
                    .setRemoveAudio(true)
                    .setEffects(
                        Effects(
                            emptyList(),
                            listOf(
                                webcamCrop,
                                Presentation.createForWidthAndHeight(
                                    1080,
                                    672,
                                    Presentation.LAYOUT_SCALE_TO_FIT_WITH_CROP
                                )
                            )
                        )
                    )
                    .build()

                // Точная стыковка: вебка приклеена к самому верху (y = 1.0), игра — к самому низу (y = -1.0)
                val compositorSettings = object : VideoCompositorSettings {
                    override fun getOutputSize(inputSizes: List<androidx.media3.common.util.Size>): androidx.media3.common.util.Size {
                        return androidx.media3.common.util.Size(1080, 1920)
                    }

                    override fun getOverlaySettings(
                        inputId: Int,
                        presentationTimeUs: Long
                    ): OverlaySettings {
                        return if (inputId == 1) {
                            OverlaySettings.Builder()
                                .setBackgroundFrameAnchor(0f, 1f)
                                .setOverlayFrameAnchor(0f, 1f)
                                .build()
                        } else {
                            OverlaySettings.Builder()
                                .setBackgroundFrameAnchor(0f, -1f)
                                .setOverlayFrameAnchor(0f, -1f)
                                .build()
                        }
                    }
                }

                Composition.Builder(
                    listOf(
                        EditedMediaItemSequence(listOf(gameItem)),
                        EditedMediaItemSequence(listOf(webcamItem))
                    )
                )
                    .setVideoCompositorSettings(compositorSettings)
                    .build()
            }

            try {
                withContext(Dispatchers.Main) {
                    suspendCancellableCoroutine { cont ->
                        val encoderFactory = DefaultEncoderFactory.Builder(context)
                            .setRequestedVideoEncoderSettings(
                                VideoEncoderSettings.Builder()
                                    .setBitrate(12_000_000)
                                    .build()
                            )
                            .build()

                        val transformer = Transformer.Builder(context)
                            .setEncoderFactory(encoderFactory)
                            .addListener(object : Transformer.Listener {
                                override fun onCompleted(
                                    composition: Composition,
                                    exportResult: ExportResult
                                ) {
                                    if (cont.isActive) cont.resume(Unit)
                                }

                                override fun onError(
                                    composition: Composition,
                                    exportResult: ExportResult,
                                    exportException: ExportException
                                ) {
                                    if (cont.isActive) cont.resumeWithException(exportException)
                                }
                            })
                            .build()


                        transformer.start(composition, tempOut.absolutePath)
                        cont.invokeOnCancellation { transformer.cancel() }
                    }
                }
            } finally {
                if (camInputFile.exists()) camInputFile.delete()
            }

            val saved = withContext(Dispatchers.IO) {
                val ok = saveVideoToMovies(context, tempOut, "$outputName.mp4")
                tempOut.delete()
                ok
            }
            return saved
        }


        private fun saveVideoToMovies(
            context: Context,
            videoFile: File,
            fileName: String
        ): Boolean {
            val values = ContentValues().apply {
                put(MediaStore.Video.Media.DISPLAY_NAME, fileName)
                put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    put(
                        MediaStore.Video.Media.RELATIVE_PATH,
                        Environment.DIRECTORY_MOVIES + "/REZSIXX"
                    )
                    put(MediaStore.Video.Media.IS_PENDING, 1)
                }
            }

            val resolver = context.contentResolver
            val uri =
                resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values) ?: return false

            resolver.openOutputStream(uri)?.use { out ->
                FileInputStream(videoFile).use { input ->
                    input.copyTo(out)
                }
            }

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                values.clear()
                values.put(MediaStore.Video.Media.IS_PENDING, 0)
                resolver.update(uri, values, null, null)
            }
            return true
        }
    }
}


