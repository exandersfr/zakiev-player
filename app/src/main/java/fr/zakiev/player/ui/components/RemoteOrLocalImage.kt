package fr.zakiev.player.ui.components

import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import fr.zakiev.player.data.RemoteImageCache
import fr.zakiev.player.data.VideoThumbnailCache
import fr.zakiev.player.ui.theme.ZakievColors

/**
 * Displays a cached TMDB remote image (poster/backdrop/still) when available,
 * seamlessly falling back to the local video frame thumbnail.
 */
@Composable
fun SmartMediaImage(
    remoteUrl: String?,
    localCacheKey: String?,
    localUri: Uri?,
    localFilePath: String?,
    durationMs: Long,
    remoteImageCache: RemoteImageCache,
    thumbnailCache: VideoThumbnailCache,
    modifier: Modifier = Modifier,
    contentScale: ContentScale = ContentScale.Crop,
) {
    var remoteBitmap by remember(remoteUrl) {
        mutableStateOf<Bitmap?>(remoteUrl?.let { remoteImageCache.getCached(it) })
    }
    var localBitmap by remember(localCacheKey) {
        mutableStateOf<Bitmap?>(localCacheKey?.let { thumbnailCache.getCached(it) })
    }

    LaunchedEffect(remoteUrl) {
        if (remoteUrl != null && remoteBitmap == null) {
            remoteBitmap = remoteImageCache.load(remoteUrl)
        }
    }

    LaunchedEffect(localCacheKey, remoteUrl, remoteBitmap) {
        if (remoteBitmap == null && localBitmap == null && localCacheKey != null && localUri != null) {
            localBitmap = thumbnailCache.load(localCacheKey, localUri, localFilePath, durationMs)
        }
    }

    val activeBitmap = remoteBitmap ?: localBitmap
    if (activeBitmap != null) {
        Image(
            bitmap = activeBitmap.asImageBitmap(),
            contentDescription = null,
            contentScale = contentScale,
            modifier = modifier,
        )
    } else {
        Box(
            modifier = modifier.background(ZakievColors.SurfaceElevated),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = Icons.Rounded.Movie,
                contentDescription = null,
                tint = ZakievColors.TextMuted,
                modifier = Modifier.size(24.dp),
            )
        }
    }
}

@Composable
fun RemoteBitmapImage(
    url: String?,
    remoteImageCache: RemoteImageCache,
    modifier: Modifier = Modifier,
    contentScale: ContentScale = ContentScale.Crop,
) {
    var bitmap by remember(url) {
        mutableStateOf<Bitmap?>(url?.let { remoteImageCache.getCached(it) })
    }
    LaunchedEffect(url) {
        if (url != null && bitmap == null) {
            bitmap = remoteImageCache.load(url)
        }
    }
    if (bitmap != null) {
        Image(
            bitmap = bitmap!!.asImageBitmap(),
            contentDescription = null,
            contentScale = contentScale,
            modifier = modifier,
        )
    } else {
        Box(
            modifier = modifier.background(ZakievColors.SurfaceElevated),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = Icons.Rounded.Movie,
                contentDescription = null,
                tint = ZakievColors.TextMuted,
                modifier = Modifier.size(28.dp),
            )
        }
    }
}
