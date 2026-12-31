package com.blogdoumi.app.ui

import android.net.Uri
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.RadioButton
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.zIndex
import kotlin.math.floor
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.blogdoumi.app.Store
import com.blogdoumi.app.model.K
import com.blogdoumi.app.model.Post
import com.blogdoumi.app.model.Rules
import java.time.Instant
import java.time.ZoneOffset

// 화면 C — 정보·사진 탭. 순서(3.5): 올릴 곳·글 종류·세부 칸 → 사진·촬영 팁·가게(가이드) → 느낀 점 → 질문·내 말투

private val CHAN_LABEL = listOf("블로그", "릴스", "둘 다")
private val CHAN_DESC = listOf("네이버 블로그 글", "인스타 릴스·캡션", "블로그 + 릴스 한 번에")

@Composable
internal fun InfoPane(store: Store, p: Post) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        // 3.5 (웹 infoPane, 사용자 결정): 올릴 곳·글 종류·세부 칸(맨 위, 기본 펼침) → 사진(+가게·가이드) → 느낀 점 → 질문(+내 말투)
        Settings(store, p)
        Photos(store, p)
        Feel(store, p)
        QaBlock(p, store)
    }
}

@Composable
private fun Sect(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Paper(modifier) { Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) { content() } }
}

/** 접는 줄: 글자 + 펼침 화살표 */
@Composable
private fun FoldRow(text: String, open: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().defaultMinSize(minHeight = 48.dp).clip(MaterialTheme.shapes.small)
            .clickable(role = Role.Button, onClickLabel = if (open) "접기" else "펼치기", onClick = onClick),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text, Modifier.weight(1f), style = MaterialTheme.typography.labelLarge)
        Icon(Ic.chevronDown, null, Modifier.rotate(if (open) 180f else 0f), tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** 사진이 0장일 때 큰 점선 상자: 누르면 갤러리 (웹 .drop) */
@Composable
private fun DropBox(store: Store) {
    val cs = MaterialTheme.colorScheme
    Column(
        Modifier.fillMaxWidth().defaultMinSize(minHeight = 150.dp).clip(MaterialTheme.shapes.medium).background(C.paper)
            .dashed(cs.outline, 14.dp).clickable(role = Role.Button) { store.pick() }.coach("drop").padding(20.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterVertically),
    ) {
        Icon(Ic.image, null, Modifier.size(30.dp), tint = cs.onSurface)
        Text("사진·영상 고르기", style = MaterialTheme.typography.titleMedium)
        Text("여러 장을 한 번에 골라도 돼요", style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant, textAlign = TextAlign.Center)
    }
}

/** 정보 아이콘 + 작은 안내 글 */
@Composable
private fun InfoNote(text: String) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Icon(Ic.info, null, Modifier.padding(top = 1.dp).size(16.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        HintText(text, Modifier.weight(1f))
    }
}

// ① 사진·영상 + 촬영 팁
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Photos(store: Store, p: Post) {
    val need = Rules.needPhotos(p)
    Sect {
        SectionTitle(
            "사진·영상",
            right = if (need > 0) "가이드 기준 ${Rules.num(p.info["최소사진수"])}장 · ${need}장 더 필요"
            else if (p.media.isNotEmpty()) "${p.media.size}개 · 촬영 순서" else "글 순서대로 들어가요",
            rightColor = if (need > 0) MaterialTheme.colorScheme.error else Color.Unspecified,
        )
        if (p.media.isEmpty()) DropBox(store) else PhotoGrid(store, p)   // 사진이 없으면 큰 점선 상자 하나
        val sel = store.mSel
        val m = sel?.let { p.media.getOrNull(it) }
        if (sel != null && m != null) {
            HintText("**${sel + 1}번**을 옮기려면 넣을 자리의 사진을 누르세요.")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton({ store.mdel() }) {
                    Icon(Ic.x, null, Modifier.size(18.dp))
                    Spacer(Modifier.size(6.dp))
                    Text("이 ${m.kind} 빼기")
                }
                // 아이 얼굴 등: 찾은 얼굴을 모자이크한 새 사진으로 바꿔 끼움 (사진만)
                if (m.kind == "사진") OutlinedButton({ store.blurFace() }) { Text("얼굴 흐리게") }
            }
        } else if (p.media.size > 1) {
            HintText("순서를 바꾸려면 옮길 사진을 누르고, 넣을 자리의 사진을 누르세요. 길게 눌러 끌어도 돼요.")
        }
        val area = Rules.areaOf(p.info)
        K.SHOTS[area]?.let { shots ->   // 분야별 촬영 팁 (웹 SHOTS). 사진이 없으면 펼친 채 시작
            var open by remember(p.id, area) { mutableStateOf(p.media.isEmpty()) }
            Column {
                FoldRow("$area 촬영 팁 — 이렇게 찍어 두면 글이 쉬워져요", open) { open = !open }
                if (open) HintText(shots.joinToString("\n") { "· $it" }, Modifier.padding(bottom = 4.dp))
            }
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        Target(store, p)
    }
}

// 사진 카드 아래쪽 가게·제품: 작은 제목 → 이름 → 가이드 붙여넣기 → 채운 칸 줄([고치기]) → 내돈내산 안내 → 마감일 달력 (웹 .subhead)
@Composable
private fun Target(store: Store, p: Post) {
    val t = p.i("유형")
    val guide = t in K.GUIDE
    val got = Rules.showOf(p).filter { p.i(it).isNotEmpty() }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.Bottom) {
            Text(if (guide) "가이드" else if (t == "쿠팡") "제품" else "가게·제품", style = MaterialTheme.typography.titleSmall)
            Text(
                if (got.isNotEmpty()) "자동으로 채운 칸 ${got.size}개" else if (guide) "붙여넣으면 칸이 저절로 채워져요" else "이름만 적어도 돼요",
                Modifier.weight(1f), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        val name = K.FIELDS.getValue("대상")
        FieldBox(store, "대상", name[0], if (guide) "가이드를 붙여넣으면 저절로 채워져요" else name[1])
        if (guide) {
            val paste: @Composable () -> Unit = {
                Icon(Ic.paste, null, Modifier.size(20.dp))
                Spacer(Modifier.size(8.dp))
                Text("복사해 둔 가이드 붙여넣기")
            }
            val mod = Modifier.fillMaxWidth().defaultMinSize(minHeight = 52.dp).coach("guide")
            if (got.isEmpty()) Button({ store.pasteGuide() }, mod) { paste() } else OutlinedButton({ store.pasteGuide() }, mod) { paste() }
            HintText("체험단 캠페인 화면을 **업체 소개부터 가이드까지 통째로** 복사한 뒤 누르세요. 버튼이 안 되면 아래 칸에 길게 눌러 붙여넣으세요.")
            GuidePasteBox(store, p)
        }
        if (got.isNotEmpty()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    got.joinToString(" · ") { K.FIELDS.getValue(it)[0] + " ✓" }, Modifier.weight(1f),
                    style = MaterialTheme.typography.bodyMedium, color = C.ok,
                )
                TextButton({ store.openSet() }) { Text("고치기") }
            }
        }
        if (t == "내돈내산") {
            InfoNote("내 돈으로 간 곳이라 [협찬] 표시는 넣지 않아요. **할인·서비스를 받았다면 아래 세부 칸 '제공받은 것'에 적어 주세요.**")
        }
        CalChip(store, p)
    }
}

