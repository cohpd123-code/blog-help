package com.blogdoumi.app.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.FlowRowScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.Button
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.blogdoumi.app.Store
import com.blogdoumi.app.media.Sound
import com.blogdoumi.app.model.Block
import com.blogdoumi.app.model.Draft
import com.blogdoumi.app.model.Post
import com.blogdoumi.app.model.Rules
import com.blogdoumi.app.model.WarnBtn

// 화면 D·E — 초안 탭: 안내 카드 → 경고/통과 카드 → 본문 카드(블로그 / 릴스). 경고 버튼은 Rules.warnRows 결과만 그린다.
// 초안 탭에는 복사 버튼을 두지 않는다 (옮기기 창에서만 복사해야 표시 문구 확인·단계 완료 표시가 지켜짐).

@Composable
internal fun DraftPane(store: Store, p: Post) {
    val d = p.draft ?: return
    val reel = d.reels
    if (reel != Rules.isReels(p)) {
        Notice(
            "올릴 곳을 ${if (Rules.isReels(p)) "인스타" else "블로그"}로 바꾸셨어요. 지금 초안은 ${if (reel) "인스타 릴스예요" else "블로그 글이에요"}.",
            "${if (Rules.isReels(p)) "릴스로" else "블로그 글로"} 다시 만들기",
        ) { store.redraft() }
    }
    val read = if (reel) Rules.cardRead(d)?.takeIf { it != p.cardOk } else null
    if (read != null) {   // 웹 readBox: 메뉴판에서 읽은 가격은 올리기 전에 눈으로. [맞아요]를 누르면 표가 바뀔 때까지 숨긴다
        Notice("메뉴판 사진에서 읽은 가격이에요. 사진과 같은지 봐 주세요: $read", "맞아요", "고치기" to { store.prefill("마지막 표 가격을 ") }) { store.cardOk() }
    }
    if (p.mediaChanged) {
        if (reel) Notice("사진이 바뀌었어요.", "바뀐 사진으로 다시 만들기") { store.redraft() }
        else Notice("사진이 바뀌었어요. 초안에는 아직 반영되지 않았어요.", "바뀐 사진으로 다시 쓰기") { store.redraft() }
    } else if (p.draftFeel != null && Rules.feeling(p) != p.draftFeel) {   // 웹 feelBox: 초안 뒤 질문 답·느낀 점을 바꾸면 (사진도 바뀌었으면 위 안내 하나만)
        Notice("질문 답·느낀 점이 바뀌었어요. 초안에는 아직 반영되지 않았어요.", "바뀐 내용 반영하기") { store.feelFix() }
    } else if (reel && read == null && d.card.orEmpty().size < 4 && Rules.answers(p).size < Rules.questions(p).size) {
        // 웹 cardBox: 끝 표가 4줄이 안 되면 질문에 더 답하면 채워진다고 (사용자 2026-12-20 세부 스노쿨링 릴스). 가격 확인 안내가 있으면 그것만
        Notice("주차·쉬는 시간·가격을 질문에 적고 다시 만들면 마지막 표에 들어가요.", "질문에 답하러 가기") { store.goQa() }
    }
    Checks(store, p, d)
    if (reel) ReelPaper(store, p, d) else BlogPaper(store, p, d)
}

/** 안내 카드(노트 노랑) + 테두리 버튼 (웹 .notebox) */
@Composable
private fun Notice(text: String, btn: String, more: Pair<String, () -> Unit>? = null, onClick: () -> Unit) {
    NoteCard(Ic.info, C.noteBg, C.note) {
        Text(text, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.W600)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick, border = BorderStroke(1.dp, C.note)) { Text(btn, color = C.note) }
            more?.let { (t, go) -> OutlinedButton(go, border = BorderStroke(1.dp, C.note)) { Text(t, color = C.note) } }
        }
    }
}

