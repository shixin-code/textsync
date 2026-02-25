package com.example.textsync.di

import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent

@Module
@InstallIn(SingletonComponent::class)
object NetworkModule {
    // 依赖项 NsdDiscoveryManager 因为使用了 @Inject constructor 并带有 @Singleton，
    // Hilt 会自动处理它的生命周期，目前只需声明一个空容器或用于那些需要特殊 Builder 的接口。
}
