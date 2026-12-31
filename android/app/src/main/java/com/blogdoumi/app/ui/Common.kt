package com.blogdoumi.app.ui

import android.provider.Settings
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Snackbar
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.widthIn as widthAtLeast
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Surface
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import com.blogdoumi.app.Store
import com.blogdoumi.app.model.K
import com.blogdoumi.app.model.Post
import com.blogdoumi.app.model.Rules
import java.time.LocalDate

// 화면 공용 부품 (Material 3). 색은 MaterialTheme.colorScheme 과 C(종이·통과·노트·링크·테이프)만 쓴다.

/** 가운데 최대 폭 720 (태블릿·가로 화면) */
internal fun Modifier.page(): Modifier = fillMaxWidth().wrapContentWidth(Alignment.CenterHorizontally).widthIn(max = 720.dp).fillMaxWidth()

// ---------- 글자 ----------
/** 흰 바탕 단추: 기본 OutlinedButton 은 글자·테두리가 흐려 꺼진 것처럼 보여서 진하게 (디자인 검수 2026-12-28) */
@Composable
internal fun LineButton(text: String, enabled: Boolean = true, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    androidx.compose.material3.OutlinedButton(
        onClick, enabled = enabled, border = androidx.compose.foundation.BorderStroke(1.dp, if (enabled) cs.outline else cs.outlineVariant),
        colors = androidx.compose.material3.ButtonDefaults.outlinedButtonColors(contentColor = cs.onSurface),
    ) { Text(text) }
}

/** **굵게** 표시를 굵은 글자로 */
internal fun boldText(s: String, boldColor: Color? = null): AnnotatedString = buildAnnotatedString {
    s.split("**").forEachIndexed { i, part ->
        if (i % 2 == 1) withStyle(SpanStyle(fontWeight = FontWeight.W700, color = boldColor ?: Color.Unspecified)) { append(part) } else append(part)
    }
}

private val CHECK_MARK = Regex("\\[확인 필요[^\\]]*\\]")

/** [확인 필요…] 부분을 연빨강 바탕 + 진빨강 글자 + 밑줄로 (웹 .blk mark, 두 모드 고정색). 밑줄 색은 글자색과 같다(Compose 한계) */
internal fun markText(s: String): AnnotatedString = buildAnnotatedString {
    var at = 0
    for (m in CHECK_MARK.findAll(s)) {
        append(s.substring(at, m.range.first))
        withStyle(SpanStyle(background = C.mark, color = C.markInk, textDecoration = TextDecoration.Underline)) { append(m.value) }
        at = m.range.last + 1
    }
    append(s.substring(at))
}

/** 회색 작은 안내 글. **…** 는 굵게 */
@Composable
internal fun HintText(text: String, modifier: Modifier = Modifier, color: Color = MaterialTheme.colorScheme.onSurfaceVariant) {
    Text(boldText(text), modifier, color = color, style = MaterialTheme.typography.bodySmall)
}

/** 소제목 줄: 왼쪽 잉크 굵은 소제목 + 오른쪽 작은 회색 메모 */
@Composable
internal fun SectionTitle(title: String, modifier: Modifier = Modifier, right: String? = null, rightColor: Color = Color.Unspecified) {
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.Bottom) {
        Text(title, color = MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.titleMedium)
        if (right != null) {
            Text(
                right, Modifier.weight(1f), style = MaterialTheme.typography.labelMedium, textAlign = androidx.compose.ui.text.style.TextAlign.End,
                color = if (rightColor == Color.Unspecified) MaterialTheme.colorScheme.onSurfaceVariant else rightColor,
            )
        }
    }
}

/** 글자 배율 (폰 설정 글자 크기). 1.3·1.5 를 넘으면 배치를 바꾸는 곳이 있다 */
@Composable
internal fun fontScale(): Float = LocalDensity.current.fontScale

