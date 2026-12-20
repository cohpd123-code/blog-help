package com.blogdoumi.app

import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

// 가상 폰 스모크 시험 (S-03b): 앱이 켜지고 목록 또는 로그인 화면이 뜨는지만 본다. 둘 다 머리에 '먹놀키' 글자가 있다.
// 실행: gradlew connectedDirectDebugAndroidTest (가상 폰이 켜져 있어야 함)
@RunWith(AndroidJUnit4::class)
class SmokeTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()

    @Test fun appStartsToListOrLogin() {
        rule.waitUntil(15_000) {
            rule.onAllNodesWithText("먹놀키", substring = true, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
        }
    }
}
