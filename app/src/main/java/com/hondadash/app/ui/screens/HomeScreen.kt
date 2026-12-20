package com.hondadash.app.ui.screens

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.LocationOn
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.Phone
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Warning
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hondadash.app.ProjectionState
import com.hondadash.app.RouteMode
import com.hondadash.app.R
import com.hondadash.app.StreamProfile
import com.hondadash.app.ui.components.CardEyebrow
import com.hondadash.app.ui.components.DashboardInfoRow
import com.hondadash.app.ui.components.DashboardPalette
import com.hondadash.app.ui.components.DashboardStatusDot
import com.hondadash.app.ui.components.GlassCard
import com.hondadash.app.ui.components.PrimaryPillButton
import com.hondadash.app.ui.components.SecondaryPillButton
import com.hondadash.app.ui.components.VehicleModelImage
import com.hondadash.app.VehicleSelection
import java.util.Calendar

@Composable
internal fun HomeScreen(
    state: ProjectionState,
    vehicle: VehicleSelection,
    sourceTitle: String,
    sourceDescription: String,
    sourceInstalled: Boolean,
    fullAmapEnabled: Boolean,
    unrestricted: Boolean,
    networkWarning: String?,
    preview: @Composable () -> Unit,
    onStart: () -> Unit,
    onOpenCarLife: () -> Unit,
    onFullscreen: () -> Unit,
    onReconnect: () -> Unit,
    onOpenFullAmap: () -> Unit,
    onOpenBatterySettings: () -> Unit,
    onInstallHelp: () -> Unit,
    onDisconnect: () -> Unit,
    onToggleOutput: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenVehicle: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val calendar = remember { Calendar.getInstance() }
    val greeting = greetingForHour(calendar.get(Calendar.HOUR_OF_DAY))
    val dateLabel = formatDateLabel(calendar)

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp)
            .padding(top = 14.dp, bottom = 112.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        HeaderBlock(dateLabel = dateLabel, greeting = greeting)

        VehicleCard(
            state = state,
            vehicle = vehicle,
            onOpenVehicle = onOpenVehicle,
        )

        QuickLaunchCard(
            state = state,
            sourceTitle = sourceTitle,
            sourceDescription = sourceDescription,
            sourceInstalled = sourceInstalled,
            fullAmapEnabled = fullAmapEnabled,
            unrestricted = unrestricted,
            onStart = onStart,
            onOpenCarLife = onOpenCarLife,
            onOpenFullAmap = onOpenFullAmap,
            onOpenBatterySettings = onOpenBatterySettings,
            onInstallHelp = onInstallHelp,
        )

        if (state.carLifeRunning) {
            VideoPreviewCard(
                state = state,
                preview = preview,
                onFullscreen = onFullscreen,
                onReconnect = onReconnect,
            )
        }

        if (!state.carLifeRunning) {
            Text(
                text = "自动检测当前 Wi-Fi 上的仪表；也可在「WiFi 设置」用 P2P 直连或扫码切换。",
                color = DashboardPalette.secondaryText,
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
                lineHeight = 19.sp,
            )
        }

        if (!networkWarning.isNullOrBlank()) {
            WarningBanner(text = networkWarning)
        }

        DisplaySettingsCard(
            state = state,
            onOpenSettings = onOpenSettings,
        )

        if (state.wifiReady && (state.outputRunning || state.instrumentReady)) {
            OutputControlCard(
                state = state,
                onDisconnect = onDisconnect,
                onToggleOutput = onToggleOutput,
            )
        }
    }
}

