package com.hondadash.app.ui.screens

import android.os.Build
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Phone
import androidx.compose.material.icons.filled.Place
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.hondadash.app.AudioOutput
import com.hondadash.app.CarLifeResolutionMode
import com.hondadash.app.ProjectionState
import com.hondadash.app.StreamProfile
import com.hondadash.app.isDashboardIpv4
import com.hondadash.app.ui.components.DashboardPalette
import com.hondadash.app.ui.components.SettingsGroup
import com.hondadash.app.ui.components.SettingsRow

data class SourceChoice(val id: String?, val title: String)

@Composable
internal fun SettingsScreen(
    state: ProjectionState,
    idle: Boolean,
    sourceLabel: String,
    sourceChoices: List<SourceChoice>,
    onSelectSource: (String?) -> Unit,
    onSaveDashIp: (String) -> Unit,
    onSelectScale: (StreamProfile.Scale) -> Unit,
    vehicleLabel: String,
    onOpenVehicle: () -> Unit,
    fullAmapEnabled: Boolean,
    onToggleFullAmap: (Boolean) -> Unit,
    onSelectResolution: (CarLifeResolutionMode) -> Unit,
    onOpenBatterySettings: () -> Unit,
    onSelectAudio: (AudioOutput) -> Unit,
    onCheckUpdate: () -> Unit,
    checkingUpdate: Boolean,
    ports: String,
    probing: Boolean,
    onDiagnose: () -> Unit,
    onProbeSize: () -> Unit,
    onEditDisplayArea: () -> Unit,
    onClearLearned: () -> Unit,
    onOpenLogs: () -> Unit,
    onOpenAbout: () -> Unit,
    onGuide: () -> Unit,
    serviceReady: Boolean,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp)
            .padding(top = 14.dp, bottom = 112.dp),
    ) {
        Text(
            text = "设置",
            style = MaterialTheme.typography.headlineMedium,
            fontWeight = FontWeight.Bold,
            color = DashboardPalette.primaryText,
        )
        Spacer(Modifier.height(4.dp))
        Text(
            text = "连接、画面与高级选项",
            style = MaterialTheme.typography.bodyMedium,
            color = DashboardPalette.secondaryText,
        )
        Spacer(Modifier.height(18.dp))

        SettingsGroup(title = "连接与输出") {
            var sourceMenu by remember { mutableStateOf(false) }
            Box {
                SettingsRow(
                    title = "车联来源",
                    detail = sourceLabel,
                    icon = Icons.Filled.Phone,
                    iconBackground = DashboardPalette.accent,
                    enabled = idle,
                    modifier = Modifier.fillMaxWidth(),
                    onClick = { sourceMenu = true },
                )
                DropdownMenu(
                    expanded = sourceMenu,
                    onDismissRequest = { sourceMenu = false },
                ) {
                    DropdownMenuItem(
                        text = { Text("自动（按手机品牌）") },
                        onClick = {
                            sourceMenu = false
                            onSelectSource(null)
                        },
                    )
                    sourceChoices.forEach { choice ->
                        DropdownMenuItem(
                            text = { Text(choice.title) },
                            onClick = {
                                sourceMenu = false
                                onSelectSource(choice.id)
                            },
                        )
                    }
                }
            }

            var ipEdit by remember { mutableStateOf<String?>(null) }
            SettingsRow(
                title = "仪表 IP",
                detail = state.dashIp.ifBlank { "自动（网关）" },
                icon = Icons.Filled.LocationOn,
                iconBackground = DashboardPalette.accentStrong,
                enabled = idle,
                onClick = {
                    ipEdit = if (state.dashIp.isBlank()) "" else state.dashIp
                },
            )
            ipEdit?.let { text ->
                val valid = text.isBlank() || isDashboardIpv4(text.trim())
                AlertDialog(
                    onDismissRequest = { ipEdit = null },
                    title = { Text("仪表 IP") },
                    text = {
                        Column {
                            OutlinedTextField(
                                value = text,
                                onValueChange = { ipEdit = it },
                                singleLine = true,
                                isError = !valid,
                                label = { Text("例如 192.168.6.1，留空为自动") },
                                modifier = Modifier.fillMaxWidth(),
                            )
                            Spacer(Modifier.height(10.dp))
                            Text(
                                text = "留空自动用网关；探测不到仪表时再手填。",
                                style = MaterialTheme.typography.bodySmall,
                                color = DashboardPalette.secondaryText,
                            )
                        }
                    },
                    confirmButton = {
                        TextButton(
                            enabled = valid,
                            onClick = {
                                onSaveDashIp(text.trim())
                                ipEdit = null
                            },
                        ) { Text("保存") }
                    },
                    dismissButton = {
                        TextButton(onClick = { ipEdit = null }) { Text("取消") }
                    },
                )
            }

            var scaleMenu by remember { mutableStateOf(false) }
            Box {
                SettingsRow(
                    title = "适配方式",
                    detail = when (state.scale) {
                        StreamProfile.Scale.CROP -> "铺满居中"
                        StreamProfile.Scale.CROP_RIGHT -> "铺满偏右"
                        StreamProfile.Scale.CROP_LEFT -> "铺满偏左"
                        else -> "适应（留黑边）"
                    },
                    icon = Icons.Filled.Settings,
                    iconBackground = DashboardPalette.greeting,
                    enabled = !state.outputRunning,
                    modifier = Modifier.fillMaxWidth(),
                    onClick = { scaleMenu = true },
                )
                DropdownMenu(
                    expanded = scaleMenu,
                    onDismissRequest = { scaleMenu = false },
                ) {
                    listOf(
                        StreamProfile.Scale.FIT to "适应（留黑边）",
                        StreamProfile.Scale.CROP to "铺满（居中裁）",
                        StreamProfile.Scale.CROP_RIGHT to "铺满（偏右，留地图）",
                        StreamProfile.Scale.CROP_LEFT to "铺满（偏左，留媒体卡）",
                    ).forEach { (scale, title) ->
                        DropdownMenuItem(
                            text = { Text(title) },
                            onClick = {
                                scaleMenu = false
                                onSelectScale(scale)
                            },
                        )
                    }
                }
            }

        }

        Spacer(Modifier.height(16.dp))

        SettingsGroup(title = "CarLife 与画面") {
            SettingsRow(
                title = "首页车型",
                detail = vehicleLabel,
                icon = Icons.Filled.Place,
                iconBackground = DashboardPalette.greeting,
                onClick = onOpenVehicle,
            )
            if (Build.VERSION.SDK_INT >= 29) {
                SettingsRow(
                    title = "高德完整地图",
                    detail = if (fullAmapEnabled) "已开启 · 启动后在车机画面打开手机版高德" else "关闭",
                    icon = Icons.Filled.Place,
                    iconBackground = DashboardPalette.greeting,
                    trailing = {
                        Switch(
                            checked = fullAmapEnabled,
                            onCheckedChange = onToggleFullAmap,
                        )
                    },
                )
                if (fullAmapEnabled) {
                    var resolutionMenu by remember { mutableStateOf(false) }
                    Box {
                        SettingsRow(
                            title = "画布分辨率",
                            detail = "${state.resolutionMode.title} · ${state.resolutionMode.note}",
                            icon = Icons.Filled.Edit,
                            iconBackground = DashboardPalette.accentStrong,
                            enabled = idle,
                            modifier = Modifier.fillMaxWidth(),
                            onClick = { resolutionMenu = true },
                        )
                        DropdownMenu(
                            expanded = resolutionMenu,
                            onDismissRequest = { resolutionMenu = false },
                        ) {
                            CarLifeResolutionMode.entries.forEach { mode ->
                                DropdownMenuItem(
                                    text = { Text("${mode.title} · ${mode.note}") },
                                    onClick = {
                                        resolutionMenu = false
                                        onSelectResolution(mode)
                                    },
                                )
                            }
                        }
                    }
                }
            }

            var audioMenu by remember { mutableStateOf(false) }
            Box {
                SettingsRow(
                    title = "声音输出",
                    detail = state.audioOutput.title + " · " + state.audioOutput.detail,
                    icon = Icons.Filled.Notifications,
                    iconBackground = DashboardPalette.statusGreen,
                    modifier = Modifier.fillMaxWidth(),
                    onClick = { audioMenu = true },
                )
                DropdownMenu(
                    expanded = audioMenu,
                    onDismissRequest = { audioMenu = false },
                ) {
                    AudioOutput.entries.forEach { mode ->
                        DropdownMenuItem(
                            text = { Text("${mode.title} · ${mode.detail}") },
                            onClick = {
                                audioMenu = false
                                onSelectAudio(mode)
                            },
                        )
                    }
                }
            }

            SettingsRow(
                title = "省电策略",
                detail = "防止后台被系统杀掉（设为无限制）",
                icon = Icons.Filled.Lock,
                iconBackground = DashboardPalette.statusOrange,
                onClick = onOpenBatterySettings,
            )
        }

        Spacer(Modifier.height(16.dp))

        SettingsGroup(title = "后台与高级") {
            SettingsRow(
                title = "车联诊断",
                detail = if (probing) "探测中…" else ports,
                icon = Icons.Filled.Build,
                iconBackground = DashboardPalette.accent,
                enabled = !probing && !state.carLifeRunning,
                onClick = onDiagnose,
            )
            SettingsRow(
                title = "探测车机尺寸",
                detail = state.dashProbeResult.ifBlank { "不知道 CarLife 填多少时点一次" },
                icon = Icons.Filled.Search,
                iconBackground = DashboardPalette.accentStrong,
                enabled = serviceReady && !state.carLifeRunning,
                onClick = onProbeSize,
            )
            SettingsRow(
                title = "显示区域",
                detail = if (state.outputArea.isEmpty()) "默认（无留白）" else state.outputArea.encode(),
                icon = Icons.Filled.Settings,
                iconBackground = DashboardPalette.greeting,
                enabled = serviceReady && !state.outputRunning,
                onClick = onEditDisplayArea,
            )
            SettingsRow(
                title = "清除学习尺寸",
                detail = "当前：${state.learned.ifBlank { "暂无" }}；清除后下次按默认尺寸申请",
                icon = Icons.Filled.Delete,
                iconBackground = DashboardPalette.statusOrange,
                enabled = serviceReady && state.learned.isNotBlank() && idle,
                destructive = true,
                onClick = onClearLearned,
            )
            SettingsRow(
                title = "诊断日志",
                detail = "查看连接、音频与投屏日志",
                icon = Icons.AutoMirrored.Filled.List,
                iconBackground = DashboardPalette.accent,
                onClick = onOpenLogs,
            )
            SettingsRow(
                title = if (checkingUpdate) "正在检查…" else "检查更新",
                icon = Icons.Filled.Refresh,
                iconBackground = DashboardPalette.statusGreen,
                enabled = !checkingUpdate,
                onClick = onCheckUpdate,
            )
        }

        Spacer(Modifier.height(16.dp))

        SettingsGroup(title = "帮助与关于") {
            SettingsRow(
                title = "使用说明",
                detail = "查看连接步骤与常见问题",
                icon = Icons.Filled.CheckCircle,
                iconBackground = DashboardPalette.greeting,
                onClick = onGuide,
            )
            SettingsRow(
                title = "关于",
                detail = "版本、开源许可与支持作者",
                icon = Icons.Filled.Info,
                iconBackground = DashboardPalette.accentStrong,
                onClick = onOpenAbout,
            )
        }
    }
}
