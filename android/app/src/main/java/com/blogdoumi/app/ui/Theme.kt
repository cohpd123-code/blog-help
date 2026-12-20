package com.blogdoumi.app.ui

import android.app.Activity
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.blogdoumi.app.model.K

// 먹놀키 테마 (웹반영 확정안 2-1·3장). 채운 버튼·선택 = 잉크(primary), 주황 #B8441F 는 '지금'(tertiary)·로고만.
// 바탕은 옅은 회색 + 흰 종이 카드. 동적 색(배경화면 따라가기)은 쓰지 않는다. 어두운 모드는 폰 설정을 따른다.

private val White = Color(0xFFFFFFFF)
private val Ink = Color(0xFF16181B)
private val InkDark = Color(0xFFE4E6E1)

private val Light = lightColorScheme(
    primary = Ink, onPrimary = White, primaryContainer = Color(0xFFE7E9E4), onPrimaryContainer = Ink,
    inversePrimary = InkDark,
    secondary = Color(0xFF575D64), onSecondary = White, secondaryContainer = Color(0xFFDEE1DB), onSecondaryContainer = Ink,
    tertiary = Color(0xFFB8441F), onTertiary = White, tertiaryContainer = Color(0xFFFBE3D9), onTertiaryContainer = Color(0xFF5A1C06),
    background = Color(0xFFF3F4F1), onBackground = Ink,
    surface = Color(0xFFF3F4F1), onSurface = Ink, surfaceVariant = Color(0xFFE7E9E4), onSurfaceVariant = Color(0xFF575D64),
    surfaceTint = Ink, inverseSurface = Color(0xFF2E3130), inverseOnSurface = Color(0xFFF1F2EE),
    error = Color(0xFFC2321F), onError = White, errorContainer = Color(0xFFFDECE8), onErrorContainer = Color(0xFF8E2213),
    // outline: 칸 테두리·남은 단계 점선. 흰 종이 위 3:1 이상 (설계안 #9AA0A6 은 2.6:1 이라 한 단계 진하게)
    outline = Color(0xFF80868D), outlineVariant = Color(0xFFE2E4DF), scrim = Color.Black,
    surfaceBright = Color(0xFFF9FAF7), surfaceDim = Color(0xFFDADCD7),
    surfaceContainerLowest = White, surfaceContainerLow = Color(0xFFF7F8F5), surfaceContainer = Color(0xFFECEEE9),
    surfaceContainerHigh = Color(0xFFE7E9E4), surfaceContainerHighest = Color(0xFFE1E3DE),
)

private val Dark = darkColorScheme(
    primary = InkDark, onPrimary = Ink, primaryContainer = Color(0xFF2E3130), onPrimaryContainer = InkDark,
    inversePrimary = Ink,
    secondary = Color(0xFFB9BEC2), onSecondary = Ink, secondaryContainer = Color(0xFF3A3D3B), onSecondaryContainer = InkDark,
    tertiary = Color(0xFFFFB59E), onTertiary = Color(0xFF5E1700), tertiaryContainer = Color(0xFF6E2A12), onTertiaryContainer = Color(0xFFFFDBD0),
    background = Color(0xFF141615), onBackground = InkDark,
    surface = Color(0xFF141615), onSurface = InkDark, surfaceVariant = Color(0xFF2A2C2B), onSurfaceVariant = Color(0xFFB9BEC2),
    surfaceTint = InkDark, inverseSurface = InkDark, inverseOnSurface = Color(0xFF2E3130),
    error = Color(0xFFFFB4A8), onError = Color(0xFF690005), errorContainer = Color(0xFF5C1A10), onErrorContainer = Color(0xFFFFDAD4),
    outline = Color(0xFF7D838A), outlineVariant = Color(0xFF3A3E3C), scrim = Color.Black,
    surfaceBright = Color(0xFF3A3C3B), surfaceDim = Color(0xFF141615),
    surfaceContainerLowest = Color(0xFF0F1110), surfaceContainerLow = Color(0xFF1C1E1D), surfaceContainer = Color(0xFF202221),
    surfaceContainerHigh = Color(0xFF2A2C2B), surfaceContainerHighest = Color(0xFF353736),
)

/** 모든 글자: 한글 단어 단위 줄바꿈(안드로이드 13+) + 숫자 고정폭 */
private val Phrase = LineBreak(LineBreak.Strategy.HighQuality, LineBreak.Strictness.Normal, LineBreak.WordBreak.Phrase)
private fun TextStyle.k(): TextStyle = copy(lineBreak = Phrase, fontFeatureSettings = "tnum")

