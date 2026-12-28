package com.blogdoumi.app

import com.blogdoumi.app.ui.Echo
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

// 입력칸: 늦게 돌아온 내 글자는 무시하고, 밖에서 바뀐 값(가이드 채우기·동기화)만 화면에 넣는다
class EchoTest {
    @Test fun lateEchoIsMineOutsideIsNot() {
        val e = Echo()
        listOf("T", "Te", "Tes", "Test").forEach(e::sent)
        assertTrue(e.mine("Te"))            // 화면은 벌써 Test 인데 저장값 Te 가 늦게 옴
        assertTrue(e.mine("Test"))
        assertFalse(e.mine("Te"))           // 다 돌아온 뒤 밖에서 온 같은 글자는 밖의 값
        e.sent("Tes")
        assertFalse(e.mine("판교 견본파스타"))   // 가이드가 채운 값 → 앞서 친 글자는 잊는다
        assertFalse(e.mine("Tes"))
    }
}
