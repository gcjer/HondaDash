package com.hondadash.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Warning
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hondadash.app.ProjectionState
import com.hondadash.app.ui.components.CardEyebrow
import com.hondadash.app.ui.components.DashboardPalette
import com.hondadash.app.ui.components.DashboardStatusDot
import com.hondadash.app.ui.components.GlassCard
import com.hondadash.app.ui.components.PrimaryPillButton
import com.hondadash.app.ui.components.SecondaryPillButton

@Composable
internal fun WifiScreen(
    state: ProjectionState,
    networkWarning: String?,
    onScan: () -> Unit,
    onOpenSystemWifi: () -> Unit,
    onConnectCurrentWifi: () -> Unit,
    onDisconnect: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp)
            .padding(top = 14.dp, bottom = 112.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Text(
                text = "WiFi 设置",
                color = DashboardPalette.primaryText,
                fontSize = 30.sp,
                fontWeight = FontWeight.ExtraBold,
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = "加入仪表热点，保持连接稳定",
                color = DashboardPalette.secondaryText,
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
                lineHeight = 20.sp,
            )
        }

        CurrentNetworkCard(
            state = state,
            networkWarning = networkWarning,
            onScan = onScan,
            onOpenSystemWifi = onOpenSystemWifi,
            onConnectCurrentWifi = onConnectCurrentWifi,
            onDisconnect = onDisconnect,
        )

        ConnectionStepsCard()
    }
}

@Composable
private fun CurrentNetworkCard(
    state: ProjectionState,
    networkWarning: String?,
    onScan: () -> Unit,
    onOpenSystemWifi: () -> Unit,
    onConnectCurrentWifi: () -> Unit,
    onDisconnect: () -> Unit,
) {
    val dotColor = when {
        state.instrumentReady || state.dashboardReachable -> DashboardPalette.statusGreen
        state.wifiReady || state.connecting -> DashboardPalette.statusOrange
        else -> DashboardPalette.tertiaryText
    }
    val networkSummary = when {
        state.connecting -> "正在连接 Wi-Fi…"
        state.instrumentReady -> "Wi-Fi 已连接 · 仪表投屏中"
        state.dashboardReachable -> "Wi-Fi 已连接 · 仪表可达"
        state.wifiReady -> "Wi-Fi 已连接 · 仪表未响应"
        else -> "尚未连接仪表热点"
    }

    GlassCard(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp, vertical = 18.dp),
        ) {
            CardEyebrow("当前网络")
            Spacer(Modifier.height(12.dp))
            Text(
                text = state.wifiName.ifBlank { "未连接 Wi-Fi" },
                color = DashboardPalette.primaryText,
                fontSize = 24.sp,
                fontWeight = FontWeight.ExtraBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(10.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                DashboardStatusDot(color = dotColor)
                Spacer(Modifier.width(6.dp))
                Text(
                    text = networkSummary,
                    modifier = Modifier.weight(1f),
                    color = DashboardPalette.primaryText,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (!networkWarning.isNullOrBlank()) {
                Spacer(Modifier.height(12.dp))
                WifiWarningBanner(text = networkWarning)
            }
            Spacer(Modifier.height(16.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                PrimaryPillButton(
                    text = "扫码连 Wi-Fi",
                    modifier = Modifier.weight(1.25f),
                    onClick = onScan,
                )
                SecondaryPillButton(
                    text = "系统 Wi-Fi",
                    modifier = Modifier.weight(1f),
                    onClick = onOpenSystemWifi,
                )
            }
            Spacer(Modifier.height(4.dp))
            TextButton(
                onClick = if (state.wifiReady) onDisconnect else onConnectCurrentWifi,
                modifier = Modifier.align(Alignment.CenterHorizontally),
            ) {
                Text(
                    text = if (state.wifiReady) "断开仪表" else "当前 Wi-Fi 是仪表热点？连接仪表",
                    color = DashboardPalette.accent,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }
    }
}

@Composable
private fun ConnectionStepsCard() {
    val steps = listOf(
        "仪表打开「手机互联 / 投屏」页面",
        "手机加入仪表 Wi-Fi（可扫码读取热点）",
        "打开车联 App 进入无线连接，再回 HondaDash 启动投屏",
    )

    GlassCard(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp, vertical = 18.dp),
        ) {
            CardEyebrow("连接步骤")
            Spacer(Modifier.height(12.dp))
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                steps.forEachIndexed { index, step ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.Top,
                    ) {
                        Box(
                            modifier = Modifier
                                .size(24.dp)
                                .clip(CircleShape)
                                .background(DashboardPalette.pillBackground),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = "${index + 1}",
                                color = DashboardPalette.accent,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                            )
                        }
                        Spacer(Modifier.width(10.dp))
                        Text(
                            text = step,
                            modifier = Modifier.weight(1f),
                            color = DashboardPalette.primaryText,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Medium,
                            lineHeight = 20.sp,
                        )
                    }
                }
            }
            Spacer(Modifier.height(14.dp))
            Text(
                text = "扫码只读取 Wi-Fi 信息，不保证自动连上；自动连接失败时复制密码到系统 Wi-Fi 手动连接。",
                color = DashboardPalette.secondaryText,
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
                lineHeight = 19.sp,
            )

        }
    }
}

@Composable
private fun WifiWarningBanner(text: String) {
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
