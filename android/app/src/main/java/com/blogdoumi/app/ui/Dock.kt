package com.blogdoumi.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.graphics.Brush
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.blogdoumi.app.Store
import com.blogdoumi.app.model.K
import com.blogdoumi.app.model.Post
import com.blogdoumi.app.model.Rules
import kotlinx.coroutines.delay

// 아래 고정 영역 — 상태별, 위에서부터 처음 맞는 것 하나 (규칙 그대로)

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun Dock(store: Store, p: Post, tab: String) {
    Surface(color = MaterialTheme.colorScheme.surfaceContainer) {
        Column(
            // 시스템 바·키보드 높이는 여기서 한 번만 띄운다 (겹치면 빈칸이 두 번 생김)
            Modifier.windowInsetsPadding(WindowInsets.navigationBars.union(WindowInsets.ime))
                .page().padding(horizontal = 16.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            val job = p.job
            val big = Modifier.fillMaxWidth().heightIn(min = 56.dp)
            when {
                job != null -> Busy(K.JOB[job.kind] ?: "", job.at, job.id, if (job.kind == "guide") "보통 5~20초" else "보통 20~40초")
                p.id in store.preparing -> {
                    Text(store.preparing[p.id] ?: "", style = MaterialTheme.typography.titleSmall)
                    Flowing()
                }
                tab == "draft" -> AskBar(store, p, hideQuick = WindowInsets.isImeVisible)
                p.media.isEmpty() -> Button({ store.pick() }, big) {
                    Icon(Ic.image, null, Modifier.size(20.dp))
                    Spacer(Modifier.size(8.dp))
                    Text("사진·영상 고르기")
                }
                Rules.feeling(p).isEmpty() -> Button({ store.feel() }, big) { Text("느낀 점 체크하기") }
                else -> {
                    val need = Rules.needPhotos(p)
                    if (need > 0) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                "가이드 기준보다 사진이 ${need}장 적어요", Modifier.weight(1f),
                                color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall,
                            )
                            TextButton({ store.pick() }) { Text("사진 더 고르기") }
                        }
                    }
                    if (p.draft == null) {
                        val few = 3 - Rules.answers(p).size   // W-02: 질문 답이 짧으면 초안 전에 안내
                        if (!Rules.isReels(p) && few > 0) Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                "질문에 ${few}개 더 답하면 글이 길고 생생해져요", Modifier.weight(1f),
                                color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall,
                            )
                            TextButton({ store.goQa() }) { Text("질문에 답하기") }
                        }
                        val label = if (Rules.both(p)) "블로그 + 릴스 초안 만들기" else if (Rules.isReels(p)) "릴스 초안 만들기" else "초안 만들기"
                        Button({ store.draft() }, big.coach("draft")) { Text(label, textAlign = TextAlign.Center, maxLines = 2) }
                    } else {
                        // [초안 보기]가 주 버튼(넓게), 다시 쓰기는 실수로 누르지 않게 글자 버튼 + 확인창 (P0-2)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            TextButton({ store.redraft() }, Modifier.heightIn(min = 48.dp)) {
                                Text("처음부터 다시 쓰기", textAlign = TextAlign.Center, maxLines = 2)
                            }
                            Button({ store.setTab("draft") }, Modifier.weight(1f).heightIn(min = 56.dp)) {
                                Text("초안 보기", textAlign = TextAlign.Center, maxLines = 2)
                            }
                        }
                    }
                }
            }
        }
    }
}

