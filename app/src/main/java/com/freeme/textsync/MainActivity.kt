package com.freeme.textsync

import android.app.UiModeManager
import android.content.pm.ActivityInfo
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
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.os.LocaleListCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.compose.ui.platform.LocalLifecycleOwner
import com.freeme.textsync.ui.DeviceManagerScreen
import com.freeme.textsync.ui.DeviceManagerViewModel
import com.freeme.textsync.ui.MobileSyncScreen
import com.freeme.textsync.ui.SyncViewModel
import com.freeme.textsync.ui.TvDeviceManagerScreen
import com.freeme.textsync.ui.TvSyncScreen
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.Button as TvButton
import androidx.tv.material3.Text as TvText
import androidx.tv.material3.Surface as TvSurface
import androidx.compose.ui.tooling.preview.Preview
import dagger.hilt.android.AndroidEntryPoint
import com.freeme.textsync.utils.DeviceUtils

@AndroidEntryPoint
class MainActivity : AppCompatActivity() {

    private val viewModel: SyncViewModel by viewModels()
    private val deviceManagerViewModel: DeviceManagerViewModel by viewModels()

    @OptIn(ExperimentalMaterial3Api::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val uiModeManager = getSystemService(UI_MODE_SERVICE) as UiModeManager
        val initialIsTv = uiModeManager.currentModeType == Configuration.UI_MODE_TYPE_TELEVISION
        setContent {
            var isTvMode by rememberSaveable { mutableStateOf(initialIsTv) }

            // 处理横竖屏切换（仅在非原生TV设备上处理）
            LaunchedEffect(isTvMode) {
                if (!initialIsTv) {
                    requestedOrientation = if (isTvMode) {
                        ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
                    } else {
                        ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
                    }
                }
            }

            MaterialTheme {
                MainContent(
                    isTv = isTvMode,
                    viewModel = viewModel,
                    deviceManagerViewModel = deviceManagerViewModel,
                    onToggleMode = { isTvMode = !isTvMode }
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, androidx.tv.material3.ExperimentalTvMaterial3Api::class)
@Composable
fun MainContent(isTv: Boolean, viewModel: SyncViewModel, deviceManagerViewModel: DeviceManagerViewModel, onToggleMode: () -> Unit = {}) {
    val isNetworkAvailable by viewModel.isNetworkAvailable.collectAsState()
    val localIp by viewModel.localIp.collectAsState()
    val boundPort by viewModel.boundPort.collectAsState()
    val context = LocalContext.current

    val currentLocale = AppCompatDelegate.getApplicationLocales().get(0)
    val isCurrentChinese = currentLocale?.language == "zh"
    val currentLangName = if (isCurrentChinese) stringResource(R.string.lang_chinese) else stringResource(R.string.lang_english)

    val lifecycleOwner = LocalLifecycleOwner.current

    // 监听服务注册成功事件以异步弹出完成提示
    LaunchedEffect(viewModel.serviceRegisteredEvent, lifecycleOwner) {
        lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            viewModel.serviceRegisteredEvent.collect {
                deviceManagerViewModel.finishRefreshing()
                Toast.makeText(context, R.string.toast_broadcast_done, Toast.LENGTH_SHORT).show()
            }
        }
    }

    // 监听同步完成事件以异步弹出提示
    LaunchedEffect(viewModel.syncCompletedEvent, lifecycleOwner) {
        lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            viewModel.syncCompletedEvent.collect {
                viewModel.finishRefreshing()
                Toast.makeText(context, R.string.toast_sync_all_done, Toast.LENGTH_SHORT).show()
            }
        }
    }

    MainContentUI(
        isTv = isTv,
        isNetworkAvailable = isNetworkAvailable,
        localIp = localIp,
        boundPort = boundPort,
        currentLangName = currentLangName,
        onBroadcastOnline = {
            viewModel.broadcastOnline()
            // Toast 提示移至服务启动成功后的异步回调中
        },
        onSyncAll = {
            viewModel.syncAllItems()
            // Toast 提示移至同步完成后的异步回调中
        },
        onSwitchLanguage = {
            val newLocale = if (isCurrentChinese) "en" else "zh-CN"
            AppCompatDelegate.setApplicationLocales(LocaleListCompat.forLanguageTags(newLocale))
        },
        onToggleMode = onToggleMode,
        dataContent = {
            if (isTv) TvSyncScreen(viewModel = viewModel)
            else MobileSyncScreen(viewModel = viewModel, onSyncAll = {
                viewModel.syncAllItems()
            })
        },
        deviceContent = {
            if (isTv) TvDeviceManagerScreen(viewModel = deviceManagerViewModel)
            else DeviceManagerScreen(
                viewModel = deviceManagerViewModel,
                onBroadcastOnline = { viewModel.broadcastOnline() }
            )
        }
    )
}

@OptIn(ExperimentalMaterial3Api::class, androidx.tv.material3.ExperimentalTvMaterial3Api::class)
@Composable
fun MainContentUI(
    isTv: Boolean,
    isNetworkAvailable: Boolean,
    localIp: String?,
    boundPort: Int?,
    currentLangName: String,
    onBroadcastOnline: () -> Unit,
    onSyncAll: () -> Unit,
    onSwitchLanguage: () -> Unit,
    onToggleMode: () -> Unit = {},
    dataContent: @Composable () -> Unit,
    deviceContent: @Composable () -> Unit
) {
    var currentTab by rememberSaveable { mutableStateOf(0) }

    if (isTv) {
        // TV 布局：使用自定义横向 Row 布局（左侧导航 + 右侧内容）以兼容触摸与焦点
        Row(modifier = Modifier.fillMaxSize()) {
            // 左侧边栏
            Column(
                Modifier
                    .fillMaxHeight()
                    .width(260.dp)
                    .background(
                        androidx.tv.material3.MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.95f)
                    )
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                TvDrawerHeader(
                    isNetworkAvailable = isNetworkAvailable,
                    localIp = localIp,
                    boundPort = boundPort
                )

                androidx.compose.material3.HorizontalDivider(
                    modifier = Modifier.padding(vertical = 8.dp),
                    color = androidx.tv.material3.MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.2f)
                )

                NavigationDrawerItem(
                    label = { Text(stringResource(R.string.nav_data_sync)) },
                    icon = { Icon(Icons.AutoMirrored.Filled.List, contentDescription = null, modifier = Modifier.size(20.dp)) },
                    selected = currentTab == 0,
                    onClick = { currentTab = 0 },
                    modifier = Modifier.fillMaxWidth()
                )
                NavigationDrawerItem(
                    label = { Text(stringResource(R.string.nav_device_manager)) },
                    icon = { Icon(Icons.Default.Settings, contentDescription = null, modifier = Modifier.size(20.dp)) },
                    selected = currentTab == 1,
                    onClick = { currentTab = 1 },
                    modifier = Modifier.fillMaxWidth()
                )

                if (BuildConfig.DEBUG) {
                    Spacer(Modifier.weight(1f))
                    NavigationDrawerItem(
                        label = { Text(stringResource(R.string.nav_switch_to_mobile)) },
                        icon = { Icon(Icons.Default.Build, contentDescription = null, modifier = Modifier.size(20.dp)) },
                        selected = false,
                        onClick = onToggleMode,
                        modifier = Modifier.fillMaxWidth(),
                        colors = NavigationDrawerItemDefaults.colors(
                            unselectedContainerColor = MaterialTheme.colorScheme.errorContainer,
                            unselectedTextColor = MaterialTheme.colorScheme.onErrorContainer,
                            unselectedIconColor = MaterialTheme.colorScheme.onErrorContainer
                        )
                    )
                }
            }

            // 右侧内容区
            Surface(
                modifier = Modifier.fillMaxSize().weight(1f),
                color = androidx.tv.material3.MaterialTheme.colorScheme.background
            ) {
                if (currentTab == 0) dataContent()
                else deviceContent()
            }
        }
    } else {
        // 手机/平板布局：沿用底栏 Scaffold
        Scaffold(
            topBar = {
                MainTopAppBar(
                    isNetworkAvailable = isNetworkAvailable,
                    localIp = localIp,
                    boundPort = boundPort,
                    currentLangName = currentLangName,
                    onBroadcastOnline = onBroadcastOnline,
                    onSyncAll = onSyncAll,
                    onSwitchLanguage = onSwitchLanguage,
                    onToggleMode = onToggleMode
                )
            },
            bottomBar = {
                NavigationBar {
                    NavigationBarItem(
                        icon = { Icon(Icons.AutoMirrored.Filled.List, contentDescription = null) },
                        label = { Text(stringResource(R.string.nav_data)) },
                        selected = currentTab == 0,
                        onClick = { currentTab = 0 }
                    )
                    NavigationBarItem(
                        icon = { Icon(Icons.Default.Settings, contentDescription = null) },
                        label = { Text(stringResource(R.string.nav_devices)) },
                        selected = currentTab == 1,
                        onClick = { currentTab = 1 }
                    )
                }
            }
        ) { paddingValues ->
            Surface(
                modifier = Modifier.fillMaxSize().padding(paddingValues),
                color = MaterialTheme.colorScheme.background
            ) {
                if (currentTab == 0) dataContent()
                else deviceContent()
            }
        }
    }
}

