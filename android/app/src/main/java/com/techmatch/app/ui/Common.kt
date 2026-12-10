package com.techmatch.app.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.media.MediaMetadataRetriever
import android.os.Build
import android.net.Uri
import android.util.Base64
import android.widget.MediaController
import android.widget.VideoView
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.techmatch.app.Api
import com.techmatch.app.AppState
import com.techmatch.app.MainViewModel
import com.techmatch.app.RequestVideo
import com.techmatch.app.ServiceRequest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.net.URL

fun mediaUrl(url: String): String =
    if (url.startsWith("/")) Api.SOCKET_URL.trimEnd('/') + url else url

private fun compressJpeg(bitmap: Bitmap, quality: Int): ByteArray =
    ByteArrayOutputStream().use { stream ->
        bitmap.compress(Bitmap.CompressFormat.JPEG, quality, stream)
        stream.toByteArray()
    }

private fun sampleSizeFor(width: Int, height: Int, maxDimension: Int): Int {
    var sample = 1
    while (maxOf(width, height) / sample > maxDimension) sample *= 2
    return sample
}

@androidx.annotation.RequiresApi(28)
private fun decodeWithImageDecoder(file: File, maxDimension: Int): Bitmap {
    val source = ImageDecoder.createSource(file)
    return ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
        decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        val sample = sampleSizeFor(info.size.width, info.size.height, maxDimension)
        if (sample > 1) decoder.setTargetSampleSize(sample)
    }
}

private fun decodeWithBitmapFactory(file: File, maxDimension: Int): Bitmap? {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(file.absolutePath, bounds)
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
    val options = BitmapFactory.Options().apply {
        inSampleSize = sampleSizeFor(bounds.outWidth, bounds.outHeight, maxDimension)
    }
    return BitmapFactory.decodeFile(file.absolutePath, options)
}

private fun compressToLimit(bitmap: Bitmap, maxBytes: Int): ByteArray? {
    var image = bitmap
    var quality = 88
    var bytes = compressJpeg(image, quality)
    while (bytes.size > maxBytes && quality > 60) {
        quality -= 8
        bytes = compressJpeg(image, quality)
    }
    while (bytes.size > maxBytes && maxOf(image.width, image.height) > 480) {
        image = Bitmap.createScaledBitmap(
            image,
            maxOf(1, image.width / 2),
            maxOf(1, image.height / 2),
            true,
        )
        bytes = compressJpeg(image, 70)
    }
    return if (bytes.size <= maxBytes) bytes else null
}

fun encodeImageBytes(
    context: Context,
    uri: Uri,
    maxBytes: Int = 12_000_000,
    maxDimension: Int = 3000,
): ByteArray? {
    // Copy the picked content into an app-private cache file first. This makes the
    // stream seekable and avoids "could not read" failures from picker/gallery URIs
    // whose temporary read permission can expire before we encode the image.
    val source = try {
        File.createTempFile("techmatch-img-", ".src", context.cacheDir)
    } catch (t: Throwable) {
        return null
    }
    try {
        context.contentResolver.openInputStream(uri)?.use { input ->
            source.outputStream().use { output -> input.copyTo(output) }
        } ?: return null
        if (source.length() <= 0L) return null

        val bitmap = try {
            if (Build.VERSION.SDK_INT >= 28) {
                decodeWithImageDecoder(source, maxDimension)
            } else {
                decodeWithBitmapFactory(source, maxDimension) ?: return null
            }
        } catch (t: Throwable) {
            decodeWithBitmapFactory(source, maxDimension) ?: return null
        }
        return compressToLimit(bitmap, maxBytes)
    } catch (t: Throwable) {
        return null
    } finally {
        runCatching { source.delete() }
    }
}

