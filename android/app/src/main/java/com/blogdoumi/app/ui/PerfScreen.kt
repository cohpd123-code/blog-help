package com.blogdoumi.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat
import com.blogdoumi.app.Store
import com.blogdoumi.app.model.FollowWeek
import com.blogdoumi.app.model.Perf
import com.blogdoumi.app.model.PerfMonth
import com.blogdoumi.app.model.PerfPost
import com.blogdoumi.app.model.Rules
import com.blogdoumi.app.model.RulesJs
import java.time.YearMonth

// 성과 보기 (웹 perfPage 와 같은 내용): 최근 6개월 자동 집계 + 막대 그래프 + 분석. 계산은 rules.js perf

private fun won(n: Long) = "%,d".format(n)
private fun short(n: Long) = if (n >= 10_000) "%.1f".format(n / 10_000.0).removeSuffix(".0") + "만" else won(n)
private fun mo(ym: String) = "${ym.substring(5).toInt()}월"

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PerfScreen(store: Store, ym: String) {
    val cs = MaterialTheme.colorScheme
    val today = Rules.kst(System.currentTimeMillis()).take(7)
    var saved by remember { mutableIntStateOf(0) }
    val kind = store.perfKind
    val r: Perf? = produceState<Perf?>(null, ym, saved, store.posts, kind, store.monthRev) { value = RulesJs.perf(store.posts, store.monthAll(), ym, kind) }.value
    LaunchedEffect(Unit) { if (store.igOn) store.igRefresh() }   // 오늘 팔로워 수가 없으면 자동으로 (웹 perf)
    val weeks = produceState(emptyList<FollowWeek>(), store.monthRev) { value = RulesJs.followWeeks(store.monthAll(), Rules.kst(System.currentTimeMillis())) }.value
    val name = when (kind) { "reels" -> "릴스"; "blog" -> "블로그 글"; else -> "글" }
    Dialog({ store.monthOpen = null }, DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        val view = LocalView.current
        val dark = darkMode
        SideEffect {
            (view.parent as? DialogWindowProvider)?.window?.let { w ->
                WindowCompat.getInsetsController(w, view).run { isAppearanceLightStatusBars = !dark; isAppearanceLightNavigationBars = !dark }
            }
        }
        Surface(Modifier.fillMaxSize(), color = cs.background) {
            Scaffold(containerColor = cs.background, topBar = {
                TopAppBar(
                    title = { Column { Text("성과 보기"); r?.let { Text("${it.months.first().ym.replace('-', '.')} ~ ${ym.replace('-', '.')}", style = MaterialTheme.typography.labelMedium, color = cs.onSurfaceVariant) } } },
                    navigationIcon = { IconButton({ store.monthOpen = null }, Modifier.semantics { contentDescription = "목록으로" }) { Icon(Ic.back, null) } },
                )
            }) { pad ->
                Column(
                    Modifier.padding(pad).verticalScroll(rememberScrollState()).windowInsetsPadding(WindowInsets.navigationBars).page().padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                        OutlinedButton({ store.monthOpen = YearMonth.parse(ym).minusMonths(1).toString() }, Modifier.semantics { contentDescription = "이전 달" }) { Text("◀") }
                        Text("${ym.take(4)}년 ${mo(ym)}", Modifier.padding(horizontal = 16.dp), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.W700)
                        OutlinedButton({ store.monthOpen = YearMonth.parse(ym).plusMonths(1).toString() }, Modifier.semantics { contentDescription = "다음 달" }, enabled = ym < today) { Text("▶") }
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)) {
                        listOf("all" to "전체", "blog" to "블로그", "reels" to "릴스").forEach { (k, t) ->
                            if (k == kind) Button({}, Modifier.semantics { selected = true }) { Text(t) }
                            else OutlinedButton({ store.choosePerfKind(k) }) { Text(t) }
                        }
                    }
                    if (r == null) { HintText("계산하는 중…"); return@Column }
                    val m = r.months.last()
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Tile("발행", "${m.n}편", if (kind == "all") "블로그 ${m.blog} · 릴스 ${m.reels}" else "지난달 ${r.months[r.months.size - 2].n}편", Modifier.weight(1f))
                        Tile("조회수", won(m.views), if (m.noViews > 0) "안 적은 $name ${m.noViews}편" else "발행한 달 기준", Modifier.weight(1f))
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Tile("체험단 진행", "${m.picked}건", m.rate?.takeIf { kind == "all" }?.let { "선정률 $it%" } ?: "자동으로 셈", Modifier.weight(1f))
                        when (kind) {
                            "all" -> Tile("수익", won(m.income) + "원", "쿠팡 ${won(m.coupang)} · 애드포스트 ${won(m.adpost)}", Modifier.weight(1f))
                            "blog" -> Tile("글당 조회수", won(m.avg) + "회", "조회수 적은 ${m.counted}편 평균", Modifier.weight(1f))
                            else -> Tile("저장 · 보내기", "${won(m.saved)} · ${won(m.shares)}", "도달 ${won(m.reach)}", Modifier.weight(1f))
                        }
                    }
                    Paper {
                        Text("분석", fontWeight = FontWeight.W700)
                        Spacer(Modifier.height(6.dp))
                        if (r.tips.isEmpty()) HintText("글을 발행하면 분석이 나와요.")
                        r.tips.forEach { Text("• $it", Modifier.padding(vertical = 3.dp), style = MaterialTheme.typography.bodyMedium) }
                    }
                    Ranking(store, r, name)
                    Bars("발행 편수", r.months, "편") { it.n.toLong() }
                    Bars("조회수", r.months, "회") { it.views }
                    Bars("글당 조회수", r.months, "회") { it.avg }
                    when (kind) {
                        "all" -> Bars("수익 (원)", r.months, "원") { it.income }
                        "blog" -> Bars("체험단 진행", r.months, "건") { it.picked }
                        else -> Bars("저장", r.months, "회") { it.saved }
                    }
                    Paper {
                        Text("분야별 글당 조회수 (6개월)", fontWeight = FontWeight.W700)
                        Spacer(Modifier.height(8.dp))
                        if (r.areas.isEmpty()) HintText("발행한 글이 아직 없어요.")
                        val max = maxOf(1L, r.areas.maxOfOrNull { it.avg ?: 0L } ?: 0L)   // 발행한 글이 없는 분류면 빈 목록 (예전엔 여기서 앱이 꺼짐)
                        r.areas.forEach { a ->
                            Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text("${a.area} ${a.n}편", Modifier.width(112.dp), style = MaterialTheme.typography.bodyMedium)
                                Box(Modifier.weight(1f).height(14.dp).background(cs.surfaceContainerHighest, RoundedCornerShape(topEnd = 4.dp, bottomEnd = 4.dp))) {
                                    a.avg?.let { Box(Modifier.fillMaxWidth(maxOf(.02f, it.toFloat() / max)).fillMaxHeight().background(cs.onSurfaceVariant, RoundedCornerShape(topEnd = 4.dp, bottomEnd = 4.dp))) }
                                }
                                Text(a.avg?.let { won(it) + "회" } ?: "미입력", Modifier.width(76.dp), textAlign = TextAlign.End, fontWeight = FontWeight.W700, style = MaterialTheme.typography.bodyMedium)
                            }
                        }
                    }
                    if (kind == "all") LastByArea(store)
                    if (kind != "blog" && weeks.isNotEmpty()) Followers(weeks)
                    Inputs(store, ym) { saved++ }
                    Button({ store.copyPortfolio() }, Modifier.fillMaxWidth()) { Text("포트폴리오 복사") }
                    if (store.canStatsAll) OutlinedButton({ store.igStatsAll() }, Modifier.fillMaxWidth(), enabled = !store.igStatsBusy) {
                        Text(if (store.igStatsBusy) "불러오는 중…" else "릴스 성과 모두 불러오기")
                    }
                }
            }
        }
    }
}

