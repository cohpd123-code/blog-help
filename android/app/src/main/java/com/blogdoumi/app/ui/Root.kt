package com.blogdoumi.app.ui

import android.os.Build
import android.view.HapticFeedbackConstants
import androidx.activity.compose.BackHandler
import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import com.blogdoumi.app.Store

// 화면 층 쌓기: 목록/글 → 옮기기 창(별도 창) → 로그인 → 따라하기 → 확인창.
// 안내 메시지(스낵바)는 각 화면의 Scaffold 안에 있고, 옮기기 창이 열리면 창 안에서 보인다.
@Composable
fun Root(store: Store) {
    MokTheme {
        val view = LocalView.current
        // 초안이 나오면 진동 (웹 navigator.vibrate(60)). 화면을 다시 그릴 때 또 울리지 않게 본 값을 기억
        var seen by remember { mutableIntStateOf(store.hapticKey) }
        LaunchedEffect(store.hapticKey) {
            if (store.hapticKey != seen) {
                seen = store.hapticKey
                view.performHapticFeedback(
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) HapticFeedbackConstants.CONFIRM else HapticFeedbackConstants.LONG_PRESS,
                )
            }
        }

        val cur = store.cur
        // 영상을 만드는 동안 화면이 꺼지면 인코딩이 멈추므로 켜 둔다 (끝나면 원래대로, P0-3)
        if (store.reelProgress != null) DisposableEffect(view) {
            view.keepScreenOn = true
            onDispose { view.keepScreenOn = false }
        }
        // 뒤로: 옮기기 창 → 닫기 / 글 → 목록 (빈 글 자동 삭제). 목록에서는 기본 동작(앱 닫기)
        BackHandler(enabled = store.shipOpen) { store.closeShip() }
        // 글 → 목록은 예측형 뒤로: 손가락을 끄는 동안 글 화면이 살짝 줄며 밀리고, 놓으면 목록으로
        var backPull by remember { mutableFloatStateOf(0f) }
        PredictiveBackHandler(enabled = cur != null && !store.shipOpen) { progress ->
            try {
                progress.collect { backPull = it.progress }
                backPull = 0f
                store.back()
            } catch (e: CancellationException) {
                backPull = 0f
                throw e
            }
        }
        val doingList = rememberLazyListState()   // 글에서 돌아와도 목록 스크롤 위치 그대로 (탭마다 따로)
        val doneList = rememberLazyListState()
        // 로그인이 필요하면 옮기기 창을 그리지 않는다 (창 뒤에 로그인 화면이 깔리지 않게)
        val sheet = store.shipOpen && cur?.draft != null && !store.needLogin

        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Box(Modifier.fillMaxSize()) {
                // 목록 ↔ 글: 가로로 밀기 (글끼리 바뀔 때는 움직이지 않음). 움직임 줄이기 설정이면 바로 바뀜
                val still = reducedMotion()
                AnimatedContent(
                    store.curId, label = "screen", contentKey = { it == null },
                    transitionSpec = {
                        if (still) EnterTransition.None togetherWith ExitTransition.None
                        else if (targetState != null) (slideInHorizontally { it } togetherWith slideOutHorizontally { -it / 4 } + fadeOut())
                        else (slideInHorizontally { -it / 4 } + fadeIn() togetherWith slideOutHorizontally { it })
                    },
                ) { id ->
                    if (id == null) ListScreen(store, if (store.listDone) doneList else doingList)
                    else Box(Modifier.graphicsLayer {
                        val k = backPull
                        translationX = k * 48.dp.toPx()
                        scaleX = 1f - k * .08f
                        scaleY = 1f - k * .08f
                    }) { PostScreen(store, id) }
                }
                if (sheet) ShipSheet(store)
                if (store.voice.recOpen && !store.needLogin && !sheet) key(cur?.id, cur?.draft) { VoiceRecDialog(store) }   // 릴스 음성: 내 목소리 녹음
                if (store.myStyleOpen && !store.needLogin) MyStyleDialog(store)   // ⋮ → 내 말투 배우기
                if (store.myInstaOpen && !store.needLogin) MyInstaDialog(store)   // ⋮ → 글 끝 인스타 안내 (G-04)
                store.monthOpen?.let { if (!store.needLogin) PerfScreen(store, it) }   // 목록 위 [성과 보기]
                if (store.sync.open && !store.needLogin) AccountDialog(store)   // ⋮ → ☁️ 로그인·가입 / 내 계정
                if (store.igSetupOpen && !store.needLogin) IgSetupDialog(store)   // 인스타 바로 올리기 (옮기기 창 위에 뜸)
                store.igVideo?.let { v -> if (!store.needLogin && store.cur?.let(store::igHere) == true) IgReviewDialog(store, v) }   // 이 글로 만든 영상일 때만
                if (store.needLogin) {
                    LoginScreen(store)
                    ToastSnack(
                        store,
                        Modifier.align(Alignment.BottomCenter).windowInsetsPadding(WindowInsets.navigationBars.union(WindowInsets.ime)),
                    )
                }
                CoachLayer(store)
                if (!sheet) ConfirmHost(store)   // 옮기기 창이 열려 있으면 창 안에서 그린다
            }
        }
    }
}