@OptIn(androidx.tv.material3.ExperimentalTvMaterial3Api::class)
@Composable
fun TvDrawerHeader(
    isNetworkAvailable: Boolean,
    localIp: String?,
    boundPort: Int?
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    Column(
        verticalArrangement = Arrangement.spacedBy(4.dp),
        modifier = Modifier.padding(bottom = 8.dp)
    ) {
        Row(verticalAlignment = Alignment.Bottom) {
            TvText(
                text = stringResource(R.string.app_name),
                style = androidx.tv.material3.MaterialTheme.typography.titleLarge
            )
            Spacer(modifier = Modifier.width(8.dp))
            TvText(
                text = "v${BuildConfig.VERSION_NAME}",
                style = androidx.tv.material3.MaterialTheme.typography.labelSmall,
                color = androidx.tv.material3.MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f)
            )
        }
        TvText(
            text = "📺 ${DeviceUtils.getDeviceName(context)}",
            style = androidx.tv.material3.MaterialTheme.typography.labelMedium,
            color = androidx.tv.material3.MaterialTheme.colorScheme.onSurfaceVariant
        )
        val wifiStatus = if (isNetworkAvailable) stringResource(R.string.wifi_connected) else stringResource(R.string.wifi_disconnected)
        val statusColor = if (isNetworkAvailable) androidx.tv.material3.MaterialTheme.colorScheme.primary else androidx.tv.material3.MaterialTheme.colorScheme.error
        val combinedStatus = if (isNetworkAvailable && boundPort != null) {
            val ipPort = if (localIp != null) " ($localIp:$boundPort)" else " ($boundPort)"
            "$wifiStatus$ipPort"
        } else {
            wifiStatus
        }
        TvText(
            text = combinedStatus,
            style = androidx.tv.material3.MaterialTheme.typography.labelSmall,
            color = statusColor
        )
    }
}

