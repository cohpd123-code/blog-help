package com.blogdoumi.app

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.Context
import android.content.SharedPreferences
import android.os.Build
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

// 앱이 꺼진 이유 기록 (2026-12-20 '초안 사진을 줄이는 중 튕김' 이 가상 폰에서 재현되지 않아서).
// 자바 오류는 files/last_crash.txt 에 스택을 남기고, 다음 실행 때 안드로이드가 남긴 종료 이유(오류·네이티브 오류·멈춤·메모리 부족)와 합쳐
// 한 번만 보여 준다. 사용자가 [기록 복사] → 클로드에게 붙여 넣으면 원인을 바로 안다. 글·사진 내용은 담지 않는다.
object Crash {
    private const val FILE = "last_crash.txt"

    /** 자바 오류로 꺼질 때 스택을 남기고 원래 처리(앱 종료)로 넘긴다 */
    fun install(ctx: Context) {
        val prev = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e ->
            note(ctx, e, "꺼짐 · 스레드 ${t.name}")
            prev?.uncaughtException(t, e)
        }
    }

    /** 발자국: 지금 하는 단계를 남긴다 (사진 넣기·초안 준비·서버 보냄·릴스 만들기). 꺼진 뒤 기록 창에 마지막 발자국이 나온다 */
    fun step(ctx: Context, what: String) {
        val t = SimpleDateFormat("HH:mm:ss", Locale.KOREA).format(Date())
        ctx.getSharedPreferences("crash", Context.MODE_PRIVATE).edit().putString("step", "$t $what").commit()
    }

    /** 앱은 살았지만 뒤에서 도는 작업이 실패했을 때도 같은 파일에 (마지막 것만) */
    fun note(ctx: Context, e: Throwable, where: String) {
        runCatching { File(ctx.filesDir, FILE).writeText("$where\n${e.stackTraceToString().take(6000)}") }
    }

    /** 지난번에 앱이 비정상으로 꺼졌으면 보여 줄 기록, 아니면 null. 한 번 보여 준 종료는 다시 안 보여 준다 */
    fun lastExit(ctx: Context, prefs: SharedPreferences): String? {
        val f = File(ctx.filesDir, FILE)
        val stack = runCatching { f.takeIf { it.isFile }?.readText() }.getOrNull()
        val sb = StringBuilder()
        if (Build.VERSION.SDK_INT >= 30) runCatching {
            val am = ctx.getSystemService(ActivityManager::class.java)
            val xs = am.getHistoricalProcessExitReasons(ctx.packageName, 0, 3)
            val x = xs.firstOrNull()
            val seen = prefs.getLong("exitSeen", 0L)
            if (x != null && x.timestamp > seen) {
                prefs.edit().putLong("exitSeen", x.timestamp).apply()
                val bad = x.reason in setOf(ApplicationExitInfo.REASON_CRASH, ApplicationExitInfo.REASON_CRASH_NATIVE, ApplicationExitInfo.REASON_ANR,
                    ApplicationExitInfo.REASON_LOW_MEMORY, ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE, ApplicationExitInfo.REASON_INITIALIZATION_FAILURE)
                if (bad) {
                    for ((k, e) in xs.withIndex()) {   // 최근 3번 (순서를 알게)
                        val time = SimpleDateFormat("MM-dd HH:mm:ss", Locale.KOREA).format(Date(e.timestamp))
                        sb.append("${k + 1}) $time · ${reason(e.reason)} · 상태 ${e.importance}${if (e.importance >= 400) "(화면 뒤)" else ""} · PSS ${e.pss / 1024}MB · ${e.description ?: ""}\n")
                    }
                    ctx.getSharedPreferences("crash", Context.MODE_PRIVATE).getString("step", null)?.let { sb.append("마지막 단계: $it\n") }
                    if (x.reason == ApplicationExitInfo.REASON_ANR || x.reason == ApplicationExitInfo.REASON_CRASH_NATIVE)
                        runCatching { x.traceInputStream?.bufferedReader()?.use { r -> sb.append(r.readText().take(4000)).append('\n') } }
                }
            }
        }
        if (stack != null) { sb.append(stack); f.delete() }
        if (sb.isEmpty()) return null
        return "먹놀키 ${BuildConfig.VERSION_NAME}(${BuildConfig.VERSION_CODE}) · 안드로이드 ${Build.VERSION.RELEASE} · ${Build.MANUFACTURER} ${Build.MODEL}\n$sb"
    }

    /** 앱은 멀쩡했고 뒤에서 하던 일만 실패한 기록인가 (note 의 '앱은 계속', 종료 이유 줄 "1)" 없음). '갑자기 꺼졌어요' 라고 잘못 알리지 않게 */
    fun onlyNote(r: String) = "(앱은 계속" in r && r.lineSequence().none { it.startsWith("1)") }

    private fun reason(r: Int) = when (r) {
        ApplicationExitInfo.REASON_CRASH -> "오류(CRASH)"
        ApplicationExitInfo.REASON_CRASH_NATIVE -> "네이티브 오류(CRASH_NATIVE)"
        ApplicationExitInfo.REASON_ANR -> "응답 없음(ANR)"
        ApplicationExitInfo.REASON_LOW_MEMORY -> "메모리 부족(LOW_MEMORY)"
        ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE -> "자원 과다(EXCESSIVE_RESOURCE_USAGE)"
        ApplicationExitInfo.REASON_USER_REQUESTED -> "사용자·설치(USER_REQUESTED)"
        ApplicationExitInfo.REASON_PACKAGE_UPDATED -> "업데이트(PACKAGE_UPDATED)"
        ApplicationExitInfo.REASON_SIGNALED -> "신호(SIGNALED)"
        ApplicationExitInfo.REASON_EXIT_SELF -> "스스로 종료(EXIT_SELF)"
        ApplicationExitInfo.REASON_OTHER -> "기타(OTHER)"
        else -> "기타($r)"
    }
}
