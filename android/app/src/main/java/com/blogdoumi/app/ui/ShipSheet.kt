package com.blogdoumi.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.ModalBottomSheetProperties
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.ui.draw.rotate
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.layout.heightIn
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.blogdoumi.app.Store
import com.blogdoumi.app.model.Draft
import com.blogdoumi.app.model.K
import com.blogdoumi.app.model.Post
import com.blogdoumi.app.model.Rules
import kotlinx.coroutines.launch

// 올리기 창 (네이버에 올리기 / 인스타에 올리기, P1-3·P1-5) — 아래에서 올라오는 창(ModalBottomSheet). 별도 창이라 안내 메시지·확인창·따라하기 13단계를 창 안에 그린다.
// 영상을 만드는 동안에는 끌어 내리기·바깥 누르기·뒤로로 닫히지 않는다. 버튼은 Store 함수만 부른다.

private const val SAVE_PLACE = "갤러리의 '블로그도우미' 앨범에 들어가요."
private const val INSTA_HOME = "https://www.instagram.com/"

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ShipSheet(store: Store) {
    val p = store.cur ?: return
    val d = p.draft ?: return
    LaunchedEffect(p.id, d, p.info, store.igUser) { store.prepShip(p) }   // 3.7 규칙 결과: 보통은 ship() 이 열기 전에 계산해 둠
    val r = store.shipRulesOf(p) ?: return
    val making = store.reelProgress != null
    val state = rememberModalBottomSheetState(
        skipPartiallyExpanded = true,
        confirmValueChange = { it != SheetValue.Hidden || store.reelProgress == null },
    )
    val scope = rememberCoroutineScope()
    val close: () -> Unit = { scope.launch { state.hide() }.invokeOnCompletion { store.closeShip() } }
    // 뒤로 버튼은 confirmValueChange 를 거치지 않으므로 영상 만드는 중에는 따로 막는다
    ModalBottomSheet(
        { store.closeShip() }, sheetState = state, sheetGesturesEnabled = !making,
        properties = ModalBottomSheetProperties(shouldDismissOnBackPress = !making),
    ) {
        Box(Modifier.fillMaxWidth()) {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(bottom = 8.dp)) {
                Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    // 머티리얼 아래 시트에는 제목 관례가 없어 웹처럼 테이프 머리 (네이버 = 글 종류색, 인스타 = 분홍)
                    Box(Modifier.weight(1f)) {
                        Tape(
                            if (d.reels) "인스타에 올리기" else if (store.pieceOpen) "네이버에 올리기 · 한 조각씩" else "네이버에 올리기",
                            if (d.reels) C.tapeIg else C.tape(p.i("유형")),
                            Modifier.semantics { heading() }, big = true,
                        )
                    }
                    IconButton(close, Modifier.semantics { contentDescription = "닫기" }, enabled = !making) { Icon(Ic.x, null) }
                }
                val pieces = store.pieceOpen && !d.reels
                if (pieces) {   // 한 조각씩 붙이기 (웹 shipPieces)
                    Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        SplitHint(store)
                        Pieces(store, p, d, r)
                    }
                } else {
                    Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Warns(p)
                        ShipCoach(store, d.reels)
                    }
                    Column(Modifier.padding(horizontal = 16.dp)) {
                        if (d.reels) Reels(store, p, d) else Naver(store, p, d, r)
                    }
                }
                Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (pieces) OutlinedButton({ store.pieceBack() }, Modifier.fillMaxWidth()) { Text("전체 단계로") }
                    else OutlinedButton({ store.twin() }, Modifier.fillMaxWidth()) {
                        Text(if (d.reels) "같은 사진으로 블로그 글도 만들기" else "같은 사진으로 인스타 릴스도 만들기")
                    }
                    TextButton(close, Modifier.align(Alignment.End), enabled = !making) { Text("닫기") }
                }
            }
            ToastSnack(store, Modifier.align(Alignment.BottomCenter))
        }
        ConfirmHost(store)   // 「표시 문구 없이 복사할까요?」가 창 뒤에 가려지지 않게 창 안에서
    }
}