@Composable
private fun HeaderBlock(dateLabel: String, greeting: String) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "HondaDash.",
                modifier = Modifier.weight(1f),
                color = DashboardPalette.primaryText,
                fontSize = 25.sp,
                fontWeight = FontWeight.ExtraBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.width(8.dp))
            Box(
                modifier = Modifier
                    .clip(CircleShape)
                    .background(DashboardPalette.pillBackground)
                    .padding(horizontal = 12.dp, vertical = 7.dp),
            ) {
                Text(
                    text = dateLabel,
                    color = DashboardPalette.secondaryText,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                )
            }
        }
        Spacer(Modifier.height(18.dp))
        Text(
            text = "${greeting}，骑士。",
            color = DashboardPalette.greeting,
            fontSize = 33.sp,
            fontWeight = FontWeight.ExtraBold,
            lineHeight = 40.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun VehicleCard(
    state: ProjectionState,
    vehicle: VehicleSelection,
    onOpenVehicle: () -> Unit,
) {
    val statusText: String
    val statusColor: Color
    when {
        state.instrumentReady -> {
            statusText = "投屏中"
            statusColor = DashboardPalette.statusGreen
        }
        state.waitingForDashboard -> {
            statusText = "等待仪表"
            statusColor = DashboardPalette.statusOrange
        }
        state.armed && !state.instrumentReady -> {
            statusText = "自动重连中"
            statusColor = DashboardPalette.statusOrange
        }
        state.outputRunning -> {
            statusText = "连接中"
            statusColor = DashboardPalette.statusOrange
        }
        state.connecting -> {
            statusText = "连接中"
            statusColor = DashboardPalette.statusOrange
        }
        state.carLifeRunning -> {
            statusText = "运行中"
            statusColor = DashboardPalette.statusGreen
        }
        else -> {
            statusText = "已停止"
            statusColor = DashboardPalette.tertiaryText
        }
    }

    val wifiValue = when {
        state.connecting -> "连接中"
        state.routeMode == RouteMode.P2P -> "P2P" + state.p2pTargetName.takeIf { it.isNotBlank() }?.let { " · $it" }.orEmpty()
        state.wifiName.isNotBlank() -> state.wifiName
        state.wifiReady -> "已连接"
        else -> "未连接"
    }
    val instrumentValue = when {
        state.instrumentReady -> "已连接"
        state.dashboardReachable -> "仪表可达"
        state.wifiReady -> "未响应"
        state.connecting -> "检测中"
        else -> "未连接"
    }
    val outputValue = when {
        state.outputRunning && state.instrumentReady -> "投屏中"
        state.outputRunning -> "连接中"
        state.carLifeRunning -> "运行中"
        else -> "未启动"
    }

    GlassCard(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onOpenVehicle)
                .padding(horizontal = 18.dp, vertical = 16.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val meta = listOf(
                    vehicle.brandName,
                    vehicle.colorName.ifBlank { "默认配色" },
                    vehicle.year,
                ).filter { it.isNotBlank() }.joinToString(" · ")
                Text(
                    text = meta,
                    modifier = Modifier.weight(1f),
                    color = DashboardPalette.secondaryText,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.width(8.dp))
                Box(
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(DashboardPalette.pillBackground)
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                ) {
                    Text(
                        text = "${state.fps} FPS",
                        color = DashboardPalette.primaryText,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                    )
                }
            }
            Spacer(Modifier.height(6.dp))
            Text(
                text = vehicle.modelName,
                modifier = Modifier.fillMaxWidth(),
                color = DashboardPalette.primaryText,
                autoSize = TextAutoSize.StepBased(
                    minFontSize = 16.sp,
                    maxFontSize = 30.sp,
                    stepSize = 1.sp,
                ),
                fontWeight = FontWeight.ExtraBold,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(7.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        DashboardStatusDot(color = statusColor)
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = statusText,
                            color = DashboardPalette.primaryText,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                        )
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        VehicleStatusRow(title = "Wi-Fi", value = wifiValue)
                        VehicleStatusRow(title = "仪表", value = instrumentValue)
                        VehicleStatusRow(title = "投屏", value = outputValue)
                    }
                }
                Spacer(Modifier.width(8.dp))
                VehicleModelImage(
                    path = vehicle.imagePath,
                    modifier = Modifier.width(146.dp).height(98.dp),
                )
            }
        }
    }
}

@Composable
private fun VehicleStatusRow(title: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = title,
            modifier = Modifier.width(36.dp),
            color = DashboardPalette.secondaryText,
            fontSize = 11.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
        )
        Text(
            text = value,
            modifier = Modifier.weight(1f),
            color = DashboardPalette.primaryText,
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.End,
        )
    }
}

