package com.blogdoumi.app

import com.blogdoumi.app.net.UpdateJson
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class UpdateJsonTest {
    @Test fun parsesAndroidPart() {
        val u = UpdateJson.parse(
            """{"android":{"code":9,"name":"3.4","apk":"https://github.com/x/releases/download/v3.4/blogdoumi.apk","notes":["가","", "나"]},"ios":{}}""",
        )!!
        assertEquals(9, u.code)
        assertEquals("3.4", u.name)
        assertEquals(listOf("가", "나"), u.notes)
    }

    @Test fun rejectsBadShape() {
        assertNull(UpdateJson.parse("{}"))
        assertNull(UpdateJson.parse("""{"android":{"code":9,"name":"3.4","apk":"http://plain.example/a.apk"}}"""))   // https 만
        assertNull(UpdateJson.parse("not json"))
    }
}