@Composable
fun TopAppBarTitleContent(
    isNetworkAvailable: Boolean,
    localIp: String?,
    boundPort: Int?
) {
    Column(
        modifier = Modifier.wrapContentHeight(),
        verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterVertically),
    ) {
        // 第一行：应用标题与版本号 (底部对齐)
        Row(verticalAlignment = Alignment.Bottom) {
            Text(
                text = stringResource(R.string.app_name),
                style = MaterialTheme.typography.titleLarge
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = "v${BuildConfig.VERSION_NAME}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                modifier = Modifier.padding(bottom = 2.dp) // 微调使其视觉上更对齐
            )
        }
        // 第二行：设备型号 + 设备 ID
        val context = LocalContext.current
        val fullId = DeviceUtils.getDeviceId(context)
        Text(
            text = "📱 ${DeviceUtils.getDeviceName(context)} ($fullId)",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1
        )
        // 第三行：网络状态与 IP:Port
        val wifiStatus = if (isNetworkAvailable) stringResource(R.string.wifi_connected) else stringResource(R.string.wifi_disconnected)
        val statusColor = if (isNetworkAvailable) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error
        val combinedStatus = if (isNetworkAvailable && boundPort != null) {
            val ipPort = if (localIp != null) " ($localIp:$boundPort)" else " ($boundPort)"
            "$wifiStatus$ipPort"
        } else {
            wifiStatus
        }
        Text(
            text = combinedStatus,
            style = MaterialTheme.typography.labelSmall,
            color = statusColor
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class) // 兼容保留，以免其它地方报错
@Composable
fun MainTopAppBar(
    isNetworkAvailable: Boolean,
    localIp: String?,
    boundPort: Int?,
    currentLangName: String,
    onBroadcastOnline: () -> Unit,
    onSyncAll: () -> Unit,
    onSwitchLanguage: () -> Unit,
    onToggleMode: () -> Unit = {}
) {
    var showMenu by rememberSaveable { mutableStateOf(false) }

    Surface(
        color = MaterialTheme.colorScheme.primaryContainer,
        contentColor = MaterialTheme.colorScheme.primary
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .windowInsetsPadding(WindowInsets.statusBars)
                .padding(start = 16.dp, end = 4.dp, top = 12.dp, bottom = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(modifier = Modifier.weight(1f)) {
                TopAppBarTitleContent(
                    isNetworkAvailable = isNetworkAvailable,
                    localIp = localIp,
                    boundPort = boundPort
                )
            }
            Box {
                IconButton(onClick = { showMenu = true }) {
                    Icon(Icons.Filled.MoreVert, contentDescription = "Menu")
                }
                DropdownMenu(expanded = showMenu, onDismissRequest = { showMenu = false }) {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.menu_broadcast_online)) },
                        onClick = {
                            showMenu = false
                            onBroadcastOnline()
                        }
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.menu_sync_all)) },
                        onClick = {
                            onSyncAll()
                            showMenu = false
                        }
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.menu_switch_language, currentLangName)) },
                        onClick = {
                            onSwitchLanguage()
                            showMenu = false
                        }
                    )
                    if (BuildConfig.DEBUG) {
                        androidx.compose.material3.HorizontalDivider()
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.menu_debug_tv_mode)) },
                            onClick = {
                                onToggleMode()
                                showMenu = false
                            }
                        )
                    }
                }
            }
        }
    }
}