/** 따라하기 13단계: 창은 별도 창이라 바깥 말풍선이 가려지므로 창 안에 안내 카드로 */
@Composable
private fun ShipCoach(store: Store, reels: Boolean) {
    if (store.coachOff || "shipSteps" in store.coachDone) return
    val tip = K.TIPS.firstOrNull { it.id == "shipSteps" } ?: return
    val n = K.TIPS.indexOf(tip) + 1
    Surface(
        Modifier.fillMaxWidth().border(3.dp, MaterialTheme.colorScheme.tertiary, MaterialTheme.shapes.medium),
        shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surfaceContainerHighest, shadowElevation = 3.dp,
    ) {
        Column(Modifier.padding(start = 16.dp, end = 12.dp, top = 12.dp, bottom = 4.dp)) {
            Text("따라하기 $n / ${K.TIPS.size}", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(if (reels) tip.textReels ?: tip.text else tip.text, Modifier.padding(top = 4.dp), style = MaterialTheme.typography.bodyMedium)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                TextButton({ store.coachOffNow() }) { Text("따라하기 끄기") }
                FilledTonalButton({ store.coachNext(tip.id) }) { Text(if (n == K.TIPS.size) "끝" else "다음") }
            }
        }
    }
}

// ---------- 네이버에 올리기 (웹 shipDialog: 단계마다 설명 2~3줄 + 접힌 '자세히') ----------
@Composable
private fun Naver(store: Store, p: Post, d: Draft, r: Store.ShipRules) {
    val used = Rules.usedMedia(d).map { mm -> p.media.find { it.id == mm.file } }
    val vids = used.any { it?.kind == "영상" }
    Step(1, p.savedPhotos, "사진 ${used.size}개 저장") {
        Body("파일 이름은 '글 제목_01, 02…'(글 순서)예요.")
        Strip(used.map { it?.thumb })
        Act("사진 저장", { store.savePhotos() }, strong = !p.savedPhotos, enabled = used.isNotEmpty(), icon = Ic.down)
        StepErr(store, "photos") { store.savePhotos() }
        More {
            Body("위치정보는 지워져요${if (vids) " (영상은 남을 수 있어요)" else ""}. $SAVE_PLACE")
            Act("표지 이미지 저장", { store.saveCover() }, enabled = used.isNotEmpty())
            Hint("대표 사진 위에 제목을 얹은 정사각형 그림(1080×1080)이 저장돼요. 썸네일로 쓰세요.")
        }
        StepErr(store, "cover") { store.saveCover() }
    }
    Step(2, p.titleCopied, "제목 복사하고 네이버 열기") {
        Text(
            d.title, Modifier.fillMaxWidth().clip(MaterialTheme.shapes.small).background(MaterialTheme.colorScheme.surfaceContainerHigh)
                .padding(horizontal = 12.dp, vertical = 8.dp),
            style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.W700,
        )
        Body("네이버 제목 칸에 붙여넣어요. 카테고리: **${r.category}**")
        Act("제목 복사 + 네이버 열기", { store.copyTitle() }, strong = p.savedPhotos && !p.titleCopied, icon = Ic.out)
    }
    Step(3, p.copiedText, "본문 붙여넣기") {
        Body("**폰은 [한 조각씩 붙이기]**: 사진 넣기 → 문단 붙여넣기를 차례대로 해요.")
        val n = r.pieces.size
        Act(
            "한 조각씩 붙이기" + if (p.piece > 0) " (${minOf(p.piece, n - 1) + 1}/${n}부터)" else "",
            { store.piece() }, strong = p.titleCopied && !p.copiedText, icon = Ic.copy, full = true,
        )
        Act(if (p.copiedText) "본문 다시 복사" else "본문 전체 복사", { store.copyText() }, icon = Ic.copy)
        More {
            Body(
                "맨 앞 [협찬]·쿠팡 문구는 지우지 마세요. 첫 사진이 목록에 보이는 대표 사진이 돼요." +
                    (if (d.blocks.any { !it.cap.isNullOrEmpty() }) " **▲ 줄**은 사진 설명이에요. 사진을 누르면 나오는 설명 칸에 넣어도 돼요." else "") +
                    when {   // 웹 shipDialog 와 같은 우선순위: [장소 넣기] 줄 → 지도 링크 → 없음
                        d.blocks.any { it.text.startsWith("[장소 넣기") } -> " 글 끝 **[장소 넣기]** 줄은 네이버 위쪽 [장소] 버튼으로 지도 카드를 넣은 뒤 지우세요."
                        !d.map.isNullOrEmpty() -> " 지도 카드도 넣으려면 네이버 위쪽 **[장소]** 버튼 → 가게 이름 검색 → [추가]."
                        else -> ""
                    },
            )
        }
    }
    Step(4, p.url.isNotEmpty(), if (p.url.isNotEmpty()) "발행 완료" else "글 주소 넣기", last = true) {
        AttachChecks(store, p)
        Body("발행한 뒤 글 주소를 복사해 와요.${if (p.i("유형") in K.GUIDE) " 체험단 사이트에 낼 주소로 보관돼요." else ""}")
        UrlBox(store, p, "https://blog.naver.com/…", "발행한 글 주소")
        StatsBox(store, p)
    }
}

