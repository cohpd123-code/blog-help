package com.blogdoumi.app.media

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PointF
import android.graphics.Rect
import android.graphics.RectF
import android.media.FaceDetector
import com.blogdoumi.app.model.Media
import com.blogdoumi.app.model.Rules
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import kotlin.math.max
import kotlin.math.roundToInt

// 사진 손보기: 표지 이미지(P1-10) · 얼굴 흐리기(P2). 외부 라이브러리 없이 Canvas·android.media.FaceDetector 만.
object Photo {
    private fun decode(bytes: ByteArray): Bitmap =
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inMutable = true })
            ?: throw IOException("사진을 읽지 못했어요")

    private fun jpg(b: Bitmap, q: Int): ByteArray {
        val o = ByteArrayOutputStream()
        if (!b.compress(Bitmap.CompressFormat.JPEG, q, o)) throw IOException("JPEG 만들기 실패")
        return o.toByteArray()
    }

    /**
     * 대표 사진 위에 글씨(흰 굵은 글씨 + 검은 테두리, 릴스 자막과 같은 Reel.say)를 얹은 표지.
     * 블로그 1080×1080, 릴스 1080×1920. Reel 좌표(가로 720)로 그리고 1.5배로 키운다.
     */
    suspend fun cover(ctx: Context, m: Media, text: String, reels: Boolean): ByteArray = withContext(Dispatchers.Default) {
        val src = decode(Images.jpeg(ctx, m, 2048, 95))
        val vh = if (reels) Reel.H.toFloat() else Reel.W.toFloat()
        val out = Bitmap.createBitmap(1080, (vh * 1.5f).roundToInt(), Bitmap.Config.ARGB_8888)
        try {
            val c = Canvas(out)
            c.scale(1.5f, 1.5f)
            c.drawColor(Color.BLACK)
            val vw = Reel.W.toFloat()
            val s = max(vw / src.width, vh / src.height)
            val dw = src.width * s
            val dh = src.height * s
            c.drawBitmap(src, null, RectF((vw - dw) / 2, (vh - dh) / 2, (vw + dw) / 2, (vh + dh) / 2), Paint(Paint.FILTER_BITMAP_FLAG))
            if (text.isNotBlank()) Reel.say(c, text.trim(), vh * 0.5f, 1f)
            jpg(out, 92)
        } finally {
            src.recycle()
            out.recycle()
        }
    }

    /** 얼굴 칸 (detect 좌표, 이마~턱까지 넉넉히) */
    internal fun faceBox(mx: Float, my: Float, eyes: Float): RectF =
        RectF(mx - eyes * 1.6f, my - eyes * 1.8f, mx + eyes * 1.6f, my + eyes * 2.4f)

    /**
     * 사진 속 얼굴을 찾아 그 자리를 모자이크로 덮은 새 JPG 를 만든다 (원본 파일은 그대로 둠).
     * 돌려줌 = 새 id 의 새 사진 (id 가 같으면 흐리기 전 사진을 이미 받은 다른 기기가 다시 받지 않는다, 평가 V05 P0-3).
     * 글과 초안에는 Rules.swapMedia 로 바꿔 끼운다. 얼굴이 없으면 null.
     */
    suspend fun blurFaces(ctx: Context, m: Media): Media? = withContext(Dispatchers.Default) {
        val img = decode(Images.jpeg(ctx, m, 2400, 95))
        try {
            // 찾기용: 긴 변 1024 이하, 너비 짝수, RGB_565 (FaceDetector 조건)
            val k = minOf(1f, 1024f / max(img.width, img.height))
            var w = max(2, (img.width * k).roundToInt())
            if (w % 2 == 1) w--
            val h = max(1, (img.height * k).roundToInt())
            val small = Bitmap.createScaledBitmap(img, w, h, true).copy(Bitmap.Config.RGB_565, false)
            val found = arrayOfNulls<FaceDetector.Face>(12)
            val n = try { FaceDetector(w, h, found.size).findFaces(small, found) } finally { small.recycle() }
            val faces = found.take(n).filterNotNull().filter { it.confidence() >= 0.3f }
            if (faces.isEmpty()) return@withContext null
            val c = Canvas(img)
            val sx = img.width.toFloat() / w
            val sy = img.height.toFloat() / h
            val pt = PointF()
            for (f in faces) {
                f.getMidPoint(pt)
                val b = faceBox(pt.x, pt.y, f.eyesDistance())
                val r = Rect(
                    (b.left * sx).roundToInt().coerceIn(0, img.width - 1), (b.top * sy).roundToInt().coerceIn(0, img.height - 1),
                    (b.right * sx).roundToInt().coerceIn(1, img.width), (b.bottom * sy).roundToInt().coerceIn(1, img.height),
                )
                if (r.width() < 2 || r.height() < 2) continue
                // 모자이크: 얼굴 칸을 가로 8칸 정도로 줄였다가 각지게 다시 키운다 (알아볼 수 없게)
                val part = Bitmap.createBitmap(img, r.left, r.top, r.width(), r.height())
                val th = max(1, (8f * r.height() / r.width()).roundToInt())
                val tiny = Bitmap.createScaledBitmap(part, 8, th, true)
                c.drawBitmap(tiny, null, r, Paint())   // 필터 없이 = 각진 모자이크
                tiny.recycle()
                part.recycle()
            }
            val id = Rules.uid()
            val rel = "media/${id}_blur.jpg"
            val f = File(ctx.filesDir, rel)
            f.parentFile?.mkdirs()
            f.writeBytes(jpg(img, 92))
            val nm = m.copy(id = id, file = rel, thumb = null, remote = false, th = false, gone = false, noUp = false)
            val thumb = "thumbs/${id}_blur.jpg"
            File(ctx.filesDir, thumb).apply { parentFile?.mkdirs() }.writeBytes(Images.jpeg(ctx, nm, 360, 72))
            nm.copy(thumb = thumb)
        } finally {
            img.recycle()
        }
    }
}
