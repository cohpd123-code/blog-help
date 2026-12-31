package com.blogdoumi.app

import android.Manifest
import android.content.Intent
import android.graphics.drawable.ColorDrawable
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.IntentCompat
import com.blogdoumi.app.ui.Root

// 화면 하나짜리 액티비티. 고르기 창·파일 열기·권한 묻기만 맡고, 나머지는 전부 Store (설계 6.4).
class MainActivity : ComponentActivity() {
    private val store: Store get() = (application as App).store

    private val pickMedia = registerForActivityResult(ActivityResultContracts.PickMultipleVisualMedia()) { uris ->
        store.addFiles(uris)
    }
    private val openBackup = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) store.readBackup(uri)
    }
    private var afterStorage: () -> Unit = {}
    private val askStorage = registerForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        val then = afterStorage
        afterStorage = {}
        when {
            ok -> then()   // 누르려던 저장을 이어서
            // '다시 묻지 않음'으로 거절된 상태면 시스템 창이 안 뜨므로 앱 설정 화면으로 보낸다
            !shouldShowRequestPermissionRationale(Manifest.permission.WRITE_EXTERNAL_STORAGE) -> {
                store.toast("설정 → 권한 → 저장공간을 허용으로 바꾼 뒤 다시 눌러 주세요", 8000)
                runCatching { startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null))) }
            }
            else -> store.toast("저장하려면 저장 권한을 허용해 주세요", 4000)
        }
    }

    private var afterMic: () -> Unit = {}
    private val askMic = registerForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        val then = afterMic
        afterMic = {}
        when {
            ok -> then()
            !shouldShowRequestPermissionRationale(Manifest.permission.RECORD_AUDIO) -> {
                store.toast("설정 → 권한 → 마이크를 허용으로 바꾼 뒤 다시 눌러 주세요", 8000)
                runCatching { startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null))) }
            }
            else -> store.toast("녹음하려면 마이크를 허용해 주세요", 4000)
        }
    }

    private val askNotify = registerForActivityResult(ActivityResultContracts.RequestPermission()) { }   // 거절해도 앱은 그대로

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        // 다크모드면 첫 화면이 그려지기 전 바탕도 어둡게 (하얗게 번쩍이지 않게)
        if (com.blogdoumi.app.ui.darkMode) window.setBackgroundDrawable(ColorDrawable(0xFF141615.toInt()))
        Notify.channels(this)
        store.onPick = { pickMedia.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo)) }
        store.onOpenBackup = { openBackup.launch(arrayOf("application/json", "text/plain", "application/octet-stream", "*/*")) }
        store.onAskStorage = { then ->
            afterStorage = then
            askStorage.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
        }
        store.onAskMic = { then ->
            if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) == android.content.pm.PackageManager.PERMISSION_GRANTED) then()
            else { afterMic = then; askMic.launch(Manifest.permission.RECORD_AUDIO) }
        }
        store.inSplit = { isInMultiWindowMode }
        store.launch = { startActivity(it) }
        store.onAskNotify = { if (android.os.Build.VERSION.SDK_INT >= 33) askNotify.launch(Manifest.permission.POST_NOTIFICATIONS) }
        if (savedInstanceState == null) takeShared(intent)   // 화면을 돌려 다시 만들어질 때는 같은 공유를 두 번 받지 않게
        store.boot()
        addOnNewIntentListener { takeShared(it) }
        setContent { Root(store) }
        // 3.7 규칙 엔진(rules.js 를 돌릴 숨은 WebView)은 첫 화면이 그려진 뒤 한가할 때 (첫 생성이 수백 ms 라 화면을 막지 않게)
        android.os.Looper.myQueue().addIdleHandler { com.blogdoumi.app.model.RulesJs.start(applicationContext); false }
    }

    override fun onStart() {
        super.onStart()
        store.foreground = true
    }

    override fun onStop() {
        store.foreground = false
        super.onStop()
    }

    override fun onResume() {
        super.onResume()
        store.onResume()
    }

    override fun onDestroy() {
        // 사라진 액티비티의 고르기 창을 부르지 않게 (다시 만들어지면 onCreate 가 다시 연결)
        store.onPick = {}
        store.onOpenBackup = {}
        store.onAskStorage = {}
        store.onAskMic = {}
        store.onAskNotify = {}
        store.inSplit = { false }
        store.launch = { application.startActivity(it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
        super.onDestroy()
    }

    /** 갤러리 [공유] → 블로그도우미. 받은 Uri 읽기 권한은 잠깐뿐이라 바로 새 글 + 사진 넣기 */
    private fun takeShared(i: Intent?) {
        if (i == null || (i.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY) != 0) return
        // 알림·위젯에서 열기 (그 글 / 새 글)
        if (i.hasExtra(EXTRA_OPEN) || i.getBooleanExtra(EXTRA_NEW, false)) {
            store.openFrom(i.getStringExtra(EXTRA_OPEN), i.getBooleanExtra(EXTRA_NEW, false))
            i.removeExtra(EXTRA_OPEN)
            i.removeExtra(EXTRA_NEW)
            return
        }
        val uris: List<Uri> = when (i.action) {
            Intent.ACTION_SEND -> listOfNotNull(IntentCompat.getParcelableExtra(i, Intent.EXTRA_STREAM, Uri::class.java))
            Intent.ACTION_SEND_MULTIPLE -> IntentCompat.getParcelableArrayListExtra(i, Intent.EXTRA_STREAM, Uri::class.java)?.filterNotNull() ?: emptyList()
            else -> return
        }
        // 보안: 다른 앱이 보낸 content:// 주소만 받는다 (file:// 나 이 앱 자신의 파일 공유 주소로 앱 안 파일을 읽게 하지 않게)
        val safe = uris.filter { it.scheme == "content" && it.authority != "$packageName.files" }
        if (safe.isNotEmpty()) store.addFiles(safe, newPost = true)
    }
}