/** 점선 둥근 테두리 (남은 단계·사진 [추가] 칸·장소 자리 상자) */
internal fun Modifier.dashed(color: Color, radius: Dp, width: Dp = 1.5.dp): Modifier = drawBehind {
    val w = width.toPx()
    drawRoundRect(
        color, Offset(w / 2, w / 2), Size(size.width - w, size.height - w), CornerRadius(radius.toPx()),
        style = Stroke(w, pathEffect = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 3.dp.toPx()))),
    )
}

// ---------- 정체성 부품: 테이프 · 종이 · 로고 · 단계 · 마감 ----------
/**
 * 마스킹테이프 라벨 = 글 종류. 파스텔 띠 + 굵은 잉크 글자(두 모드 고정) + -1.5° 기울임 + 양 끝 4dp 흐림(웹 mask-image).
 * 글자는 진짜 Text 라 읽어 주기·큰 글씨 그대로. 글자 1.5배 이상이면 기울이지 않는다.
 */
@Composable
internal fun Tape(text: String, color: Color, modifier: Modifier = Modifier, big: Boolean = false) {
    val tilt = fontScale() < 1.5f
    Text(
        text,
        modifier.padding(vertical = 2.dp)   // 기울어진 모서리가 옆 줄과 닿지 않게
            .graphicsLayer { if (tilt) rotationZ = -1.5f; compositingStrategy = CompositingStrategy.Offscreen }
            .drawWithContent {
                drawContent()
                val f = (4.dp.toPx() / size.width).coerceAtMost(.2f)
                drawRect(
                    Brush.horizontalGradient(0f to Color.Transparent, f to Color.Black, 1f - f to Color.Black, 1f to Color.Transparent),
                    blendMode = BlendMode.DstIn,
                )
            }
            .background(color)
            .padding(horizontal = if (big) 14.dp else 10.dp, vertical = if (big) 4.dp else 2.dp),
        color = C.tapeInk, maxLines = 1, overflow = TextOverflow.Ellipsis,
        style = if (big) MaterialTheme.typography.titleMedium else MaterialTheme.typography.labelMedium,
        fontWeight = FontWeight.W700,
    )
}

/** 흰 종이 카드: 회색 바탕 위 1dp 가는 선, 모서리 16, 그림자 없음. onClick 이 있으면 카드 전체가 버튼 */
@Composable
internal fun Paper(
    modifier: Modifier = Modifier, onClick: (() -> Unit)? = null, pad: Dp = 16.dp,
    color: Color = C.paper, border: Color = MaterialTheme.colorScheme.outlineVariant,
    content: @Composable ColumnScope.() -> Unit,
) {
    val inner: @Composable () -> Unit = { Column(Modifier.padding(pad), content = content) }
    val shape = MaterialTheme.shapes.large
    if (onClick != null) Surface(onClick, modifier.fillMaxWidth(), shape = shape, color = color, border = BorderStroke(1.dp, border), content = inner)
    else Surface(modifier.fillMaxWidth(), shape = shape, color = color, border = BorderStroke(1.dp, border), content = inner)
}

/** 로고: 앱 아이콘과 같은 MNK 말풍선 (res/drawable-nodpi/brand_mark.png, 원본 작업함/아이콘/MNK). 장식이라 읽어 주기 제외 */
@Composable
internal fun BrandMark(size: Dp, modifier: Modifier = Modifier) {
    androidx.compose.foundation.Image(androidx.compose.ui.res.painterResource(com.blogdoumi.app.R.drawable.brand_mark), null, modifier.size(size).clearAndSetSemantics {})
}

/**
 * 진행 6칸 (웹 .track): 끝남 = 잉크 실선 4 / 지금 = 글 종류 테이프색 8 / 남음 = 회색 점선 4. 움직이지 않는다.
 * 읽어 주기는 한 문장. labels = 칸 아래 이름표 (글자 1.3배 넘으면 부르는 쪽에서 끔)
 */
