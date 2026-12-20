package com.blogdoumi.app.data

import android.content.Context
import android.content.SharedPreferences
import android.util.AtomicFile
import com.blogdoumi.app.model.Media
import com.blogdoumi.app.model.Post
import org.json.JSONObject
import java.io.File
import java.io.IOException

// 기기 저장 (설계 5.4): filesDir/posts/<글id>.json (글 하나 = 파일 하나), media/, thumbs/.
// 글의 updated 는 부르는 쪽(Store)이 정한다. 여기서는 받은 그대로 쓴다.
class Repo(ctx: Context) {
    private val root: File = ctx.filesDir
    private val postsDir = File(root, "posts")

    val prefs: SharedPreferences = prefsOf(ctx)

    companion object {
        fun prefsOf(ctx: Context): SharedPreferences = ctx.getSharedPreferences("blogdoumi", Context.MODE_PRIVATE)
    }

    /** 마지막 loadAll 에서 못 읽은 글 파일 수. 0 보다 크면 사진 파일을 하나도 지우지 않는다 */
    var loadFailed: Int = 0

    // 글 id 가 백업 파일에서 오므로 파일 이름에 못 쓰는 글자는 _xxxx 로 바꾼다 (uid 는 영숫자라 그대로)
    private fun postFile(id: String) = AtomicFile(File(postsDir, id.map { c ->
        if (c in 'a'..'z' || c in 'A'..'Z' || c in '0'..'9' || c == '-') c.toString() else "_%04x".format(c.code)
    }.joinToString("") + ".json"))

    /** 모든 글, created 최신순. 못 읽은 파일은 건너뛰고 지우지 않는다 */
    fun loadAll(): List<Post> {
        var failed = 0
        val out = (postsDir.listFiles { f -> f.name.endsWith(".json") } ?: emptyArray()).mapNotNull { f ->
            val p = try { Json.postFromJson(JSONObject(String(AtomicFile(f).readFully(), Charsets.UTF_8))) } catch (e: Exception) { null }
            if (p == null) failed++
            p
        }
        loadFailed = failed
        return out.sortedByDescending { it.created }
    }

    /** 원자적 쓰기. 실패 시 IOException ('기기 저장 공간이 부족해요…' 토스트는 Store 가) */
    fun save(p: Post) {
        if (!postsDir.isDirectory && !postsDir.mkdirs()) throw IOException("posts 폴더를 만들지 못했어요")
        val af = postFile(p.id)
        val out = af.startWrite()
        try {
            out.write(Json.postToJson(p).toString().toByteArray(Charsets.UTF_8))
            af.finishWrite(out)
        } catch (e: Exception) {
            af.failWrite(out)
            throw e as? IOException ?: IOException(e)
        }
    }

    fun deletePost(id: String) = postFile(id).delete()

    /** 빠진 사진의 원본·썸네일 파일 지우기. 다른 글(all)이 같은 사진 id 를 쓰면 남긴다. 못 읽은 글이 있으면 아무것도 안 지운다 */
    fun deleteMediaFiles(gone: List<Media>, all: List<Post>) {
        if (loadFailed > 0) return
        val used = all.flatMap { it.media }.map { it.id }.toSet()
        for (m in gone) {
            if (m.id in used) continue
            if (m.file.isNotEmpty()) file(m.file).delete()
            m.thumb?.takeIf { it.isNotEmpty() }?.let { file(it).delete() }
        }
    }

    /** filesDir 기준 상대 경로 → 파일 */
    fun file(rel: String): File = File(root, rel)
}