@Composable
private fun QuickLaunchCard(
    state: ProjectionState,
    sourceTitle: String,
    sourceDescription: String,
    sourceInstalled: Boolean,
    fullAmapEnabled: Boolean,
    unrestricted: Boolean,
    onStart: () -> Unit,
    onOpenCarLife: () -> Unit,
    onOpenFullAmap: () -> Unit,
    onOpenBatterySettings: () -> Unit,
    onInstallHelp: () -> Unit,
) {
    GlassCard(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp, vertical = 18.dp),
        ) {
            Text(
                text = "CarLife",
                color = DashboardPalette.primaryText,
                fontSize = 28.sp,
                fontWeight = FontWeight.ExtraBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(8.dp))
            Text(
                text = when {
                    state.waitingForDashboard -> "自动投屏待命中 · 连接上次仪表后自动开始"
                    state.armed && !state.instrumentReady -> "仪表已断开，正在自动恢复上次投屏…"
                    state.carLifeRunning -> state.source
                    else -> "${sourceDescription.ifBlank { sourceTitle }} · 未启动"
                },
                color = DashboardPalette.secondaryText,
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
                lineHeight = 19.sp,
            )
            if (!sourceInstalled) {
                Spacer(Modifier.height(8.dp))
                Text(
                    text = "未检测到可用的车联 App，请先安装后再启动投屏。",
                    color = DashboardPalette.statusOrange,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    lineHeight = 19.sp,
                )
            }
            Spacer(Modifier.height(16.dp))
            if (state.carLifeRunning || sourceInstalled || state.armed || state.waitingForDashboard) {
                val stopProjection = state.carLifeRunning || state.armed || state.waitingForDashboard
                PrimaryPillButton(
                    text = when {
                        state.waitingForDashboard && !state.armed -> "停止自动投屏"
                        stopProjection -> "停止投屏"
                        else -> "启动投屏"
                    },
                    modifier = Modifier.fillMaxWidth(),
                    icon = if (stopProjection) Icons.Outlined.Close else Icons.Outlined.PlayArrow,
                    onClick = onStart,
                )
                Spacer(Modifier.height(10.dp))
                SecondaryPillButton(
                    text = "打开车联 App",
                    modifier = Modifier.fillMaxWidth(),
                    icon = Icons.Outlined.Settings,
                    onClick = onOpenCarLife,
                )
            } else {
                PrimaryPillButton(
                    text = "了解如何安装可用车联",
                    modifier = Modifier.fillMaxWidth(),
                    icon = Icons.Outlined.Info,
                    onClick = onInstallHelp,
                )
            }
            if (fullAmapEnabled && state.carLifeRunning) {
                Spacer(Modifier.height(12.dp))
                SecondaryPillButton(
                    text = "在车机画面打开高德完整地图",
                    modifier = Modifier.fillMaxWidth(),
                    enabled = state.carLifeFirstFrame,
                    icon = Icons.Outlined.LocationOn,
                    onClick = onOpenFullAmap,
                )
                if (!unrestricted) {
                    Spacer(Modifier.height(6.dp))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .clickable(onClick = onOpenBatterySettings)
                            .padding(horizontal = 6.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Warning,
                            contentDescription = null,
                            tint = DashboardPalette.statusOrange,
                            modifier = Modifier.size(17.dp),
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = "锁屏会断流 · 把省电策略设为「无限制」",
                            modifier = Modifier.weight(1f),
                            color = DashboardPalette.statusOrange,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium,
                            textAlign = TextAlign.Start,
                            lineHeight = 18.sp,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun VideoPreviewCard(
    state: ProjectionState,
    preview: @Composable () -> Unit,
    onFullscreen: () -> Unit,
    onReconnect: () -> Unit,
) {
    GlassCard(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 16.dp),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(
                        state.width.coerceAtLeast(1).toFloat() /
                            state.height.coerceAtLeast(1).toFloat(),
                    )
                    .clip(RoundedCornerShape(20.dp))
                    .background(Color(0xFF0B0D12)),
            ) {
                preview()
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(10.dp)
                        .clip(CircleShape)
                        .background(Color.Black.copy(alpha = 0.45f))
                        .padding(horizontal = 10.dp, vertical = 5.dp),
                ) {
                    Text(
                        text = if (state.outputRunning) "投屏中" else "未投屏",
                        color = Color.White,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                    )
                }
                TextButton(
                    onClick = onFullscreen,
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(4.dp),
                ) {
                    Text(
                        text = "全屏",
                        color = Color.White.copy(alpha = 0.92f),
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }
            if (!state.carLifeFirstFrame) {
                Spacer(Modifier.height(8.dp))
                TextButton(
                    onClick = onReconnect,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Refresh,
                        contentDescription = null,
                        tint = DashboardPalette.accent,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = "重新连接 CarLife（一直没画面时用）",
                        color = DashboardPalette.accent,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }
        }
    }
}

@Composable
private fun WarningBanner(text: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(DashboardPalette.pillBackground)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Icon(
            imageVector = Icons.Outlined.Warning,
            contentDescription = null,
            tint = DashboardPalette.statusOrange,
            modifier = Modifier.size(18.dp),
        )
        Spacer(Modifier.width(8.dp))
        Text(
            text = text,
            modifier = Modifier.weight(1f),
            color = DashboardPalette.statusOrange,
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium,
            lineHeight = 19.sp,
        )
    }
}

@Composable
private fun DisplaySettingsCard(
    state: ProjectionState,
    onOpenSettings: () -> Unit,
) {
    GlassCard(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp, vertical = 18.dp),
        ) {
            CardEyebrow("显示设置")
            Spacer(Modifier.height(10.dp))
            DashboardInfoRow(
                title = "车机画面",
                value = "${state.width}×${state.height} · ${state.fps} FPS",
                icon = Icons.Outlined.Home,
                modifier = Modifier.fillMaxWidth().clickable(onClick = onOpenSettings),
            )
            DashboardInfoRow(
                title = "适配方式",
                value = scaleLabel(state.scale),
                icon = Icons.Outlined.Settings,
                modifier = Modifier.fillMaxWidth().clickable(onClick = onOpenSettings),
            )
            DashboardInfoRow(
                title = "当前输出",
                value = "本田 PXC",
                icon = Icons.Outlined.PlayArrow,
                modifier = Modifier.fillMaxWidth().clickable(onClick = onOpenSettings),
            )
        }
    }
}

