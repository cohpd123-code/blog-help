package com.blogdoumi.app.ui

import kotlinx.coroutines.withContext
import kotlinx.coroutines.Dispatchers
import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.blogdoumi.app.Store
import com.blogdoumi.app.media.Images
import com.blogdoumi.app.media.Reel
import com.blogdoumi.app.model.Post
import com.blogdoumi.app.model.Rules
import kotlin.math.min

/**
 * 릴스 미리보기 (9:16, 모서리 16). 정지 = 장면 0, t=0. store.playKey 가 바뀌면 처음부터 재생:
 * 사진 장면은 다가가기 움직임, 영상 장면은 그 영상의 첫 장면 정지 그림 (미리 뽑기 없음). 끝 카드가 있으면 Rules.cardSec 초.
 */
@Composable
fun ReelView(store: Store, p: Post, widthDp: Int, rec: Int = -1, onScene: (Int) -> Unit = {}) {   // rec ≥ 0 = 녹음 창: 소리 없이, 홀수 = 재생, 짝수 = 첫 장면에서 멈춤. onScene(장면 번호, 끝나면 장면 수+카드)
    val d = p.draft ?: return
    val ctx = LocalContext.current
    var scene by remember { mutableIntStateOf(0) }
    var t by remember { mutableFloatStateOf(0f) }
    var src by remember { mutableStateOf<Bitmap?>(null) }
    var isVideo by remember { mutableStateOf(false) }
    var cx by remember { mutableStateOf<Float?>(null) }
    var tone by remember { mutableStateOf<DoubleArray?>(null) }
    var full by remember { mutableFloatStateOf(1f) }
    val key = if (rec >= 0) rec else store.playKey
    val startKey = remember(p.id, d, p.media) { key }                        // 처음 그릴 때·초안이 바뀔 때는 재생하지 않음

    LaunchedEffect(p.id, d, p.media, key) {
        suspend fun show(i: Int) {
            val m = d.blocks.getOrNull(i)?.let { Reel.sceneMedia(p, d, it) }
            val b = d.blocks.getOrNull(i)
            val bmp = (if (m?.kind == "영상" && m.file.isNotEmpty() && b != null && (b.start ?: 0.0) > 0.0)   // 영상은 고른 시작 지점 그림
                withContext(Dispatchers.IO) { Reel.startFrame(java.io.File(ctx.filesDir, m.file).path, b, m.off) } else null)
                ?: m?.src?.takeIf { it.isNotEmpty() }?.let { Images.load(ctx, it, 1440) }   // 다른 기기 사진은 썸네일로
            val big = withContext(Dispatchers.IO) { Reel.fullOf(ctx, m, bmp) }
            scene = i; t = 0f; src = bmp; full = big; cx = Reel.aimSee(bmp, Reel.aimX(d.blocks.getOrNull(i))); isVideo = m?.kind == "영상" && m.file.isNotEmpty(); tone = Reel.toneSee(bmp, isVideo)
        }
        show(0)
        if (key == startKey || (rec >= 0 && rec % 2 == 0)) return@LaunchedEffect
        val said = if (rec >= 0) null else store.voice.file(p)
        said?.let { store.voice.play(it) }
        val g = if (rec >= 0) -1 else store.musicPlay(store.musicOf(p), vol = if (said != null) .15f else .5f)   // 재생하는 동안 고른 배경 음악을 스피커로, 끝나거나 멈추면 끔
        onScene(0)
        try {
            var t0 = withFrameNanos { it }   // 장면 시계는 하나로 잇는다: 그림을 불러오느라 늦어도 음성·녹음과 어긋나지 않게
            for (i in d.blocks.indices) {
                if (i > 0) { onScene(i); show(i) }
                val sec = Reel.secOf(d.blocks[i])
                while (true) {
                    val e = (withFrameNanos { it } - t0) / 1e9f
                    t = min(e, sec)
                    if (e >= sec) break
                }
                t0 += (sec * 1e9).toLong()
            }
            if (Rules.hasCard(d)) {                                       // 끝 카드 (마지막 장면 그림 위)
                scene = d.blocks.size; t = 0f
                onScene(scene)
                while (true) {
                    val e = (withFrameNanos { it } - t0) / 1e9f
                    t = min(e, Rules.cardSec(d).toFloat())
                    if (e >= Rules.cardSec(d)) break
                }
            }
            onScene(com.blogdoumi.app.media.Voice.spots(d).size)
        } finally {
            if (said != null) store.voice.stop()
            if (g >= 0) store.musicStop(g)
        }
    }

    Canvas(
        Modifier.width(widthDp.dp).aspectRatio(9f / 16f).clip(RoundedCornerShape(16.dp))
            .semantics { contentDescription = "릴스 미리보기" },
    ) {
        val k = size.width / Reel.W
        val sec = d.blocks.getOrNull(scene)?.let { Reel.secOf(it) } ?: 2f
        drawIntoCanvas { c ->
            val nc = c.nativeCanvas
            nc.save()
            nc.scale(k, k)
            Reel.frame(nc, d, scene, src, t, sec, isVideo, cx, tone, full)
            nc.restore()
        }
    }
}
