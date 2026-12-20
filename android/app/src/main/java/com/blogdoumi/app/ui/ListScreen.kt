package com.blogdoumi.app.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.foundation.layout.offset
import androidx.activity.compose.BackHandler
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Switch
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.blogdoumi.app.Store
import com.blogdoumi.app.model.Post
import com.blogdoumi.app.model.Rules
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit

// 화면 A — 목록. 위 앱 바(먹놀키 · [?] · ⋮) + 글 카드 + 백업 묶음 + 오른쪽 아래 [새 글]

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ListScreen(store: Store, listState: LazyListState) {
    var serverOpen by rememberSaveable { mutableStateOf(false) }
    val bar = TopAppBarDefaults.enterAlwaysScrollBehavior()
    val wide by remember { derivedStateOf { listState.firstVisibleItemIndex == 0 } }   // 내리면 [새 글] 이 아이콘만 남게
    // 서버 실패 안내 줄은 맨 위에 새로 끼어들므로, 생기면 맨 위로 올려 보이게
    LaunchedEffect(store.serverDown, store.update) { if (store.serverDown || store.update != null) listState.scrollToItem(0) }
    val today = LocalDate.now()
    val doing = store.posts.filter { it.url.isEmpty() }.sortedWith(Rules.byDeadline(today))
    val done = store.posts.filter { it.url.isNotEmpty() }.sortedByDescending { it.doneAt ?: 0L }
    val picking = store.picking
    Scaffold(
        Modifier.nestedScroll(bar.nestedScrollConnection),
        topBar = {
            if (picking) PickBar(store, doing.size)   // 골라 지우기 중: 같은 높이의 앱 바로 바뀌어 목록이 밀리지 않는다 (Gmail·Files 방식)
            else TopAppBar(
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        BrandMark(28.dp)
                        Spacer(Modifier.size(10.dp))
                        Text("먹놀키", fontWeight = FontWeight.W800)
                    }
                },
                actions = {
                    HelpMenu(store)
                    ManageMenu(store) { serverOpen = true }
                },
                scrollBehavior = bar,
            )
        },
        floatingActionButton = {
            if (!picking) ExtendedFloatingActionButton(
                text = { Text("새 글 쓰기") }, icon = { Icon(Ic.plus, null) }, onClick = { store.newPost() },
                modifier = Modifier.coach("new"), expanded = wide,
                containerColor = MaterialTheme.colorScheme.primary, contentColor = MaterialTheme.colorScheme.onPrimary,
            )
        },
        snackbarHost = { if (!store.needLogin) ToastSnack(store) },
    ) { pad ->
        var open by remember(doing.isEmpty()) { mutableStateOf(doing.isEmpty()) }   // 진행 중이 0개면 펼친 채 시작
        LazyColumn(
            Modifier.page(), state = listState,
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = pad.calculateTopPadding() + 4.dp, bottom = pad.calculateBottomPadding() + 96.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            store.update?.let { u -> item("update") { UpdateCard(store, u) } }
            if (store.serverDown) item("server") { ServerDownCard(store) { serverOpen = true } }
            if (store.sync.line() != null) item("sync") { SyncLine(store) }   // ☁️ 동기화 상태 줄
            if (!picking && store.posts.any { it.url.isNotEmpty() }) item("rhythm") { RhythmCard(store) }   // G-02 발행 리듬
            if (store.posts.isEmpty()) item("empty") { Column { Empty(); Spacer(Modifier.size(12.dp)); ConnectRow(store) } }
            if (doing.isNotEmpty()) {
                item("doingH") {
                    // '발행 완료' 머리 줄과 같은 틀 (최소 48, 위 8). [선택] 이 숨어도 높이가 그대로
                    Row(
                        Modifier.fillMaxWidth().defaultMinSize(minHeight = 48.dp).padding(top = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            "진행 중 · ${doing.size}", Modifier.weight(1f),
                            style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface,
                        )
                        if (!picking) TextButton({ store.pickMode(true) }, Modifier.offset(x = 12.dp)) { Text("선택") }   // 글자 끝을 카드 오른쪽 끝선에 맞춤
                    }
                }
                items(doing, key = { it.id }) { PostCard(store, it, today) }
            }
            if (!picking) {   // 고르는 동안에는 진행 중 글만 (발행 완료·휴지통·백업 숨김)
                if (done.isNotEmpty()) {
                    item("doneH") {
                        Row(
                            Modifier.fillMaxWidth().defaultMinSize(minHeight = 48.dp).clip(MaterialTheme.shapes.small)
                                .clickable(role = Role.Button, onClickLabel = if (open) "접기" else "펼치기") { open = !open }
                                .padding(top = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                "발행 완료 · ${done.size}", Modifier.weight(1f),
                                style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface,
                            )
                            Icon(Ic.chevronDown, null, Modifier.rotate(if (open) 180f else 0f), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    if (open) items(done, key = { it.id }) { PostCard(store, it, today) }
                }
                if (store.bin.isNotEmpty()) item("bin") { BinCard(store) }
                if (store.posts.isNotEmpty()) item("backup") { BackupCard(store) }
            }
        }
    }
    BackHandler(enabled = store.picking) { store.pickMode(false) }
    if (serverOpen) ServerDialog(store) { serverOpen = false }
}

@Composable
private fun Header(text: String) {
    Text(
        text, Modifier.padding(top = 8.dp, bottom = 2.dp),
        style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface,
    )
}

/** [?] → 글자 메뉴 (바로 실행하지 않음) */
@Composable
private fun HelpMenu(store: Store) {
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton({ open = true }, Modifier.semantics { contentDescription = "도움말" }) { Icon(Ic.help, null) }
        DropdownMenu(open, { open = false }) {
            DropdownMenuItem({ Text("따라하기 처음부터") }, { open = false; store.tour() })
            DropdownMenuItem({ Text("사용법 보기") }, { open = false; store.openGuide() })
        }
    }
}

/** ⋮ 더 보기 (웹 [⋯ 더 보기]와 같은 항목·이름, 평가 V02 T6): 웹과 같은 것 | 앱 설정 | 앱 정보.
 *  [인스타 연결](연결 전)·☁️ 계정은 메뉴 밖 ConnectRow 에 */
@Composable
private fun ManageMenu(store: Store, onServer: () -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton({ open = true }, Modifier.semantics { contentDescription = "더 보기" }) { Icon(Ic.more, null) }
        DropdownMenu(open, { open = false }) {
            DropdownMenuItem(
                { Text("백업 받기") }, { open = false; store.backup() },
                leadingIcon = { Icon(Ic.down, null) }, enabled = store.posts.isNotEmpty(),
            )
            DropdownMenuItem({ Text("불러오기") }, { open = false; store.restore() }, leadingIcon = { Icon(Ic.paste, null) })
            if (store.igOn) DropdownMenuItem(
                { Text("인스타 @${store.igUser}") }, { open = false; store.igSetupOpen = true },
                leadingIcon = { Icon(Ic.play, null) },
            )
            DropdownMenuItem(
                { Text(if (store.myStyle.isNotEmpty()) "내 말투 ✓" else "내 말투 배우기") }, { open = false; store.myStyleOpen = true },
                leadingIcon = { Icon(Ic.chat, null) },
            )
            DropdownMenuItem(   // G-04 블로그 글 끝 인스타 안내 (켜면 계정을 묻는 창)
                { Text(if (store.myInsta.isNotEmpty()) "글 끝 ${store.myInsta}" else "글 끝 인스타 안내") },
                { if (store.myInsta.isNotEmpty()) store.myInstaOff() else { open = false; store.myInstaOpen = true } },
                leadingIcon = { Icon(Ic.chat, null) },
                trailingIcon = { Switch(store.myInsta.isNotEmpty(), null) },
                modifier = Modifier.semantics { contentDescription = if (store.myInsta.isNotEmpty()) "블로그 글 끝 인스타 안내 켜짐 ${store.myInsta}" else "블로그 글 끝 인스타 안내 꺼짐" },
            )
            HorizontalDivider()
            DropdownMenuItem(   // 주 1회 자동 백업 (기본 켬, S-02)
                { Text("주 1회 자동 백업") }, { store.setAutoBackup(!store.autoBackupOn) },
                leadingIcon = { Icon(Ic.down, null) },
                trailingIcon = { Switch(store.autoBackupOn, null) },
                modifier = Modifier.semantics { contentDescription = if (store.autoBackupOn) "주 1회 자동 백업 켜짐" else "주 1회 자동 백업 꺼짐" },
            )
            DropdownMenuItem(   // 기본은 밝은 화면, 여기서만 어둡게
                { Text("다크모드") }, { store.setDark(!darkMode) },
                leadingIcon = { Icon(Ic.moon, null) },
                trailingIcon = { Switch(darkMode, null) },
                modifier = Modifier.semantics { contentDescription = if (darkMode) "다크모드 켜짐" else "다크모드 꺼짐" },
            )
            DropdownMenuItem({ Text("서버 주소") }, { open = false; onServer() }, leadingIcon = { Icon(Ic.out, null) })
            HorizontalDivider()
            if (store.canUpdate) DropdownMenuItem({ Text("업데이트 확인") }, { open = false; store.checkUpdate(true) }, leadingIcon = { Icon(Ic.down, null) })
            DropdownMenuItem({ Text("개인정보 처리방침") }, { open = false; store.openPrivacy() }, leadingIcon = { Icon(Ic.lock, null) })
        }
    }
}