fun encodeImage(
    context: Context,
    uri: Uri,
    maxBytes: Int = 12_000_000,
    maxDimension: Int = 3000,
): String? = encodeImageBytes(context, uri, maxBytes, maxDimension)?.let { bytes ->
    "data:image/jpeg;base64,${Base64.encodeToString(bytes, Base64.NO_WRAP)}"
}

data class PickedVideo(val bytes: ByteArray, val mime: String, val durationSec: Int)

private fun readCapped(input: InputStream, maxBytes: Int): ByteArray {
    val out = ByteArrayOutputStream()
    val buffer = ByteArray(64 * 1024)
    var total = 0
    while (true) {
        val count = input.read(buffer)
        if (count < 0) break
        total += count
        if (total > maxBytes) throw IllegalArgumentException("Video must be smaller than 30 MB")
        out.write(buffer, 0, count)
    }
    return out.toByteArray()
}

fun readVideo(context: Context, uri: Uri, maxBytes: Int = 30_000_000): PickedVideo {
    val retriever = MediaMetadataRetriever()
    val durationMs = try {
        retriever.setDataSource(context, uri)
        retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
    } catch (e: Exception) {
        throw IllegalArgumentException("Could not read this video", e)
    } finally {
        retriever.release()
    }
    if (durationMs > 61_000L) throw IllegalArgumentException("Video must be 1 minute or less")
    val mime = context.contentResolver.getType(uri)?.takeIf { it.startsWith("video/") } ?: "video/mp4"
    val bytes = context.contentResolver.openInputStream(uri)?.use { readCapped(it, maxBytes) }
        ?: throw IllegalArgumentException("Could not read this video")
    return PickedVideo(bytes, mime, (durationMs / 1000).toInt())
}

@Composable
fun SectionCard(title: String, content: @Composable () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
    ) {
        Column(Modifier.padding(14.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Spacer4()
            content()
        }
    }
}

