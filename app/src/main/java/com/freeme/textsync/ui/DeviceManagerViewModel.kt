package com.freeme.textsync.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.freeme.textsync.data.local.entity.DeviceAuth
import com.freeme.textsync.repository.SyncRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

@HiltViewModel
class DeviceManagerViewModel @Inject constructor(private val syncRepository: SyncRepository) :
        ViewModel() {

    val authorizedDevices: StateFlow<List<DeviceAuth>> =
            syncRepository.authorizedDevices.stateIn(
                    scope = viewModelScope,
                    started = SharingStarted.WhileSubscribed(5000),
                    initialValue = emptyList()
            )

    val blockedDevices: StateFlow<List<DeviceAuth>> =
            syncRepository.blockedDevices.stateIn(
                    scope = viewModelScope,
                    started = SharingStarted.WhileSubscribed(5000),
                    initialValue = emptyList()
            )

    fun disconnectDevice(device: DeviceAuth) {
        viewModelScope.launch { syncRepository.deleteDeviceAuth(device.deviceId) }
    }

    fun unblockDevice(device: DeviceAuth) {
        viewModelScope.launch { syncRepository.deleteDeviceAuth(device.deviceId) }
    }
}