@Composable
internal fun StepTrack(p: Post, labels: Boolean, modifier: Modifier = Modifier) {
    val (done, now) = Rules.steps(p)
    val cs = MaterialTheme.colorScheme
    val tape = C.tape(p.i("유형"))
    val ink = cs.onSurface
    val dash = cs.outline
    val n = K.STEPS.size
    val desc = if (now < 0) "진행 상황, ${n}단계 모두 끝" else "진행 상황, ${n}단계 중 ${now + 1}단계 ${K.STEPS[now]}" + if (p.job != null) " 진행 중" else ""
    Row(modifier.fillMaxWidth().clearAndSetSemantics { contentDescription = desc }, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        K.STEPS.forEachIndexed { i, s ->
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                Box(Modifier.fillMaxWidth().height(8.dp).drawBehind {
                    val h = (if (i == now) 8 else 4).dp.toPx()
                    val top = (size.height - h) / 2
                    when {
                        i == now -> drawRoundRect(tape, Offset(0f, top), Size(size.width, h), CornerRadius(3.dp.toPx()))
                        done[i] -> drawRoundRect(ink, Offset(0f, top), Size(size.width, h), CornerRadius(2.dp.toPx()))
                        else -> {
                            val w = 1.5.dp.toPx()
                            drawRoundRect(
                                dash, Offset(w / 2, top + w / 2), Size(size.width - w, h - w), CornerRadius(2.dp.toPx()),
                                style = Stroke(w, pathEffect = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 3.dp.toPx()))),
                            )
                        }
                    }
                })
                if (labels) {
                    Text(
                        s, Modifier.padding(top = 4.dp), style = MaterialTheme.typography.labelSmall, maxLines = 1,
                        color = if (i == now) ink else cs.onSurfaceVariant, fontWeight = if (i == now) FontWeight.W700 else null,
                    )
                }
            }
        }
    }
}

/** 마감 배지 (웹 ddayTag, 목록 카드 띠 오른쪽): 마감 지남(빨간 바탕) / D-day / D-n (3일 이하 빨강). 마감일이 없거나 발행했으면 안 그림 */
@Composable
internal fun DdayTag(p: Post, today: LocalDate) {
    val n = Rules.dday(p, today) ?: return
    val day = Rules.dayDate(p.i("마감일")) ?: return
    val cs = MaterialTheme.colorScheme
    val desc = when {
        n < 0 -> "마감이 지났어요, ${day.monthValue}월 ${day.dayOfMonth}일"
        n == 0 -> "오늘 마감, ${day.monthValue}월 ${day.dayOfMonth}일"
        else -> "마감까지 ${n}일, ${day.monthValue}월 ${day.dayOfMonth}일"
    }
    val m = Modifier.clearAndSetSemantics { contentDescription = desc }
    if (n < 0) Text(
        "마감 지남", m.clip(MaterialTheme.shapes.extraSmall).background(cs.error).padding(horizontal = 6.dp, vertical = 1.dp),
        color = cs.onError, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.W700, maxLines = 1,
    ) else Text(
        if (n == 0) "D-day" else "D-$n", m, color = if (n <= 3) cs.error else cs.onSurface,
        style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.W800, maxLines = 1,
    )
}

// ---------- 카드 ----------
/** 아이콘 + 글 + (아래 버튼) 카드. 안내·오류·통과 카드가 모두 이 모양 */
@Composable
internal fun NoteCard(
    icon: ImageVector, container: Color, content: Color, modifier: Modifier = Modifier,
    body: @Composable ColumnScope.() -> Unit,
) {
    Card(modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = container, contentColor = content)) {
        Row(Modifier.padding(horizontal = 16.dp, vertical = 14.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Icon(icon, null, Modifier.padding(top = 1.dp).size(20.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp), content = body)
        }
    }
}

/** 오류 배너 (글에 저장된 오류라 사라지지 않음, 읽어 주기) */
@Composable
internal fun ErrorCard(text: String, modifier: Modifier = Modifier) {
    val cs = MaterialTheme.colorScheme
    NoteCard(Ic.warn, cs.errorContainer, cs.onErrorContainer, modifier.semantics { liveRegion = LiveRegionMode.Assertive }) {
        Text(text, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.W600)
    }
}

