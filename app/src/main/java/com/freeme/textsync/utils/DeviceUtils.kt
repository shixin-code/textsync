package com.freeme.textsync.utils

import android.content.Context
import android.os.Build
import android.provider.Settings

object DeviceUtils {

    /**
     * 获取设备的唯一标识符。
     * 使用 Settings.Secure.ANDROID_ID，该值在设备首次启动时生成，
     * 在恢复出厂设置前保持不变，且每个应用/用户组合唯一。
     */
    fun getDeviceId(context: Context): String {
        return Settings.Secure.getString(context.contentResolver, Settings.Secure.ANDROID_ID)
            ?: "unknown_device"
    }

    /** 获取人类友好的设备显示名称（附加 ID 后四位以确保唯一性） */
    fun getDeviceName(context: Context): String {
        val deviceName = "${Build.MANUFACTURER} ${Build.MODEL}"
        val id = getDeviceId(context)
        val suffix = if (id.length >= 4) id.substring(id.length - 4) else id
        return "$deviceName ($suffix)"
    }
}