// ④ 느낀 점
@OptIn(ExperimentalLayoutApi::class, ExperimentalFoundationApi::class)
@Composable
private fun Feel(store: Store, p: Post) {
    val bring = remember { BringIntoViewRequester() }
    val firstChip = remember { FocusRequester() }
    var seen by remember { mutableIntStateOf(store.feelFocus) }   // 처음 그릴 때는 움직이지 않음
    LaunchedEffect(store.feelFocus) {
        if (store.feelFocus != seen) {
            seen = store.feelFocus
            bring.bringIntoView()
            runCatching { firstChip.requestFocus() }
        }
    }
    Sect {
        SectionTitle("느낀 점", Modifier.coach("feel").bringIntoViewRequester(bring), right = "체크만 해도 돼요")
        val chips = K.FEEL[Rules.areaOf(p.info)] ?: K.FEEL.getValue("")
        val all = chips + p.chips.filter { it !in chips }   // 분야를 바꿔도 고른 칩은 남김
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            all.forEachIndexed { i, c ->
                Pick(c, c in p.chips, radio = false, onClick = { store.toggleChip(c) }, modifier = if (i == 0) Modifier.focusRequester(firstChip) else Modifier)
            }
        }
        FieldInput(
            p.i("느낌"), { store.setText("느낌", it) }, "직접 적기",
            "더 하고 싶은 말, 가격·메뉴처럼 아는 사실을 적어 주세요. 키보드의 마이크 버튼을 누르면 말로 적을 수 있어요.",
            p.id, multiline = true,
        )
        HintText("AI 는 여기 적은 것과 사진에 보이는 것만 써요. 아쉬운 점도 한 가지 적어 주면 글이 더 믿음직해져요.")
    }
}

