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
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hondadash.app.P2pController
import com.hondadash.app.ProjectionState
import com.hondadash.app.RouteMode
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
    onScanP2p: () -> Unit,
    onConnectP2p: (P2pController.Peer) -> Unit,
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
                text = "加入仪表热点，或使用 P2P 直连",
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

        P2pCard(
            state = state,
            onScanP2p = onScanP2p,
            onConnectP2p = onConnectP2p,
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
    val isP2p = state.routeMode == RouteMode.P2P
    val dotColor = when {
        state.instrumentReady || state.dashboardReachable -> DashboardPalette.statusGreen
        state.wifiReady || state.connecting -> DashboardPalette.statusOrange
        else -> DashboardPalette.tertiaryText
    }
    val networkSummary = when {
        state.connecting -> "正在连接…"
        state.instrumentReady -> if (isP2p) "P2P 已连接 · 仪表投屏中" else "Wi-Fi 已连接 · 仪表投屏中"
        state.dashboardReachable -> if (isP2p) "P2P 已连接 · 仪表可达" else "Wi-Fi 已连接 · 仪表可达"
        state.wifiReady -> if (isP2p) "P2P 已连接 · 仪表未响应" else "Wi-Fi 已连接 · 仪表未响应"
        else -> "尚未连接仪表热点或 P2P"
    }

    GlassCard(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp, vertical = 18.dp),
        ) {
            CardEyebrow(if (isP2p) "当前连接 · P2P" else "当前网络")
            Spacer(Modifier.height(12.dp))
            Text(
                text = if (isP2p) state.p2pTargetName.ifBlank { "P2P 仪表" }
                    else state.wifiName.ifBlank { "未连接 Wi-Fi" },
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
private fun P2pCard(
    state: ProjectionState,
    onScanP2p: () -> Unit,
    onConnectP2p: (P2pController.Peer) -> Unit,
) {
    var showAll by remember { mutableStateOf(false) }
    val allPeers = state.p2pPeers.filter { it.name().isNotBlank() && it.address().isNotBlank() }
    val visiblePeers = (if (showAll) allPeers else allPeers.filter { P2pController.looksLikeDashboard(it.name()) })
        .sortedBy { it.name().lowercase() }

    GlassCard(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp, vertical = 18.dp),
        ) {
            CardEyebrow("P2P 直连")
            Spacer(Modifier.height(8.dp))
            Text(
                text = "Wi-Fi Direct 仪表",
                color = DashboardPalette.primaryText,
                fontSize = 20.sp,
                fontWeight = FontWeight.ExtraBold,
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = "仪表开启 P2P 投屏模式时，无需加入仪表热点，直接扫描并连接。",
                color = DashboardPalette.secondaryText,
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
                lineHeight = 19.sp,
            )
            Spacer(Modifier.height(14.dp))
            PrimaryPillButton(
                text = if (state.p2pScanning) "正在扫描 P2P 设备…" else "扫描 P2P 仪表",
                modifier = Modifier.fillMaxWidth(),
                enabled = !state.p2pScanning && !state.connecting,
                onClick = onScanP2p,
            )
            Spacer(Modifier.height(10.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        text = "显示全部 P2P 设备",
                        color = DashboardPalette.primaryText,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = "默认只显示看起来像本田仪表的设备",
                        color = DashboardPalette.secondaryText,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                    )
                }
                Switch(
                    checked = showAll,
                    onCheckedChange = { showAll = it },
                )
            }
            if (visiblePeers.isNotEmpty()) {
                Spacer(Modifier.height(8.dp))
                visiblePeers.forEachIndexed { index, peer ->
                    if (index > 0) Spacer(Modifier.height(6.dp))
                    val connected = state.routeMode == RouteMode.P2P &&
                        state.p2pTargetName == peer.name()
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .background(DashboardPalette.pillBackground)
                            .clickable(enabled = !state.connecting) { onConnectP2p(peer) }
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                text = peer.name(),
                                color = DashboardPalette.primaryText,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = peer.address() + peer.statusLabel().let { if (it.isBlank()) "" else " · $it" },
                                color = DashboardPalette.secondaryText,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium,
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = if (connected) "已连接" else "连接",
                            color = DashboardPalette.accent,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                }
            } else if (!state.p2pScanning) {
                Spacer(Modifier.height(10.dp))
                Text(
                    text = when {
                        state.p2pPeers.isEmpty() -> "点上方按钮扫描；找不到仪表时打开「显示全部 P2P 设备」。"
                        allPeers.isEmpty() -> "扫描结果缺少设备名称或地址，请重试。"
                        else -> "没有匹配到本田仪表，打开「显示全部 P2P 设备」查看全部结果。"
                    },
                    color = DashboardPalette.secondaryText,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    lineHeight = 18.sp,
                )
            }
        }
    }
}

@Composable
private fun ConnectionStepsCard() {
    val steps = listOf(
        "仪表打开「手机互联 / 投屏」页面",
        "加入仪表热点（可扫码），或使用上方 P2P 直连",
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
                text = "扫码只读取 Wi-Fi 信息，不保证自动连上；自动连接失败时复制密码到系统 Wi-Fi 手动连接。" +
                    " P2P 需要仪表处于 Wi-Fi Direct 投屏模式，并授予附近设备/定位权限。",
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
