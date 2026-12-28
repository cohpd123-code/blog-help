package com.blogdoumi.app

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 앱이 멀쩡했는데 '갑자기 꺼졌어요' 라고 알리던 것 (2026-12-28 가상 폰 시험) */
class CrashTest {
    private val head = "먹놀키 4.12(27) · 안드로이드 15\n"

    @Test fun onlyFailedBackgroundWork() {
        assertTrue(Crash.onlyNote(head + "영상 사본 줄이기 실패 (앱은 계속, 다음에 켤 때 기록 창)\njava.io.IOException"))
        assertTrue(Crash.onlyNote(head + "뒤 작업 실패(앱은 계속)\njava.lang.IllegalStateException"))
        assertFalse(Crash.onlyNote(head + "꺼짐 · 스레드 main\njava.lang.OutOfMemoryError"))
        // 예전 실패 기록이 남아 있어도 이번에 진짜 꺼졌으면 꺼짐으로
        assertFalse(Crash.onlyNote(head + "1) 12-28 02:00:00 · 메모리 부족(LOW_MEMORY)\n뒤 작업 실패(앱은 계속)\nx"))
    }
}
