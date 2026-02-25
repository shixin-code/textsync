package com.freeme.textsync.network.model

import kotlinx.serialization.Serializable

@Serializable data class DeviceInfo(val deviceId: String, val deviceName: String)
