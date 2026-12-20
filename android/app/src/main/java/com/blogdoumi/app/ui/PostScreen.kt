package com.blogdoumi.app.ui

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.TextButton
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.MediumTopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.foundation.layout.Row
import androidx.compose.ui.Alignment
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.unit.sp
import com.blogdoumi.app.model.K
import com.blogdoumi.app.model.Post
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.blogdoumi.app.Store
import com.blogdoumi.app.model.Rules

// 화면 B — 글 화면 틀: 위 앱 바(← · 제목 · [네이버에 올리기]/[인스타에 올리기] · ⋮) → 고정 탭 → 진행 막대·안내 한 줄·오류 → 정보/초안 → 아래 고정 영역(Dock.kt)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PostScreen(store: Store, id: String? = store.curId) {
    // id 로 찾는다: 목록으로 밀려 나가는 동안(cur 가 이미 비었어도) 화면이 비지 않게
    val p = store.posts.find { it.id == id } ?: return
    val tab = if (store.tab == "draft" && p.draft != null) "draft" else "info"   // 초안이 없으면 정보 탭
    // 두 탭을 옆으로 밀어 넘기기 (탭 줄과 연동). 초안이 없으면 한 장
    val pages = if (p.draft != null) 2 else 1
    val pager = rememberPagerState(initialPage = if (tab == "draft") 1 else 0) { pages }
    LaunchedEffect(tab, pages) {
        val want = if (tab == "draft") 1 else 0
        if (want < pages && pager.currentPage != want) pager.animateScrollToPage(want)
    }
    LaunchedEffect(pager) {
        snapshotFlow { pager.settledPage }.collect { pg ->
            val t = if (pg == 1) "draft" else "info"
            if (store.curId == p.id && store.tab != t) store.setTab(t)
        }
    }
    // 긴 가게 이름: 펼친 제목 2줄까지, 접히면 1줄 말줄임 (확정안 R1). 펼친 높이는 글자 배율에 맞춰 늘린다
    val bar = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    val titleLine = with(LocalDensity.current) { 32.sp.toDp() }
    val now = Rules.steps(p).second
    // 채운 [○○에 올리기] (P1-5, 웹 upTo): 초안 탭에서 검사를 통과해 옮길 차례일 때만 (화면당 채운 버튼 하나, 확정안 2-4)
    val shipNow = tab == "draft" && now in 4..5
    Scaffold(
        Modifier.nestedScroll(bar.nestedScrollConnection),
        topBar = {
            Column {
                MediumTopAppBar(
                    navigationIcon = {
                        IconButton({ store.back() }, Modifier.semantics { contentDescription = "목록으로" }) { Icon(Ic.back, null) }
                    },
                    title = {
                        Text(
                            Rules.titleOf(p), maxLines = if (bar.state.collapsedFraction > .5f) 1 else 2, overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.semantics { heading() },
                        )
                    },
                    actions = {
                        if (p.draft != null) {
                            val inner: @Composable () -> Unit = {
                                Icon(Ic.truck, null, Modifier.size(18.dp))
                                Spacer(Modifier.size(6.dp))
                                Text("${Rules.upTo(p)}에 올리기", maxLines = 1)
                            }
                            if (shipNow) Button({ store.ship() }, Modifier.coach("ship")) { inner() }
                            else OutlinedButton({ store.ship() }, Modifier.coach("ship")) { inner() }
                        }
                        PostMenu(store)
                    },
                    expandedHeight = 64.dp + titleLine * 2 + 20.dp,
                    scrollBehavior = bar,
                )
                val rev = p.draft?.revision ?: 0
                PrimaryTabRow(pager.currentPage.coerceIn(0, 1)) {
                    val on = MaterialTheme.colorScheme.onSurface
                    val off = MaterialTheme.colorScheme.onSurfaceVariant
                    val none = off.copy(alpha = .38f)   // 초안이 없으면 흐리게 (눌리지 않음)
                    Tab(
                        tab == "info", { store.setTab("info") }, text = { Text("정보·사진", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        selectedContentColor = on, unselectedContentColor = off,
                    )
                    Tab(
                        tab == "draft", { store.setTab("draft") }, enabled = p.draft != null,
                        text = { Text("초안" + (if (rev > 0) " · ${rev}번 고침" else ""), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        selectedContentColor = on, unselectedContentColor = if (p.draft != null) off else none,
                    )
                }
            }
        },
        bottomBar = { Dock(store, p, tab) },
        snackbarHost = { if (!store.shipOpen && !store.needLogin) ToastSnack(store) },
    ) { pad ->
        val side = if (LocalConfiguration.current.screenWidthDp < 360) 12.dp else 16.dp   // 좁은 폰은 바깥 여백을 줄인다 (R10)
        HorizontalPager(pager, Modifier.fillMaxSize().padding(pad), verticalAlignment = Alignment.Top, key = { it }) { page ->
            val scroll = remember(p.id, page) { ScrollState(0) }   // 글·탭마다 따로, 바뀌면 맨 위부터
            Column(Modifier.fillMaxSize().verticalScroll(scroll)) {
                Column(
                    Modifier.page().padding(start = side, end = side, top = 12.dp, bottom = 28.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Head(p)
                    if (p.error.isNotEmpty()) ErrorCard(p.error)
                    if (page == 0) InfoPane(store, p) else p.draft?.let { DraftPane(store, p) }
                }
            }
        }
    }
}

/** 본문 맨 위: 테이프(글 종류) + 회색 「채널 · 사이트」 → 6칸 단계(이름표) → 안내 한 줄 */
@Composable
private fun Head(p: Post) {
    val cs = MaterialTheme.colorScheme
    val t = p.i("유형")
    val chan = K.CHANNELS.firstOrNull { it[0] == p.i("채널").ifEmpty { "블로그" } }?.get(2) ?: "네이버 블로그"
    val site = if (t == "체험단" && p.i("플랫폼").isNotEmpty()) " · " + p.i("플랫폼") else ""
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        val tape: @Composable () -> Unit = { Tape(t.ifEmpty { "글 종류 없음" }, C.tape(t)) }
        val meta: @Composable () -> Unit = {
            Text("$chan$site", style = MaterialTheme.typography.labelMedium, color = cs.onSurfaceVariant)
        }
        if (fontScale() > 1.3f) Column(verticalArrangement = Arrangement.spacedBy(4.dp)) { tape(); meta() }   // 큰 글씨: 테이프 아래 줄로
        else Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) { tape(); meta() }
        StepTrack(p, labels = fontScale() <= 1.3f)
        val label = Rules.needLabel(p)   // 광고 릴스 레이블 체크 전: 할 일이 남았다는 게 보이게 경고 색 (디자인 재검토)
        Text(boldText(Rules.trackNote(p), if (label) cs.error else cs.onSurface), style = MaterialTheme.typography.bodyMedium, color = if (label) cs.error else cs.onSurfaceVariant)
    }
}

/** ⋮ → AI 글 신고(초안이 있을 때) · 이 글 지우기 (빨간 글씨, 확인창) */
@Composable
private fun PostMenu(store: Store) {
    var open by remember { mutableStateOf(false) }
    var report by remember { mutableStateOf(false) }
    if (report) ReportDialog(store) { report = false }
    Box {
        IconButton({ open = true }, Modifier.semantics { contentDescription = "메뉴" }) { Icon(Ic.more, null) }
        DropdownMenu(open, { open = false }) {
            if (store.cur?.draft != null) DropdownMenuItem({ Text("AI 글 신고") }, { open = false; report = true }, leadingIcon = { Icon(Ic.warn, null) })
            DropdownMenuItem(
                { Text("이 글 휴지통으로", color = MaterialTheme.colorScheme.error) }, { open = false; store.delete() },
                leadingIcon = { Icon(Ic.delete, null, tint = MaterialTheme.colorScheme.error) },
            )
        }
    }
}


/** AI 가 쓴 초안 신고 (플레이 'AI 생성 콘텐츠' 정책): 이유 고르기 + 직접 적기(선택) */
@Composable
private fun ReportDialog(store: Store, close: () -> Unit) {
    val reasons = listOf("불쾌하거나 위험한 내용", "사실과 다른 내용", "그 밖")
    var pick by remember { mutableStateOf(reasons[0]) }
    var note by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = close,
        title = { Text("AI 글 신고") },
        text = {
            Column(Modifier.selectableGroup().verticalScroll(rememberScrollState())) {
                Text("AI 가 쓴 초안에 문제가 있으면 알려 주세요. 본문 앞부분이 함께 보내져요.", style = MaterialTheme.typography.bodyMedium)
                reasons.forEach { r ->
                    Row(
                        Modifier.fillMaxWidth().heightIn(min = 48.dp).selectable(pick == r, role = Role.RadioButton) { pick = r },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(pick == r, null)
                        Spacer(Modifier.size(8.dp))
                        Text(r, style = MaterialTheme.typography.bodyLarge)
                    }
                }
                OutlinedTextField(note, { note = it }, Modifier.fillMaxWidth(), label = { Text("직접 적기 (선택)") }, minLines = 2)
            }
        },
        confirmButton = { TextButton({ store.report(pick, note); close() }) { Text("신고", fontWeight = FontWeight.W700) } },
        dismissButton = { TextButton(close) { Text("취소") } },
    )
}