@Preview(showBackground = true, name = "MainActivity Mobile Preview")
@Composable
fun MainActivityMobilePreview() {
    MaterialTheme {
        MainContentUI(
            isTv = false,
            isNetworkAvailable = true,
            localIp = "192.168.1.100",
            boundPort = 8080,
            currentLangName = "简体中文",
            onBroadcastOnline = {},
            onSyncAll = {},
            onSwitchLanguage = {},
            dataContent = {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text("手机端数据同步页面预览")
                }
            },
            deviceContent = {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text("手机端设备管理页面预览")
                }
            }
        )
    }
}

@Preview(
    showBackground = true,
    device = "id:tv_1080p",
    name = "MainActivity TV Preview"
)
@Composable
fun MainActivityTvPreview() {
    MaterialTheme {
        MainContentUI(
            isTv = true,
            isNetworkAvailable = true,
            localIp = "192.168.1.105",
            boundPort = 8080,
            currentLangName = "简体中文",
            onBroadcastOnline = {},
            onSyncAll = {},
            onSwitchLanguage = {},
            dataContent = {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text("TV端数据同步页面预览", color = MaterialTheme.colorScheme.onBackground)
                }
            },
            deviceContent = {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text("TV端设备管理页面预览", color = MaterialTheme.colorScheme.onBackground)
                }
            }
        )
    }
}