/** 자물쇠 상자: 꼭 들어가는 [협찬]·[광고] 표시 문구 (웹 .notice). 회색 바탕, 문구 그대로. 끄기·숨기기·접기 없음 */
@Composable
internal fun LockCard(cap: String, lines: List<String>, modifier: Modifier = Modifier) {
    Surface(modifier.fillMaxWidth(), shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surfaceContainer) {
        Column(Modifier.padding(horizontal = 14.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.Top) {
                Icon(Ic.lock, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                Column(Modifier.weight(1f)) {
                    Text(cap, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurface)
                    Text("꼭 들어가야 하는 표시라 지울 수 없어요", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            Column(Modifier.padding(top = 8.dp)) {
                lines.forEach { Text(it, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.W700) }
            }
        }
    }
}

// ---------- 고르기 칩 ----------
/** FilterChip (머티리얼 기본: 고르면 체크 + 바탕). radio = 하나만 고르는 줄(읽어 주기 '라디오 버튼').
 *  swatch = 앞에 테이프 색 견본(글 종류) — 이때는 고른 칩에 잉크 2dp 테두리로 구별 (색만으로 구별하지 않게) */
@Composable
internal fun Pick(label: String, on: Boolean, radio: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier, swatch: Color? = null) {
    FilterChip(
        on, onClick, { Text(label) },
        modifier.semantics { role = if (radio) Role.RadioButton else Role.Checkbox },
        leadingIcon = when {
            swatch != null -> ({ Box(Modifier.requiredSize(12.dp, 8.dp).clip(MaterialTheme.shapes.extraSmall).background(swatch)) })
            on -> ({ Icon(Ic.check, null, Modifier.size(18.dp)) })
            else -> null
        },
        border = if (swatch != null) FilterChipDefaults.filterChipBorder(
            true, on, selectedBorderColor = MaterialTheme.colorScheme.onSurface, selectedBorderWidth = 2.dp,
        ) else FilterChipDefaults.filterChipBorder(true, on),
    )
}

// ---------- 진행 ----------
@Composable
internal fun reducedMotion(): Boolean {
    val ctx = LocalContext.current
    return remember { Settings.Global.getFloat(ctx.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f }
}

/** 작업 중 표시: 주황('지금') 흐르는 막대. 움직임 줄이기 설정이면 멈춘 막대(끝 점 없음) */
@Composable
internal fun Flowing(modifier: Modifier = Modifier) {
    val cs = MaterialTheme.colorScheme
    if (reducedMotion()) LinearProgressIndicator(
        progress = { .5f }, modifier = modifier.fillMaxWidth(), color = cs.tertiary, trackColor = cs.tertiaryContainer, drawStopIndicator = {},
    )
    else LinearProgressIndicator(modifier.fillMaxWidth(), color = cs.tertiary, trackColor = cs.tertiaryContainer)
}

// ---------- 입력칸 ----------
/** 내가 친 글자가 저장돼 되돌아온 것인지 가린다. 빨리 치면 한 박자 늦은 값이 와서 새 글자를 지우거나 자리를 바꿨다 (2026-12-28 가상 폰 8번 중 2번) */
internal class Echo {
    private val q = ArrayDeque<String>()
    fun sent(v: String) { if (q.lastOrNull() != v) q.addLast(v); if (q.size > 200) q.removeFirst() }
    fun mine(v: String): Boolean { val k = q.lastIndexOf(v); if (k < 0) { q.clear(); return false }; repeat(k + 1) { q.removeFirst() }; return true }
}

/** 이름표 + 입력칸. 화면 글자는 이 칸 상태로 그대로, 저장값이 jsTrim(화면 글자) 와 다를 때만 화면 글자를 바꿈 */
@Composable
internal fun FieldInput(
    saved: String, onText: (String) -> Unit, label: String, hint: String, resetKey: Any?, modifier: Modifier = Modifier,
    number: Boolean = false, uri: Boolean = false, multiline: Boolean = false, supporting: String? = null, warn: Boolean = false, oneLine: Boolean = !multiline, enabled: Boolean = true,
) {
    var text by remember(resetKey) { mutableStateOf(saved) }
    val echo = remember(resetKey) { Echo() }
    LaunchedEffect(saved, resetKey) { if (!echo.mine(saved) && saved != Rules.jsTrim(text)) text = saved }
    OutlinedTextField(
        text, { text = it; echo.sent(Rules.jsTrim(it)); onText(it) }, modifier.fillMaxWidth(),
        label = if (label.isNotEmpty()) ({ Text(label) }) else null,
        placeholder = if (hint.isNotEmpty()) ({ Text(hint) }) else null,
        supportingText = supporting?.let { s -> { Text(s, color = if (warn) MaterialTheme.colorScheme.error else Color.Unspecified) } },
        enabled = enabled, singleLine = oneLine, minLines = if (multiline) 3 else 1,
        shape = MaterialTheme.shapes.medium,
        keyboardOptions = KeyboardOptions(
            keyboardType = when { number -> KeyboardType.Number; uri -> KeyboardType.Uri; else -> KeyboardType.Text },
        ),
    )
}

@Composable
fun FieldBox(
    store: Store, key: String, label: String, hint: String, number: Boolean = false,
    uri: Boolean = false, multiline: Boolean = false, supporting: String? = null,
) {
    val p = store.cur ?: return
    FieldInput(p.i(key), { store.setText(key, it) }, label, hint, p.id, number = number, uri = uri, multiline = multiline, supporting = supporting)
}

// ---------- 안내 메시지(스낵바)·확인창 ----------
/** Store 의 toast 를 아래쪽 스낵바 모양으로. 시간·덮어쓰기 규칙은 Store 가 정한다 */
@Composable
fun ToastSnack(store: Store, modifier: Modifier = Modifier) {
    val t = store.toast
    val last = remember { arrayOf("") }   // 사라지는 동안에도 마지막 글을 보이게 (다시 그리기 필요 없음)
    if (t != null) last[0] = t.text
    AnimatedVisibility(t != null, modifier, enter = fadeIn() + slideInVertically { it / 2 }, exit = fadeOut() + slideOutVertically { it / 2 }) {
        val act = t?.action
        Snackbar(
            Modifier.padding(horizontal = 16.dp, vertical = 8.dp).semantics { liveRegion = LiveRegionMode.Polite },
            action = if (act != null) ({
                TextButton({ store.toast = null; t?.onAction?.invoke() }) { Text(act, fontWeight = FontWeight.W700) }
            }) else null,
            dismissAction = {   // 닫기(X): 오래 떠 있는 안내도 바로 치울 수 있게
                androidx.compose.material3.IconButton({ store.toast = null }, Modifier.semantics { contentDescription = "안내 닫기" }) {
                    Icon(Ic.x, null, Modifier.size(20.dp))
                }
            },
        ) {
            Text(last[0], maxLines = 4)
        }
    }
}

@Composable
fun ConfirmHost(store: Store) {
    val c = store.confirm ?: return
    AlertDialog(
        onDismissRequest = { store.confirm = null; c.onNo?.invoke() },
        title = c.title?.let { t -> { Text(t) } },
        text = { Text(c.text, style = MaterialTheme.typography.bodyLarge) },
        confirmButton = {
            TextButton(
                onClick = { store.confirm = null; c.onYes() },
                colors = if (c.danger) ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error) else ButtonDefaults.textButtonColors(),
            ) { Text(c.yes, fontWeight = FontWeight.W700) }
        },
        dismissButton = { TextButton(onClick = { store.confirm = null; c.onNo?.invoke() }) { Text(c.no) } },
    )
}
