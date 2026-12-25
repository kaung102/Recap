package com.example.ui.components

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.ui.theme.CardSurfaceElevated
import com.example.ui.theme.EmberRed
import com.example.ui.theme.EmberSoft
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

private object RemoteThumbCache {
    val cache = LruCache<String, Bitmap>(32)
    val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(12, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .followRedirects(true)
            .build()
    }
}

/**
 * Lightweight zero-dependency remote thumbnail loader with in-memory LRU cache
 * and platform Referer handling (so Bilibili hdslb cover URLs load without HTTP 403).
 */
@Composable
fun AsyncThumbImage(
    url: String,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 10.dp,
) {
    val normalized = remember(url) {
        val trimmed = url.trim()
        when {
            trimmed.startsWith("//") -> "https:$trimmed"
            trimmed.startsWith("http://") && trimmed.contains("hdslb.com") -> trimmed.replaceFirst("http://", "https://")
            else -> trimmed
        }
    }
    var bitmap by remember(normalized) {
        mutableStateOf(if (normalized.isNotBlank()) RemoteThumbCache.cache.get(normalized) else null)
    }

    LaunchedEffect(normalized) {
        if (normalized.isBlank() || (!normalized.startsWith("https://") && !normalized.startsWith("http://"))) {
            bitmap = null
            return@LaunchedEffect
        }
        RemoteThumbCache.cache.get(normalized)?.let {
            bitmap = it
            return@LaunchedEffect
        }
        val fetched = withContext(Dispatchers.IO) {
            runCatching {
                val referer = when {
                    normalized.contains("hdslb.com") || normalized.contains("bilibili") -> "https://www.bilibili.com/"
                    normalized.contains("telesco.pe") -> "https://t.me/"
                    else -> ""
                }
                val req = Request.Builder()
                    .url(normalized)
                    .header("User-Agent", "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 Chrome/131.0.0.0 Mobile Safari/537.36")
                    .apply { if (referer.isNotBlank()) header("Referer", referer) }
                    .get()
                    .build()
                RemoteThumbCache.client.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return@use null
                    val bytes = resp.body?.bytes() ?: return@use null
                    if (bytes.size > 6 * 1024 * 1024) return@use null
                    val opts = BitmapFactory.Options().apply { inSampleSize = 2 }
                    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
                        ?: BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                }
            }.getOrNull()
        }
        if (fetched != null) {
            RemoteThumbCache.cache.put(normalized, fetched)
            bitmap = fetched
        }
    }

    Box(
        modifier = modifier
            .clip(RoundedCornerShape(cornerRadius))
            .background(if (bitmap != null) CardSurfaceElevated else EmberSoft),
        contentAlignment = Alignment.Center,
    ) {
        val bmp = bitmap
        if (bmp != null) {
            Image(
                bitmap = bmp.asImageBitmap(),
                contentDescription = contentDescription,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            Icon(
                imageVector = Icons.Rounded.PlayArrow,
                contentDescription = contentDescription,
                tint = EmberRed,
                modifier = Modifier.size(22.dp),
            )
        }
    }
}