@Composable
fun CollapsibleSection(
    title: String,
    initiallyExpanded: Boolean = false,
    content: @Composable () -> Unit,
) {
    var expanded by rememberSaveable(title) { mutableStateOf(initiallyExpanded) }
    Card(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
    ) {
        Column(Modifier.fillMaxWidth()) {
            Row(
                Modifier.fillMaxWidth().clickable { expanded = !expanded }.padding(14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    if (expanded) "Hide" else "Open",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            if (expanded) {
                Column(
                    Modifier.fillMaxWidth().padding(start = 14.dp, end = 14.dp, bottom = 14.dp),
                ) {
                    content()
                }
            }
        }
    }
}

@Composable
fun Spacer4() {
    androidx.compose.foundation.layout.Spacer(Modifier.padding(top = 4.dp))
}

@Composable
fun Spacer8() {
    androidx.compose.foundation.layout.Spacer(Modifier.padding(top = 8.dp))
}

@Composable
fun StatusChip(status: String) {
    val color = when (status) {
        "open", "available" -> Color(0xFF2E7D32)
        "bidding", "inspection", "assigned", "in_progress" -> Color(0xFFEF6C00)
        "completed", "accepted" -> Color(0xFF1565C0)
        "cancelled", "rejected", "withdrawn" -> Color(0xFFC62828)
        else -> Color.Gray
    }
    Card(colors = CardDefaults.cardColors(containerColor = color.copy(alpha = 0.14f))) {
        Text(
            status.replace('_', ' ').uppercase(),
            color = color,
            style = MaterialTheme.typography.labelSmall,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
        )
    }
}

@Composable
fun ConnectivityBanner(state: AppState, onSync: () -> Unit) {
    if (state.online && state.pendingCount == 0) return
    Card(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (state.online) Color(0xFFE8F5E9) else Color(0xFFFFF3E0)
        ),
    ) {
        Row(
            Modifier.fillMaxWidth().padding(10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                if (state.online) "${state.pendingCount} action(s) waiting to sync"
                else "Offline mode - actions queued / sent by SMS",
                style = MaterialTheme.typography.bodySmall,
            )
            if (state.online && state.pendingCount > 0) {
                TextButton(onClick = onSync) { Text("Sync now") }
            }
        }
    }
}

@Composable
fun MessageBanner(state: AppState, viewModel: MainViewModel) {
    if (state.message.isBlank()) return
    androidx.compose.runtime.LaunchedEffect(state.message) {
        kotlinx.coroutines.delay(4500)
        viewModel.consumeMessage()
    }
    Card(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
        colors = CardDefaults.cardColors(containerColor = Color(0xFFE3F2FD)),
    ) {
        Row(
            Modifier.fillMaxWidth().padding(10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(state.message, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
            TextButton(onClick = { viewModel.consumeMessage() }) { Text("OK") }
        }
    }
}

@Composable
fun EmptyText(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.bodyMedium,
        color = Color.Gray,
        modifier = Modifier.fillMaxWidth().padding(24.dp),
    )
}

@Composable
fun PrimaryButton(text: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Button(onClick = onClick, modifier = modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp)) {
        Text(text)
    }
}

@Composable
fun PhotoImage(
    url: String,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    contentDescription: String = "Repair request photo",
    contentScale: ContentScale = ContentScale.Fit,
) {
    var picture by remember(url) { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(url) {
        picture = if (url.isBlank()) null else withContext(Dispatchers.IO) {
            runCatching { URL(mediaUrl(url)).openStream().use { BitmapFactory.decodeStream(it) } }.getOrNull()
        }
    }
    picture?.let { bitmap ->
        Image(
            bitmap.asImageBitmap(),
            contentDescription = contentDescription,
            modifier = if (onClick != null) modifier.clickable(onClick = onClick) else modifier,
            contentScale = contentScale,
        )
    }
}

@Composable
fun ZoomablePhoto(url: String, modifier: Modifier = Modifier) {
    var picture by remember(url) { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(url) {
        picture = if (url.isBlank()) null else withContext(Dispatchers.IO) {
            runCatching { URL(mediaUrl(url)).openStream().use { BitmapFactory.decodeStream(it) } }.getOrNull()
        }
    }
    var scale by remember(url) { mutableFloatStateOf(1f) }
    var offset by remember(url) { mutableStateOf(Offset.Zero) }
    Box(modifier, contentAlignment = Alignment.Center) {
        val bitmap = picture
        if (bitmap != null) {
            Image(
                bitmap.asImageBitmap(),
                contentDescription = "Full size photo",
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer(
                        scaleX = scale,
                        scaleY = scale,
                        translationX = offset.x,
                        translationY = offset.y,
                    )
                    .pointerInput(url) {
                        detectTransformGestures { _, pan, zoom, _ ->
                            val next = (scale * zoom).coerceIn(1f, 6f)
                            scale = next
                            offset = if (next > 1f) offset + pan else Offset.Zero
                        }
                    }
                    .pointerInput(url) {
                        detectTapGestures(
                            onDoubleTap = {
                                if (scale > 1f) {
                                    scale = 1f
                                    offset = Offset.Zero
                                } else {
                                    scale = 2.5f
                                }
                            },
                        )
                    },
            )
        }
        if (scale > 1.01f) {
            Surface(
                modifier = Modifier.align(Alignment.BottomEnd).padding(16.dp).clickable {
                    scale = 1f
                    offset = Offset.Zero
                },
                color = Color.Black.copy(alpha = 0.55f),
                shape = RoundedCornerShape(50),
            ) {
                Text(
                    "Reset zoom",
                    color = Color.White,
                    style = MaterialTheme.typography.labelMedium,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                )
            }
        }
    }
}

@Composable
fun LocalPhotoImage(uri: Uri, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    var picture by remember(uri) { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(uri) {
        picture = withContext(Dispatchers.IO) {
            context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it) }
        }
    }
    picture?.let { bitmap ->
        Image(
            bitmap.asImageBitmap(),
            contentDescription = "Selected photo",
            modifier = modifier,
            contentScale = ContentScale.Crop,
        )
    } ?: Surface(modifier = modifier, color = MaterialTheme.colorScheme.surfaceVariant) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text("Photo", style = MaterialTheme.typography.labelSmall)
        }
    }
}