/** 검사 카드: 통과면 초록 카드, 아니면 빨강 경고 카드 + 맨 위 [모두 고치기 (N건)] 하나 + 줄마다 직접 할 일 버튼 (P1-2) */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Checks(store: Store, p: Post, d: Draft) {
    val cs = MaterialTheme.colorScheme
    if (p.warns.isEmpty()) {
        NoteCard(Ic.check, C.okBg, C.ok, Modifier.coach("warns")) {
            Text("검사 통과 — 표시 문구·필수 항목이 모두 들어 있어요", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.W700)
        }
        return
    }
    val reqs = Rules.requests(p.warns)
    // 종이 + 경고 테이프 제목 + [모두 고치기] (AI 가 고칠 수 있는 요청 전부) + 줄마다 빨간 점·글·직접 할 일 버튼 (웹 .warns)
    Paper(Modifier.coach("warns").semantics { liveRegion = LiveRegionMode.Polite }) {
        Tape("올리기 전에 고칠 것 ${p.warns.size}건", C.tapeWarn)
        if (reqs.isNotEmpty()) {
            Button({ store.ask(reqs.joinToString(" / ")) }, Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 4.dp).defaultMinSize(minHeight = 48.dp)) {
                Icon(Ic.check, null, Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("모두 고치기${if (reqs.size > 1) " (${reqs.size}건)" else ""}")
            }
        }
        Rules.warnRows(p.warns, d).forEachIndexed { i, row ->
            if (i > 0) HorizontalDivider(color = cs.outlineVariant)
            Row(Modifier.padding(top = 12.dp, bottom = if (row.buttons.isEmpty()) 12.dp else 4.dp)) {
                Box(Modifier.padding(top = 7.dp).size(8.dp).clip(CircleShape).background(cs.error))
                Spacer(Modifier.width(10.dp))
                Text(row.text, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
            }
            if (row.buttons.isNotEmpty()) {
                FlowRow(Modifier.padding(start = 18.dp, bottom = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    row.buttons.forEach { b ->
                        when (b) {
                            is WarnBtn.Ask -> Chip(b.label) { store.ask(b.q) }
                            is WarnBtn.Prefill -> Chip(b.label) { store.prefill(b.text) }
                            WarnBtn.PickMore -> Chip("사진 더 고르기", Ic.image) { store.pickMore() }
                            WarnBtn.GoInfo -> Chip("정보 칸 채우러 가기") { store.setTab("info") }
                            WarnBtn.GoQa -> Chip("질문에 답하러 가기") { store.goQa() }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Chip(label: String, icon: ImageVector? = null, danger: Boolean = false, on: Boolean = false, enabled: Boolean = true, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    AssistChip(
        onClick, { Text(label) }, Modifier.semantics { if (on) selected = true }, enabled = enabled,
        leadingIcon = icon?.let { ic -> { Icon(ic, null, Modifier.size(18.dp)) } },
        colors = when {
            on -> AssistChipDefaults.assistChipColors(containerColor = cs.primary, labelColor = cs.onPrimary)   // 고른 것 (웹 btn primary)
            danger -> AssistChipDefaults.assistChipColors(labelColor = cs.error, leadingIconContentColor = cs.error)
            else -> AssistChipDefaults.assistChipColors()
        },
        border = if (on) null else AssistChipDefaults.assistChipBorder(true),
    )
}

/** 본문 카드 (흰 종이) */
@Composable
private fun PaperCard(content: @Composable ColumnScope.() -> Unit) {
    Paper(pad = 0.dp) { Column(Modifier.padding(start = 8.dp, end = 8.dp, top = 20.dp, bottom = 24.dp), content = content) }
}

@Composable
private fun Label(text: String) {
    Text(text, Modifier.padding(vertical = 2.dp), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun Meta(text: String) {
    Text(text, Modifier.padding(bottom = 16.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun Title(text: String) {
    Text(text, Modifier.padding(bottom = 12.dp), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.W700, letterSpacing = (-.02).em)
}

/** 고를 수 있는 블록 (문단·사진·장면). 고르면 연한 바탕 + 잉크 2dp 테두리 + 아래 버튼(줄바꿈), 화면 안으로 스크롤 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SelBlock(store: Store, i: Int, label: String, content: @Composable ColumnScope.(on: Boolean) -> Unit) {
    val on = store.sel == i
    val bring = remember { BringIntoViewRequester() }
    LaunchedEffect(on) { if (on) bring.bringIntoView() }
    val cs = MaterialTheme.colorScheme
    val shape = MaterialTheme.shapes.medium
    Column(
        Modifier.fillMaxWidth().padding(bottom = 6.dp).then(if (i == 0) Modifier.coach("blk") else Modifier)
            .bringIntoViewRequester(bring)
            .clip(shape).background(if (on) cs.secondaryContainer else C.paper)
            .then(if (on) Modifier.border(2.dp, cs.onSurface, shape) else Modifier)
            .clickable(enabled = !on, onClickLabel = label) { store.blk(i) }
            .padding(horizontal = 8.dp, vertical = 6.dp),
    ) { content(on) }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Tools(content: @Composable FlowRowScope.() -> Unit) {
    FlowRow(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), content = content)
}

private fun kindOf(d: Draft, b: Block): String = b.media?.let { d.media.getOrNull(it - 1)?.kind } ?: "사진"

private fun mediaOf(p: Post, d: Draft, b: Block) = b.media?.let { n -> d.media.getOrNull(n - 1)?.file }?.let { f -> p.media.firstOrNull { it.id == f } }

/** JS 숫자 글자처럼 (2.0 → "2") */
internal fun jsNum(v: Double): String = if (v == Math.floor(v) && !v.isInfinite()) v.toLong().toString() else v.toString()

// ---------- 블로그 (네이버 본문처럼 17sp·줄간격 1.85) ----------
@Composable
private fun BlogPaper(store: Store, p: Post, d: Draft) {
    PaperCard {
        Column(Modifier.padding(horizontal = 8.dp)) {
            Title(d.title)
            Meta(
                (if (d.revision > 0) "${d.revision}번 고친 글" else if (d.auto > 0) "첫 초안 · 고칠 것 ${d.auto}건 자동으로 고침" else "첫 초안") +
                    " · 문단이나 사진을 누르면 그 부분만 고칠 수 있어요",
            )
            if (d.notice.isNotEmpty()) LockCard("네이버 본문 첫 줄에 들어가는 문구", d.notice, Modifier.padding(bottom = 18.dp))
        }
        // 네이버 글처럼: 「문단 N」「사진 N」 이름표는 고른 블록에만. 첫 사진 = 「대표 사진」, [장소 넣기] 줄 = 장소 카드 자리 (확정안 D8)
        val rep = d.blocks.indexOfFirst { it.media != null && it.media != 0 }
        d.blocks.forEachIndexed { i, b ->
            val hasMedia = b.media != null && b.media != 0
            val kind = kindOf(d, b)
            val (hd, rest) = if (hasMedia) Rules.headOf(b.text) else "" to b.text   // 소제목은 사진 위 (웹 .blk .hd, W-03)
            SelBlock(store, i, "${if (b.text.isNotEmpty()) "문단 ${i + 1}" else "$kind ${b.media}"} 고치기") { on ->
                if (hd.isNotEmpty()) Text(markText(hd), Modifier.padding(bottom = 8.dp), fontSize = 17.sp, lineHeight = 31.45.sp, fontWeight = FontWeight.W700, style = MaterialTheme.typography.bodyLarge)
                if (hasMedia) {
                    if (on) Label("$kind ${b.media}")
                    val m = mediaOf(p, d, b)
                    val shape = MaterialTheme.shapes.medium
                    Box {
                        when {
                            m == null -> Gone("이 사진은 보관함에서 지워졌어요", Modifier.fillMaxWidth().aspectRatio(4f / 3f))
                            m.file.isEmpty() -> MissingMedia(store, p.id, m, Modifier.fillMaxWidth().clip(shape))   // 다른 기기 사진 (동기화)
                            m.kind == "영상" -> VideoBox(m.file, Modifier.fillMaxWidth().clip(shape))
                            else -> MediaImage(m.file, 1080, Modifier.fillMaxWidth().clip(shape), crop = false)
                        }
                        if (i == rep) {
                            Text(
                                "대표 사진", Modifier.align(Alignment.TopStart).padding(8.dp).clip(MaterialTheme.shapes.small)
                                    .background(C.tapeRep).padding(horizontal = 8.dp, vertical = 2.dp),
                                color = C.tapeInk, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.W700,
                            )
                        }
                    }
                    if (!b.cap.isNullOrEmpty()) Text(   // 사진 설명 (웹 .paper .blk figcaption)
                        "▲ ${b.cap}", Modifier.fillMaxWidth().padding(top = 6.dp), fontSize = 13.sp, textAlign = TextAlign.Center,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Box(Modifier.height(6.dp))
                }
                if (b.text.startsWith("[장소 넣기")) PlaceBox(b.text)
                else if (rest.isNotEmpty()) {
                    if (on) Label("문단 ${i + 1}")
                    Text(markText(rest), fontSize = 17.sp, lineHeight = 31.45.sp, style = MaterialTheme.typography.bodyLarge)
                }
                if (!d.link.isNullOrEmpty() && b.text.startsWith("✅")) Extra(Rules.BUY + d.link)   // 쿠팡 링크: 한눈에 정리 아래에도 (W-05)
                if (on) Tools {
                    if (b.text.isNotEmpty()) {
                        Chip("더 짧게") { store.ask("문단 ${i + 1} 더 짧게 줄여 줘") }
                        Chip("더 자세히") { store.ask("문단 ${i + 1} 더 자세히 써 줘. 모르는 사실은 지어내지 말고") }
                        Chip("다르게 쓰기") { store.ask("문단 ${i + 1} 다른 표현으로 다시 써 줘") }
                        Chip("직접 말하기") { store.prefill("문단 ${i + 1} ") }
                        Chip("문단 지우기", Ic.x, danger = true) { store.cut(i, true) }
                    }
                    if (hasMedia) Chip("이 $kind 빼기", Ic.x, danger = true) { store.cut(i, false) }
                }
            }
        }
        Column(Modifier.padding(horizontal = 8.dp)) {
            if (!d.link.isNullOrEmpty()) Extra(Rules.BUY + d.link)
            if (!d.place.isNullOrEmpty()) Extra("📍 위치: ${d.place}")
            if (!d.map.isNullOrEmpty()) Extra("🗺️ ${Rules.mapLabel(d)}: ${d.map}") { store.openUrl(d.map) }
            Text(d.hashtags.joinToString(" "), Modifier.padding(top = 18.dp), color = C.link, style = MaterialTheme.typography.bodyLarge)
        }
    }
}

@Composable
private fun Extra(text: String, onClick: (() -> Unit)? = null) {
    Row(
        Modifier.padding(top = 12.dp).then(if (onClick != null) Modifier.clip(MaterialTheme.shapes.extraSmall).clickable(onClick = onClick) else Modifier),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text, Modifier.weight(1f, fill = false), style = MaterialTheme.typography.bodyLarge,
            color = if (onClick != null) C.link else MaterialTheme.colorScheme.onSurfaceVariant,
            textDecoration = if (onClick != null) TextDecoration.Underline else null,
        )
        if (onClick != null) Icon(Ic.out, null, Modifier.padding(start = 4.dp).size(16.dp), tint = C.link)
    }
}

/** [장소 넣기: 가게] 줄 → 네이버 [장소] 카드 자리 상자 (화면에서만. 복사되는 본문은 그대로) */
@Composable
private fun PlaceBox(line: String) {
    val cs = MaterialTheme.colorScheme
    val name = line.substringAfter(": ", "").substringBefore("]").trim()
    Row(
        Modifier.fillMaxWidth().padding(vertical = 4.dp).dashed(cs.outline, 12.dp).padding(14.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(Ic.pin, null, Modifier.size(24.dp), tint = cs.onSurfaceVariant)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text("여기에 네이버 [장소] 카드가 들어가요", style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant)
            if (name.isNotEmpty()) Text(name, style = MaterialTheme.typography.titleMedium)
            Text("[네이버에 올리기] ③에서 [장소] 버튼으로 넣고 이 줄은 지워요", style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
        }
    }
}

@Composable
private fun Gone(text: String, modifier: Modifier) {
    Box(modifier.clip(MaterialTheme.shapes.medium).background(MaterialTheme.colorScheme.surfaceVariant), contentAlignment = Alignment.Center) {
        Text(
            text, Modifier.padding(4.dp), style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

// ---------- 릴스 ----------
@Composable
private fun ReelPaper(store: Store, p: Post, d: Draft) {
    PaperCard {
        Column(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            ReelView(store, p, reelWidth())
            Text(
                "세로 릴스 · ${d.blocks.size}장면 · 약 ${Rules.secs(d)}초", Modifier.padding(top = 10.dp),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (!d.ad.isNullOrEmpty()) {
                Row(Modifier.padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Ic.lock, null, Modifier.size(14.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.width(4.dp))
                    Text("영상 왼쪽 위에 [광고] 표시가 계속 보여요", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            OutlinedButton({ store.reelPlay() }, Modifier.padding(top = 10.dp, bottom = 16.dp)) {
                Icon(Ic.play, null, Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("미리보기 재생")
            }
        }
        Column(Modifier.padding(horizontal = 8.dp)) {
            Label("커버 문구")
            Title(d.title)
            val hooks = d.hooks.orEmpty()
            if (hooks.isNotEmpty()) {   // R-01 첫 장면 훅 고르기: 고르면 첫 장면 자막이 되고 /api/check 로 다시 검사
                Label("첫 장면 훅 고르기 (영상 첫 1~2초에 크게)")
                Tools { hooks.forEach { h -> Chip((if (d.blocks.firstOrNull()?.text == h) "✓ " else "") + h) { store.pickHook(h) } } }
            }
            Spacer(Modifier.height(8.dp))
            Label("음성 (넣고 싶을 때만 고르세요)")
            VoicePanel(store, p) { name, on, ok, f -> Chip(name, on = on, enabled = ok, onClick = f) }
            Spacer(Modifier.height(12.dp))
            Label("배경 음악 · 누르면 5초 미리 듣기")
            val music = store.musicOf(p)
            Tools { Sound.MUSIC.forEach { (id, name) -> Chip(name, on = music == id) { store.pickMusic(id) } } }
            Spacer(Modifier.height(12.dp))
            Meta(
                (if (d.revision > 0) "${d.revision}번 고친 릴스" else if (d.auto > 0) "첫 초안 · 고칠 것 ${d.auto}건 자동으로 고침" else "첫 초안") +
                    " · 장면을 누르면 그 장면만 고칠 수 있어요",
            )
        }
        d.blocks.forEachIndexed { i, b ->
            val kind = b.media?.let { d.media.getOrNull(it - 1)?.kind } ?: ""
            SelBlock(store, i, "장면 ${i + 1} 고치기") { on ->
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    val m = mediaOf(p, d, b)
                    val thumb = Modifier.width(56.dp).aspectRatio(9f / 16f).clip(MaterialTheme.shapes.small)
                    if (m == null) Gone("지워진 사진", thumb)
                    else MediaImage(m.thumb ?: m.file, 360, thumb.background(MaterialTheme.colorScheme.surfaceVariant), crop = true)
                    Column(Modifier.weight(1f)) {
                        Label("장면 ${i + 1} · $kind ${b.media ?: ""} · ${jsNum(b.sec?.takeIf { it != 0.0 } ?: 2.0)}초" + (b.start?.let { " · ${jsNum(it)}초부터" } ?: "") +
                            (Rules.blockStr(b, "step")?.let { " · 번호 「$it」" } ?: "") + (if (Rules.stop(b)) " · 흑백 잠깐" else "") + (if (b.whole == true) " · 액자" else ""))
                        Text(markText(b.text.ifEmpty { "(자막 없음)" }), style = MaterialTheme.typography.titleMedium)
                    }
                }
                if (on) Tools {
                    Chip("자막 짧게") { store.ask("장면 ${i + 1} 자막 더 짧게") }
                    Chip("다르게 쓰기") { store.ask("장면 ${i + 1} 자막 다른 표현으로") }
                    Chip("더 길게 보여 주기") { store.ask("장면 ${i + 1} 1초 더 길게") }
                    if (kind == "영상") {   // R-03 영상 장면 시작 지점
                        Chip("시작 −1초") { store.clip(i, -1) }
                        Chip("시작 +1초 (지금 ${jsNum(b.start ?: 0.0)}초)") { store.clip(i, 1) }
                    }
                    Chip("직접 말하기") { store.prefill("장면 ${i + 1} ") }
                    Chip("이 장면 빼기", Ic.x, danger = true) { store.cut(i, false) }
                }
            }
        }
        Column(Modifier.padding(horizontal = 8.dp)) {
            if (d.notice.isNotEmpty()) {
                LockCard("캡션 첫 줄에 들어가는 문구 ('더 보기' 전에 보여야 해요)", d.notice, Modifier.padding(top = 18.dp))
            }
            val card = d.card.orEmpty()
            if (!d.pin.isNullOrEmpty() || Rules.hasCard(d)) {   // 영상에 들어가는 정보 (웹 reelPaper, 릴스디벨롭안_V01)
                HorizontalDivider(Modifier.padding(top = 16.dp, bottom = 14.dp))
                Label("영상에 들어가는 정보")
                Text(
                    listOfNotNull(
                        d.pin?.takeIf { it.isNotEmpty() }?.let { "📍 위치 칩 (둘째 장면): $it" },
                        if (!Rules.hasCard(d)) null else "마지막 표 (${jsNum(Rules.cardSec(d))}초): 「${Rules.draftStr(d, "cardHead") ?: "가기 전에 저장해 두세요"}」" +
                            card.joinToString("") { " · ${it.getOrElse(0) { "" }} ${it.getOrElse(1) { "" }}" } + (Rules.draftStr(d, "cardShare")?.let { " · 「$it」" } ?: ""),
                        Rules.badge(d)?.let { "가격 스티커 (첫 장면): ${it.joinToString(" ")}" },
                        Rules.draftStr(d, "tease")?.let { "예고 (셋째 장면): $it" },
                    ).joinToString("\n"),
                    style = MaterialTheme.typography.bodyLarge, lineHeight = 26.sp,
                )
            }
            HorizontalDivider(Modifier.padding(top = 16.dp, bottom = 14.dp))
            Label("캡션")
            Text(markText(d.caption ?: ""), style = MaterialTheme.typography.bodyLarge, lineHeight = 26.sp)
            if (!d.account.isNullOrEmpty()) Extra("계정 태그: ${d.account}")
            if (!d.link.isNullOrEmpty()) Extra("구매 링크: ${d.link}")
            if (!d.place.isNullOrEmpty()) Extra("📍 위치: ${d.place}")
            Text(
                buildAnnotatedString {
                    append(d.hashtags.joinToString(" ") + " ")
                    withStyle(SpanStyle(color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp)) { append("(인스타는 5개까지)") }
                },
                Modifier.padding(top = 18.dp), color = C.link, style = MaterialTheme.typography.bodyLarge,
            )
        }
    }
}

/** 릴스 미리보기 폭: 화면의 55%, 최대 240dp */
@Composable
private fun reelWidth(): Int = minOf(240, (androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp * .55f).toInt())
