package com.blogdoumi.app.media

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.media.ExifInterface
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.provider.OpenableColumns
import android.util.LruCache
import android.webkit.MimeTypeMap
import com.blogdoumi.app.model.Media
import com.blogdoumi.app.model.Rules
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

// 사진·영상 넣기와 줄이기 (설계 5.4·6.6, 화면명세 16장). 경로는 늘 filesDir 기준 상대 경로.
object Images {
    private val PHOTO_NAME = Regex("\\.(jpe?g|png|webp|heic|heif)$", RegexOption.IGNORE_CASE)
    private val EXIF_TIME = Regex("^\\d{4}:\\d\\d:\\d\\d \\d\\d:\\d\\d:\\d\\d")
    private val T_FMT: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy:MM:dd HH:mm:ss")

    // 화면용 비트맵 (앱 메모리의 1/8, KB 단위). 여기 든 비트맵은 recycle 하지 않는다(화면이 아직 쓸 수 있음)
    private val cache = object : LruCache<String, Bitmap>((Runtime.getRuntime().maxMemory() / 8 / 1024).toInt()) {
        override fun sizeOf(key: String, value: Bitmap): Int = max(1, value.byteCount / 1024)
    }

    /** 받은 Uri 를 앱 폴더로 복사해 Media 로. 지원 안 하는 종류·복사 실패·사진 썸네일 실패 → null */
    suspend fun importUri(ctx: Context, uri: Uri): Media? = withContext(Dispatchers.IO) {
        val cr = ctx.contentResolver
        val type = runCatching { cr.getType(uri) }.getOrNull() ?: ""
        val shown = runCatching {
            cr.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst() && !c.isNull(0)) c.getString(0) else null
            }
        }.getOrNull()?.takeIf { it.isNotBlank() }
        val kind = when {
            type.startsWith("video/") -> "영상"
            type.startsWith("image/") || (shown != null && PHOTO_NAME.containsMatchIn(shown)) -> "사진"
            else -> return@withContext null                                  // 그 밖 파일은 조용히 무시
        }
        val id = Rules.uid()
        val video = kind == "영상"
        val name = shown ?: if (video) "VID_$id.mp4" else "IMG_$id.jpg"
        val ext = name.substringAfterLast('.', "").lowercase().takeIf { it.matches(Regex("[a-z0-9]{1,5}")) }
            ?: MimeTypeMap.getSingleton().getExtensionFromMimeType(type)?.lowercase()
            ?: if (video) "mp4" else "jpg"
        val rel = "media/$id.$ext"
        val dst = File(ctx.filesDir, rel)
        try {
            dst.parentFile?.mkdirs()
            val input = cr.openInputStream(uri) ?: return@withContext null
            input.use { i -> FileOutputStream(dst).use { o -> i.copyTo(o) } }
        } catch (e: Exception) {
            dst.delete()
            return@withContext null
        }
        val m = Media(id, name, kind, shotTime(dst, video), rel, null)
        val thumb = try {
            val bytes = jpeg(ctx, m, 360, 72)
            val t = File(ctx.filesDir, "thumbs/$id.jpg")
            t.parentFile?.mkdirs()
            t.writeBytes(bytes)
            "thumbs/$id.jpg"
        } catch (e: Exception) {
            if (!video) { dst.delete(); return@withContext null }            // 영상은 썸네일 없어도 넣음
            null
        }
        m.copy(thumb = thumb)
    }

    /** 회전 반영·긴 변 side 이하(키우지 않음) JPEG. 영상은 min(2초, 길이/2) 장면. 위치정보(EXIF)는 빠진다. 실패 시 예외 */
    /** 다른 기기에서 넣어 이 기기에 파일이 없으면 썸네일로 대신 (영상도 썸네일 사진으로, 웹 still) */
    suspend fun jpeg(ctx: Context, m: Media, side: Int, quality: Int): ByteArray = withContext(Dispatchers.IO) {
        if (m.src.isEmpty()) throw IOException("사진 파일이 없어요")
        val f = File(ctx.filesDir, m.src)
        val bmp = if (m.kind == "영상" && m.file.isNotEmpty()) videoFrame(f, side, null) else decodePhoto(f, side)
        try {
            val out = ByteArrayOutputStream()
            if (!bmp.compress(Bitmap.CompressFormat.JPEG, quality, out)) throw IOException("JPEG 만들기 실패")
            out.toByteArray()
        } finally {
            bmp.recycle()
        }
    }

    /** 화면용 비트맵. 영상 파일이면 첫 장면. 못 읽으면 null */
    suspend fun load(ctx: Context, rel: String, maxSide: Int): Bitmap? {
        cached(rel, maxSide)?.let { return it }
        return withContext(Dispatchers.IO) {
            val f = File(ctx.filesDir, rel)
            val b = runCatching { if (isVideoFile(rel)) videoFrame(f, maxSide, 0L) else decodePhoto(f, maxSide) }.getOrNull()
            if (b != null) cache.put("$maxSide|$rel", b)
            b
        }
    }

    /** 이미 읽어 둔 화면용 비트맵 (없으면 null). 화면이 처음 그릴 때 빈 칸이 깜빡이지 않게 */
    fun cached(rel: String?, maxSide: Int): Bitmap? = rel?.let { cache.get("$maxSide|$it") }?.takeIf { !it.isRecycled }

    private fun isVideoFile(rel: String): Boolean =
        MimeTypeMap.getSingleton().getMimeTypeFromExtension(rel.substringAfterLast('.', "").lowercase())?.startsWith("video/") == true

    // ---------- 촬영시각 'YYYY:MM:DD HH:MM:SS' ----------
    private fun shotTime(f: File, video: Boolean): String {
        val t = runCatching { if (video) videoTime(f) else photoTime(f) }.getOrNull()
        return t ?: LocalDateTime.now().format(T_FMT)
    }

    private fun photoTime(f: File): String? {
        val ex = ExifInterface(f.path)
        return listOf(ExifInterface.TAG_DATETIME_ORIGINAL, ExifInterface.TAG_DATETIME)
            .mapNotNull { ex.getAttribute(it)?.trim() }
            .firstOrNull { EXIF_TIME.containsMatchIn(it) && !it.startsWith("0000") }
            ?.substring(0, 19)
    }

    // METADATA_KEY_DATE 예: 20230615T123456.000Z (UTC) → 기기 시간대
    private fun videoTime(f: File): String? {
        val r = MediaMetadataRetriever()
        try {
            r.setDataSource(f.path)
            val s = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DATE) ?: return null
            if (s.length < 15) return null
            val utc = LocalDateTime.parse(s.substring(0, 15), DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss"))
            if (utc.year < 1971) return null                                    // 날짜 없음을 1904년 등으로 주는 폰
            return utc.atZone(ZoneOffset.UTC).withZoneSameInstant(ZoneId.systemDefault()).toLocalDateTime().format(T_FMT)
        } finally {
            r.release()
        }
    }

    // ---------- 디코드 ----------
    /** 사진 디코드: 회전 반영, 긴 변 side 이하(키우지 않음). 실패 시 예외 */
    private fun decodePhoto(f: File, side: Int): Bitmap {
        if (Build.VERSION.SDK_INT >= 28) {
            return ImageDecoder.decodeBitmap(ImageDecoder.createSource(f)) { dec, info, _ ->
                val w = info.size.width
                val h = info.size.height
                val k = min(1.0, side.toDouble() / max(w, h))
                if (k < 1.0) dec.setTargetSize(max(1, (w * k).roundToInt()), max(1, (h * k).roundToInt()))
                dec.allocator = ImageDecoder.ALLOCATOR_SOFTWARE                  // 일반 Canvas·compress 에서 쓰려고
            }
        }
        // API 26~27: inSampleSize 로 대충 줄여 읽고, 정확한 축소와 EXIF 회전은 Matrix 로
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(f.path, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) throw IOException("사진을 읽지 못했어요")
        var sample = 1
        while (max(bounds.outWidth, bounds.outHeight) / (sample * 2) >= side) sample *= 2
        val raw = BitmapFactory.decodeFile(f.path, BitmapFactory.Options().apply { inSampleSize = sample })
            ?: throw IOException("사진을 읽지 못했어요")
        val k = min(1f, side.toFloat() / max(raw.width, raw.height))
        val m = Matrix().apply { setScale(k, k) }
        when (runCatching { ExifInterface(f.path).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL) }.getOrDefault(1)) {
            ExifInterface.ORIENTATION_ROTATE_90 -> m.postRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> m.postRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> m.postRotate(270f)
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> m.postScale(-1f, 1f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> m.postScale(1f, -1f)
            ExifInterface.ORIENTATION_TRANSPOSE -> { m.postRotate(90f); m.postScale(-1f, 1f) }
            ExifInterface.ORIENTATION_TRANSVERSE -> { m.postRotate(-90f); m.postScale(-1f, 1f) }
        }
        if (m.isIdentity) return raw
        val out = Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, m, true)
        if (out !== raw) raw.recycle()
        return out
    }

    /** 영상 한 장면. atMs = null 이면 min(2초, 길이/2). 실패 시 예외 */
    private fun videoFrame(f: File, side: Int, atMs: Long?): Bitmap {
        // 먼저 디코더 하나로 가까운 키프레임을 작게 (Clip.syncFrames: 미디어 서버가 원본 크기 디코더를 따로 만들지 않게). 못 풀면 아래 예전 방식
        runCatching {
            val dur = MediaMetadataRetriever().let { m -> try { m.setDataSource(f.path); m.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L } finally { m.release() } }
            Clip.syncFrames(f.path, listOf((atMs ?: min(2000L, dur / 2)) * 1000), side).firstOrNull()?.second
        }.getOrNull()?.let { return it }
        val r = MediaMetadataRetriever()
        try {
            r.setDataSource(f.path)
            val dur = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            val ms = atMs ?: min(2000L, dur / 2)
            // 초안용 장면(atMs=null)은 그 시각 그대로(CLOSEST), 썸네일은 빠른 키프레임(SYNC)
            val opt = if (atMs == null) MediaMetadataRetriever.OPTION_CLOSEST else MediaMetadataRetriever.OPTION_CLOSEST_SYNC
            // 원본 크기로 풀면 4K·8K HDR 영상은 장면 하나가 수십~수백 MB 라 폰이 앱을 닫는다(2026-12-20 갤럭시 S23+ LOW_MEMORY). 필요한 크기로만 푼다
            val b = (if (Build.VERSION.SDK_INT >= 27) r.getScaledFrameAtTime(ms * 1000, opt, side, side) else r.getFrameAtTime(ms * 1000, opt))
                ?: throw IOException("영상 장면을 읽지 못했어요")
            return scaleDown(b, side)
        } finally {
            r.release()
        }
    }

    /** 긴 변이 side 보다 크면 줄인 새 비트맵(원본은 recycle), 아니면 그대로 */
    internal fun scaleDown(b: Bitmap, side: Int): Bitmap {
        val k = side.toFloat() / max(b.width, b.height)
        if (k >= 1f) return b
        val out = Bitmap.createScaledBitmap(b, max(1, (b.width * k).roundToInt()), max(1, (b.height * k).roundToInt()), true)
        if (out !== b) b.recycle()
        return out
    }
}