@Composable
fun ProfileImage(url: String, name: String, size: Dp = 56.dp, onClick: (() -> Unit)? = null) {
    var picture by remember(url) { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(url) {
        picture = if (url.isBlank()) null else withContext(Dispatchers.IO) {
            val address = if (url.startsWith("/")) Api.SOCKET_URL.trimEnd('/') + url else url
            runCatching { URL(address).openStream().use { BitmapFactory.decodeStream(it) } }.getOrNull()
        }
    }
    val shape = Modifier.size(size).clip(CircleShape)
        .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
    val loaded = picture
    if (loaded != null) {
        Image(
            loaded.asImageBitmap(),
            contentDescription = "Profile picture",
            modifier = shape,
            contentScale = ContentScale.Crop,
        )
    } else {
        Surface(modifier = shape, shape = CircleShape, color = MaterialTheme.colorScheme.primaryContainer) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(
                    name.trim().take(1).uppercase(),
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                    fontWeight = FontWeight.Bold,
                )
            }
        }
    }
}

@Composable
fun ProfilePhotoDialog(
    url: String,
    name: String,
    onClose: () -> Unit,
    onChangePhoto: (() -> Unit)? = null,
    onRemovePhoto: (() -> Unit)? = null,
) {
    var menuOpen by remember { mutableStateOf(false) }
    Dialog(
        onDismissRequest = onClose,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(Modifier.fillMaxSize(), color = Color.Black) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                PhotoImage(
                    url,
                    Modifier.fillMaxSize().padding(16.dp),
                    contentDescription = if (name.isBlank()) "Profile picture" else "$name profile picture",
                    contentScale = ContentScale.Fit,
                )
                TextButton(
                    onClick = onClose,
                    modifier = Modifier.align(Alignment.TopStart).padding(12.dp),
                ) {
                    Text("Close", color = Color.White)
                }
                if (onChangePhoto != null || onRemovePhoto != null) {
                    Box(Modifier.align(Alignment.TopEnd).padding(4.dp)) {
                        IconButton(onClick = { menuOpen = true }) {
                            Icon(
                                Icons.Default.MoreVert,
                                contentDescription = "Photo options",
                                tint = Color.White,
                            )
                        }
                        DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                            onChangePhoto?.let { action ->
                                DropdownMenuItem(
                                    text = { Text("Change photo") },
                                    onClick = { menuOpen = false; action() },
                                )
                            }
                            onRemovePhoto?.let { action ->
                                DropdownMenuItem(
                                    text = { Text("Remove photo") },
                                    onClick = { menuOpen = false; action() },
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

sealed class MediaItem {
    data class Photo(val url: String) : MediaItem()
    data class Video(val url: String, val mime: String, val durationSec: Int) : MediaItem()
}

fun ServiceRequest.viewerItems(): List<MediaItem> {
    val photos = photo_urls.ifEmpty { listOfNotNull(photo_url.takeIf { it.isNotBlank() }) }
    val videos = videos.ifEmpty {
        if (video_url.isNotBlank()) {
            listOf(RequestVideo(url = video_url))
        } else emptyList()
    }
    return photos.map { MediaItem.Photo(it) } +
        videos.map { MediaItem.Video(it.url, it.mime, it.duration_sec) }
}

@Composable
fun RequestMediaStrip(request: ServiceRequest, modifier: Modifier = Modifier) {
    val items = remember(request.id, request.photo_urls, request.videos, request.photo_url, request.video_url) {
        request.viewerItems()
    }
    var selected by remember(request.id) { mutableStateOf<Int?>(null) }
    if (items.isEmpty()) return

    Row(
        modifier = modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        items.forEachIndexed { index, item ->
            val thumb = Modifier.size(108.dp).clip(RoundedCornerShape(8.dp))
            when (item) {
                is MediaItem.Photo -> Box(thumb.clickable { selected = index }) {
                    PhotoImage(
                        item.url,
                        Modifier.fillMaxSize(),
                        contentDescription = "Photo ${index + 1}",
                        contentScale = ContentScale.Crop,
                    )
                }
                is MediaItem.Video -> Surface(
                    modifier = thumb.clickable { selected = index },
                    shape = RoundedCornerShape(8.dp),
                    color = Color.DarkGray,
                ) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text("▶ Video", color = Color.White, fontWeight = FontWeight.Bold)
                            if (item.durationSec > 0) {
                                Text("${item.durationSec}s", color = Color.White, style = MaterialTheme.typography.labelSmall)
                            }
                        }
                    }
                }
            }
        }
    }
    selected?.let { MediaViewerDialog(items, it) { selected = null } }
}

@Composable
private fun MediaViewerDialog(items: List<MediaItem>, startIndex: Int, onClose: () -> Unit) {
    var index by remember(startIndex) { mutableStateOf(startIndex.coerceIn(items.indices)) }
    Dialog(
        onDismissRequest = onClose,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(Modifier.fillMaxSize(), color = Color.Black) {
            Column(Modifier.fillMaxSize()) {
                Row(
                    Modifier.fillMaxWidth().padding(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        "Media ${index + 1} of ${items.size}" +
                            if (items[index] is MediaItem.Photo) " · pinch or double-tap to zoom" else "",
                        color = Color.White,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(enabled = index > 0, onClick = { index -= 1 }) {
                        Text("◀", color = Color.White)
                    }
                    TextButton(enabled = index < items.lastIndex, onClick = { index += 1 }) {
                        Text("▶", color = Color.White)
                    }
                    TextButton(onClick = onClose) { Text("Close", color = Color.White) }
                }
                Box(Modifier.weight(1f).fillMaxWidth()) {
                    when (val item = items[index]) {
                        is MediaItem.Photo -> ZoomablePhoto(
                            item.url,
                            Modifier.fillMaxSize(),
                        )
                        is MediaItem.Video -> VideoPlayer(item.url)
                    }
                }
                LazyRow(
                    modifier = Modifier.fillMaxWidth().padding(8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    contentPadding = PaddingValues(4.dp),
                ) {
                    itemsIndexed(items) { itemIndex, item ->
                        val border = if (itemIndex == index) Color.White else Color.DarkGray
                        Surface(
                            modifier = Modifier.size(64.dp).clip(RoundedCornerShape(6.dp))
                                .clickable { index = itemIndex },
                            color = border,
                            shape = RoundedCornerShape(6.dp),
                        ) {
                            Box(Modifier.fillMaxSize().padding(2.dp), contentAlignment = Alignment.Center) {
                                when (item) {
                                    is MediaItem.Photo -> PhotoImage(
                                        item.url,
                                        Modifier.fillMaxSize(),
                                        contentDescription = "Photo thumbnail",
                                        contentScale = ContentScale.Crop,
                                    )
                                    is MediaItem.Video -> Text("▶", color = Color.White, fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun VideoPlayer(url: String) {
    val context = LocalContext.current
    var player by remember { mutableStateOf<VideoView?>(null) }
    key(url) {
        AndroidView(
            factory = { ctx ->
                val view = VideoView(ctx)
                val controller = MediaController(ctx)
                controller.setMediaPlayer(view)
                view.setMediaController(controller)
                view.setVideoURI(Uri.parse(mediaUrl(url)))
                player = view
                view.start()
                view
            },
            modifier = Modifier.fillMaxSize(),
        )
    }
    DisposableEffect(url) {
        onDispose {
            player?.stopPlayback()
            player = null
        }
    }
}
