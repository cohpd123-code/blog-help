package com.blogdoumi.app.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.blogdoumi.app.Store
import com.blogdoumi.app.model.K
import com.blogdoumi.app.model.Rules
import com.blogdoumi.app.model.Tip

// 따라하기 (화면명세 19장): 대상에 주황 3dp 둥근 테두리 + 화면 고정 말풍선. 위치·조건·순서는 그대로, 모양만 Material 3. 테두리는 주황(tertiary).

/** 대상 UI 의 화면 위치 (부모에 잘린 사각형, 루트 기준) */
val coachAnchors = mutableStateMapOf<String, Rect>()

/** 대상 UI 의 원래 높이(px) — 화면과 겹치는 높이가 절반 이상인지 판정용 */
private val coachHeights = mutableStateMapOf<String, Int>()

fun Modifier.coach(id: String): Modifier = composed {
    DisposableEffect(id) { onDispose { coachAnchors.remove(id); coachHeights.remove(id) } }
    onGloballyPositioned {
        val r = it.boundsInRoot()
        if (coachAnchors[id] != r) coachAnchors[id] = r   // 같은 값이면 쓰지 않음 (다시 그리기 반복 방지)
        if (coachHeights[id] != it.size.height) coachHeights[id] = it.size.height
    }
}

@Composable
fun CoachLayer(store: Store) {
    var root by remember { mutableStateOf(Size.Zero) }
    val density = LocalDensity.current
    val min = with(density) { 40.dp.toPx() }
    val p = store.cur
    val tab = if (store.tab == "draft" && p?.draft != null) "draft" else "info"

    fun cond(id: String): Boolean = when (id) {   // 화면명세 19장 when
        "new" -> p == null
        "chan", "cal", "type", "guide" -> p != null && tab == "info"
        "photos" -> p != null && p.media.isNotEmpty() && tab == "info"
        "drop" -> p != null && p.media.isEmpty() && tab == "info"
        "feel" -> p != null && tab == "info" && Rules.feeling(p).isEmpty()
        "draft" -> p != null && p.draft == null
        "warns", "blk", "ask" -> p?.draft != null && tab == "draft"
        "ship" -> p?.draft != null
        "shipSteps" -> true
        else -> false
    }

    fun seen(id: String): Rect? {   // 화면과 겹치는 높이가 대상 높이의 절반 이상(또는 40 이상)
        val r = coachAnchors[id] ?: return null
        val full = coachHeights[id] ?: return null
        val over = minOf(r.bottom, root.height) - maxOf(r.top, 0f)
        return if (over > 0f && r.width > 0f && (over >= full / 2f || over >= min)) r else null
    }

    // 옮기기 창이 열려 있으면 아무것도 그리지 않는다 (13단계는 창 안 안내 카드가 맡음 — ShipSheet.kt)
    val off = store.coachOff || store.needLogin || store.shipOpen || root == Size.Zero
    val tips = K.TIPS.filter { it.id != "shipSteps" }
    var rect: Rect? = null
    val tip: Tip? = if (off) null else tips.firstOrNull { t ->
        t.id !in store.coachDone && cond(t.id) && seen(t.id)?.also { rect = it } != null
    }

    Box(Modifier.fillMaxSize().onGloballyPositioned { root = Size(it.size.width.toFloat(), it.size.height.toFloat()) }) {
        val r = rect
        if (tip != null && r != null) CoachBubble(store, tip, r, root, p?.draft?.reels == true)
    }
}

@Composable
private fun BoxScope.CoachBubble(store: Store, tip: Tip, r: Rect, root: Size, reels: Boolean) {
    val ring = MaterialTheme.colorScheme.tertiary   // 주황 = 지금 할 곳
    Canvas(Modifier.fillMaxSize()) {
        val pad = 4.dp.toPx()
        drawRoundRect(
            ring, topLeft = Offset(r.left - pad, r.top - pad), size = Size(r.width + 2 * pad, r.height + 2 * pad),
            cornerRadius = CornerRadius(12.dp.toPx()), style = Stroke(3.dp.toPx()),
        )
    }
    val n = K.TIPS.indexOf(tip) + 1
    val last = n == K.TIPS.size
    val text = if (reels) tip.textReels ?: tip.text else tip.text
    val atBottom = r.center.y < root.height / 2   // 대상이 위쪽 절반이면 말풍선은 아래
    Surface(
        Modifier.align(if (atBottom) Alignment.BottomCenter else Alignment.TopCenter)
            .then(if (atBottom) Modifier.navigationBarsPadding().padding(bottom = 12.dp) else Modifier.statusBarsPadding().padding(top = 64.dp))
            .padding(horizontal = 12.dp).widthIn(max = 360.dp).fillMaxWidth()
            .pointerInput(Unit) { detectTapGestures { } }   // 말풍선 뒤 화면이 눌리지 않게
            .semantics { paneTitle = "따라하기" },
        shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surfaceContainerHighest, shadowElevation = 3.dp,
    ) {
        Column(Modifier.padding(start = 16.dp, end = 12.dp, top = 14.dp, bottom = 6.dp)) {
            Text("따라하기 $n / ${K.TIPS.size}", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(text, Modifier.padding(top = 4.dp, bottom = 4.dp), style = MaterialTheme.typography.bodyMedium)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                TextButton({ store.coachOffNow() }) { Text("따라하기 끄기") }
                val label = if (last) "끝" else if (tip.go) "건너뛰기" else "다음"
                if (tip.go) TextButton({ store.coachNext(tip.id) }) { Text(label) } else FilledTonalButton({ store.coachNext(tip.id) }) { Text(label) }
            }
        }
    }
}