/** 메뉴 밖 버튼 줄 (웹 .backup 줄): [인스타 연결](연결 전에만) · [☁️ 로그인·가입 / 내 계정](동기화 서버일 때만). 둘 다 없으면 안 그림 */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun ConnectRow(store: Store) {
    if (store.igOn && !store.sync.on) return
    androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (!store.igOn) OutlinedButton({ store.igSetupOpen = true }) { Text("인스타 연결") }
        if (store.sync.on) OutlinedButton({ store.sync.openAcct() }) { Text(if (store.sync.signedIn) "☁️ 내 계정" else "☁️ 로그인·가입") }
    }
}

/** 서버 연결 실패 안내 카드: [다시 연결](주 버튼) + [서버 주소](글자 버튼). 인터넷이 다시 붙거나 앱으로 돌아오면 저절로 다시 확인 */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun ServerDownCard(store: Store, onServer: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    NoteCard(Ic.warn, cs.errorContainer, cs.onErrorContainer) {
        Text("서버에 연결하지 못했어요", style = MaterialTheme.typography.titleSmall)
        Text(
            "무료 서버가 잠들어 있으면 깨는 데 1분쯤 걸려요. 인터넷이 켜져 있는지 확인하고 [다시 연결]을 눌러 주세요.",
            style = MaterialTheme.typography.bodyMedium,
        )
        androidx.compose.foundation.layout.FlowRow(
            Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End), verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            TextButton(onServer) { Text("서버 주소", color = cs.onErrorContainer, fontWeight = FontWeight.W700) }
            androidx.compose.material3.Button(
                { store.reconnect() }, enabled = !store.connecting,
                colors = androidx.compose.material3.ButtonDefaults.buttonColors(containerColor = cs.error, contentColor = cs.onError),
            ) { Text(if (store.connecting) "연결하는 중…" else "다시 연결") }
        }
    }
}

