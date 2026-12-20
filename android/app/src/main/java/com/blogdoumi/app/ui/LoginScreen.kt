package com.blogdoumi.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import android.provider.Settings
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.blogdoumi.app.Store

// 로그인 전체 화면. 비밀번호는 이 화면 안에만 두고 저장·로그하지 않는다.

@Composable
fun LoginScreen(store: Store) {
    var pw by remember { mutableStateOf("") }
    val go = { if (pw.isNotEmpty()) store.login(pw) }   // 웹 required: 빈칸이면 보내지 않음
    val ctx = LocalContext.current
    // 모눈: 로그인 화면에만, 글자색 4.5% 선 16dp 간격 (웹 --grid). 고대비 글자 설정이면 그리지 않는다 (확정안 D10)
    val grid = remember { Settings.Secure.getInt(ctx.contentResolver, "high_text_contrast_enabled", 0) == 0 }
    val line = MaterialTheme.colorScheme.onSurface.copy(alpha = .045f)
    Surface(
        Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures { } },   // 뒤 화면이 눌리지 않게
        color = MaterialTheme.colorScheme.background,
    ) {
      Box(Modifier.fillMaxSize().then(if (grid) Modifier.drawBehind {
          val step = 16.dp.toPx()
          var x = 0f
          while (x < size.width) { drawLine(line, Offset(x, 0f), Offset(x, size.height), 1f); x += step }
          var y = 0f
          while (y < size.height) { drawLine(line, Offset(0f, y), Offset(size.width, y), 1f); y += step }
      } else Modifier)) {
        Box(Modifier.systemBarsPadding().imePadding().verticalScroll(rememberScrollState()).padding(24.dp), contentAlignment = Alignment.Center) {
          Paper(Modifier.widthIn(max = 400.dp).padding(top = 48.dp), pad = 24.dp) {   // 글자는 모눈 위가 아니라 종이 위에
            Column(
                Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                BrandMark(56.dp)   // 웹과 같은 로고 (주황 둥근 사각 + 흰 M)
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("먹놀키", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.W800)
                    Text("리뷰 초안 도우미", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (store.sync.on) {   // 동기화 서버: 회원 로그인·가입·승인 대기 (서버 비밀번호는 접힌 비상용 칸)
                    Text(acctTitle(store.sync.mode), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.W700)
                    AccountBody(store, forced = true)
                    return@Column
                }
                val err = store.loginError.isNotEmpty()
                OutlinedTextField(
                    pw, { pw = it }, Modifier.fillMaxWidth().padding(top = 8.dp), singleLine = true,
                    label = { Text("비밀번호") }, isError = err, shape = MaterialTheme.shapes.medium,
                    supportingText = {
                        if (err) Text(store.loginError, Modifier.semantics { liveRegion = LiveRegionMode.Assertive })
                        else Text("처음 한 번만 넣으면 이 기기는 계속 기억해요.")
                    },
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Go),
                    keyboardActions = KeyboardActions(onGo = { go() }),
                )
                Button(go, Modifier.fillMaxWidth().heightIn(min = 52.dp)) { Text("들어가기") }
                Text(
                    "글과 사진은 이 기기에만 저장돼요. 네이버에는 내가 직접 붙여 넣어 올려요.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center,
                )
            }
          }
        }
      }
    }
}