private val MokType = Typography().run {
    copy(
        displayLarge = displayLarge.k(), displayMedium = displayMedium.k(), displaySmall = displaySmall.k(),
        headlineLarge = headlineLarge.k(), headlineMedium = headlineMedium.k(), headlineSmall = headlineSmall.k(),
        titleLarge = titleLarge.k(), titleMedium = titleMedium.k().copy(fontWeight = FontWeight.W700),
        titleSmall = titleSmall.k().copy(fontWeight = FontWeight.W700),
        bodyLarge = bodyLarge.k(), bodyMedium = bodyMedium.k(), bodySmall = bodySmall.k().copy(fontSize = 13.sp, lineHeight = 19.sp),
        labelLarge = labelLarge.k().copy(fontSize = 15.sp, lineHeight = 20.sp), labelMedium = labelMedium.k(), labelSmall = labelSmall.k(),
    )
}

private val MokShapes = Shapes(
    extraSmall = RoundedCornerShape(4.dp), small = RoundedCornerShape(8.dp), medium = RoundedCornerShape(12.dp),
    large = RoundedCornerShape(16.dp), extraLarge = RoundedCornerShape(28.dp),
)

/** 다크모드: 기본은 웹처럼 밝은 화면. ⋮ 메뉴 [다크모드] 로만 켠다 (폰 설정을 따르지 않음, 사용자 요청 2026-12-19) */
var darkMode: Boolean by mutableStateOf(false)

@Composable
fun MokTheme(content: @Composable () -> Unit) {
    val view = LocalView.current
    val dark = darkMode
    if (!view.isInEditMode) SideEffect {   // 상태 표시줄·아래 막대 아이콘 색도 화면 밝기에 맞춘다
        (view.context as? Activity)?.window?.let { w ->
            WindowCompat.getInsetsController(w, view).run { isAppearanceLightStatusBars = !dark; isAppearanceLightNavigationBars = !dark }
        }
    }
    MaterialTheme(if (dark) Dark else Light, MokShapes, MokType, content)
}

/** 색표 밖의 색. 테이프·「대표」·[확인 필요]·테이프 글자는 진짜 테이프처럼 두 모드 고정색 (웹 theme.css 값) */
object C {
    private val dark: Boolean @Composable @ReadOnlyComposable get() = darkMode
    /** 종이 카드 바탕 (밝은 = 흰 종이, 어두운 = 한 단계 밝은 회색) */
    val paper: Color @Composable @ReadOnlyComposable get() = if (dark) Color(0xFF1C1E1D) else Color(0xFFFFFFFF)
    val ok: Color @Composable @ReadOnlyComposable get() = if (dark) Color(0xFF8DD99D) else Color(0xFF1F7A45)
    val okBg: Color @Composable @ReadOnlyComposable get() = if (dark) Color(0xFF0F3A1C) else Color(0xFFEEF8F1)
    /** 노트 노랑: 안내 카드(채널·사진 바뀜), 백업 30일 강조 */
    val note: Color @Composable @ReadOnlyComposable get() = if (dark) Color(0xFFF5E1A4) else Color(0xFF5C4400)
    val noteBg: Color @Composable @ReadOnlyComposable get() = if (dark) Color(0xFF3A3000) else Color(0xFFFFF6DD)
    val noteLine: Color @Composable @ReadOnlyComposable get() = if (dark) Color(0xFF6B5A1E) else Color(0xFFEBD28A)
    val link: Color @Composable @ReadOnlyComposable get() = if (dark) Color(0xFFA9C1FF) else Color(0xFF2F5E9E)

    /** 로고 바탕: 두 모드 고정 주황 (흰 M 선이 보이게) */
    val brand = Color(0xFFB8441F)
    /** [확인 필요]: 연빨강 바탕 + 진빨강 글자 (웹 .blk mark) */
    val mark = Color(0xFFFDECE8)
    val markInk = Color(0xFF8E2213)
    val tapeInk = Color(0xFF16181B)

    val tapeWarn = Color(0xFFF7C4B9)
    val tapeIg = Color(0xFFF4B6CF)
    val tapeFirst = Color(0xFFE2E4DF)
    val tapeRep = Color(0xFFF4A587)

    private val TAPE = mapOf("exp" to Color(0xFFF4A587), "prod" to Color(0xFFA9C8F2), "cp" to Color(0xFFF2DA6E), "own" to Color(0xFFA6DBC3))

    /** 글 종류 이름(체험단…) 또는 색코드(exp…) → 테이프 색. 모르면 회색 (웹 t-sample) */
    fun tape(t: String?): Color = TAPE[K.TYPES.firstOrNull { it[0] == t }?.get(1) ?: t ?: ""] ?: tapeFirst
}