/** ⑤ 인터뷰 질문 (웹 #qa): 답한 만큼 글이 길어진다. 빈칸은 글에 안 들어감. [질문에 답하러 가기]로 오면 첫 빈칸에 포커스 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun QaBlock(p: Post, store: Store) {
    val qs = Rules.questions(p)
    val bring = remember { BringIntoViewRequester() }
    val first = remember { FocusRequester() }
    var seen by remember { mutableIntStateOf(store.qaFocus) }
    LaunchedEffect(store.qaFocus) {
        if (store.qaFocus != seen) { seen = store.qaFocus; bring.bringIntoView(); runCatching { first.requestFocus() } }
    }
    val firstEmpty = qs.indexOfFirst { (q, _) -> p.answers?.get(q).isNullOrEmpty() }.coerceAtLeast(0)
    Sect(Modifier.bringIntoViewRequester(bring)) {
        SectionTitle(if (Rules.isReels(p)) "질문에 답하면 마지막 표가 채워져요" else "질문에 답하면 글이 길어져요", right = "${Rules.answers(p).size}/${qs.size} 답함")
        HintText("아는 것만 짧게 적으세요. 빈칸은 글에 안 들어가요. 키보드 마이크로 말해도 돼요.")
        qs.forEachIndexed { k, (q, ex) ->
            FieldInput(
                p.answers?.get(q).orEmpty(), { store.setAnswer(q, it) }, q, ex, p.id + q,
                modifier = if (k == firstEmpty) Modifier.focusRequester(first) else Modifier,
            )
        }
        // 맨 아래 내 말투 두 줄 (웹 #qa): 배운 말투(블로그 글만) · 기억한 방향
        if (store.myStyle.isNotEmpty() && !Rules.isReels(p)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                HintText("내 예전 글에서 배운 말투로 써요.", Modifier.weight(1f))
                TextButton({ store.myStyleOpen = true }) { Text("보기·바꾸기") }
            }
        }
        val style = store.styleOf(p)
        if (style.isNotEmpty()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                HintText("기억한 내 말투: **${style.joinToString(" · ")}** — 초안을 처음부터 이렇게 써요.", Modifier.weight(1f))
                TextButton({ store.forgetStyle() }) { Text("잊기") }
            }
        }
    }
}

// 맨 위: 올릴 곳·글 종류·세부 칸 (접는 칸, 웹 #settings). 기본 펼침, 접고 펼친 상태는 글마다 기억(openFields)
@OptIn(ExperimentalLayoutApi::class, ExperimentalFoundationApi::class)
@Composable
private fun Settings(store: Store, p: Post) {
    val t = p.i("유형")
    val show = Rules.showOf(p)
    val filled = show.count { p.i(it).isNotEmpty() }
    var open by remember(p.id) { mutableStateOf(p.openFields ?: true) }   // 기본 펼침 (사용자 결정 2026-12-19). 접으면 그 글은 접힌 채로 기억
    val bring = remember { BringIntoViewRequester() }
    var seen by remember { mutableIntStateOf(store.setFocus) }
    LaunchedEffect(store.setFocus) {   // [고치기] → 펼치고 이 칸으로
        if (store.setFocus != seen) { seen = store.setFocus; open = true; bring.bringIntoView() }
    }
    val chan = p.i("채널")
    val sum = listOf(
        if (chan == "둘다") "블로그+인스타" else chan.ifEmpty { "블로그" },
        t + if (t == "체험단" && p.i("플랫폼").isNotEmpty()) "(${p.i("플랫폼")})" else "",
        Rules.areaOf(p.info).ifEmpty { "기타" },
    ).joinToString(" · ") + if (filled > 0) " · ${filled}칸 채움" else ""
    Sect(Modifier.bringIntoViewRequester(bring)) {
        Row(
            Modifier.fillMaxWidth().defaultMinSize(minHeight = 48.dp).clip(MaterialTheme.shapes.small)
                .clickable(role = Role.Button, onClickLabel = if (open) "접기" else "펼치기") { open = !open; store.setOpenFields(open) },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text("올릴 곳·글 종류·세부 칸", style = MaterialTheme.typography.titleMedium)
                Text(sum, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Icon(Ic.chevronDown, null, Modifier.rotate(if (open) 180f else 0f), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (!open) return@Sect
        Where(store, p)
        Kind(store, p)
        if (show.isNotEmpty()) {
            SectionTitle(if (t == "쿠팡") "링크·제공받은 것" else "세부 정보", right = if (t in K.GUIDE) "가이드에서 채워져요" else "비워 둬도 돼요")
            FieldGrid(store, p, show)
        }
        InfoNote(K.DATA_NOTE)
    }
}

/** 접는 칸 안: 어디에 올릴까요 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Where(store: Store, p: Post) {
    val chan = p.i("채널").ifEmpty { "블로그" }
    val at = K.CHANNELS.indexOfFirst { it[0] == chan }.coerceAtLeast(0)
    Text("어디에 올릴까요", style = MaterialTheme.typography.labelLarge)
    if (fontScale() >= 1.5f) {   // 큰 글씨: 세그먼트 글자가 잘리므로 라디오 3줄 (R5)
        Column(Modifier.fillMaxWidth().coach("chan").selectableGroup()) {
            K.CHANNELS.forEachIndexed { i, c ->
                Row(
                    Modifier.fillMaxWidth().defaultMinSize(minHeight = 48.dp).clip(MaterialTheme.shapes.small)
                        .selectable(chan == c[0], role = Role.RadioButton) { store.setRadio("채널", c[0]) },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RadioButton(chan == c[0], null)
                    Spacer(Modifier.size(8.dp))
                    Column(Modifier.weight(1f)) {
                        Text(CHAN_LABEL[i], style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.W700)
                        Text(CHAN_DESC[i], style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    } else {
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().coach("chan")) {
            K.CHANNELS.forEachIndexed { i, c ->
                SegmentedButton(
                    chan == c[0], { store.setRadio("채널", c[0]) }, SegmentedButtonDefaults.itemShape(i, K.CHANNELS.size),
                ) { Text(CHAN_LABEL[i], maxLines = 1) }
            }
        }
        Text(CHAN_DESC[at], style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    if (Rules.both(p)) HintText("[초안 만들기]를 한 번 누르면 **블로그 글과 인스타 릴스가 각각** 만들어져요. 목록에 글이 2개 생겨요.")
    else if (Rules.isReels(p)) HintText("사진·영상으로 **20~40초 세로 릴스**(장면·자막)와 캡션·해시태그 5개를 만들어요. 영상 파일도 이 앱에서 바로 만들 수 있어요.")
}

/** 접는 칸 안: 글 종류 · 분야 · 체험단 사이트 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Kind(store: Store, p: Post) {
    val t = p.i("유형")
    Text("글 종류", style = MaterialTheme.typography.labelLarge)
    FlowRow(Modifier.fillMaxWidth().coach("type"), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        K.TYPES.forEach { ty -> Pick(ty[0], t == ty[0], radio = true, onClick = { store.setRadio("유형", ty[0]) }, swatch = C.tape(ty[0])) }
    }
    K.TYPES.firstOrNull { it[0] == t }?.let {
        Text(it[2], style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    Text("분야", style = MaterialTheme.typography.labelLarge)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        (K.AREAS + "").forEach { a ->
            Pick(a.ifEmpty { "기타" }, if (a.isEmpty()) p.i("분야").isEmpty() else Rules.areaOf(p.info) == a, radio = true, onClick = { store.setRadio("분야", a) })
        }
    }
    HintText("블로그 카테고리에 맞춰 골라 주세요. 질문·촬영 팁·글 구성이 분야에 맞게 바뀌어요.")
    if (t == "체험단") {
        Text("체험단 사이트", style = MaterialTheme.typography.labelLarge)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            K.PLATFORMS.forEach { a -> Pick(a, p.i("플랫폼") == a, radio = true, onClick = { store.setRadio("플랫폼", a) }) }
        }
        val plat = p.i("플랫폼")
        FieldInput(if (plat in K.PLATFORMS) "" else plat, { store.setText("플랫폼", it) }, "다른 체험단 사이트", "다른 곳이면 적어 주세요", p.id)
    }
}

/** [마감일 MM/DD 달력에 넣기] (마감일이 있을 때만) */
@Composable
private fun CalChip(store: Store, p: Post) {
    val due = p.i("마감일")
    if (Rules.dayDate(due) == null) return
    AssistChip(
        { store.cal() }, { Text("마감일 ${due.substring(5).replace('-', '/')} 달력에 넣기") }, Modifier.coach("cal"),
        leadingIcon = { Icon(Ic.cal, null, Modifier.size(18.dp)) },
    )
}

