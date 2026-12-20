package com.blogdoumi.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.blogdoumi.app.Store
import com.blogdoumi.app.model.Media
import kotlinx.coroutines.delay

// 회원 로그인·가입·승인 대기·내 계정 (웹 sync.js acctView 와 같은 문구). 관리 화면은 웹에만.
// 비밀번호는 이 화면 안에만 두고 저장·로그하지 않는다. 받은 글의 글자는 Compose Text 로만 그린다.

/** 계정 창 제목 (웹 .band) */
fun acctTitle(mode: String): String = when (mode) {
    "up" -> "가입하기"
    "wait" -> "승인 기다리는 중"
    "me" -> "내 계정"
    else -> "블로그도우미 로그인"
}

/** ⋮ → [☁️ 로그인·가입] / [☁️ 내 계정] */
@Composable
fun AccountDialog(store: Store) {
    val sy = store.sync
    AlertDialog(
        onDismissRequest = { if (!sy.busy) sy.open = false },
        title = { Text(acctTitle(sy.mode)) },
        text = { Column(Modifier.verticalScroll(rememberScrollState())) { AccountBody(store, forced = false) } },
        confirmButton = { TextButton({ sy.open = false }, enabled = !sy.busy) { Text("닫기") } },
    )
}

@Composable
private fun Field(v: String, set: (String) -> Unit, label: String, pw: Boolean = false, type: KeyboardType = KeyboardType.Text, ph: String? = null) {
    OutlinedTextField(
        v, set, Modifier.fillMaxWidth(), singleLine = true, label = { Text(label) },
        placeholder = ph?.let { { Text(it) } },
        visualTransformation = if (pw) PasswordVisualTransformation() else androidx.compose.ui.text.input.VisualTransformation.None,
        keyboardOptions = KeyboardOptions(keyboardType = if (pw) KeyboardType.Password else type),
    )
}

/** 로그인·가입·승인 대기·내 계정 본문. forced = 서버가 401 을 줘서 전체 화면으로 띄운 경우 (서버 비밀번호 비상용 칸이 보임) */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AccountBody(store: Store, forced: Boolean) {
    val sy = store.sync
    val busy = sy.busy
    val hint = MaterialTheme.colorScheme.onSurfaceVariant
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        when (sy.mode) {
            "up" -> {
                var mail by remember { mutableStateOf("") }
                var pw by remember { mutableStateOf("") }
                var pw2 by remember { mutableStateOf("") }
                var name by remember { mutableStateOf("") }
                var code by remember { mutableStateOf("") }
                Field(mail, { mail = it }, "이메일 (로그인 아이디)", type = KeyboardType.Email)
                Field(pw, { pw = it }, "비밀번호 (8자 이상)", pw = true)
                Field(pw2, { pw2 = it }, "비밀번호 확인", pw = true)
                Field(name, { name = it.take(30) }, "이름 (관리자에게 보일 이름)")
                Field(code, { code = it }, "초대 코드 (있으면)", ph = "예) K7M2-QX9P")
                HintText("초대 코드가 있으면 바로 쓸 수 있어요. 없으면 관리자가 승인한 뒤 쓸 수 있어요.\n메일은 보내지 않아요 — 이메일은 아이디로만 써요. 비밀번호를 잊으면 관리자에게 임시 비밀번호를 받아요.")
                Text(boldText("글과 줄인 사진은 운영자의 수파베이스에 보관되고, **관리자는 관리 화면에서 모든 회원의 글을 볼 수 있어요.**"), style = MaterialTheme.typography.bodySmall, color = hint)
                Button({ if (mail.isNotBlank() && pw.isNotEmpty()) sy.signUp(mail, pw, pw2, name, code) }, Modifier.fillMaxWidth().heightIn(min = 48.dp), enabled = !busy) {
                    Text(if (busy) "보내는 중…" else "가입하기")
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    HintText("이미 가입했으면")
                    TextButton({ sy.err = ""; sy.mode = "in" }) { Text("로그인") }
                }
            }
            "wait" -> {
                var code by remember { mutableStateOf("") }
                val me = sy.me
                Text(boldText("**가입 요청을 보냈어요.** 관리자가 승인하면 쓸 수 있어요." +
                    if (me != null && me.status != "pending" && me.status != "approved") "\n**이 계정은 지금 쓸 수 없어요.** 관리자에게 물어봐 주세요." else ""),
                    style = MaterialTheme.typography.bodyMedium)
                HintText(sy.email)
                Field(code, { code = it }, "초대 코드가 있으면", ph = "예) K7M2-QX9P")
                OutlinedButton({ sy.code(code) }, Modifier.fillMaxWidth(), enabled = !busy && code.isNotBlank()) { Text("코드 넣기") }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button({ sy.recheck() }, enabled = !busy) { Text("승인됐는지 다시 확인") }
                    OutlinedButton({ sy.logout() }, enabled = !busy) { Text("로그아웃") }
                }
            }
            "me" -> {
                var open by remember { mutableStateOf(false) }
                var pw by remember { mutableStateOf("") }
                var pw2 by remember { mutableStateOf("") }
                val me = sy.me
                Text(boldText("**${me?.name.orEmpty()}** · ${sy.email}${if (sy.isAdmin) " · 관리자" else ""}"), style = MaterialTheme.typography.bodyMedium)
                sy.line()?.let { HintText("☁️ ${it.first}") }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton({ sy.syncNow() }, enabled = !busy) { Text("지금 맞추기") }
                    OutlinedButton({ sy.logout() }, enabled = !busy) { Text("로그아웃") }
                }
                HintText("로그아웃해도 이 기기의 글은 그대로 남아요 (서버와 주고받기만 멈춰요).")
                if (sy.isAdmin) HintText("가입 승인·초대 코드 같은 관리는 웹(PC 브라우저)의 [관리]에서 해요.")
                TextButton({ open = !open }) { Text(if (open) "비밀번호 바꾸기 ▲" else "비밀번호 바꾸기 ▼") }
                if (open) {
                    Field(pw, { pw = it }, "새 비밀번호 (8자 이상)", pw = true)
                    Field(pw2, { pw2 = it }, "새 비밀번호 확인", pw = true)
                    OutlinedButton({ sy.changePw(pw, pw2) }, Modifier.fillMaxWidth(), enabled = !busy) { Text("비밀번호 바꾸기") }
                }
            }
            else -> {
                var mail by remember { mutableStateOf("") }
                var pw by remember { mutableStateOf("") }
                Field(mail, { mail = it }, "이메일", type = KeyboardType.Email)
                Field(pw, { pw = it }, "비밀번호", pw = true)
                Button({ if (mail.isNotBlank() && pw.isNotEmpty()) sy.signIn(mail, pw) }, Modifier.fillMaxWidth().heightIn(min = 48.dp), enabled = !busy) {
                    Text(if (busy) "확인하는 중…" else "로그인")
                }
                FlowRow(verticalArrangement = Arrangement.Center) {
                    HintText("처음이면", Modifier.align(Alignment.CenterVertically))
                    TextButton({ sy.err = ""; sy.mode = "up" }) { Text("가입하기") }
                    HintText("· 비밀번호를 잊었으면 관리자에게 임시 비밀번호를 받으세요.", Modifier.align(Alignment.CenterVertically))
                }
                if (forced) ServerPassword(store)
            }
        }
        if (sy.err.isNotEmpty()) Text(
            sy.err, Modifier.semantics { liveRegion = LiveRegionMode.Assertive },
            color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium,
        )
    }
}

