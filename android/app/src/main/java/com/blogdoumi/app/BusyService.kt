package com.blogdoumi.app

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

// 초안 준비·릴스 만들기 동안 앱을 '앞에서 일하는 중'으로 올려 둔다 (2026-12-20 4.6 기록: 삼성 폰이 화면 뒤 앱을 LOW_MEMORY 로 정리).
// 일은 Store 가 하고, 이 서비스는 알림 하나로 앱이 정리되지 않게 할 뿐이다. Store.busyMedia 가 켜면, 일이 끝난 걸 스스로 보고 꺼진다
// (밖에서 stopService 하면 startForeground 전에 멈춰 앱이 꺼지는 경우가 있어서).
class BusyService : Service() {
    private var watch: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CH, "작업 중", NotificationManager.IMPORTANCE_LOW))
        val n = Notification.Builder(this, CH).setSmallIcon(R.drawable.ic_note)
            .setContentTitle("먹놀키가 일하는 중이에요").setContentText("다른 앱을 봐도 이어서 해요").setOngoing(true).build()
        runCatching {
            if (Build.VERSION.SDK_INT >= 29) startForeground(ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC) else startForeground(ID, n)
        }   // 띄우지 못해도 일은 그대로 (예전과 같음)
        if (watch == null) watch = MainScope().launch {
            val store = (application as App).store
            do delay(1000) while (store.busyMedia)
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() { watch?.cancel(); super.onDestroy() }

    override fun onTimeout(startId: Int, fgsType: Int) = stopSelf()   // 안드로이드 15 dataSync 하루 한도

    companion object {
        private const val CH = "busy"
        private const val ID = 7701
        fun start(ctx: Context) { runCatching { ctx.startForegroundService(Intent(ctx, BusyService::class.java)) } }
    }
}
