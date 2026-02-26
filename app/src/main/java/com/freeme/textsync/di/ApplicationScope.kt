package com.freeme.textsync.di

import javax.inject.Qualifier

/** 应用级协程作用域限定符，用于标注需要注入应用生命周期的 CoroutineScope */
@Qualifier
@Retention(AnnotationRetention.BINARY)
annotation class ApplicationScope
