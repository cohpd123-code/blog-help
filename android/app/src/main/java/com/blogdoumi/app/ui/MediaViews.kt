package com.blogdoumi.app.ui

import android.graphics.Bitmap
import android.net.Uri
import android.widget.MediaController
import android.widget.VideoView
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import com.blogdoumi.app.media.Images
import java.io.File

/** 앱 폴더의 사진(또는 영상 첫 장면)을 긴 변 maxSide 로 읽어 보여 준다. 없거나 못 읽으면 빈 상자 */
@Composable
fun MediaImage(rel: String?, maxSide: Int, modifier: Modifier = Modifier, crop: Boolean = true) {
    val ctx = LocalContext.current
    var bmp by remember(rel, maxSide) { mutableStateOf<Bitmap?>(Images.cached(rel, maxSide)) }
    LaunchedEffect(rel, maxSide) {
        if (bmp == null && rel != null) bmp = Images.load(ctx, rel, maxSide)
    }
    val b = bmp
    if (b == null) {
        Box(modifier)
        return
    }
    val img = remember(b) { b.asImageBitmap() }
    Image(img, contentDescription = null, modifier = modifier, contentScale = if (crop) ContentScale.Crop else ContentScale.Fit)
}

/** 초안 속 영상 재생: 플랫폼 VideoView + 기본 재생 막대 */
@Composable
fun VideoBox(rel: String, modifier: Modifier = Modifier) {
    val ctx = LocalContext.current
    AndroidView(
        factory = { c ->
            VideoView(c).apply {
                val mc = MediaController(c)
                mc.setAnchorView(this)
                setMediaController(mc)
                setOnPreparedListener { seekTo(1) }                              // 검은 화면 대신 첫 장면이 보이게
            }
        },
        update = { v ->
            if (v.tag != rel) {
                v.tag = rel
                v.setVideoURI(Uri.fromFile(File(ctx.filesDir, rel)))
            }
        },
        onRelease = { it.stopPlayback() },
        modifier = modifier,
    )
}