/** 글별 성과: 조회수 많은 순 1~5위 + 나머지·안 적은 글 펼치기. 줄을 누르면 그 글이 열린다 (닫으면 성과 보기로) */
@Composable
private fun Ranking(store: Store, r: Perf, name: String) = Paper(pad = 12.dp) {
    var more by remember { mutableStateOf(false) }
    var none by remember { mutableStateOf(false) }
    val ranked = r.posts.filter { it.views != null }
    val unrated = r.posts.filter { it.views == null }
    Text("${name}별 성과", fontWeight = FontWeight.W700)
    HintText("6개월 · 조회수 많은 순" + if (r.typical > 0) " · 평소 ${won(r.typical)}회" else "")
    Spacer(Modifier.height(6.dp))
    if (ranked.isEmpty()) HintText("조회수를 적은 글이 아직 없어요. 발행 7일 뒤 글을 열어 올리기 창 아래 조회수 칸에 적어 주세요.")
    (if (more) ranked else ranked.take(5)).forEach { PostRow(store, it) }
    if (ranked.size > 5) TextButton({ more = !more }) { Text(if (more) "접기" else "나머지 ${ranked.size - 5}편 보기") }
    if (unrated.isNotEmpty()) {
        TextButton({ none = !none }) { Text((if (none) "▾ " else "▸ ") + "조회수를 안 적은 $name ${unrated.size}편") }
        if (none) unrated.forEach { PostRow(store, it) }
    }
    HintText("'평소'는 조회수를 적은 글들의 가운뎃값이에요. 평소의 1.5배가 넘으면 주황 표시로 알려 드려요. 줄을 누르면 그 글이 열려요.")
}

