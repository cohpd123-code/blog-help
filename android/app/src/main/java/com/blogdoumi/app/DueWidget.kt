package com.blogdoumi.app

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.widget.RemoteViews
import com.blogdoumi.app.data.Repo
import com.blogdoumi.app.model.Post
import com.blogdoumi.app.model.Rules
import java.time.LocalDate
import kotlin.concurrent.thread

/** 홈 화면 위젯 (라이브러리 없음): 마감이 가까운 발행 전 글 2건(이름 · D-n) + [새 글]. 누르면 그 글 / 새 글로 앱을 연다 */
class DueWidget : AppWidgetProvider() {
    override fun onUpdate(ctx: Context, mgr: AppWidgetManager, ids: IntArray) {
        val r = goAsync()
        thread { try { render(ctx, Repo(ctx).loadAll()) } finally { r.finish() } }
    }

    companion object {
        fun label(n: Int): String = when {
            n < 0 -> "마감 지남"
            n == 0 -> "D-day"
            else -> "D-$n"
        }

        /** 글이 바뀌면 Store 가, 날짜가 바뀌면 시스템이 부른다 */
        fun render(ctx: Context, posts: List<Post>) {
            val mgr = AppWidgetManager.getInstance(ctx) ?: return
            val ids = mgr.getAppWidgetIds(ComponentName(ctx, DueWidget::class.java))
            if (ids.isEmpty()) return
            val today = LocalDate.now()
            val due = posts.filter { Rules.dday(it, today) != null }.sortedWith(Rules.byDeadline(today)).take(2)
            val v = RemoteViews(ctx.packageName, R.layout.widget)
            val rows = listOf(R.id.w_row1, R.id.w_row2)
            rows.forEachIndexed { k, rid ->
                val p = due.getOrNull(k)
                when {
                    p != null -> {
                        val t = "${Rules.titleOf(p)} · ${label(Rules.dday(p, today) ?: 0)}"
                        v.setTextViewText(rid, t)
                        v.setContentDescription(rid, "$t, 눌러서 열기")
                        v.setOnClickPendingIntent(rid, Notify.openIntent(ctx, p.id, ("w" + p.id).hashCode()))
                    }
                    k == 0 -> {
                        v.setTextViewText(rid, "마감일이 있는 글이 없어요")
                        v.setOnClickPendingIntent(rid, Notify.openIntent(ctx, "", 9001))   // 빈 id = 목록만 열기
                    }
                    else -> v.setTextViewText(rid, "")
                }
            }
            v.setOnClickPendingIntent(R.id.w_new, Notify.openIntent(ctx, null, 9000))
            mgr.updateAppWidget(ids, v)
        }
    }
}