/** 사진 줄: 작은 사진 + 번호 (01, 02…) */
@Composable
private fun Strip(thumbs: List<String?>, size: Int = 56) {
    Row(Modifier.padding(top = 4.dp).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        thumbs.forEachIndexed { k, t ->
            Box(Modifier.size(size.dp).clip(MaterialTheme.shapes.small).background(MaterialTheme.colorScheme.surfaceVariant)) {
                MediaImage(t, 360, Modifier.fillMaxSize())
                Text(
                    Rules.pad(k + 1), Modifier.padding(3.dp).clip(MaterialTheme.shapes.extraSmall)
                        .background(MaterialTheme.colorScheme.primary).padding(horizontal = 4.dp),
                    color = MaterialTheme.colorScheme.onPrimary, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.W700,
                )
            }
        }
    }
}

/** 접힌 '자세히'(또는 '순서 보기') — 웹 <details>. 머티리얼에는 접는 칸 부품이 없어 글자 버튼 + 화살표로 */
@Composable
private fun More(label: String = "자세히", content: @Composable ColumnScope.() -> Unit) {
    var open by remember { mutableStateOf(false) }
    TextButton({ open = !open }, contentPadding = PaddingValues(horizontal = 4.dp)) {
        Text(label)
        Icon(Ic.chevronDown, null, Modifier.padding(start = 2.dp).size(18.dp).rotate(if (open) 180f else 0f))
    }
    if (open) Column(verticalArrangement = Arrangement.spacedBy(6.dp), content = content)
}

/** 분할 화면 안내 (처음 한 번, 분할 화면이 아닐 때) */
@Composable
private fun SplitHint(store: Store) {
    if (!store.splitHint) return
    NoteCard(Ic.info, C.noteBg, C.note) {
        Text("화면을 나눠 쓰면 더 편해요: 최근 앱 버튼 → 먹놀키 아이콘 → [분할 화면]", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.W600)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton({ store.openNaver() }) { Text("그냥 네이버 열기") }
            TextButton({ store.splitHint = false }) { Text("알겠어요") }
        }
    }
}

