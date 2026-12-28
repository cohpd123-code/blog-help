package com.blogdoumi.app

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** 따라하기를 끈 것을 계정마다 기억한다 (2026-12-24 요청, 웹 web_scenarios s21 과 같은 순서) */
@RunWith(AndroidJUnit4::class)
class CoachAcctTest {
    private val ins = InstrumentationRegistry.getInstrumentation()
    private val store = (ins.targetContext.applicationContext as App).store
    private val prefs = store.repo.prefs
    private val keys = listOf("coach", "coachDone", "coachUid")
    private lateinit var was: Map<String, String?>

    private fun fresh() {   // 새 기기
        prefs.edit().apply { keys.forEach { remove(it) } }.commit()
        store.coachOff = false
        store.coachDone = emptySet()
    }

    @Before fun put() = ins.runOnMainSync { was = keys.associateWith { prefs.getString(it, null) }; fresh() }
    @After fun back() = ins.runOnMainSync {
        prefs.edit().apply { was.forEach { (k, v) -> putString(k, v) } }.commit()
        store.coachOff = was["coach"] == "off"
    }

    @Test fun offIsRememberedPerAccount() = ins.runOnMainSync {
        assertFalse(store.coachAcct("a", false)); assertFalse(store.coachOff)
        store.coachOffNow(); assertTrue(store.coachOff)
        assertTrue("아직 계정에 없으면 적어야 함", store.coachAcct("a", false))
        fresh(); assertFalse(store.coachAcct("a", true)); assertTrue("다른 기기에서도 꺼짐", store.coachOff)
        store.tour(); store.coachAcct("a", true); assertFalse("다시 보는 중에는 끊지 않음", store.coachOff)
        assertEquals("새로 켜면 다시 꺼짐", "off", prefs.getString("coach", null))
        assertFalse("다른 계정에는 옮기지 않음", store.coachAcct("b", false)); assertFalse(store.coachOff)
        assertEquals(null, prefs.getString("coach", null))
    }
}
