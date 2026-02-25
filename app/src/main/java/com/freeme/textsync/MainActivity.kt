package com.freeme.textsync

import android.app.UiModeManager
import android.content.res.Configuration
import android.os.Bundle
import android.widget.Toast
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.List
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.os.LocaleListCompat
import com.freeme.textsync.ui.DeviceManagerScreen
import com.freeme.textsync.ui.DeviceManagerViewModel
import com.freeme.textsync.ui.MobileSyncScreen
import com.freeme.textsync.ui.SyncViewModel
import com.freeme.textsync.ui.TvSyncScreen
import dagger.hilt.android.AndroidEntryPoint

@AndroidEntryPoint
class MainActivity : AppCompatActivity() {

        private val viewModel: SyncViewModel by viewModels()
        private val deviceManagerViewModel: DeviceManagerViewModel by viewModels()

        @OptIn(ExperimentalMaterial3Api::class)
        override fun onCreate(savedInstanceState: Bundle?) {
                super.onCreate(savedInstanceState)

                val uiModeManager = getSystemService(UI_MODE_SERVICE) as UiModeManager
                val isTv = uiModeManager.currentModeType == Configuration.UI_MODE_TYPE_TELEVISION

                setContent {
                        MaterialTheme {
                                var currentTab by remember {
                                        mutableStateOf(0)
                                } // 0: Data, 1: Devices
                                var showMenu by remember { mutableStateOf(false) }

                                val isNetworkAvailable by
                                        viewModel.isNetworkAvailable.collectAsState()
                                val boundPort by viewModel.boundPort.collectAsState()
                                val context = LocalContext.current

                                // 判断当前语言是否为中文
                                val currentLocale = AppCompatDelegate.getApplicationLocales().get(0)
                                val isCurrentChinese = currentLocale?.language == "zh"
                                val currentLangName =
                                        if (isCurrentChinese) stringResource(R.string.lang_chinese)
                                        else stringResource(R.string.lang_english)

                                Scaffold(
                                        topBar = {
                                                if (!isTv) {
                                                        TopAppBar(
                                                                title = {
                                                                        Column {
                                                                                Text(
                                                                                        if (currentTab ==
                                                                                                        0
                                                                                        )
                                                                                                stringResource(
                                                                                                        R.string
                                                                                                                .app_name_mobile
                                                                                                )
                                                                                        else
                                                                                                stringResource(
                                                                                                        R.string
                                                                                                                .title_device_manager
                                                                                                ),
                                                                                        style =
                                                                                                MaterialTheme
                                                                                                        .typography
                                                                                                        .titleLarge
                                                                                )

                                                                                Row(
                                                                                        verticalAlignment =
                                                                                                Alignment
                                                                                                        .CenterVertically,
                                                                                        horizontalArrangement =
                                                                                                Arrangement
                                                                                                        .spacedBy(
                                                                                                                8.dp
                                                                                                        )
                                                                                ) {
                                                                                        // WiFi
                                                                                        // 连接状态小圆点
                                                                                        Box(
                                                                                                modifier =
                                                                                                        Modifier.size(
                                                                                                                        8.dp
                                                                                                                )
                                                                                                                .clip(
                                                                                                                        CircleShape
                                                                                                                )
                                                                                                                .background(
                                                                                                                        if (isNetworkAvailable
                                                                                                                        )
                                                                                                                                MaterialTheme
                                                                                                                                        .colorScheme
                                                                                                                                        .primary
                                                                                                                        else
                                                                                                                                MaterialTheme
                                                                                                                                        .colorScheme
                                                                                                                                        .error
                                                                                                                )
                                                                                        )
                                                                                        Text(
                                                                                                text =
                                                                                                        if (isNetworkAvailable
                                                                                                        )
                                                                                                                stringResource(
                                                                                                                        R.string
                                                                                                                                .wifi_connected
                                                                                                                )
                                                                                                        else
                                                                                                                stringResource(
                                                                                                                        R.string
                                                                                                                                .wifi_disconnected
                                                                                                                ),
                                                                                                style =
                                                                                                        MaterialTheme
                                                                                                                .typography
                                                                                                                .labelMedium,
                                                                                                color =
                                                                                                        if (isNetworkAvailable
                                                                                                        )
                                                                                                                MaterialTheme
                                                                                                                        .colorScheme
                                                                                                                        .primary
                                                                                                        else
                                                                                                                MaterialTheme
                                                                                                                        .colorScheme
                                                                                                                        .error
                                                                                        )

                                                                                        // 端口
                                                                                        Text(
                                                                                                text =
                                                                                                        "Port: ${boundPort ?: stringResource(R.string.not_started)}",
                                                                                                style =
                                                                                                        MaterialTheme
                                                                                                                .typography
                                                                                                                .labelMedium,
                                                                                                color =
                                                                                                        MaterialTheme
                                                                                                                .colorScheme
                                                                                                                .onSurfaceVariant
                                                                                        )

                                                                                        // 设备名称
                                                                                        Text(
                                                                                                text =
                                                                                                        "📱 ${android.os.Build.MANUFACTURER} ${android.os.Build.MODEL}",
                                                                                                style =
                                                                                                        MaterialTheme
                                                                                                                .typography
                                                                                                                .labelMedium,
                                                                                                color =
                                                                                                        MaterialTheme
                                                                                                                .colorScheme
                                                                                                                .onSurfaceVariant,
                                                                                                maxLines =
                                                                                                        1
                                                                                        )
                                                                                }
                                                                        }
                                                                },
                                                                actions = {
                                                                        Box {
                                                                                IconButton(
                                                                                        onClick = {
                                                                                                showMenu =
                                                                                                        true
                                                                                        }
                                                                                ) {
                                                                                        Icon(
                                                                                                Icons.Filled
                                                                                                        .MoreVert,
                                                                                                contentDescription =
                                                                                                        "Menu"
                                                                                        )
                                                                                }
                                                                                DropdownMenu(
                                                                                        expanded =
                                                                                                showMenu,
                                                                                        onDismissRequest = {
                                                                                                showMenu =
                                                                                                        false
                                                                                        }
                                                                                ) {
                                                                                        DropdownMenuItem(
                                                                                                text = {
                                                                                                        Text(
                                                                                                                stringResource(
                                                                                                                        R.string
                                                                                                                                .menu_broadcast_online
                                                                                                                )
                                                                                                        )
                                                                                                },
                                                                                                onClick = {
                                                                                                        viewModel
                                                                                                                .broadcastOnline()
                                                                                                        Toast.makeText(
                                                                                                                        context,
                                                                                                                        context.getString(
                                                                                                                                R.string
                                                                                                                                        .toast_broadcast_done
                                                                                                                        ),
                                                                                                                        Toast.LENGTH_SHORT
                                                                                                                )
                                                                                                                .show()
                                                                                                        showMenu =
                                                                                                                false
                                                                                                }
                                                                                        )
                                                                                        DropdownMenuItem(
                                                                                                text = {
                                                                                                        Text(
                                                                                                                stringResource(
                                                                                                                        R.string
                                                                                                                                .menu_sync_all
                                                                                                                )
                                                                                                        )
                                                                                                },
                                                                                                onClick = {
                                                                                                        viewModel
                                                                                                                .syncAllItems()
                                                                                                        Toast.makeText(
                                                                                                                        context,
                                                                                                                        context.getString(
                                                                                                                                R.string
                                                                                                                                        .toast_sync_all_done
                                                                                                                        ),
                                                                                                                        Toast.LENGTH_SHORT
                                                                                                                )
                                                                                                                .show()
                                                                                                        showMenu =
                                                                                                                false
                                                                                                }
                                                                                        )
                                                                                        DropdownMenuItem(
                                                                                                text = {
                                                                                                        Text(
                                                                                                                stringResource(
                                                                                                                        R.string
                                                                                                                                .menu_switch_language,
                                                                                                                        currentLangName
                                                                                                                )
                                                                                                        )
                                                                                                },
                                                                                                onClick = {
                                                                                                        val newLocale =
                                                                                                                if (isCurrentChinese
                                                                                                                )
                                                                                                                        "en"
                                                                                                                else
                                                                                                                        "zh-CN"
                                                                                                        AppCompatDelegate
                                                                                                                .setApplicationLocales(
                                                                                                                        LocaleListCompat
                                                                                                                                .forLanguageTags(
                                                                                                                                        newLocale
                                                                                                                                )
                                                                                                                )
                                                                                                        showMenu =
                                                                                                                false
                                                                                                }
                                                                                        )
                                                                                }
                                                                        }
                                                                },
                                                                colors =
                                                                        TopAppBarDefaults
                                                                                .topAppBarColors(
                                                                                        containerColor =
                                                                                                MaterialTheme
                                                                                                        .colorScheme
                                                                                                        .primaryContainer,
                                                                                        titleContentColor =
                                                                                                MaterialTheme
                                                                                                        .colorScheme
                                                                                                        .primary
                                                                                )
                                                        )
                                                }
                                        },
                                        bottomBar = {
                                                if (!isTv) {
                                                        NavigationBar {
                                                                NavigationBarItem(
                                                                        icon = {
                                                                                Icon(
                                                                                        imageVector =
                                                                                                Icons.Default
                                                                                                        .List,
                                                                                        contentDescription =
                                                                                                null
                                                                                )
                                                                        },
                                                                        label = { Text("数据") },
                                                                        selected = currentTab == 0,
                                                                        onClick = { currentTab = 0 }
                                                                )
                                                                NavigationBarItem(
                                                                        icon = {
                                                                                Icon(
                                                                                        imageVector =
                                                                                                Icons.Default
                                                                                                        .Settings,
                                                                                        contentDescription =
                                                                                                null
                                                                                )
                                                                        },
                                                                        label = { Text("设备") },
                                                                        selected = currentTab == 1,
                                                                        onClick = { currentTab = 1 }
                                                                )
                                                        }
                                                }
                                        }
                                ) { paddingValues ->
                                        Surface(
                                                modifier =
                                                        Modifier.fillMaxSize()
                                                                .padding(paddingValues),
                                                color = MaterialTheme.colorScheme.background
                                        ) {
                                                if (isTv) {
                                                        TvSyncScreen(viewModel = viewModel)
                                                } else {
                                                        if (currentTab == 0) {
                                                                MobileSyncScreen(
                                                                        viewModel = viewModel
                                                                )
                                                        } else {
                                                                DeviceManagerScreen(
                                                                        viewModel =
                                                                                deviceManagerViewModel
                                                                )
                                                        }
                                                }
                                        }
                                }
                        }
                }
        }
}