/** 한 조각씩 붙이기 (웹 shipPieces): k/N · 조각 이름 → 막대 → ① 사진 넣기 → ② 붙여넣기 → 미리보기 → [이전] [복사하고 다음으로] */
@Composable
private fun Pieces(store: Store, p: Post, d: Draft, r: Store.ShipRules) {
    val all = r.pieces
    val k = minOf(p.piece, all.size - 1).coerceAtLeast(0)
    val c = all[k]
    val used = Rules.usedMedia(d).map { mm -> p.media.find { it.id == mm.file } }
    val nm = c.photos.joinToString(", ") { Rules.pad(it.first) }
    Row(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}, verticalAlignment = Alignment.CenterVertically) {
        Text("${k + 1} / ${all.size} · ${c.name}", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
        if (k > 0) Text("✓ ${k}조각 붙임", style = MaterialTheme.typography.labelMedium, color = C.ok)
    }
    LinearProgressIndicator(progress = { k.toFloat() / all.size }, modifier = Modifier.fillMaxWidth())
    // 버튼을 미리보기보다 위에 둔다: 화면이 낮거나(분할 화면) 글이 길어도 [복사하고 다음으로]가 늘 보이게
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton({ store.pieceGo(-1) }, enabled = k > 0) { Text("이전") }
        Button({ store.pieceGo(1) }, Modifier.weight(1f)) {
            Icon(Ic.copy, null, Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text(if (k == all.size - 1) "복사하고 끝내기" else "복사하고 다음으로", maxLines = 1)
        }
    }
    if (c.photos.isNotEmpty()) {
        Strip(c.photos.map { used.getOrNull(it.first - 1)?.thumb }, 48)
        Body("**① 사진 ${nm}번 넣기**\n네이버 사진 버튼 → 저장한 사진 ${nm}번" + if (c.cap.isNotEmpty()) "\n사진 설명 칸: ▲ ${c.cap}" else "")
    }
    r.vmeta.getOrNull(k)?.let { (title, info, tags) ->   // 영상 올리기 창 칸 채우기 (웹 pc-vid): 칸마다 [복사]
        Column(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.small).background(MaterialTheme.colorScheme.surfaceContainerHigh).padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("영상 올리기 창 칸 채우기", style = MaterialTheme.typography.titleSmall)
            listOf("제목" to title, "정보" to info, "태그" to tags).filter { it.second.isNotEmpty() }.forEach { (name, v) ->
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(name, Modifier.width(36.dp), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(v, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, maxLines = 3)
                    OutlinedButton({ store.copyMeta(v) }) { Text("복사") }
                }
            }
            Hint("태그는 # 없이 쉼표로 넣어요 (최대 10개). 내가 찍은 영상이면 'AI 활용'은 꺼 두면 돼요.")
        }
    }
    Body((if (c.photos.isNotEmpty()) "② " else "") + if (c.title) "네이버 **제목 칸**에 붙여넣기" else "이 문단 붙여넣기")
    SelectionContainer {   // 복사가 막히면 길게 눌러 직접 복사
        Text(
            c.text, Modifier.fillMaxWidth().heightIn(max = 220.dp).clip(MaterialTheme.shapes.small)
                .background(MaterialTheme.colorScheme.surfaceContainerHigh).verticalScroll(rememberScrollState()).padding(12.dp),
            style = MaterialTheme.typography.bodyMedium,
        )
    }
    Hint(all.getOrNull(k + 1)?.let { "다음 ${k + 2}/${all.size}: ${it.name}" } ?: "마지막 조각이에요. 붙여넣고 발행하면 글 주소를 넣어 주세요.")
}

