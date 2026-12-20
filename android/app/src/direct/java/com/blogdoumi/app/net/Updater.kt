package com.blogdoumi.app.net

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/**
 * direct 빌드: GitHub 의 version.json 으로 새 버전을 알아보고, APK 를 cacheDir/update/blogdoumi.apk 로 받아 설치 화면을 연다.
 * 같은 서명이라 덮어 설치되고 글은 남는다. 외부 라이브러리 없이 HttpURLConnection 만.
 */
object Updater {
    const val ON = true

    private fun open(url: String, timeout: Int): HttpURLConnection {
        // GitHub 릴리스는 다른 주소로 넘겨주므로 https 끼리 직접 따라간다 (최대 5번)
        var u = url
        repeat(6) {
            val c = URL(u).openConnection() as HttpURLConnection
            c.instanceFollowRedirects = false
            c.connectTimeout = timeout
            c.readTimeout = timeout
            c.useCaches = false
            val code = c.responseCode
            if (code in 300..399) {
                val next = c.getHeaderField("Location") ?: throw IOException("no location")
                c.disconnect()
                u = URL(URL(u), next).toString()
                if (!u.startsWith("https://")) throw IOException("not https")
            } else if (code in 200..299) return c
            else { c.disconnect(); throw IOException("http $code") }
        }
        throw IOException("too many redirects")
    }

    /** 실패하면 예외 (부르는 쪽이 조용히 넘김) */
    suspend fun fetch(): UpdateInfo? = withContext(Dispatchers.IO) {
        val c = open(VERSION_URL + "?t=" + System.currentTimeMillis() / 60_000, 15_000)   // 1분 단위로 캐시 피하기
        try {
            UpdateJson.parse(c.inputStream.use { String(it.readBytes(), Charsets.UTF_8) })
        } finally {
            c.disconnect()
        }
    }

    /** onPct 는 IO 스레드에서 0~100 (바뀔 때만) */
    suspend fun download(ctx: Context, url: String, onPct: (Int) -> Unit): File = withContext(Dispatchers.IO) {
        val dir = File(ctx.cacheDir, "update").apply { mkdirs() }
        val tmp = File(dir, "blogdoumi.part")
        val dst = File(dir, "blogdoumi.apk")
        tmp.delete()
        val c = open(url, 30_000)
        try {
            val total = c.contentLengthLong
            var got = 0L
            var last = -1
            c.inputStream.use { i ->
                tmp.outputStream().use { o ->
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        val n = i.read(buf)
                        if (n < 0) break
                        o.write(buf, 0, n)
                        got += n
                        val pct = if (total > 0) (got * 100 / total).toInt().coerceIn(0, 100) else 0
                        if (pct != last) { last = pct; onPct(pct) }
                    }
                }
            }
            if (got < 100_000 || (total > 0 && got != total)) throw IOException("short")
            dst.delete()
            if (!tmp.renameTo(dst)) throw IOException("rename")
            dst
        } catch (e: Exception) {
            tmp.delete()
            throw e
        } finally {
            c.disconnect()
        }
    }

    /** '이 출처 허용'이 켜져 있나 (안드로이드 8+) */
    fun canInstall(ctx: Context): Boolean = Build.VERSION.SDK_INT < 26 || ctx.packageManager.canRequestPackageInstalls()

    fun openInstallSettings(ctx: Context) {
        runCatching {
            ctx.startActivity(
                Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + ctx.packageName)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        }
    }

    fun install(ctx: Context, f: File) {
        val uri = FileProvider.getUriForFile(ctx, ctx.packageName + ".files", f)
        ctx.startActivity(
            Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/vnd.android.package-archive")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK),
        )
    }
}