/** 가이드 붙여넣기 칸: 저장하지 않음. 값이 한 번에 10자 이상 늘면(=붙여넣기) 전체 글로 가이드 읽기 */
@Composable
private fun GuidePasteBox(store: Store, p: Post) {
    var text by remember(p.id) { mutableStateOf("") }
    OutlinedTextField(
        text,
        { v ->
            val grew = v.length - text.length >= 10
            text = v
            if (grew && store.cur?.job == null) store.guide(v)   // 작업 중이면 무시 (웹과 같음)
        },
        Modifier.fillMaxWidth(), label = { Text("여기에 붙여넣어도 돼요") }, minLines = 2, shape = MaterialTheme.shapes.medium,
    )
}

/** 세부 칸: 폰은 1열(폭 600 이상만 2열), 소개는 넓게 */
@Composable
private fun FieldGrid(store: Store, p: Post, show: List<String>) {
    val cols = if (LocalConfiguration.current.screenWidthDp >= 600) 2 else 1
    val rows = mutableListOf<List<String>>()
    var pend = mutableListOf<String>()
    for (k in show) {
        if (k == "소개") { if (pend.isNotEmpty()) rows += pend; pend = mutableListOf(); rows += listOf(k) }
        else { pend += k; if (pend.size == cols) { rows += pend; pend = mutableListOf() } }
    }
    if (pend.isNotEmpty()) rows += pend
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        rows.forEach { row ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                row.forEach { k -> Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) { OneField(store, p, k) } }
                if (row.size < cols && row[0] != "소개") repeat(cols - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun OneField(store: Store, p: Post, k: String) {
    val f = K.FIELDS.getValue(k)
    when {
        k == "마감일" -> DateField(store, p, f[0])   // 달력 넣기 버튼은 가게·제품 칸에 하나만 (웹)
        k == "소개" -> FieldBox(store, k, f[0], f[1], multiline = true)
        k == "지도" && store.naverFill -> FieldBox(store, k, f[0], f[1] + ". 비워 두면 초안 만들 때 가게 이름으로 네이버에서 찾아 넣어요")
        else -> FieldBox(store, k, f[0], f[1], number = k.contains("최소") || k.contains("횟수"))
    }
    if (k == "지도" && Rules.areaOf(p.info) in K.PLACES) {   // 맛집·가게 주소 찾기 (반드시 유지)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            AssistChip(
                { store.openUrl("https://map.naver.com/p/search/" + Uri.encode(p.i("대상"))) }, { Text("네이버 지도에서 주소 찾기") },
                leadingIcon = { Icon(Ic.out, null, Modifier.size(18.dp)) },
            )
            AssistChip(
                { store.openUrl("https://www.google.com/maps/search/?api=1&query=" + Uri.encode(p.i("대상"))) }, { Text("해외면 구글 지도에서") },
                leadingIcon = { Icon(Ic.out, null, Modifier.size(18.dp)) },
            )
        }
        HintText("가게를 눌러 주소를 복사해 '주소' 칸에 붙여넣으세요. 글 끝에 위치와 지도 링크가 들어가요 — 국내는 **네이버 지도**, 해외 주소(영문·현지 주소, 또는 '일본 …'처럼 나라 이름으로 시작)는 **구글 지도**.")
    }
}