// ---------- 인스타에 올리기 ----------
@Composable
private fun Reels(store: Store, p: Post, d: Draft) {
    val ad = !d.ad.isNullOrEmpty()
    val paid = d.notice.isNotEmpty() && p.i("유형") != "쿠팡"
    Step(1, p.savedPhotos, "릴스 영상 만들기 (약 ${Rules.secs(d)}초)") {
        Body("자막${if (ad) "과 [광고] 표시를" else "을"} 넣은 세로 영상을 저장해요. ${if (store.voice.who(p).isEmpty()) "" else "음성(${store.voice.name(p)})도 함께 들어가요. "}**영상 길이만큼 걸리니 화면을 켜 두세요.**")
        Box(Modifier.fillMaxWidth().padding(vertical = 8.dp), contentAlignment = Alignment.Center) { ReelView(store, p, 132) }
        store.reelProgress?.let { v ->
            val pct = (v * 100).toInt().coerceIn(0, 100)
            LinearProgressIndicator(progress = { pct / 100f }, modifier = Modifier.fillMaxWidth())
            Text("영상 만드는 중 $pct%", style = MaterialTheme.typography.titleSmall)
        }
        Act("영상 만들어 저장", { store.reelSave() }, strong = !p.savedPhotos, enabled = store.reelProgress == null, icon = Ic.down)
        StepErr(store, "reel") { store.reelSave() }
        Act("사진만 저장", { store.savePhotos() })
        StepErr(store, "photos") { store.savePhotos() }
        More {
            Body("음악은 인스타에서 넣어요. 인스타 편집기에서 직접 만들고 싶으면 [사진만 저장] — 이름은 '글 제목_01, 02…'(장면 순서)예요.")
            Act("표지 이미지 저장", { store.saveCover() })
            Hint("대표 사진 위에 커버 문구를 얹은 세로 그림(1080×1920)이 저장돼요. 릴스 커버로 쓰세요.")
        }
        StepErr(store, "cover") { store.saveCover() }
    }
    Step(2, p.copiedText, "캡션 복사") {
        if (d.notice.isNotEmpty()) Body("맨 앞 [광고] 줄은 지우지 마세요.")
        Act(if (p.copiedText) "캡션 다시 복사" else "캡션 복사", { store.copyText() }, strong = p.savedPhotos && !p.copiedText, icon = Ic.copy, full = true)
    }
    Step(3, p.url.isNotEmpty(), "인스타에 바로 올리기") {
        Body(if (store.igOn) "**@${store.igUser}** 계정에 영상과 캡션을 한 번에 올려요. 올리기 전에 영상·캡션을 한 번 더 보여 드려요."
            else "인스타를 한 번 연결해 두면 확인 뒤 버튼 한 번으로 올라가요.")
        // 채운 버튼은 차례대로 ①→②→③ (확정안 D7): ①·②를 끝낸 뒤에만 ③을 채운다(채운 버튼 하나). ①에서 만든 영상을 ③이 다시 쓴다
        if (store.igOn) Act("확인하고 바로 올리기", { store.igReview() }, strong = p.savedPhotos && p.copiedText && p.url.isEmpty(), enabled = store.reelProgress == null, icon = Ic.play)
        else Act("인스타 연결", { store.igSetupOpen = true })
        StepErr(store, "ig") { store.igReview() }
        Hint("음악을 넣으려면 아래 [인스타에서 직접 올리기]로 (올린 뒤에는 못 넣어요).")
    }
    Step(4, false, "또는 인스타에서 직접 올리기") {
        val lines = buildList {
            add("아래 [인스타 열기] → 아래쪽 **[+]** → **릴스** → 저장한 영상 고르기")
            add("음악 넣기 (원하면) → **다음**")
            add("커버 수정에서 **첫 장면**(커버 문구가 보이는 장면) 고르기")
            add("캡션 칸에 **붙여넣기**")
            if (!d.account.isNullOrEmpty()) add("**사람 태그**에 ${d.account} 넣기")
            if (!d.place.isNullOrEmpty()) add("**위치 추가**에서 가게 이름 검색")
            if (paid) add("**고급 설정 → 유료 파트너십 레이블 추가** 켜기 (업체 계정이 있으면 함께 고르기)")
            if (!d.link.isNullOrEmpty()) add("캡션 링크는 눌러지지 않아요. 쿠팡 링크는 **프로필 링크**나 스토리 링크 스티커에도 넣어 두세요")
            add("**공유**")
        }
        More("순서 보기") {
            lines.forEachIndexed { k, s ->
                Row {
                    Text("${k + 1}.", Modifier.defaultMinSize(minWidth = 24.dp).padding(end = 4.dp), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.W700)
                    Text(boldText(s), style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
        Act("인스타 열기", { store.openUrl(INSTA_HOME) }, icon = Ic.out)
    }
    Step(5, p.url.isNotEmpty(), if (p.url.isNotEmpty()) "게시 완료" else "릴스 주소 넣기", last = true) {
        AttachChecks(store, p)
        Body("릴스의 [⋯] → 링크 복사로 주소를 가져오세요.${if (p.i("유형") in K.GUIDE) " 체험단 사이트에 낼 주소로 보관돼요." else ""}")
        UrlBox(store, p, "https://www.instagram.com/reel/…", "게시한 릴스 주소")
        if (p.url.isEmpty() && store.igOn) Act("올라갔는지 확인", { store.igCheck() }, enabled = !store.igChecking)   // 올리기가 끊겼을 때 (B-05)
        StatsBox(store, p)
    }
}

// ---------- 공통 조각 ----------

/** 경고(필수 경고 / 남은 N건) · 가이드 금지 사항 */
@Composable
private fun Warns(p: Post) {
    val cs = MaterialTheme.colorScheme
    val hard = Rules.hardWarn(p.warns)
    val w = p.warns.size
    val msg = when {
        hard != null -> "$hard. 대가를 받은 글이면 표시 문구가 꼭 있어야 해요."
        w > 0 -> "고칠 것 ${w}건이 남아 있어요. 그대로 옮겨도 되지만 먼저 고치는 걸 권해요."
        else -> null
    }
    if (msg != null) {
        NoteCard(Ic.warn, cs.errorContainer, cs.onErrorContainer) { Text(msg, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.W600) }
    }
    val rule = Rules.jsTrim(p.i("금지사항"))
    if (rule.isNotEmpty()) {
        NoteCard(Ic.info, cs.surfaceContainer, cs.onSurface) { Text("가이드 금지 사항: $rule", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.W600) }
    }
}

/** 번호 단계 한 칸 (웹 .ship li 두 모양): 끝남 = 잉크 채움 + 체크 / 나머지 = 회색 점선 원 + 번호 */
@Composable
private fun Step(n: Int, done: Boolean, title: String, last: Boolean = false, content: @Composable ColumnScope.() -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 16.dp)) {
        val circle = Modifier.size(28.dp * maxOf(1f, fontScale() * .8f)).clip(CircleShape)   // 큰 글씨면 원도 커져 번호가 넘치지 않게
        if (done) {
            Box(circle.background(MaterialTheme.colorScheme.primary).semantics { contentDescription = "${n}단계 끝" }, contentAlignment = Alignment.Center) {
                Icon(Ic.check, null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onPrimary)
            }
        } else {
            Box(circle.dashed(MaterialTheme.colorScheme.outline, 40.dp), contentAlignment = Alignment.Center) {
                Text("$n", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.W800)
            }
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(title, Modifier.padding(top = 2.dp), style = MaterialTheme.typography.titleMedium)
            content()
        }
    }
    if (!last) HorizontalDivider()
}

/** 단계 버튼: 다음 할 일이면 채운 버튼, 아니면 테두리 버튼 (강조 규칙 그대로) */
@Composable
private fun Act(
    text: String, onClick: () -> Unit, strong: Boolean = false, enabled: Boolean = true,
    icon: ImageVector? = null, full: Boolean = false,
) {
    val m = if (full) Modifier.fillMaxWidth().padding(top = 2.dp) else Modifier.padding(top = 2.dp)
    val inner: @Composable () -> Unit = {
        if (icon != null) {
            Icon(icon, null, Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
        }
        Text(text)
    }
    if (strong) Button(onClick, m, enabled = enabled) { inner() } else OutlinedButton(onClick, m, enabled = enabled) { inner() }
}

/** 주소 칸 + 칸 밖 버튼 줄 [붙여넣기]/[주소 복사] · [주소 저장] · 체험단 사이트 (칸 안 버튼이 큰 글씨에서 입력을 덮지 않게, R7) */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun UrlBox(store: Store, p: Post, hint: String, label: String) {
    var text by remember(p.id, p.url) { mutableStateOf(p.url) }
    val focus = remember { FocusRequester() }
    OutlinedTextField(
        text, { text = it }, Modifier.fillMaxWidth().focusRequester(focus), singleLine = true,
        label = { Text(label) }, placeholder = { Text(hint) }, shape = MaterialTheme.shapes.medium,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Done),
    )
    val plat = p.i("플랫폼")
    val site = p.url.isNotEmpty() && p.i("유형") in K.GUIDE && K.SITES[plat] != null
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (p.url.isNotEmpty()) OutlinedButton({ store.copyUrl() }) { Text("주소 복사") }
        else OutlinedButton({
            val v = store.pasteUrl()
            if (v != null) text = v else runCatching { focus.requestFocus() }   // 막히면 칸을 길게 눌러 붙여넣게
        }) {
            Icon(Ic.paste, null, Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text("붙여넣기")
        }
        OutlinedButton({ store.saveUrl(text) }) { Text("주소 저장") }
        if (site) Button({ store.submit() }) {
            Icon(Ic.out, null, Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text("주소 복사 + $plat 열기")
        }
    }
    if (site) Hint("${plat}에서 로그인 → 내 캠페인(마이페이지) → 리뷰 등록 칸에 붙여넣으세요.")
}

/** 단계 카드 안에 남는 실패 글 + [다시 시도] (토스트가 사라져도 남게, P1-8) */
@Composable
private fun StepErr(store: Store, key: String, retry: () -> Unit) {
    val msg = store.shipErr[key] ?: return
    val cs = MaterialTheme.colorScheme
    Column(
        Modifier.fillMaxWidth().clip(MaterialTheme.shapes.small).background(cs.errorContainer).padding(start = 12.dp, end = 4.dp, top = 8.dp)
            .semantics { liveRegion = LiveRegionMode.Assertive },
    ) {
        Text(msg, style = MaterialTheme.typography.bodyMedium, color = cs.onErrorContainer, fontWeight = FontWeight.W700)
        TextButton(retry, Modifier.align(Alignment.End), enabled = store.reelProgress == null) { Text("다시 시도", color = cs.onErrorContainer, fontWeight = FontWeight.W700) }
    }
}

@Composable
private fun Body(s: String) = Text(boldText(s, MaterialTheme.colorScheme.onSurface), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)

@Composable
private fun Hint(s: String) = HintText(s)