@Composable
private fun PostRow(store: Store, x: PerfPost) {
    val cs = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().clip(MaterialTheme.shapes.small).clickable(role = Role.Button) { store.openFromPerf(x.id) }.padding(vertical = 8.dp, horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(x.rank?.toString() ?: "-", Modifier.width(24.dp), textAlign = TextAlign.Center, fontWeight = FontWeight.W800, color = cs.onSurfaceVariant)
        Column(Modifier.weight(1f)) {
            Text(x.title, fontWeight = FontWeight.W700, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(listOf(if (x.kind == "reels") "릴스" else "블로그", x.area, x.type, x.date.substring(5).replace('-', '/')).joinToString(" · "),
                style = MaterialTheme.typography.labelMedium, color = cs.onSurfaceVariant)
            if (x.kind == "reels" && x.reach != null) Text("도달 ${won(x.reach)} · 저장 ${won(x.saved ?: 0)} · 보내기 ${won(x.shares ?: 0)}",
                style = MaterialTheme.typography.labelMedium, color = cs.onSurfaceVariant)
        }
        Column(horizontalAlignment = Alignment.End) {
            if (x.views != null) {
                Text(won(x.views) + "회", fontWeight = FontWeight.W700)
                x.x?.let { k ->
                    val t = "평소의 ${k.toString().removeSuffix(".0")}배"
                    if (x.hot) Text(t, Modifier.background(C.brand, RoundedCornerShape(50)).padding(horizontal = 8.dp, vertical = 1.dp), color = Color.White,
                        style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.W700)
                    else Text(t, style = MaterialTheme.typography.labelSmall, color = cs.onSurfaceVariant)
                }
            } else Text("조회수 적기", style = MaterialTheme.typography.labelMedium, color = cs.onSurfaceVariant)
        }
    }
}

@Composable
private fun Tile(k: String, v: String, sub: String, modifier: Modifier) = Paper(modifier, pad = 12.dp) {
    Text(k, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
    Text(v, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.W700)
    Text(sub, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

/** 달별 막대 (이번 달은 주황, 값은 막대 위). 읽어 주기는 '7월 3편, 8월 …' 한 줄로 */
@Composable
private fun Bars(title: String, months: List<PerfMonth>, unit: String, v: (PerfMonth) -> Long) = Paper(pad = 12.dp) {
    val vals = months.map(v)
    val max = maxOf(1L, vals.max())
    val cs = MaterialTheme.colorScheme
    Text(title, fontWeight = FontWeight.W700)
    Spacer(Modifier.height(8.dp))
    Box(Modifier.fillMaxWidth().height(150.dp).clearAndSetSemantics { contentDescription = "$title: " + months.indices.joinToString(", ") { "${mo(months[it].ym)} ${won(vals[it])}$unit" } }) {
        Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.Bottom) {
            months.forEachIndexed { i, m ->
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                    if (vals[i] > 0) Text(short(vals[i]), style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.W700)
                    if (vals[i] > 0) Box(Modifier.width(26.dp).height(maxOf(4f, 100f * vals[i] / max).dp).clip(RoundedCornerShape(topStart = 4.dp, topEnd = 4.dp))
                        .background(if (i == months.lastIndex) C.brand else cs.onSurfaceVariant))
                    Box(Modifier.fillMaxWidth().height(1.dp).background(cs.outlineVariant))
                    Text(mo(m.ym), Modifier.padding(top = 4.dp), style = MaterialTheme.typography.labelSmall, color = cs.onSurfaceVariant)
                }
            }
        }
        if (vals.all { it == 0L }) Text("아직 숫자가 없어요", Modifier.align(Alignment.Center), style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
    }
}

/** 인스타 팔로워 주별 (토~금, 12주 챌린지 표와 같은 기간). 하루 한 번 자동으로 적힌 것 중 그 주 마지막 값 */
@Composable
private fun Followers(weeks: List<FollowWeek>) = Paper(pad = 12.dp) {
    val md = { s: String -> "${s.substring(5, 7).toInt()}/${s.substring(8).toInt()}" }
    Text("인스타 팔로워 (주별)", fontWeight = FontWeight.W700)
    Spacer(Modifier.height(6.dp))
    weeks.forEach { w ->
        Row(Modifier.fillMaxWidth().padding(vertical = 4.dp).semantics(mergeDescendants = true) {}) {
            Text("${md(w.from)}~${md(w.to)}", Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
            Text("${won(w.followers)}명", Modifier.width(96.dp), textAlign = TextAlign.End, fontWeight = FontWeight.W700, style = MaterialTheme.typography.bodyMedium)
            Text(w.diff?.let { (if (it > 0) "+" else "") + won(it) } ?: "첫 기록", Modifier.width(76.dp), textAlign = TextAlign.End, style = MaterialTheme.typography.bodyMedium)
        }
    }
    HintText("앱을 연 날 하루 한 번 자동으로 적어요. 지난 날짜는 나중에 채울 수 없으니 한 주에 한 번은 열어 주세요.")
}

/** 그달 직접 적는 숫자: 쿠팡·애드포스트 수익, 체험단 신청 수 */
@Composable
private fun Inputs(store: Store, ym: String, onSaved: () -> Unit) = Paper(pad = 12.dp) {
    val stored = remember(ym, store.monthRev) { store.monthExtra(ym) }
    val typed = remember(ym) { mutableStateMapOf<String, String>() }   // 이번에 고친 칸만 (안 고친 칸은 다른 기기에서 온 값이 바로 보임)
    val followers = stored["followers"]?.toLongOrNull()
    val num = KeyboardOptions(keyboardType = KeyboardType.Number)
    Text("${mo(ym)} 숫자 적기", fontWeight = FontWeight.W700)
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf("coupang" to "쿠팡 수익(원)", "adpost" to "애드포스트 수익(원)", "apply" to "체험단 신청 수", "neighbors" to "블로그 이웃 수", "visitors" to "하루 방문자").forEach { (k, t) ->
            OutlinedTextField(typed[k] ?: stored[k].orEmpty(), { typed[k] = it }, Modifier.fillMaxWidth(), label = { Text(t) }, singleLine = true, keyboardOptions = num)
        }
        if (followers != null && followers > 0) HintText("인스타 팔로워 ${won(followers)}명 (자동)")
        Button({ store.monthSave(ym, typed.toMap()); typed.clear(); onSaved() }) { Text("저장") }
        Text("어디서 보나요?", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.W700)
    }
    HowTo()
}

@Composable
private fun HowTo() = Column(Modifier.padding(top = 4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
    HintText("쿠팡 수익: 쿠팡 파트너스 로그인 → 위쪽 [리포트] → 그달 합계")
    HintText("애드포스트 수익: 네이버 애드포스트 → [수입 현황] → 그달 수입")
    HintText("체험단 신청 수: 체험단 사이트 로그인 → 오른쪽 위 내 이름 → 마이페이지(내 캠페인) → 신청 내역 개수")
    HintText("이웃 수·하루 방문자: 네이버 블로그 앱 → 내 블로그 → [통계] → 이웃 수, 일간 방문자(지난 7일 평균쯤). 한 달에 한 번이면 돼요. 포트폴리오에 들어가요")
    HintText("인스타 팔로워: 인스타를 연결해 두면 하루 한 번 자동으로 적혀요. 위 '인스타 팔로워' 표에서 주별로 볼 수 있어요")
    HintText("발행·조회수·체험단 진행은 앱이 자동으로 세요. 체험단 진행은 그달에 만든 체험단·제품리뷰 글 수예요 (블로그+릴스 짝 글은 한 번만).")
}
