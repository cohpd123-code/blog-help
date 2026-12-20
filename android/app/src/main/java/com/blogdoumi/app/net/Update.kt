package com.blogdoumi.app.net

import android.content.Context
import android.os.Build
import org.json.JSONObject

// 앱 안 업데이트 공통 (내려받기·설치는 direct 빌드의 Updater 만 한다. play 빌드는 플레이가 업데이트)

/** 확인 주소: GitHub 저장소의 app/version.json */
const val VERSION_URL = "https://raw.githubusercontent.com/cohpd123-code/blog-help/main/app/version.json"

/** version.json 의 android 칸 */
data class UpdateInfo(val code: Int, val name: String, val apk: String, val notes: List<String>)

object UpdateJson {
    /** {"android":{"code":9,"name":"3.4","apk":"https://…","notes":["…"]}} → UpdateInfo. 모양이 틀리면 null */
    fun parse(text: String): UpdateInfo? = try {
        val a = JSONObject(text).getJSONObject("android")
        val notes = a.optJSONArray("notes")
        val apk = a.optString("apk")
        UpdateInfo(
            a.getInt("code"), a.optString("name"), apk,
            if (notes == null) emptyList() else (0 until notes.length()).map { notes.optString(it) }.filter { it.isNotBlank() },
        ).takeIf { it.code > 0 && apk.startsWith("https://") }
    } catch (e: Exception) {
        null
    }
}

/** 플레이 스토어에서 설치된 앱이면 true (그때는 direct 빌드라도 업데이트 카드를 숨긴다) */
fun fromPlay(ctx: Context): Boolean = try {
    val who = if (Build.VERSION.SDK_INT >= 30) ctx.packageManager.getInstallSourceInfo(ctx.packageName).installingPackageName
    else @Suppress("DEPRECATION") ctx.packageManager.getInstallerPackageName(ctx.packageName)
    who == "com.android.vending"
} catch (e: Exception) {
    false
}
