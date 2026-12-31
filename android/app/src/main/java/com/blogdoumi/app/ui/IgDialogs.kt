package com.blogdoumi.app.ui

import android.widget.VideoView
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import com.blogdoumi.app.Store
import com.blogdoumi.app.model.Rules
import java.io.File

// 인스타 바로 올리기 창 두 개 (웹 igSetup·igReview 와 같은 내용). 인스타자동등록안_V01.md
// 실패 이유는 창 안 빨간 글(store.igErr)로도 보인다 — 스낵바는 대화창 뒤에 깔려 가려지므로 (확정안 W11). 창이 닫히면 비운다.

/** ⋮ → [인스타 연결]: 처음 한 번 토큰 붙여넣기 */
@Composable
fun IgSetupDialog(store: Store) {
    var token by remember { mutableStateOf("") }
    DisposableEffect(Unit) { onDispose { store.igErr = null } }
    val err = store.igErr
    // 큰 글씨면 토큰 칸이 아래로 밀려 안 보이므로, 실패 문구가 생기면 칸이 보이게 끝까지 내린다
    val scroll = rememberScrollState()
    LaunchedEffect(err) { if (err != null) scroll.animateScrollTo(scroll.maxValue) }
    AlertDialog(
        onDismissRequest = { store.igSetupOpen = false },
        title = { Text(if (store.igOn) "인스타 @${store.igUser}" else "인스타 연결") },
        text = {
            Column(Modifier.verticalScroll(scroll),verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("검수한 릴스를 버튼 한 번으로 내 인스타에 올리려면 처음 한 번만 연결하면 돼요. 자세한 화면은 [?] → 사용법 보기 → '인스타 바로 올리기'.", style = MaterialTheme.typography.bodyMedium)
                listOf(
                    "인스타 앱 → 설정 → 계정 유형 → **프로페셔널 계정(크리에이터)**으로 바꾸기 (무료)",
                    "**developers.facebook.com** → 앱 만들기 → 이용 사례 **Instagram에서 메시지 및 콘텐츠 관리** → 비즈니스 포트폴리오 연결(없으면 새로 만들기)",
                    "이용 사례 맞춤 설정 → **API setup with Unified login** → ① [새로운 구성 만들기] → 앱 역할에서 내 인스타를 **Instagram 테스터**로 추가(인스타 설정 → 웹사이트 권한에서 수락)",
                    "② [계정 추가] → 내 계정 옆 **토큰 생성** → 토큰 복사 → 아래 칸에 붙여넣고 [연결 확인]",
                ).forEachIndexed { k, s ->
                    Row {
                        Text("${k + 1}.", Modifier.defaultMinSize(minWidth = 22.dp).padding(end = 4.dp), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.W700)
                        Text(boldText(s), style = MaterialTheme.typography.bodyMedium)
                    }
                }
                OutlinedTextField(
                    token, { token = it }, Modifier.fillMaxWidth(), singleLine = true,
                    label = { Text("토큰") }, placeholder = { Text(if (store.igOn) "새 토큰으로 바꿀 때만 넣기" else "EAA 또는 IG로 시작하는 긴 글자") },
                    isError = err != null,
                    supportingText = err?.let { e -> { Text(e, Modifier.semantics { liveRegion = LiveRegionMode.Assertive }) } },
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                )
                HintText("토큰은 이 폰에만 저장돼요. EAA 토큰은 만료되지 않고, IG 토큰은 쓸 때마다 자동으로 연장돼요.")
                if (store.igOn) TextButton({ store.igOff() }) { Text("연결 끊기", color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = { Button({ store.igConnect(token) }) { Text("연결 확인") } },
        dismissButton = { TextButton({ store.igSetupOpen = false }) { Text("닫기") } },
    )
}

/**
 * [확인하고 바로 올리기] → 전체 화면 대화창 (머티리얼: 내용이 많으면 전체 화면). 본문 스크롤 하나(캡션은 펼쳐 보임),
 * 아래 고정: 체크 → [인스타에 올리기](체크 전 흐림) · 진행 m:ss · 실패 문구. 올리는 중에는 닫기·뒤로 막음.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun IgReviewDialog(store: Store, video: File) {
    val p = store.cur ?: return
    val d = p.draft ?: return
    LaunchedEffect(p.id, d, p.info, store.igUser) { store.prepShip(p) }   // 3.7: 캡션은 rules.js 결과 (보통은 올리기 창이 이미 계산해 둠)
    val caption = store.shipRulesOf(p)?.caption?.takeIf { d.reels }
    var ok by remember { mutableStateOf(false) }
    DisposableEffect(Unit) { onDispose { store.igErr = null } }
    val busy = store.igMsg != null
    val paid = d.notice.isNotEmpty() && p.i("유형") != "쿠팡"
    val cs = MaterialTheme.colorScheme
    Dialog(
        { if (!busy) store.igClose() },
        DialogProperties(usePlatformDefaultWidth = false, dismissOnBackPress = !busy, dismissOnClickOutside = false, decorFitsSystemWindows = false),
    ) {
        // 전체 화면 대화창은 상태 표시줄 위까지 그리므로 아이콘 색을 바탕에 맞춘다 (밝은 바탕 = 어두운 아이콘)
        val view = LocalView.current
        val dark = darkMode
        SideEffect {
            (view.parent as? DialogWindowProvider)?.window?.let { w ->
                WindowCompat.getInsetsController(w, view).run { isAppearanceLightStatusBars = !dark; isAppearanceLightNavigationBars = !dark }
            }
        }
        Surface(Modifier.fillMaxSize(), color = cs.background) {
            Scaffold(
                containerColor = cs.background,
                topBar = {
                    TopAppBar(
                        title = { Text("올리기 전에 확인") },
                        navigationIcon = {
                            IconButton({ store.igClose() }, Modifier.semantics { contentDescription = "닫기" }, enabled = !busy) { Icon(Ic.x, null) }
                        },
                    )
                },
                bottomBar = {
                    Surface(color = cs.surfaceContainer) {
                        Column(
                            Modifier.windowInsetsPadding(WindowInsets.navigationBars).page().padding(horizontal = 16.dp, vertical = 10.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Row(
                                Modifier.fillMaxWidth().clip(MaterialTheme.shapes.small)
                                    .clickable(enabled = !busy, role = Role.Checkbox) { ok = !ok },
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Checkbox(ok, null, enabled = !busy)
                                Spacer(Modifier.width(4.dp))
                                Text("영상과 캡션을 끝까지 확인했어요", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.W700)
                            }
                            Button({ store.igPost() }, Modifier.fillMaxWidth().heightIn(min = 56.dp), enabled = ok && !busy) { Text("인스타에 올리기") }
                            TextButton({ store.igCheck() }, Modifier.align(Alignment.End), enabled = !store.igChecking) { Text("올라갔는지 확인") }   // 올리기가 끊겼을 때 (B-05)
                            store.igMsg?.let {
                                Flowing()
                                Text(it, Modifier.semantics { liveRegion = LiveRegionMode.Polite }, style = MaterialTheme.typography.bodyMedium)
                            }
                            store.igErr?.let {
                                Text(
                                    it, Modifier.semantics { liveRegion = LiveRegionMode.Assertive },
                                    color = cs.error, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.W700,
                                )
                            }
                        }
                    }
                },
            ) { pad ->
                Column(
                    Modifier.fillMaxSize().padding(pad).verticalScroll(rememberScrollState()).page().padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    AndroidView(
                        factory = { ctx ->
                            VideoView(ctx).apply {
                                setVideoPath(video.path)
                                setOnPreparedListener { mp -> mp.isLooping = true; start() }   // 소리 켠 채로 (음악·현장음 확인, 웹과 같게)
                                setOnErrorListener { _, _, _ -> true }   // 재생 못 하는 영상이어도 시스템 오류 창을 띄우지 않음 (검은 칸)
                            }
                        },
                        modifier = Modifier.align(Alignment.CenterHorizontally).fillMaxWidth(.6f).widthIn(max = 240.dp)
                            .aspectRatio(9f / 16f).clip(MaterialTheme.shapes.medium).background(Color.Black),
                    )
                    Text(
                        "@${store.igUser} · 약 ${Rules.secs(d)}초${if (store.voice.who(p).isEmpty()) "" else " · 음성 ${store.voice.name(p)}"} · 음악 ${com.blogdoumi.app.media.Sound.MUSIC.firstOrNull { it.first == store.musicOf(p) }?.second ?: "없음"} · 피드에도 보임", Modifier.align(Alignment.CenterHorizontally),
                        style = MaterialTheme.typography.labelLarge,
                    )
                    if (store.igNote.isNotEmpty()) HintText(store.igNote.removePrefix(" · "))   // 멈춘 그림·720 안내
                    HorizontalDivider()
                    Text("캡션", style = MaterialTheme.typography.titleSmall)
                    Text(caption ?: "", style = MaterialTheme.typography.bodyMedium)
                    if (paid) Text(
                        boldText("올린 뒤 인스타 앱에서 릴스 [⋯] → 수정 → **유료 파트너십 레이블 추가**를 켜 주세요. 이 표시는 자동으로 못 켜요."),
                        style = MaterialTheme.typography.bodyMedium, color = cs.error, fontWeight = FontWeight.W600,
                    )
                    val place = !d.place.isNullOrEmpty()
                    val tag = !d.account.isNullOrEmpty()
                    if (place || tag) {   // 웹과 같게: 위치만 / 사람 태그만 / 둘 다
                        HintText("${if (place) "위치" else ""}${if (place && tag) "·" else ""}${if (tag) "사람 태그" else ""}는 올린 뒤 수정에서 넣어 주세요.")
                    }
                    HintText("고칠 곳이 있으면 닫고 초안에서 고친 뒤 다시 누르세요. 한 번 올리면 여기서 지울 수 없어요(인스타 앱에서 삭제).")
                }
            }
        }
    }
}

/** ⋮ → [내 말투 배우기] (웹 myStyle). 실패·짧음 안내는 창 안 빨간 글로도 (스낵바는 창 뒤에 가려짐) */
@Composable
fun MyStyleDialog(store: Store) {
    var text by remember { mutableStateOf("") }
    DisposableEffect(Unit) { onDispose { store.myStyleErr = null } }
    val err = store.myStyleErr
    val busy = store.myStyleBusy
    AlertDialog(
        onDismissRequest = { if (!busy) store.myStyleOpen = false },
        title = { Text("내 말투 배우기") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("내 네이버 블로그 글을 2~3개 붙여넣으면 어미·문장 길이·자주 쓰는 말을 배워, 블로그 초안을 처음부터 내 말투로 써요. 글 내용은 가져오지 않고 말투만 배워요.", style = MaterialTheme.typography.bodyMedium)
                listOf(
                    "네이버 블로그 앱에서 내 글을 열고 본문을 길게 눌러 **전체 선택 → 복사**",
                    "아래 칸에 붙여넣기. 다른 글도 이어서 붙여넣으면 더 정확해요",
                ).forEachIndexed { k, s ->
                    Row {
                        Text("${k + 1}.", Modifier.defaultMinSize(minWidth = 22.dp).padding(end = 4.dp), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.W700)
                        Text(boldText(s), style = MaterialTheme.typography.bodyMedium)
                    }
                }
                if (store.myStyle.isNotEmpty()) Text("지금 배운 말투: ${store.myStyle}", style = MaterialTheme.typography.bodyMedium, color = C.ok)
                OutlinedTextField(
                    text, { text = it }, Modifier.fillMaxWidth(), minLines = 5, maxLines = 10,
                    label = { Text("내 예전 글") }, placeholder = { Text("여기에 길게 눌러 붙여넣기") },
                    isError = err != null, enabled = !busy,
                    supportingText = err?.let { e -> { Text(e, Modifier.semantics { liveRegion = LiveRegionMode.Assertive }) } },
                )
                HintText("무료 제미나이로 한 번 읽어요 (5~20초). 얼굴·연락처 같은 개인정보가 든 글은 빼 주세요.")
                if (store.myStyle.isNotEmpty()) TextButton({ store.myStyleOff() }, enabled = !busy) { Text("잊기", color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = { Button({ store.myStyleSave(text) }, enabled = !busy) { Text(if (busy) "배우는 중…" else "말투 배우기") } },
        dismissButton = { TextButton({ store.myStyleOpen = false }, enabled = !busy) { Text("닫기") } },
    )
}