/** 작업 중: 이름 + 경과 m:ss(1초마다) / 흐르는 막대 / 안내 */
@Composable
private fun Busy(name: String, at: Long, jobId: String, usual: String) {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(jobId) { while (true) { now = System.currentTimeMillis(); delay(1000) } }
    Column(Modifier.defaultMinSize(minHeight = 56.dp), verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterVertically)) {
        Row(Modifier.fillMaxWidth()) {
            Text(name, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
            Text(Rules.mmss((now - at) / 1000), style = MaterialTheme.typography.titleSmall)
        }
        Flowing()
        Text("$usual 걸려요. 다른 글을 봐도 계속 진행돼요.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** 초안 탭: 빠른 고치기 줄(가로로 밀기, 키보드가 열리거나 고칠 것이 있으면 숨김) + [되돌리기]·입력칸·[보내기] */
@Composable
private fun AskBar(store: Store, p: Post, hideQuick: Boolean) {
    if (!hideQuick && p.warns.isEmpty()) {   // 고칠 것이 있으면 [모두 고치기] 하나만 보이게 빠른 고치기는 숨김 (P1-2, 웹 dock)
        val quick = if (p.draft?.reels == true) K.QUICK_REELS else K.QUICK
        if (fontScale() >= 1.3f) {
            // 큰 글씨: 칩 줄 대신 [빠른 고치기] 버튼 하나 → 같은 항목 메뉴 (P1-7)
            var open by remember { mutableStateOf(false) }
            Box {
                OutlinedButton({ open = true }, Modifier.heightIn(min = 48.dp)) {
                    Text("빠른 고치기")
                    Icon(Ic.chevronDown, null, Modifier.padding(start = 4.dp).size(18.dp))
                }
                DropdownMenu(open, { open = false }) {
                    quick.forEach { q -> DropdownMenuItem({ Text(q) }, { open = false; store.ask(q) }) }
                }
            }
        } else {
            // 보통 글씨: 칩 줄 오른쪽 끝을 흐리게 해서 옆으로 더 있다는 걸 보여 준다 (끝까지 밀면 사라짐)
            val sc = rememberScrollState()
            val bg = MaterialTheme.colorScheme.surfaceContainer
            Box(Modifier.fillMaxWidth()) {
                Row(Modifier.fillMaxWidth().horizontalScroll(sc), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    quick.forEach { q -> SuggestionChip({ store.ask(q) }, { Text(q) }) }
                }
                if (sc.canScrollForward) Box(
                    Modifier.align(Alignment.CenterEnd).width(40.dp).height(48.dp)
                        .background(Brush.horizontalGradient(listOf(bg.copy(alpha = 0f), bg))),
                )
            }
        }
    }
    val focus = remember { FocusRequester() }
    var seen by remember { mutableIntStateOf(store.askFocus) }   // 처음 그릴 때는 포커스를 옮기지 않음
    LaunchedEffect(store.askFocus) {
        if (store.askFocus != seen) { seen = store.askFocus; runCatching { focus.requestFocus() } }
    }
    val send = { store.ask(store.askText.text) }
    // 큰 글씨(1.3배 넘음)면 [되돌리기]를 입력칸 위 줄로 — 입력칸이 0 에 가깝게 줄지 않게 (R6)
    val undoUp = fontScale() > 1.3f
    val undo: @Composable () -> Unit = {
        TextButton({ store.undo() }, enabled = p.prevDraft != null) { Text(if (p.undone) "다시 앞으로" else "되돌리기") }
    }
    Column(Modifier.fillMaxWidth().coach("ask")) {
    if (undoUp) undo()
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
        if (!undoUp) undo()
        OutlinedTextField(
            store.askText, { store.askText = it },
            Modifier.weight(1f).focusRequester(focus).semantics { contentDescription = "고칠 점" },
            placeholder = { Text("고칠 점을 말해 주세요", maxLines = 1) },
            singleLine = true, shape = CircleShape,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
            keyboardActions = KeyboardActions(onSend = { send() }),
        )
        // 보내기는 입력칸에 글이 있을 때만 켜짐 (채운 버튼이 늘 보이지 않게)
        FilledIconButton(send, Modifier.size(48.dp).semantics { contentDescription = "보내기" }, enabled = store.askText.text.isNotBlank()) { Icon(Ic.send, null) }
    }
    }
}
