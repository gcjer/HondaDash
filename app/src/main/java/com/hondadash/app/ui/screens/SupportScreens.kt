package com.hondadash.app.ui.screens

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AccountCircle
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Favorite
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.Star
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hondadash.app.ProjectionState
import com.hondadash.app.R
import com.hondadash.app.ui.components.CardEyebrow
import com.hondadash.app.ui.components.DashboardPalette
import com.hondadash.app.ui.components.GlassCard
import com.hondadash.app.ui.components.PrimaryPillButton
import com.hondadash.app.ui.components.SettingsGroup
import com.hondadash.app.ui.components.SettingsRow

@Composable
internal fun LogsScreen(
    state: ProjectionState,
    serviceReady: Boolean,
    onExport: () -> Unit,
    onClear: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp)
            .padding(top = 8.dp, bottom = 32.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        GlassCard(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 18.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                CardEyebrow("诊断日志")
                Text(
                    text = "最近运行与连接记录会保留在内存中；遇到投屏或连接问题时，可导出后反馈。",
                    style = MaterialTheme.typography.bodyMedium,
                    color = DashboardPalette.secondaryText,
                )
            }
        }

        SettingsGroup("日志操作") {
            SettingsRow(
                title = "导出诊断日志",
                detail = if (serviceReady) "保存当前日志用于排查问题" else "服务尚未就绪",
                icon = Icons.Outlined.Share,
                enabled = serviceReady,
                onClick = onExport,
            )
            SettingsRow(
                title = "清空日志",
                detail = "移除当前全部诊断日志",
                icon = Icons.Outlined.Delete,
                enabled = serviceReady,
                destructive = true,
                onClick = onClear,
            )
        }

        GlassCard(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 18.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                CardEyebrow("运行记录")
                if (state.logs.isEmpty()) {
                    Text(
                        text = "暂无日志",
                        style = MaterialTheme.typography.bodySmall,
                        color = DashboardPalette.secondaryText,
                    )
                } else {
                    state.logs.takeLast(200).forEach { line ->
                        LogLine(line)
                    }
                }
            }
        }
    }
}

@Composable
private fun LogLine(line: String) {
    val color = when {
        line.contains("失败") || line.contains("异常") || line.contains("错误") ||
            line.contains("不可用") || line.contains("超时") ||
            line.contains("断开") || line.contains("拒绝") -> DashboardPalette.statusOrange
        line.contains("成功") || line.contains("通过") || line.contains("就绪") ||
            line.contains("已连接") || line.contains("全部连通") ||
            line.contains("运行中") -> DashboardPalette.statusGreen
        else -> DashboardPalette.secondaryText
    }
    Text(
        text = line,
        color = color,
        style = MaterialTheme.typography.bodySmall.copy(
            fontFamily = FontFamily.Monospace,
            fontSize = 12.sp,
            lineHeight = 18.sp,
        ),
    )
}

@Composable
fun AboutScreen(
    versionName: String,
    onOpenDonate: () -> Unit,
    onOpenGithub: () -> Unit,
    onOpenDouyin: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp)
            .padding(top = 8.dp, bottom = 32.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        GlassCard(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 20.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                CardEyebrow("本田仪表投屏")
                Text(
                    text = "HondaDash",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = DashboardPalette.primaryText,
                )
                Text(
                    text = "版本 $versionName",
                    style = MaterialTheme.typography.bodySmall,
                    color = DashboardPalette.accent,
                )
                Text(
                    text = "本田仪表投屏，需要手机端有 CarLife 内核的车联 App。",
                    style = MaterialTheme.typography.bodyMedium,
                    color = DashboardPalette.secondaryText,
                )
            }
        }

        SettingsGroup("关于与支持") {
            SettingsRow(
                title = "版本",
                detail = versionName,
                icon = Icons.Outlined.Info,
            )
            SettingsRow(
                title = "HondaDash",
                detail = "基于 CarWithin 修改 · AGPL-3.0",
                icon = Icons.Outlined.AccountCircle,
            )
            SettingsRow(
                title = "捐赠支持开发",
                detail = "请作者喝杯咖啡",
                icon = Icons.Outlined.Favorite,
                onClick = onOpenDonate,
            )
            SettingsRow(
                title = "GitHub 项目",
                detail = "打开",
                icon = Icons.Outlined.Share,
                onClick = onOpenGithub,
            )
            SettingsRow(
                title = "抖音",
                detail = "贝贝南瓜狗",
                icon = Icons.Outlined.Star,
                onClick = onOpenDouyin,
            )
        }

        Text(
            text = "本应用基于 AGPL-3.0 协议开源，与本田（Honda）官方无关，非本田官方应用。",
            modifier = Modifier.padding(horizontal = 4.dp),
            style = MaterialTheme.typography.bodySmall,
            color = DashboardPalette.tertiaryText,
        )
    }
}

@Composable
fun DonationScreen(
    onOpenAlipay: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp)
            .padding(top = 8.dp, bottom = 32.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        GlassCard(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 20.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                CardEyebrow("捐赠支持")
                Text(
                    text = "请作者喝杯咖啡",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = DashboardPalette.primaryText,
                )
                Text(
                    text = "HondaDash 一直免费、无广告。如果它帮你省了时间，欢迎自愿支持一下；" +
                        "捐赠不会解锁额外功能，也不影响后续更新。",
                    style = MaterialTheme.typography.bodyMedium,
                    color = DashboardPalette.secondaryText,
                )
            }
        }

        DonationCard(
            title = "支付宝",
            note = "推荐 · 支持信用卡 / 花呗",
            image = R.drawable.donation_alipay,
            ratio = 700f / 710f,
            action = {
                PrimaryPillButton(
                    text = "用支付宝打开",
                    modifier = Modifier.fillMaxWidth(),
                    onClick = onOpenAlipay,
                )
            },
        )
        DonationCard(
            title = "微信赞赏码",
            note = "扫码请作者喝杯咖啡",
            image = R.drawable.donation_wechat,
            ratio = 1f,
        )

        Text(
            text = "二维码只用于赞赏/捐赠，不会获取任何支付信息。长按图片保存，或截图后用支付宝 / 微信扫一扫。",
            modifier = Modifier.padding(horizontal = 4.dp),
            style = MaterialTheme.typography.bodySmall,
            color = DashboardPalette.tertiaryText,
        )
    }
}

@Composable
private fun DonationCard(
    title: String,
    note: String,
    image: Int,
    ratio: Float,
    action: (@Composable () -> Unit)? = null,
) {
    GlassCard(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = DashboardPalette.primaryText,
            )
            Text(
                text = note,
                style = MaterialTheme.typography.bodySmall,
                color = DashboardPalette.secondaryText,
            )
            Image(
                painter = painterResource(image),
                contentDescription = "$title 捐赠二维码",
                modifier = Modifier
                    .fillMaxWidth(0.78f)
                    .aspectRatio(ratio)
                    .clip(RoundedCornerShape(16.dp)),
                contentScale = ContentScale.Fit,
            )
            action?.invoke()
        }
    }
}