/** 새 버전 안내 카드 (direct 빌드): 바뀐 점 3줄 + [업데이트]/[나중에], 내려받는 중 %, 실패 시 [다시 시도] */
@Composable
private fun UpdateCard(store: Store, u: com.blogdoumi.app.net.UpdateInfo) {
    val cs = MaterialTheme.colorScheme
    NoteCard(Ic.down, cs.secondaryContainer, cs.onSecondaryContainer, Modifier.semantics { liveRegion = androidx.compose.ui.semantics.LiveRegionMode.Polite }) {
        Text("새 버전 ${u.name}이 나왔어요", style = MaterialTheme.typography.titleSmall)
        if (store.tooOld) Text("지금 앱은 서버와 맞지 않아 일부 기능이 안 될 수 있어요. 업데이트해 주세요", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.W700)
        if (u.notes.isNotEmpty()) Text(u.notes.take(3).joinToString("\n") { "• $it" }, style = MaterialTheme.typography.bodyMedium)
        val pct = store.updPct
        when {
            pct != null -> {
                androidx.compose.material3.LinearProgressIndicator(progress = { pct / 100f }, modifier = Modifier.fillMaxWidth())
                Text("내려받는 중 $pct%", style = MaterialTheme.typography.titleSmall)
            }
            store.updErr -> {
                Text("내려받지 못했어요. 인터넷을 확인하고 다시 눌러 주세요", style = MaterialTheme.typography.bodyMedium, color = cs.error, fontWeight = FontWeight.W700)
            }
        }
        store.updNote?.let { Text(it, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.W700) }
        if (pct == null) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
            TextButton({ store.laterUpdate() }) { Text("나중에") }
            androidx.compose.material3.Button({ store.startUpdate() }) { Text(if (store.updErr) "다시 시도" else "업데이트") }
        }
        Text("쓰던 글은 그대로 남아요", style = MaterialTheme.typography.bodySmall, color = cs.onSecondaryContainer.copy(alpha = .8f))
    }
}

