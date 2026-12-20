package com.blogdoumi.app

import android.app.Application

/** 앱 하나에 Store 하나 (설계 6.2). 화면을 돌리거나 다른 글을 봐도 상태·작업이 이어진다. */
class App : Application() {
    lateinit var store: Store

    override fun onCreate() {
        super.onCreate()
        store = Store(this)
    }
}
