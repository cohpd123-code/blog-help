package com.blogdoumi.app.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.blogdoumi.app.Store
import com.blogdoumi.app.model.K
import com.blogdoumi.app.model.Post
import com.blogdoumi.app.model.Rules
import com.blogdoumi.app.model.RulesJs

// 8.5 계획 화면 조각 (웹 rhythmHtml·monthDlg·myInsta·attachLi·statsBox 그대로): 발행 리듬 · 월간 돌아보기 · 글 끝 인스타 안내 · 필수 첨부 · 성과

/** G-02 목록 위 발행 리듬 (발행한 글이 있을 때만) */
@Composable
fun RhythmCard(store: Store, enabled: Boolean = true) {
    if (store.posts.none { it.url.isNotEmpty() }) return
    val r = store.rhythm ?: return   // 3.7: rules.js 결과를 Store 가 발행 글이 바뀔 때만 다시 계산
    val cs = MaterialTheme.colorScheme
    Column {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(boldText("이번 주 블로그 **${r.blog}편** · 릴스\u00A0**${r.reels}편**"), Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
            LineButton("성과 보기", enabled) { store.monthOpen = Rules.kst(System.currentTimeMillis()).take(7) }
        }
        if (r.warnBlog) Text("블로그를 2주 넘게 쉬었어요. 짧은 글 하나라도 올리면 블로그 지수가 유지돼요", Modifier.padding(top = 4.dp), color = cs.error, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.W700)
    }
}

/** 분야별 마지막 발행일 (예전엔 목록 위 카드 안, 2026-12-28 성과 보기로 옮김) */
@Composable
fun LastByArea(store: Store) {
    val last = store.rhythm?.last?.takeIf { it.isNotEmpty() } ?: return
    Paper(pad = 12.dp) {
        Text("분야별 마지막 발행일", fontWeight = FontWeight.W700)
        last.entries.sortedByDescending { it.value }.forEach { (a, d) ->
            Row(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                Text(a, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                Text("${d.substring(5, 7).toInt()}/${d.substring(8, 10).toInt()}", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.W700)
            }
        }
    }
}

/** G-04 블로그 글 끝 인스타 안내 계정 */
@Composable
fun MyInstaDialog(store: Store) {
    var v by remember { mutableStateOf(store.myInsta.ifEmpty { if (store.igUser.isNotEmpty()) "@" + store.igUser else "" }) }
    AlertDialog(
        onDismissRequest = { store.myInstaOpen = false },
        title = { Text("블로그 글 끝 인스타 안내") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(boldText("넣으면 새 블로그 초안 끝에 **🎬 짧은 영상 후기는 인스타에도 올려요 → @내계정** 한 줄이 들어가요. 블로그 독자가 인스타도 팔로우하게 하는 길이에요."), style = MaterialTheme.typography.bodyMedium)
                OutlinedTextField(v, { v = it }, Modifier.fillMaxWidth(), label = { Text("내 인스타 계정") }, placeholder = { Text("@내계정") }, singleLine = true)
                HintText("인스타 프로필 링크에는 내 블로그 주소를 넣어 두세요 (서로 이어지게).")
                if (store.myInsta.isNotEmpty()) TextButton({ store.myInstaOff() }) { Text("끄기", color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = { Button({ store.myInstaSave(v) }) { Text("저장") } },
        dismissButton = { TextButton({ store.myInstaOpen = false }) { Text("닫기") } },
    )
}

/** B-04 가이드 필수 첨부 체크 (가이드에 있을 때만) */
@Composable
fun AttachChecks(store: Store, p: Post) {
    val a = Rules.attachList(p.info)
    if (a.isEmpty()) return
    Column(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text("가이드 필수 첨부 확인", style = MaterialTheme.typography.titleMedium)
        Text(
            boldText("체험단 가이드가 꼭 넣으라고 한 것이에요. 넣었으면 체크하세요." + if ("지도" in a) " 지도는 네이버 위쪽 **[장소]** 버튼으로 넣어요." else ""),
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        a.forEach { x -> CheckLine("$x 넣었어요", x in p.attached) { store.toggleAttach(x, it) } }
    }
    HorizontalDivider()
}

/** G-01 성과: 조회수 · 인스타 성과 불러오기 · 업체 결과 보고 문구 · (광고 릴스) 유료 파트너십 레이블 체크 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun StatsBox(store: Store, p: Post) {
    if (p.url.isEmpty()) return
    val reel = p.draft?.reels == true
    val s = p.stats
    var v by remember(p.id, s?.views) { mutableStateOf(s?.views?.toString() ?: "") }
    Column(Modifier.fillMaxWidth().padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                v, { v = it }, Modifier.weight(1f), label = { Text("조회수") }, singleLine = true,
                placeholder = { Text(if (reel) "인스타 인사이트" else "블로그 앱 [통계]") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            )
            Spacer(Modifier.width(8.dp))
            OutlinedButton({ store.saveViews(v) }) { Text("저장") }
        }
        if (reel && p.draft!!.notice.isNotEmpty() && p.i("유형") != "쿠팡") {   // 평가 V02 3단계: 조회수 칸 아래 (웹 labelOk)
            CheckLine("인스타 앱에서 유료 파트너십 레이블을 켰어요 (릴스 [⋯] → 수정)", (p.labelOk ?: 0L) > 0L || p.after["label"] == true) { store.setLabelOk(it) }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (store.igOn && Rules.igHas(p)) OutlinedButton({ store.igStats() }, enabled = !store.igStatsBusy) { Text(if (store.igStatsBusy) "불러오는 중…" else "인스타 성과 불러오기") }
            if (p.i("유형") in K.GUIDE) OutlinedButton({ store.copyReport() }) { Text("업체 결과 보고 문구") }
        }
        if (s?.reach != null) HintText(
            "도달 ${s.reach} · 저장 ${s.saved ?: "-"} · 보내기 ${s.shares ?: "-"}" + (s.watch?.let { " · 평균 시청 ${it}초" } ?: "") + (s.at?.let { " (${Rules.kst(it)} 기준)" } ?: ""),
        )
        HintText("발행 7일 뒤 ${if (store.igOn && Rules.igHas(p)) "[인스타 성과 불러오기]를 한 번 더 누르면" else "조회수를 적어 두면"} [성과 보기]가 잘 되는 분야를 알려 줘요.")
    }
}

@Composable
private fun CheckLine(text: String, on: Boolean, set: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(MaterialTheme.shapes.small).clickable(role = Role.Checkbox) { set(!on) },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(on, null)
        Spacer(Modifier.width(4.dp))
        Text(text, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.W600)
    }
}