/** 빈 목록: 노트 한 장 (고장처럼 보이지 않게 — 첫 글 테이프 + 할 일 3줄). 모눈은 그리지 않음 (확정안 D10) */
@Composable
private fun Empty() {
    val cs = MaterialTheme.colorScheme
    Paper(Modifier.padding(top = 24.dp), pad = 20.dp) {
        Tape("첫 글", C.tapeFirst)
        Text("아직 글이 없어요", Modifier.padding(top = 10.dp, bottom = 12.dp), style = MaterialTheme.typography.titleLarge)
        listOf("사진 고르기", "느낀 점 체크", "초안 만들기").forEachIndexed { i, s ->
            Row(Modifier.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(26.dp * maxOf(1f, fontScale() * .8f)).dashed(cs.outline, 40.dp), contentAlignment = Alignment.Center) {
                    Text("${i + 1}", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.W800)
                }
                Spacer(Modifier.size(10.dp))
                Text(s, style = MaterialTheme.typography.bodyLarge)
            }
        }
        Text("글은 이 폰에만 보관돼요.", Modifier.padding(top = 12.dp), style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant)
        Text("오른쪽 아래 [새 글 쓰기]를 눌러 시작하세요", style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant)
    }
}

/** 글 카드(종이, 웹 card): 테이프(글 종류) · 회색 채널·사이트·발행 완료 · 마감 배지 / 썸네일 64 + 제목 2줄 + 사진 N장 / '4/6 검사' + 막대 하나 (P1-6).
 *  골라 지우기 중에는 썸네일 왼쪽 위에 선택 원(포토 앱 방식), 카드 전체가 체크박스. 진행 중 글을 길게 누르면 선택 시작 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun PostCard(store: Store, p: Post, today: LocalDate) {
    val cs = MaterialTheme.colorScheme
    val t = p.i("유형")
    val where = (if (Rules.isReels(p)) "인스타" else "블로그") + (if (t == "체험단" && p.i("플랫폼").isNotEmpty()) " · " + p.i("플랫폼") else "") +
        (if (p.url.isNotEmpty()) " · 발행 완료" else "")
    val note = if (p.error.isNotEmpty()) "오류가 났어요 — 열어서 확인" else "사진 ${p.media.size}장"
    val (step, fill) = Rules.progress(p)
    val picking = store.picking
    val on = picking && p.id in store.picked
    val shape = MaterialTheme.shapes.large
    Paper(
        Modifier
            .then(if (on) Modifier.border(2.dp, cs.primary, shape) else Modifier)   // 덧그리기라 크기 변화 없음
            .clip(shape)
            .combinedClickable(
                role = if (picking) Role.Checkbox else Role.Button,
                onClickLabel = if (picking) null else "열기",
                onLongClickLabel = if (picking || p.url.isNotEmpty()) null else "여러 개 선택",
                onLongClick = if (picking || p.url.isNotEmpty()) null else ({ store.pickMode(true); store.pickOne(p.id) }),
                onClick = { if (picking) store.pickOne(p.id) else store.open(p.id) },
            )
            .semantics(mergeDescendants = true) { if (picking) toggleableState = ToggleableState(on) },
        pad = 14.dp,
        color = C.paper,   // 고른 표시는 테두리 + 체크 원만 (회색 채움은 썸네일·막대를 지워서 뺌, 디자인 검토)
    ) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Tape(t.ifEmpty { "글 종류 없음" }, C.tape(t), Modifier.widthIn(max = 168.dp))   // 줄의 60% 안 (R2)
            Text(
                where, Modifier.weight(1f), style = MaterialTheme.typography.labelMedium, color = if (p.url.isNotEmpty()) C.ok else cs.onSurfaceVariant,
                maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.End,
            )
            DdayTag(p, today)
            if (Rules.needViews(p)) Text(   // G-01: 발행 7일이 지났는데 조회수가 없음
                "조회수 적기", Modifier.clip(MaterialTheme.shapes.extraSmall).background(C.noteBg).padding(horizontal = 6.dp, vertical = 1.dp),
                color = C.note, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.W700, maxLines = 1,
            ) else p.stats?.views?.takeIf { it > 0 }?.let { Text("조회 $it", style = MaterialTheme.typography.labelMedium, maxLines = 1) }
        }
        Row(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            val thumb = p.media.firstOrNull()?.thumb
            Box(Modifier.size(64.dp).clip(MaterialTheme.shapes.medium).background(cs.surfaceVariant), contentAlignment = Alignment.Center) {
                if (thumb != null) MediaImage(thumb, 240, Modifier.size(64.dp), crop = true)
                else if (!picking) Icon(Ic.image, null, Modifier.size(24.dp), tint = cs.onSurfaceVariant)
                if (picking) PickMark(on, Modifier.align(Alignment.TopStart).padding(6.dp))
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(Rules.titleOf(p), style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(
                    note, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis,
                    color = if (p.error.isNotEmpty()) cs.error else cs.onSurfaceVariant,
                    fontWeight = if (p.error.isNotEmpty()) FontWeight.W700 else null,
                )
            }
        }
        // 진행: 글자로도 알린다 (색만으로 알리지 않게)
        Row(Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(step, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.W700, maxLines = 1)
            LinearProgressIndicator(
                { fill }, Modifier.weight(1f).height(6.dp), color = if (fill >= 1f) C.ok else cs.onSurface, trackColor = cs.outlineVariant,
                strokeCap = StrokeCap.Round, gapSize = 0.dp, drawStopIndicator = {},
            )
        }
    }
}

/** 썸네일 왼쪽 위 선택 원 24dp (포토 앱 방식). 장식 — 읽어 주기는 카드가 체크박스로 맡는다 */
@Composable
private fun PickMark(on: Boolean, modifier: Modifier = Modifier) {
    val cs = MaterialTheme.colorScheme
    Box(
        modifier.size(24.dp).clip(CircleShape)
            .background(if (on) cs.primary else C.paper)
            .border(2.dp, if (on) C.paper else cs.outline, CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        if (on) Icon(Ic.check, null, Modifier.size(16.dp), tint = cs.onPrimary)
    }
}

/** 골라 지우기 중 위 앱 바 (Gmail·Files 방식): [X] N개 선택 · [모두/해제] [휴지통으로] (웹 pickBar) */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PickBar(store: Store, total: Int) {
    val cs = MaterialTheme.colorScheme
    val n = store.picked.size
    val all = n > 0 && n >= total
    val big = fontScale() > 1.3f
    TopAppBar(
        navigationIcon = { IconButton({ store.pickMode(false) }) { Icon(Ic.x, "선택 끝내기") } },
        title = { Text("${n}개 선택", Modifier.semantics { liveRegion = LiveRegionMode.Polite }, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        actions = {
            TextButton(
                { if (all) store.pickMode(true) else store.pickAll() },   // pickMode(true) = 고른 것만 비우고 선택은 계속
                Modifier.semantics { contentDescription = if (all) "모두 선택 해제" else "모두 선택" },
            ) { Text(if (all) "선택 해제" else "모두 선택", maxLines = 1) }
            if (big) IconButton({ store.pickTrash() }, enabled = n > 0) { Icon(Ic.delete, "휴지통으로 옮기기") }
            else Button(
                { store.pickTrash() }, Modifier.padding(start = 4.dp, end = 8.dp), enabled = n > 0,
                contentPadding = PaddingValues(horizontal = 16.dp),
            ) { Text("휴지통으로", maxLines = 1) }
        },
        colors = TopAppBarDefaults.topAppBarColors(
            containerColor = cs.secondaryContainer, scrolledContainerColor = cs.secondaryContainer,
            navigationIconContentColor = cs.onSecondaryContainer, titleContentColor = cs.onSecondaryContainer,
            actionIconContentColor = cs.onSecondaryContainer,
        ),
    )
}

/** 휴지통 (웹 trashHtml): '발행 완료'와 같은 머리 줄. 펼치면 종이 한 장 안에 글 줄 + [지금 지우기] [되살리기], 아래 [휴지통 비우기] */
@Composable
private fun BinCard(store: Store) {
    var open by rememberSaveable { mutableStateOf(false) }
    val cs = MaterialTheme.colorScheme
    val danger = ButtonDefaults.textButtonColors(contentColor = cs.error)
    Column {
        Row(
            Modifier.fillMaxWidth().defaultMinSize(minHeight = 48.dp).clip(MaterialTheme.shapes.small)
                .clickable(role = Role.Button, onClickLabel = if (open) "접기" else "펼치기") { open = !open }.padding(top = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("휴지통 · ${store.bin.size}", Modifier.weight(1f), style = MaterialTheme.typography.titleSmall, color = cs.onSurface)
            Icon(Ic.chevronDown, null, Modifier.rotate(if (open) 180f else 0f), tint = cs.onSurfaceVariant)
        }
        if (open) {
            Text(
                "지운 글은 2일 뒤 저절로 사라져요. 그 전엔 되살릴 수 있어요.",
                Modifier.padding(bottom = 8.dp), style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant,
            )
            Paper(pad = 0.dp) {
                store.bin.sortedByDescending { it.trashed ?: 0L }.forEachIndexed { i, p ->
                    if (i > 0) HorizontalDivider(color = cs.outlineVariant)
                    Column(Modifier.padding(start = 16.dp, end = 8.dp, top = 12.dp, bottom = 4.dp)) {
                        Text(Rules.titleOf(p), Modifier.padding(end = 8.dp), style = MaterialTheme.typography.titleSmall, color = cs.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            listOf(p.i("유형"), "${binLeft(p.trashed ?: 0L, store.TRASH_MS)} 자동 삭제").filter { it.isNotEmpty() }.joinToString(" · "),
                            style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant,
                        )
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
                            TextButton({ store.purge(listOf(p.id)) }, colors = danger) { Text("지금 지우기") }
                            OutlinedButton({ store.untrash(p.id) }) { Text("되살리기") }
                        }
                    }
                }
            }
            TextButton({ store.purge(null) }, Modifier.align(Alignment.End).offset(x = 12.dp), colors = danger) {
                Icon(Ic.delete, null, Modifier.size(18.dp))
                Spacer(Modifier.size(6.dp))
                Text("휴지통 비우기")
            }
        }
    }
}

/** 남은 시간: '2일 뒤' / '5시간 뒤' (웹 trashHtml left) */
internal fun binLeft(trashed: Long, ttl: Long): String {
    val hr = maxOf(1L, (trashed + ttl - System.currentTimeMillis() + 3_599_999L) / 3_600_000L)
    return if (hr > 24) "${(hr + 23) / 24}일 뒤" else "${hr}시간 뒤"
}

/** 목록 맨 아래 백업 묶음. 30일이 넘었거나 한 번도 안 했으면 눈에 띄는 색 */
@Composable
private fun BackupCard(store: Store) {
    val cs = MaterialTheme.colorScheme
    // 직접 받은 백업과 자동 백업 중 더 최근 것으로 판단 (자동 백업이 있는데 '백업한 적 없어요'가 같이 뜨던 충돌, 평가보고서 V02 2단계)
    val newest = listOfNotNull(store.lastBackup, store.lastAutoBackup).filter { it > 0L }.maxOrNull()
    val old = newest == null || daysSince(newest) >= 30
    Paper(
        Modifier.padding(top = 16.dp), pad = 0.dp,
        color = if (old) C.noteBg else C.paper, border = if (old) C.noteLine else cs.outlineVariant,
    ) {
        Column(Modifier.padding(start = 16.dp, end = 8.dp, top = 14.dp, bottom = 6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("백업", style = MaterialTheme.typography.titleSmall)
            Text(
                if (store.sync.canSync) "글과 줄인 사진·720p 영상 사본은 내 계정에도 보관돼 다른 기기(웹·폰 앱)에서도 릴스를 만들 수 있어요. 원본은 이 기기에만 있어요."
                else "글은 이 폰에만 있어요.${if (store.sync.on) " ☁️ 로그인하면 다른 기기와 글·사진이 맞춰져요." else ""} 가끔 [백업 받기]로 파일을 받아 카톡 '나에게 보내기'로 보관하세요. 사진은 백업에 들어가지 않아요.",
                Modifier.padding(end = 8.dp), style = MaterialTheme.typography.bodyMedium,
            )
            ConnectRow(store)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    lastBackupText(newest, auto = newest != null && newest == store.lastAutoBackup), Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.W700,
                    color = if (old) C.note else Color.Unspecified,
                )
                TextButton({ store.backup() }) {
                    Icon(Ic.down, null, Modifier.size(18.dp))
                    Spacer(Modifier.size(6.dp))
                    Text("백업 받기")
                }
            }
            val fail = store.autoBackupFail?.takeIf { f -> store.autoBackupOn && (store.lastAutoBackup ?: 0L) < f }
            Text(
                fail?.let { autoBackupFailText(it) } ?: autoBackupText(store), Modifier.padding(bottom = 8.dp),
                style = MaterialTheme.typography.bodySmall, color = if (fail != null) cs.error else cs.onSurfaceVariant,
                fontWeight = if (fail != null) FontWeight.W700 else null,
            )
        }
    }
}

private fun daysSince(at: Long): Long =
    ChronoUnit.DAYS.between(Instant.ofEpochMilli(at).atZone(ZoneId.systemDefault()).toLocalDate(), LocalDate.now())

/** '마지막 자동 백업: 12월 19일 · 다운로드 › 블로그도우미' / 꺼짐 / 아직 */
private fun autoBackupText(store: Store): String {
    if (!store.autoBackupOn) return "주 1회 자동 백업: 꺼짐 (⋮ 메뉴에서 켜요)"
    val at = store.lastAutoBackup?.takeIf { it > 0L } ?: return "주 1회 자동 백업: 아직 없어요 (앱을 열면 다운로드 폴더에 저장돼요)"
    val d = Instant.ofEpochMilli(at).atZone(ZoneId.systemDefault()).toLocalDate()
    return "마지막 자동 백업: ${d.monthValue}월 ${d.dayOfMonth}일 · 다운로드 › 블로그도우미"
}

private fun lastBackupText(at: Long?, auto: Boolean = false): String {
    if (at == null || at <= 0L) return "아직 백업한 적 없어요"
    val n = daysSince(at)
    val how = if (auto) " (자동)" else ""
    return if (n <= 0L) "마지막 백업: 오늘$how" else "마지막 백업: ${n}일 전$how"
}

/** 자동 백업이 실패했을 때 카드 줄 (다음에 앱을 열면 다시 시도) */
internal fun autoBackupFailText(at: Long): String {
    val d = Instant.ofEpochMilli(at).atZone(ZoneId.systemDefault()).toLocalDate()
    return "자동 백업 실패 (${d.monthValue}월 ${d.dayOfMonth}일) · 다운로드 폴더에 저장하지 못했어요. 앱을 다시 열면 또 해 볼게요. 급하면 [백업 받기]를 눌러 주세요"
}

@Composable
private fun ServerDialog(store: Store, close: () -> Unit) {
    var v by remember { mutableStateOf(store.server) }
    AlertDialog(
        onDismissRequest = close,
        title = { Text("서버 주소") },
        text = {
            OutlinedTextField(
                v, { v = it }, Modifier.fillMaxWidth(), singleLine = true,
                label = { Text("서버 주소") }, supportingText = { Text("https:// 로 시작해야 해요") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
            )
        },
        confirmButton = { TextButton({ store.setServer(v); close() }) { Text("저장", fontWeight = FontWeight.W700) } },
        dismissButton = { TextButton(close) { Text("취소") } },
    )
}

