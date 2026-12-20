package com.blogdoumi.app.net

import android.content.Context
import java.io.File

/** play 빌드: 업데이트는 구글 플레이가 한다. 앱은 확인·내려받기·설치를 하지 않는다 (설치 권한도 없음) */
object Updater {
    const val ON = false
    suspend fun fetch(): UpdateInfo? = null
    suspend fun download(ctx: Context, url: String, onPct: (Int) -> Unit): File = throw UnsupportedOperationException()
    fun canInstall(ctx: Context): Boolean = false
    fun openInstallSettings(ctx: Context) {}
    fun install(ctx: Context, f: File) {}
}
