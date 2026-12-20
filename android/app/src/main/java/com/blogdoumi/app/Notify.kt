package com.blogdoumi.app

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.blogdoumi.app.data.Repo
import com.blogdoumi.app.model.Post
import com.blogdoumi.app.model.Rules
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import kotlin.concurrent.thread

// 폰 알림 (외부 서비스 없이 NotificationManager·AlarmManager 만). 진단 문서 P0-4.
// ① 초안·고치기가 끝났는데 앱이 화면 앞에 없으면 「초안이 다 됐어요」 ② 마감 이틀 전·당일 오전 9시.

/** 알림·위젯이 앱을 열 때 쓰는 extra: 글 id / 새 글 */
const val EXTRA_OPEN = "open"
const val EXTRA_NEW = "new"

object Notify {
    private const val CH_DRAFT = "draft"
    private const val CH_DUE = "due"
    private const val CH_BACKUP = "backup"
    private const val PREF_DUE = "dueIds"   // 예약해 둔 글 id (지워진 글의 알람을 거두려고)

    fun channels(ctx: Context) {
        if (Build.VERSION.SDK_INT < 26) return
        val nm = ctx.getSystemService(NotificationManager::class.java) ?: return
        nm.createNotificationChannel(NotificationChannel(CH_DRAFT, "초안 알림", NotificationManager.IMPORTANCE_DEFAULT))
        nm.createNotificationChannel(NotificationChannel(CH_DUE, "마감 알림", NotificationManager.IMPORTANCE_DEFAULT))
        nm.createNotificationChannel(NotificationChannel(CH_BACKUP, "자동 백업 알림", NotificationManager.IMPORTANCE_LOW))
    }

    /** 앱을 열어 그 글로 가는 PendingIntent (id 가 없으면 새 글) */
    fun openIntent(ctx: Context, id: String?, req: Int): PendingIntent {
        val i = Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        if (id != null) i.putExtra(EXTRA_OPEN, id) else i.putExtra(EXTRA_NEW, true)
        return PendingIntent.getActivity(ctx, req, i, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }

    private fun show(ctx: Context, ch: String, tag: Int, title: String, text: String, id: String) {
        val nm = NotificationManagerCompat.from(ctx)
        if (!nm.areNotificationsEnabled()) return   // 허용 안 했으면 조용히
        channels(ctx)
        val n = NotificationCompat.Builder(ctx, ch)
            .setSmallIcon(R.drawable.ic_note)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(openIntent(ctx, id, tag))
            .setAutoCancel(true)
            .build()
        try { nm.notify(tag, n) } catch (e: SecurityException) { }
    }

    /** 자동 백업을 저장했어요 (조용한 알림, 누르면 앱 목록) */
    fun backupSaved(ctx: Context, n: Int) {
        val nm = NotificationManagerCompat.from(ctx)
        if (!nm.areNotificationsEnabled()) return
        channels(ctx)
        val open = PendingIntent.getActivity(
            ctx, 9001, Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val text = "글 ${n}개를 다운로드 › 블로그도우미 폴더에 저장했어요. 폰을 바꾸면 [불러오기]로 이 파일을 고르세요."
        val b = NotificationCompat.Builder(ctx, CH_BACKUP)
            .setSmallIcon(R.drawable.ic_note)
            .setContentTitle("자동 백업을 저장했어요")
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        try { nm.notify(9001, b) } catch (e: SecurityException) { }
    }

    private fun nameOf(p: Post) = p.i("대상").ifEmpty { if (p.draft?.title.isNullOrEmpty()) "이름 없는 글" else p.draft!!.title }

    /** 초안·고치기 끝 (앱이 화면 앞에 없을 때만 Store 가 부름) */
    fun draftDone(ctx: Context, p: Post) =
        show(ctx, CH_DRAFT, ("d" + p.id).hashCode(), "초안이 다 됐어요", "「${nameOf(p)}」 · 눌러서 확인해 보세요", p.id)

    // ---------- 마감 ----------
    private fun dueIntent(ctx: Context, id: String, day: Int): PendingIntent =
        PendingIntent.getBroadcast(
            ctx, ("$day:$id").hashCode(),
            Intent(ctx, DueReceiver::class.java).putExtra("id", id).putExtra("day", day),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

    /** 마감일이 있고 발행 안 한 글마다 D-2·당일 오전 9시 (지난 시각은 건너뜀). 없어진 글의 알람은 거둔다 */
    fun schedule(ctx: Context, posts: List<Post>) {
        val am = ctx.getSystemService(AlarmManager::class.java) ?: return
        val prefs = Repo.prefsOf(ctx)
        val zone = ZoneId.systemDefault()
        val now = System.currentTimeMillis()
        val keep = HashSet<String>()
        for (p in posts) {
            if (p.url.isNotEmpty()) continue
            val due = Rules.dayDate(p.i("마감일")) ?: continue
            for (d in listOf(2, 0)) {
                val at = due.minusDays(d.toLong()).atTime(LocalTime.of(9, 0)).atZone(zone).toInstant().toEpochMilli()
                if (at <= now) { am.cancel(dueIntent(ctx, p.id, d)); continue }
                am.set(AlarmManager.RTC_WAKEUP, at, dueIntent(ctx, p.id, d))   // 정확 알람 권한이 필요 없는 방식 (몇 분 늦을 수 있음)
                keep += p.id
            }
        }
        for (id in prefs.getStringSet(PREF_DUE, emptySet()).orEmpty() - keep) {
            am.cancel(dueIntent(ctx, id, 2))
            am.cancel(dueIntent(ctx, id, 0))
        }
        prefs.edit().putStringSet(PREF_DUE, keep).apply()
    }

    /** 알람이 울림: 기기에 저장된 글을 다시 읽어 아직 발행 전이고 마감일이 같을 때만 알린다 */
    fun fire(ctx: Context, id: String, day: Int) {
        val p = Repo(ctx).loadAll().find { it.id == id } ?: return
        if (p.url.isNotEmpty()) return
        val due = Rules.dayDate(p.i("마감일")) ?: return
        if (due.minusDays(day.toLong()) != LocalDate.now()) return
        val title = if (day == 2) "마감 이틀 전 · 「${nameOf(p)}」" else "오늘 마감 · 「${nameOf(p)}」"
        show(ctx, CH_DUE, ("$day:$id").hashCode(), title, Rules.trackNote(p).replace("**", ""), id)
    }
}

class DueReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        val id = intent.getStringExtra("id") ?: return
        val day = intent.getIntExtra("day", 0)
        val r = goAsync()
        thread { try { Notify.fire(ctx, id, day) } finally { r.finish() } }
    }
}

/** 재부팅하면 알람이 모두 지워지므로 저장된 글에서 다시 예약 (위젯도 다시 그림) */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED) return
        val r = goAsync()
        thread {
            try {
                val all = Repo(ctx).loadAll()
                Notify.schedule(ctx, all)
                DueWidget.render(ctx, all)
            } finally { r.finish() }
        }
    }
}
