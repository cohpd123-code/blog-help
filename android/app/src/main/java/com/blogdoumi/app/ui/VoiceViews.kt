package com.blogdoumi.app.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.blogdoumi.app.Store
import com.blogdoumi.app.media.Voice
import com.blogdoumi.app.model.Post
import com.blogdoumi.app.model.Rules
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 릴스 초안의 [음성] 칸 (웹 voicePanel): 없음·여성·남성·내 목소리, 읽을 문장 고치기, 만들기·들어 보기·녹음 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun VoicePanel(store: Store, p: Post, chip: @Composable (String, Boolean, Boolean, () -> Unit) -> Unit) {
    val d = p.draft ?: return
    val desk = store.voice
    val who = desk.who(p)
    val busy = desk.busy == p.id
    val say = Voice.say(d, p.voice)
    val spots = Voice.spots(d)
    FlowRow(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Voice.LIST.forEach { (id, name) -> chip(name, who == id, !busy) { desk.pick(id) } }
    }
    if (who.isEmpty()) return
    val wrote = say.any { it != null }
    HintText(
        when {
            wrote -> "읽을 문장이에요. 고칠 수 있고, 비우면 그 장면은 읽지 않아요."
            who == "me" -> "읽을 문장을 써 드려요. 바로 녹음하면 자막을 읽으면 돼요."
            else -> "장면마다 읽을 문장을 쓰고 바로 들려 드려요. 문장은 고칠 수 있어요. 자막을 다 고친 뒤 마지막에 만드세요."
        }, Modifier.padding(top = 8.dp),
    )
    if (wrote) Column(Modifier.padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        spots.forEachIndexed { i, s ->
            val t = say[i]
            FieldInput(
                t.orEmpty(), { desk.edit(i, it) }, "${if (s.k.startsWith("card|")) "마지막 표" else "장면 ${i + 1}"} · ${jsNum(s.sec)}초",
                if (t == null) "음성을 만들 때 새로 써 드려요" else "읽지 않음", "${p.id} ${s.k} $i", oneLine = false, enabled = !busy,
                supporting = if (t.orEmpty().filterNot { it.isWhitespace() }.length > Voice.max(s.sec)) "${jsNum(s.sec)}초 안에 읽기엔 길어요 · 조금 줄여 주세요" else null, warn = true,
            )
        }
    }
    val file = desk.file(p)
    if (busy) {
        Spacer(Modifier.height(10.dp))
        Flowing()
        HintText(if (desk.textOnly) "읽을 문장을 쓰는 중이에요 · 보통 10초쯤" else "읽을 문장과 음성을 만드는 중이에요 · 보통 10~30초, 길면 3분", Modifier.padding(top = 6.dp).semantics { liveRegion = LiveRegionMode.Polite })
        return
    }
    FlowRow(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (file != null) Button({ if (desk.playing) desk.stop() else desk.play(file) }) { Icon(if (desk.playing) Ic.x else Ic.play, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text(if (desk.playing) "멈추기" else "들어 보기") }
        val recorded = desk.had(p, "me")
        if (who == "me" && file != null) OutlinedButton({ desk.openRec() }) { Text("다시 녹음") }
        else if (who == "me" && say.any { it == null }) {   // 읽을 문장을 먼저 보고 고친 뒤 녹음하게
            Button({ desk.run("") }) { Text("읽을 문장 만들기") }
            OutlinedButton({ desk.openRec() }) { Text(if (recorded) "다시 녹음" else "녹음하기") }
        } else if (who == "me") Button({ desk.openRec() }) { Text(if (recorded) "다시 녹음" else "녹음하기") }
        else if (file == null) Button({ desk.run() }) { Text(if (wrote) "이 문장으로 음성 만들기" else "음성 만들기") }
    }
    if (file == null && desk.had(p, who)) HintText(if (who == "me") "장면이 바뀌어서 다시 녹음해야 해요." else "문장이나 장면이 바뀌었어요. 다시 만들면 바뀐 대로 읽어요.", Modifier.padding(top = 4.dp))
}

/** 내 목소리 녹음 창 (웹 voiceRec): 영상을 소리 없이 틀어 놓고 큰 글씨를 따라 읽는다 */
@Composable
fun VoiceRecDialog(store: Store) {
    val p = store.cur ?: return
    val d = p.draft ?: return
    val desk = store.voice
    val lines = remember(p.id) { val s = Voice.spots(d); Voice.say(d, p.voice).mapIndexed { i, t -> t ?: s[i].t } }
    val scope = rememberCoroutineScope()
    var phase by remember { mutableIntStateOf(0) }              // 0 준비 · 1 세는 중 · 2 녹음 중 · 3 끝
    var run by remember { mutableIntStateOf(0) }                // 홀수 = 영상이 움직임, 짝수 = 첫 장면 (ReelView)
    var line by remember { mutableIntStateOf(0) }
    var left by remember { mutableIntStateOf(3) }
    var ask by remember { mutableStateOf(false) }               // 녹음을 쓰지 않고 닫을지
    var count by remember { mutableStateOf<Job?>(null) }
    var note by remember { mutableStateOf("3초를 센 뒤 녹음이 시작돼요. 영상 아래 큰 글씨를 읽고, 글씨가 바뀌면 이어서 읽으세요. 약 ${Rules.secs(d)}초예요.") }
    fun rest() { if (run % 2 == 1) run++; line = 0 }
    fun back(why: String) { count?.cancel(); desk.recStop(); phase = 0; rest(); note = why }
    fun begin() {
        desk.stop(); rest(); phase = 1; note = "곧 시작해요. 큰 글씨를 읽을 준비를 하세요."
        count = scope.launch {
            for (n in 3 downTo 1) { left = n; delay(1000) }
            if (!desk.recPrepare()) return@launch back("마이크를 켜지 못했어요. 다른 앱이 마이크를 쓰고 있으면 끄고 다시 눌러 주세요.")
            phase = 2; run++
        }
    }
    fun close() { when (phase) { 2 -> back("녹음을 멈췄어요. 다시 시작할 수 있어요."); 3 -> ask = true; else -> desk.recOpen = false } }
    LaunchedEffect(store.foreground) { if (!store.foreground && phase in 1..2) back("앱을 벗어나서 녹음을 멈췄어요. 이 창을 띄워 둔 채 다시 녹음해 주세요.") }
    DisposableEffect(Unit) { onDispose { desk.recStop(); desk.stop() } }
    Dialog({ close() }, DialogProperties(dismissOnClickOutside = false)) {
        val view = LocalView.current
        DisposableEffect(view) { view.keepScreenOn = true; onDispose { view.keepScreenOn = false } }   // 읽는 동안 화면이 꺼지지 않게
        val cs = MaterialTheme.colorScheme
        val short = LocalConfiguration.current.screenHeightDp < 700
        Surface(shape = MaterialTheme.shapes.large, color = cs.surface) {
            Column(Modifier.padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("내 목소리 녹음", Modifier.align(Alignment.Start), style = MaterialTheme.typography.titleMedium)
                    ReelView(store, p, if (short) 110 else 150, rec = run, onScene = { i ->
                        if (phase == 2) {
                            if (i == 0 && !desk.recStart(p)) back("마이크를 켜지 못했어요. 다시 눌러 주세요.")
                            else if (i < lines.size) line = i
                            else scope.launch {
                                val ok = desk.recStop() && withContext(Dispatchers.Default) { Voice.heard(desk.take, Voice.spots(d).sumOf { it.sec }) }
                                if (ok) { phase = 3; note = "들어 보고 마음에 들면 [이 녹음 쓰기]를 누르세요." } else back("목소리가 들리지 않았어요. 마이크를 확인하고 다시 녹음해 주세요.")
                            }
                        }
                    })
                    Text(
                        if (phase == 3) "녹음이 끝났어요" else lines[line].ifEmpty { "(쉬어 가요)" }, Modifier.fillMaxWidth(), minLines = 2,
                        style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.W700, textAlign = TextAlign.Center,
                    )
                    Text(
                        when { phase == 3 -> ""; line + 1 < lines.size -> "다음  " + lines[line + 1].ifEmpty { "(쉬어 가요)" }; else -> "마지막 문장이에요" }, Modifier.fillMaxWidth(), minLines = 2,
                        style = MaterialTheme.typography.bodyLarge, color = cs.onSurfaceVariant, textAlign = TextAlign.Center,
                    )
                    HintText(   // 녹음 중에는 화면 읽기 소리가 섞이지 않게 알리지 않는다
                        if (phase == 2) "🔴 녹음 중 · 장면 ${line + 1}/${lines.size}" else note,
                        if (phase == 2) Modifier else Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                    )
                }
                if (phase == 3) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton({ if (desk.playing) desk.stop() else desk.play(desk.take) }, Modifier.weight(1f)) { Text(if (desk.playing) "멈추기" else "들어 보기") }
                        OutlinedButton({ begin() }, Modifier.weight(1f)) { Text("다시 녹음") }
                    }
                    Button({ desk.recUse(p) }, Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text("이 녹음 쓰기") }
                } else Button({ if (phase == 2) close() else begin() }, Modifier.fillMaxWidth().heightIn(min = 48.dp), enabled = phase != 1) {
                    Text(when (phase) { 0 -> "녹음 시작"; 1 -> "${left}초 뒤 시작"; else -> "멈추기" })
                }
                TextButton({ close() }) { Text("닫기") }
            }
        }
        if (ask) AlertDialog(
            { ask = false }, { TextButton({ desk.recOpen = false }) { Text("닫기") } }, dismissButton = { TextButton({ ask = false }) { Text("돌아가기") } },
            text = { Text("이 녹음을 쓰지 않고 닫을까요?", style = MaterialTheme.typography.bodyLarge) },
        )
    }
}
