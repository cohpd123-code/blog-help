package com.blogdoumi.app.media

import android.Manifest
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.webkit.MimeTypeMap
import androidx.core.content.ContextCompat
import com.blogdoumi.app.model.Media
import com.blogdoumi.app.model.Rules
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.OutputStream

// 갤러리에 저장 (설계 6.6, 안드로이드안 10장, 서버명세 8.3). 실패하면 예외 → Store 가 문구를 띄운다.
object Gallery {
    private const val ALBUM = "블로그도우미"

    /**
     * items = (k, 사진) — k 는 usedMedia 순서 번호(1부터), 이 순서대로 저장한다.
     * 사진은 다시 인코딩(위치정보 빠짐, 4096 넘으면 축소), 실패하면 원본 그대로(kept++). 영상은 원본 그대로.
     * 반환 = 원본 그대로 저장한 사진 수(kept).
     */
    suspend fun savePhotos(ctx: Context, title: String, items: List<Pair<Int, Media>>): Int = withContext(Dispatchers.IO) {
        var kept = 0
        val base = System.currentTimeMillis()                                   // 갤러리 정렬이 01→02 순서가 되게 k초씩 더함
        for ((k, m) in items) {
            val taken = base + k * 1000L
            val video = m.kind == "영상"
            val bytes = if (video) null else try { Images.jpeg(ctx, m, 4096, 92) } catch (e: Exception) { null }
            if (bytes != null) {
                insert(ctx, Rules.saveName(title, k, m.name, true), "image/jpeg", video = false, movies = false, taken = taken) { it.write(bytes) }
            } else {
                if (!video) kept++
                val src = File(ctx.filesDir, m.file)
                if (!src.isFile) throw IOException("원본 파일이 없어요")
                // 사진·영상을 한 앨범(Pictures/블로그도우미)에 둬서 01, 02… 순서가 한곳에 보이게
                insert(ctx, Rules.saveName(title, k, m.name, false), mimeOf(m.file, video), video = video, movies = false, taken = taken) { o ->
                    src.inputStream().use { it.copyTo(o) }
                }
            }
        }
        kept
    }

    /** 만든 릴스 영상을 Movies/블로그도우미 에 */
    suspend fun saveVideo(ctx: Context, file: File, name: String) = withContext(Dispatchers.IO) {
        insert(ctx, name, "video/mp4", video = true, movies = true, taken = System.currentTimeMillis()) { o ->
            file.inputStream().use { it.copyTo(o) }
        }
    }

    /** 표지 이미지 JPG 를 Pictures/블로그도우미 에 */
    suspend fun saveJpeg(ctx: Context, bytes: ByteArray, name: String) = withContext(Dispatchers.IO) {
        insert(ctx, name, "image/jpeg", video = false, movies = false, taken = System.currentTimeMillis()) { it.write(bytes) }
    }

    /** 자동 백업 파일 이름 (한 파일을 주마다 덮어써서 다운로드 폴더가 쌓이지 않게) */
    const val AUTO_BACKUP = "블로그도우미_자동백업.json"

    /**
     * 자동 백업(S-02): 다운로드/블로그도우미/블로그도우미_자동백업.json 에 쓴다. 전에 만든 파일(old)이 남아 있으면 덮어쓰고, 지워졌으면 새로 만든다.
     * 안드로이드 10+ 는 MediaStore(권한 없음), 8~9 는 저장 권한이 이미 있을 때만 (없으면 예외 → 조용히 다음 기회). 반환 = 다음에 덮어쓸 주소
     */
    suspend fun saveBackup(ctx: Context, text: String, old: String?, name: String = AUTO_BACKUP): String = withContext(Dispatchers.IO) {
        val bytes = text.toByteArray(Charsets.UTF_8)
        if (Build.VERSION.SDK_INT >= 29) {
            val cr = ctx.contentResolver
            if (old != null && old.startsWith("content://")) {
                val ok = runCatching { cr.openOutputStream(Uri.parse(old), "wt")!!.use { it.write(bytes) } }.isSuccess
                if (ok) return@withContext old
            }
            val cv = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, name)
                put(MediaStore.MediaColumns.MIME_TYPE, "application/json")
                put(MediaStore.MediaColumns.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/$ALBUM")
            }
            val uri = cr.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, cv) ?: throw IOException("다운로드 폴더에 넣지 못했어요")
            try {
                (cr.openOutputStream(uri, "wt") ?: throw IOException("쓰지 못했어요")).use { it.write(bytes) }
            } catch (e: Exception) {
                runCatching { cr.delete(uri, null, null) }
                throw e
            }
            return@withContext uri.toString()
        }
        if (needsPermission(ctx)) throw IOException("저장 권한 없음")
        @Suppress("DEPRECATION")
        val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), ALBUM)
        if (!dir.isDirectory && !dir.mkdirs()) throw IOException("저장 폴더를 만들지 못했어요")
        val f = File(dir, name)
        f.writeBytes(bytes)
        MediaScannerConnection.scanFile(ctx, arrayOf(f.path), arrayOf("application/json"), null)
        f.path
    }

    /** API 28 이하이고 저장 권한이 없음 */
    fun needsPermission(ctx: Context): Boolean =
        Build.VERSION.SDK_INT <= 28 &&
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED

    private fun mimeOf(rel: String, video: Boolean): String =
        MimeTypeMap.getSingleton().getMimeTypeFromExtension(rel.substringAfterLast('.', "").lowercase())
            ?: if (video) "video/mp4" else "image/jpeg"

    private fun insert(
        ctx: Context, name: String, mime: String, video: Boolean, movies: Boolean, taken: Long, write: (OutputStream) -> Unit,
    ) {
        val top = if (movies) Environment.DIRECTORY_MOVIES else Environment.DIRECTORY_PICTURES
        if (Build.VERSION.SDK_INT >= 29) {
            val cr = ctx.contentResolver
            val coll = if (video) MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
            else MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
            val cv = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, name)
                put(MediaStore.MediaColumns.MIME_TYPE, mime)
                put(MediaStore.MediaColumns.RELATIVE_PATH, "$top/$ALBUM")
                put(MediaStore.MediaColumns.DATE_TAKEN, taken)
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
            val uri = cr.insert(coll, cv) ?: throw IOException("갤러리에 넣지 못했어요")
            try {
                (cr.openOutputStream(uri) ?: throw IOException("갤러리에 쓰지 못했어요")).use(write)
                cr.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
            } catch (e: Exception) {
                runCatching { cr.delete(uri, null, null) }
                throw e
            }
            return
        }
        // API 26~28: 공용 폴더에 파일로 쓰고 갤러리에 알림 (권한은 Store 가 미리 받음)
        @Suppress("DEPRECATION")
        val dir = File(Environment.getExternalStoragePublicDirectory(top), ALBUM)
        if (!dir.isDirectory && !dir.mkdirs()) throw IOException("저장 폴더를 만들지 못했어요")
        val safe = name.replace(Regex("[\\\\/]"), "_")
        val stem = safe.substringBeforeLast('.')
        val ext = safe.substringAfterLast('.', "")
        var f = File(dir, safe)
        var n = 1
        while (f.exists()) {
            f = File(dir, if (ext.isEmpty()) "$stem ($n)" else "$stem ($n).$ext")
            n++
        }
        try {
            FileOutputStream(f).use(write)
        } catch (e: Exception) {
            f.delete()
            throw e
        }
        f.setLastModified(taken)
        MediaScannerConnection.scanFile(ctx, arrayOf(f.path), arrayOf(mime), null)
    }
}