/** 서버 비밀번호로 들어가기 (관리자 비상용, 웹 pwBox) */
@Composable
private fun ServerPassword(store: Store) {
    var open by remember { mutableStateOf(false) }
    var pw by remember { mutableStateOf("") }
    TextButton({ open = !open }) { Text(if (open) "서버 비밀번호로 들어가기 (관리자 비상용) ▲" else "서버 비밀번호로 들어가기 (관리자 비상용) ▼") }
    if (open) {
        OutlinedTextField(
            pw, { pw = it }, Modifier.fillMaxWidth(), singleLine = true, label = { Text("서버 비밀번호") },
            isError = store.loginError.isNotEmpty(),
            supportingText = store.loginError.takeIf { it.isNotEmpty() }?.let { e -> { Text(e) } },
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
        )
        OutlinedButton({ if (pw.isNotEmpty()) store.login(pw) }, Modifier.fillMaxWidth()) { Text("들어가기") }
    }
}

/** 목록 맨 위 상태 줄 (웹 #syncLine). 승인 대기·쓸 수 없는 계정은 빨간 글 + [자세히] */
@Composable
fun SyncLine(store: Store) {
    val sy = store.sync
    var tick by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) { while (true) { delay(60_000); tick++ } }   // '방금 → 1분 전' 이 저절로 바뀌게
    val (text, warn) = sy.line()?.also { tick } ?: return
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(
            "☁️ $text", Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium,
            color = if (warn) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (warn) TextButton({ sy.openAcct() }) { Text("자세히") }
    }
}

/** 이 기기에 파일이 없는 사진·영상 자리: 썸네일(흐리게) + 안내 (웹 goneBox) */
@Composable
fun MissingMedia(store: Store, postId: String, m: Media, modifier: Modifier = Modifier) {
    Box(modifier.aspectRatio(4f / 3f).background(MaterialTheme.colorScheme.surfaceVariant), contentAlignment = Alignment.Center) {
        if (m.thumb != null) MediaImage(m.thumb, 360, Modifier.fillMaxSize().alpha(.6f), crop = true)
        Text(
            store.sync.goneMsg(postId, m),
            Modifier.background(MaterialTheme.colorScheme.surface.copy(alpha = .85f), MaterialTheme.shapes.small).padding(horizontal = 10.dp, vertical = 6.dp),
            style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center, fontWeight = FontWeight.W600,
        )
    }
}