/** 마감일: 누르면 달력 창, 창 안 [확인]·[비우기]. Material3 DatePicker 는 UTC 자정 ms 를 주므로 UTC 로 날짜를 만든다 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DateField(store: Store, p: Post, label: String) {
    val v = p.i("마감일")
    var open by remember { mutableStateOf(false) }
    // 칸 위에 누르기 층을 덮는다: 손가락·TalkBack(두 번 누르기) 모두 달력 창을 연다
    Box(Modifier.fillMaxWidth()) {
        OutlinedTextField(
            v, {}, Modifier.fillMaxWidth().clearAndSetSemantics {}, readOnly = true, singleLine = true, label = { Text(label) },
            placeholder = { Text("눌러서 날짜 고르기") }, trailingIcon = { Icon(Ic.cal, null) },
            shape = MaterialTheme.shapes.medium,
        )
        Box(
            Modifier.matchParentSize().clickable(role = Role.Button, onClickLabel = "날짜 고르기") { open = true }
                .semantics { contentDescription = "$label ${v.ifEmpty { "비어 있음" }}" },
        )
    }
    if (open) {
        val initial = Rules.dayDate(v)?.atStartOfDay(ZoneOffset.UTC)?.toInstant()?.toEpochMilli()
        val state = rememberDatePickerState(initialSelectedDateMillis = initial)
        DatePickerDialog(
            onDismissRequest = { open = false },
            confirmButton = {
                TextButton({
                    state.selectedDateMillis?.let { ms ->
                        store.setText("마감일", Rules.dayString(Instant.ofEpochMilli(ms).atZone(ZoneOffset.UTC).toLocalDate()))
                    }
                    open = false
                }) { Text("확인", fontWeight = FontWeight.W700) }
            },
            dismissButton = {
                TextButton(
                    { store.setText("마감일", ""); open = false },
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                ) { Text("비우기") }
            },
        ) { DatePicker(state) }
    }
}

/**
 * 사진 격자: 칸 최소 96. 네 귀퉁이 = 번호(왼쪽 위) · 고름 체크(오른쪽 위) · 「대표」(첫 사진 왼쪽 아래) · 영상(오른쪽 아래).
 * 고르면 주황('지금') 3dp + 체크 + 흐리게, 마지막 칸 [추가](점선). 두 번 누르기로 순서 바꾸기
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PhotoGrid(store: Store, p: Post) {
    val cs = MaterialTheme.colorScheme
    val shape = MaterialTheme.shapes.medium
    val badge = Color.White.copy(alpha = .92f)   // 사진 위 번호: 두 모드 모두 흰 바탕 + 잉크 숫자 (밝은 사진에서도 읽히게)
    BoxWithConstraints(Modifier.fillMaxWidth().coach("photos")) {
        val gap = 8.dp
        val cols = maxOf(1, ((maxWidth + gap) / (96.dp + gap)).toInt())
        val cell = (maxWidth - gap * (cols - 1)) / cols
        val step = with(LocalDensity.current) { (cell + gap).toPx() }
        var drag by remember(p.id) { mutableStateOf<Int?>(null) }        // 끌고 있는 칸
        var off by remember(p.id) { mutableStateOf(Offset.Zero) }
        val n = p.media.size
        FlowRow(horizontalArrangement = Arrangement.spacedBy(gap), verticalArrangement = Arrangement.spacedBy(gap), maxItemsInEachRow = cols) {
            p.media.forEachIndexed { i, m ->
                val on = store.mSel == i
                val lifted = drag == i
                Box(
                    Modifier.size(cell).zIndex(if (lifted) 1f else 0f)
                        .graphicsLayer {
                            if (lifted) { translationX = off.x; translationY = off.y; scaleX = 1.06f; scaleY = 1.06f; shadowElevation = 12f }
                        }
                        .clip(shape).background(cs.surfaceVariant)
                        .then(if (on) Modifier.border(3.dp, cs.tertiary, shape) else Modifier)
                        // 길게 눌러 끌어서 옮기기: 놓은 자리의 칸 번호로 (누르고 또 누르기도 그대로)
                        .pointerInput(m.id, i, cols, step) {
                            detectDragGesturesAfterLongPress(
                                onDragStart = { drag = i; off = Offset.Zero },
                                onDragEnd = {
                                    val c = ((i % cols) * step + off.x + step / 2) / step
                                    val r = ((i / cols) * step + off.y + step / 2) / step
                                    val to = (floor(r).toInt().coerceAtLeast(0) * cols + floor(c).toInt().coerceIn(0, cols - 1)).coerceIn(0, n - 1)
                                    drag = null
                                    off = Offset.Zero
                                    store.move(i, to)
                                },
                                onDragCancel = { drag = null; off = Offset.Zero },
                            ) { ch, d -> ch.consume(); off += d }
                        }
                        .clickable(role = Role.Button) { store.msel(i) }
                        .semantics {
                            contentDescription = "${m.kind} ${i + 1}" + (if (i == 0) ", 대표 사진" else "") + if (on) " 선택됨" else ""
                            customActions = buildList {   // TalkBack: 끌지 않고 한 칸씩 옮기기
                                if (i > 0) add(CustomAccessibilityAction("앞으로 옮기기") { store.move(i, i - 1); true })
                                if (i < n - 1) add(CustomAccessibilityAction("뒤로 옮기기") { store.move(i, i + 1); true })
                            }
                        },
                ) {
                    MediaImage(m.thumb, 360, Modifier.fillMaxSize().alpha(if (on) .6f else 1f), crop = true)
                    Text(
                        "${i + 1}", Modifier.align(Alignment.TopStart).padding(6.dp).defaultMinSize(minWidth = 22.dp)
                            .clip(CircleShape).background(badge).padding(horizontal = 6.dp, vertical = 1.dp),
                        color = C.tapeInk, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.W700, textAlign = TextAlign.Center,
                    )
                    if (on) {
                        Box(
                            Modifier.align(Alignment.TopEnd).padding(6.dp).size(22.dp).clip(CircleShape).background(cs.tertiary),
                            contentAlignment = Alignment.Center,
                        ) { Icon(Ic.check, null, Modifier.size(14.dp), tint = cs.onTertiary) }
                    }
                    if (i == 0) {
                        Text(
                            "대표", Modifier.align(Alignment.BottomStart).padding(6.dp).clip(MaterialTheme.shapes.small)
                                .background(C.tapeRep).padding(horizontal = 6.dp, vertical = 1.dp),
                            color = C.tapeInk, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.W700, maxLines = 1,
                        )
                    }
                    if (m.kind == "영상") {
                        Box(
                            Modifier.align(Alignment.BottomEnd).padding(6.dp).size(24.dp).clip(CircleShape).background(Color.Black.copy(alpha = .6f)),
                            contentAlignment = Alignment.Center,
                        ) { PlayMark() }
                    }
                }
            }
            Column(
                Modifier.size(cell).clip(shape).background(C.paper).dashed(cs.outline, 12.dp).clickable(role = Role.Button) { store.pick() },
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterVertically),
            ) {
                Icon(Ic.plus, null, Modifier.size(26.dp), tint = cs.onSurface)
                Text("추가", style = MaterialTheme.typography.labelLarge, color = cs.onSurface)
            }
        }
    }
}

/** 흰 채운 재생 삼각형 (영상 칸 표시) */
@Composable
private fun PlayMark() {
    androidx.compose.foundation.Canvas(Modifier.size(10.dp)) {
        val w = size.width
        val path = Path().apply {
            moveTo(w * 8f / 24f, w * 5f / 24f); lineTo(w * 8f / 24f, w * 19f / 24f); lineTo(w * 19f / 24f, w * 12f / 24f); close()
        }
        drawPath(path, Color.White)
    }
}
