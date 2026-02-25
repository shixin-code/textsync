package com.example.textsync

import android.app.Application
import dagger.hilt.android.HiltAndroidApp

@HiltAndroidApp
class TextSyncApp : Application() {
    override fun onCreate() {
        super.onCreate()
        // 全局初始化（目前暂无需特别配置，Hilt会自动生成容器管理）
    }
}
