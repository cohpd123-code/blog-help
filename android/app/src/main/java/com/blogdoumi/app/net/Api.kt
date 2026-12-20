package com.blogdoumi.app.net

import android.content.SharedPreferences
import com.blogdoumi.app.data.str
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

// 서버 통신 (설계 5.6, 서버명세 1.1). HttpURLConnection 만, 쿠키는 설정값 "session" 에 직접 보관.

/** 서버 기본 주소 (앱 안 [서버 주소]로 바꾸면 설정값 "server" 가 우선) */
const val DEFAULT_SERVER = "https://blog-doumi.onrender.com"

/** status 0 = 인터넷 끊김, 401 = 로그인 필요(message '비밀번호를 넣어 주세요'). body = 401 응답 본문 (sync·reason, 회원 로그인 화면용) */
class ApiError(val status: Int, override val message: String, val body: JSONObject? = null) : Exception(message)

/** 401 로그인 응답 → 오류. 동기화 서버면 회원 로그인 문구, 승인 대기면 그 안내 (웹 api()) */
private fun loginError(j: JSONObject) = ApiError(
    401,
    when {
        j.str("reason") == "pending" -> "관리자가 가입을 승인하면 쓸 수 있어요"
        j.has("sync") -> "로그인해 주세요"
        else -> "비밀번호를 넣어 주세요"
    },
    j,
)

/** 서버가 오류 문구를 주지 않을 때 상태별 쉬운 말 (숫자 코드는 보이지 않게) */
fun statusText(code: Int): String = when {
    code == 404 -> "서버가 방금 다시 켜져서 작업을 잃어버렸어요. 한 번 더 눌러 주세요."
    code in 500..599 -> "서버에 잠깐 문제가 있어요. 1분 뒤 다시 눌러 주세요."
    else -> "서버와 연결이 잠깐 끊겼어요. 잠시 뒤 다시 눌러 주세요."
}

class Api(private val prefs: SharedPreferences) {
    /** 로그인 쿠키는 키 저장소로 암호화해 둔다 (Secret) */
    val secret = com.blogdoumi.app.data.Secret(prefs)
    val base: String get() = prefs.getString("server", null)?.takeIf { it.isNotBlank() } ?: DEFAULT_SERVER
    /** 회원 로그인 표 (Sync 가 채움). 있으면 서버 요청에 Authorization: Bearer — 승인 회원이면 서버 비밀번호 없이 통과 */
    var bearer: (suspend () -> String)? = null

    /** body 가 있으면 POST(JSON), 없으면 GET. 2xx 면 JSON(못 읽으면 빈 객체), 아니면 ApiError */
    suspend fun call(path: String, body: JSONObject? = null): JSONObject = withContext(Dispatchers.IO) {
        val offline = ApiError(0, "인터넷이 끊겼어요. 연결을 확인하고 다시 눌러 주세요.")
        val c = try { URL(base + path).openConnection() as HttpURLConnection } catch (e: Exception) { throw offline }
        try {
            c.connectTimeout = 90_000
            c.readTimeout = 90_000
            c.useCaches = false
            c.setRequestProperty("Accept", "application/json")
            secret.get("session")?.let { c.setRequestProperty("Cookie", it) }
            bearer?.invoke()?.takeIf { it.isNotEmpty() }?.let { c.setRequestProperty("Authorization", "Bearer $it") }
            val code: Int
            val text: String
            try {
                if (body != null) {
                    c.requestMethod = "POST"
                    c.doOutput = true
                    c.setRequestProperty("Content-Type", "application/json; charset=utf-8")
                    c.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
                }
                code = c.responseCode
                text = (if (code >= 400) c.errorStream else c.inputStream)?.use { String(it.readBytes(), Charsets.UTF_8) } ?: ""
            } catch (e: IOException) {
                throw offline
            }
            // 모든 응답의 Set-Cookie 중 session= 의 ; 앞부분을 덮어쓴다 (서버가 요청마다 새 값을 줌)
            c.headerFields.entries.firstOrNull { it.key.equals("Set-Cookie", ignoreCase = true) }?.value
                ?.firstOrNull { it.trimStart().startsWith("session=") }
                ?.let { secret.put("session", it.trimStart().substringBefore(';')) }
            val j = try { JSONObject(text) } catch (e: Exception) { JSONObject() }
            if (code == 401 && j.str("error") == "login") throw loginError(j)
            if (code !in 200..299) throw ApiError(code, j.str("error").ifEmpty { statusText(code) })
            j
        } finally {
            c.disconnect()
        }
    }

    /** 파일 하나 + 글자 칸을 multipart 로 POST (인스타 바로 올리기 /api/ig/reel). 응답 처리는 call 과 같다 */
    suspend fun upload(path: String, fields: Map<String, String>, fileField: String, file: java.io.File, mime: String): JSONObject = withContext(Dispatchers.IO) {
        val offline = ApiError(0, "인터넷이 끊겼어요. 연결을 확인하고 다시 눌러 주세요.")
        val b = "----mukno" + System.nanoTime()
        val c = try { URL(base + path).openConnection() as HttpURLConnection } catch (e: Exception) { throw offline }
        try {
            c.connectTimeout = 90_000
            c.readTimeout = 180_000
            c.requestMethod = "POST"
            c.doOutput = true
            c.setChunkedStreamingMode(64 * 1024)
            c.setRequestProperty("Accept", "application/json")
            c.setRequestProperty("Content-Type", "multipart/form-data; boundary=$b")
            secret.get("session")?.let { c.setRequestProperty("Cookie", it) }
            bearer?.invoke()?.takeIf { it.isNotEmpty() }?.let { c.setRequestProperty("Authorization", "Bearer $it") }
            val code: Int
            val text: String
            try {
                c.outputStream.buffered().use { o ->
                    fun w(s: String) = o.write(s.toByteArray(Charsets.UTF_8))
                    for ((k, v) in fields) w("--$b\r\nContent-Disposition: form-data; name=\"$k\"\r\n\r\n$v\r\n")
                    w("--$b\r\nContent-Disposition: form-data; name=\"$fileField\"; filename=\"${file.name}\"\r\nContent-Type: $mime\r\n\r\n")
                    file.inputStream().use { it.copyTo(o) }
                    w("\r\n--$b--\r\n")
                }
                code = c.responseCode
                text = (if (code >= 400) c.errorStream else c.inputStream)?.use { String(it.readBytes(), Charsets.UTF_8) } ?: ""
            } catch (e: IOException) {
                throw offline
            }
            val j = try { JSONObject(text) } catch (e: Exception) { JSONObject() }
            if (code == 401 && j.str("error") == "login") throw loginError(j)
            if (code !in 200..299) throw ApiError(code, j.str("error").ifEmpty { statusText(code) })
            j
        } finally {
            c.disconnect()
        }
    }
}
