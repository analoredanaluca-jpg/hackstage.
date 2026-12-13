package com.example.questsapp.ui

import android.graphics.Matrix
import android.net.Uri
import android.view.TextureView
import androidx.annotation.OptIn
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import com.example.questsapp.R
import kotlin.math.max

/**
 * Video din res/raw care rulează în buclă, fără sunet, umplând zona (center-crop).
 * Partea de jos se topește în culoarea de fundal a aplicației (BG), ca să nu existe o margine vizibilă.
 */
@OptIn(UnstableApi::class)
@Composable
fun HeroVideoBackground(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var firstFrame by remember { mutableStateOf(false) }
    val videoAlpha by animateFloatAsState(if (firstFrame) 1f else 0f, tween(700), label = "heroVideoAlpha")

    val player = remember {
        ExoPlayer.Builder(context).build().apply {
            setMediaItem(MediaItem.fromUri(Uri.parse("android.resource://${context.packageName}/${R.raw.hero_thermal_720_v5}")))
            repeatMode = Player.REPEAT_MODE_ONE
            volume = 0f
            playWhenReady = true
            prepare()
        }
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> player.play()
                Lifecycle.Event.ON_PAUSE -> player.pause()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            player.release()
        }
    }

    Box(modifier.clipToBounds()) {
        AndroidView(
            modifier = Modifier.fillMaxSize().graphicsLayer { alpha = videoAlpha },
            factory = { ctx ->
                TextureView(ctx).also { tv ->
                    var size = VideoSize.UNKNOWN
                    tv.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> tv.centerCrop(size) }
                    player.addListener(object : Player.Listener {
                        override fun onVideoSizeChanged(videoSize: VideoSize) {
                            size = videoSize
                            tv.centerCrop(size)
                        }
                        override fun onRenderedFirstFrame() { firstFrame = true }
                    })
                    player.setVideoTextureView(tv)
                }
            },
        )
        // Întunecare ușoară sus (lizibilitate) + fade complet în BG jos
        Box(
            Modifier.fillMaxSize().background(
                Brush.verticalGradient(
                    0f to BG.copy(alpha = 0.45f),
                    0.35f to BG.copy(alpha = 0.25f),
                    0.6f to BG.copy(alpha = 0.45f),
                    0.82f to BG.copy(alpha = 0.85f),
                    1f to BG,
                )
            )
        )
        // Nisipul aplicației și peste video.
        Box(Modifier.fillMaxSize().grain(APP_GRAIN_ALPHA))
    }
}

private fun TextureView.centerCrop(video: VideoSize) {
    val w = width.toFloat()
    val h = height.toFloat()
    if (w == 0f || h == 0f || video.width == 0 || video.height == 0) return
    val vw = video.width * video.pixelWidthHeightRatio
    val vh = video.height.toFloat()
    val scale = max(w / vw, h / vh)
    setTransform(Matrix().apply { setScale(vw * scale / w, vh * scale / h, w / 2f, h / 2f) })
}