@Composable
private fun OutputControlCard(
    state: ProjectionState,
    onDisconnect: () -> Unit,
    onToggleOutput: () -> Unit,
) {
    GlassCard(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp, vertical = 18.dp),
        ) {
            CardEyebrow("投屏控制")
            Spacer(Modifier.height(10.dp))
            val progress = when {
                state.instrumentReady -> "进行中"
                state.outputRunning -> "正在连接"
                else -> null
            }
            if (progress != null) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    DashboardStatusDot(
                        color = if (state.instrumentReady) {
                            DashboardPalette.statusGreen
                        } else {
                            DashboardPalette.statusOrange
                        },
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = progress,
                        color = DashboardPalette.secondaryText,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                    )
                }
                Spacer(Modifier.height(10.dp))
            }
            PrimaryPillButton(
                text = if (state.outputRunning) "停止投屏" else "投屏到仪表",
                modifier = Modifier.fillMaxWidth(),
                enabled = state.carLifeRunning || state.outputRunning,
                icon = if (state.outputRunning) Icons.Outlined.Close else Icons.Outlined.PlayArrow,
                onClick = onToggleOutput,
            )
            Spacer(Modifier.height(10.dp))
            SecondaryPillButton(
                text = "断开仪表",
                modifier = Modifier.fillMaxWidth(),
                icon = Icons.Outlined.Close,
                onClick = onDisconnect,
            )
        }
    }
}

private fun scaleLabel(scale: StreamProfile.Scale): String = when (scale) {
    StreamProfile.Scale.FIT -> "适应"
    StreamProfile.Scale.CROP -> "铺满居中"
    StreamProfile.Scale.CROP_RIGHT -> "铺满偏右"
    StreamProfile.Scale.CROP_LEFT -> "铺满偏左"
    StreamProfile.Scale.STRETCH -> "拉伸"
}

private fun greetingForHour(hour: Int): String = when (hour) {
    in 5 until 11 -> "早上好"
    in 11 until 13 -> "中午好"
    in 13 until 18 -> "下午好"
    else -> "晚上好"
}

private fun formatDateLabel(calendar: Calendar): String {
    val weekdays = arrayOf("周日", "周一", "周二", "周三", "周四", "周五", "周六")
    val month = calendar.get(Calendar.MONTH) + 1
    val day = calendar.get(Calendar.DAY_OF_MONTH)
    val weekday = weekdays[(calendar.get(Calendar.DAY_OF_WEEK) - 1).coerceIn(0, 6)]
    return "${month}月${day}日 · $weekday"
}
