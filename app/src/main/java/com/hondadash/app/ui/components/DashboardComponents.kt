package com.hondadash.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** iOS HondaDash 的配色，按系统深浅色自适应。 */
object DashboardPalette {
    val backgroundTop: Color
        @Composable get() = if (isSystemInDarkTheme()) Color(0xFF0E1320) else Color(0xFFE8F0FF)
    val backgroundBottom: Color
        @Composable get() = if (isSystemInDarkTheme()) Color(0xFF05060B) else Color(0xFFF7FAFF)
    val glow: Color
        @Composable get() = if (isSystemInDarkTheme()) Color(0xFF3861D9) else Color(0xFF739EFF)
    val cardTop: Color
        @Composable get() = if (isSystemInDarkTheme()) Color(37f / 255f, 42f / 255f, 52f / 255f, 0.94f)
        else Color(1f, 1f, 1f, 0.96f)
    val cardBottom: Color
        @Composable get() = if (isSystemInDarkTheme()) Color(19f / 255f, 22f / 255f, 28f / 255f, 0.96f)
        else Color(242f / 255f, 247f / 255f, 1f, 0.96f)
    val cardBorder: Color
        @Composable get() = if (isSystemInDarkTheme()) Color(1f, 1f, 1f, 0.10f)
        else Color(51f / 255f, 82f / 255f, 158f / 255f, 0.12f)
    val primaryText: Color
        @Composable get() = if (isSystemInDarkTheme()) Color(0.98f, 0.98f, 0.98f) else Color(0xFF141C33)
    val secondaryText: Color
        @Composable get() = if (isSystemInDarkTheme()) Color(0.74f, 0.74f, 0.74f) else Color(0xFF57668A)
    val tertiaryText: Color
        @Composable get() = if (isSystemInDarkTheme()) Color(0.55f, 0.55f, 0.55f) else Color(0xFF7A8AA8)
    val accent: Color
        @Composable get() = if (isSystemInDarkTheme()) Color(0xFF9EBFFF) else Color(0xFF3866F2)
    val accentStrong: Color
        @Composable get() = if (isSystemInDarkTheme()) Color(0xFF739EFF) else Color(0xFF2652E0)
    val greeting: Color
        @Composable get() = if (isSystemInDarkTheme()) Color(0xFFD4E3FF) else Color(0xFF294294)
    val pillBackground: Color
        @Composable get() = if (isSystemInDarkTheme()) Color(1f, 1f, 1f, 0.08f)
        else Color(56f / 255f, 92f / 255f, 184f / 255f, 0.08f)
    val statusGreen: Color
        @Composable get() = if (isSystemInDarkTheme()) Color(0xFF70F0AD) else Color(0xFF1AAD66)
    val statusOrange: Color
        @Composable get() = if (isSystemInDarkTheme()) Color(0xFFFFB866) else Color(0xFFD16B14)
    val tabSelectedBackground: Color
        @Composable get() = if (isSystemInDarkTheme()) Color(82f / 255f, 107f / 255f, 184f / 255f, 0.72f)
        else Color(51f / 255f, 92f / 255f, 219f / 255f, 0.14f)
    val tabSelectedBorder: Color
        @Composable get() = if (isSystemInDarkTheme()) Color(148f / 255f, 179f / 255f, 1f, 0.45f)
        else Color(51f / 255f, 92f / 255f, 219f / 255f, 0.28f)
}

@Composable
fun DashboardBackground(
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit,
) {
    val dark = isSystemInDarkTheme()
    val top = DashboardPalette.backgroundTop
    val bottom = DashboardPalette.backgroundBottom
    val glow = DashboardPalette.glow
    Box(
        modifier = modifier
            .fillMaxSize()
            .drawBehind {
                drawRect(brush = Brush.verticalGradient(listOf(top, bottom)))
                drawRect(
                    brush = Brush.radialGradient(
                        0f to glow.copy(alpha = if (dark) 0.34f else 0.20f),
                        0.55f to glow.copy(alpha = 0.05f),
                        1f to Color.Transparent,
                        center = Offset(size.width * 0.5f, size.height * 0.15f),
                        radius = size.maxDimension * 0.72f,
                    )
                )
                drawRect(
                    brush = Brush.radialGradient(
                        0f to glow.copy(alpha = if (dark) 0.16f else 0.10f),
                        0.55f to glow.copy(alpha = 0.03f),
                        1f to Color.Transparent,
                        center = Offset(size.width * 0.72f, size.height * 0.82f),
                        radius = size.maxDimension * 0.62f,
                    )
                )
            },
        content = content,
    )
}

@Composable
fun GlassCard(
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 28.dp,
    content: @Composable ColumnScope.() -> Unit,
) {
    val shape = RoundedCornerShape(cornerRadius)
    val top = DashboardPalette.cardTop
    val bottom = DashboardPalette.cardBottom
    val borderColor = DashboardPalette.cardBorder
    Column(
        modifier = modifier
            .clip(shape)
            .background(Brush.linearGradient(colors = listOf(top, bottom)), shape)
            .border(1.dp, borderColor, shape),
        content = content,
    )
}

@Composable
fun CardEyebrow(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text.uppercase(),
        modifier = modifier,
        color = DashboardPalette.secondaryText,
        fontSize = 11.sp,
        fontWeight = FontWeight.SemiBold,
        lineHeight = 15.sp,
        letterSpacing = 1.2.sp,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
}

@Composable
fun PrimaryPillButton(
    text: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    icon: ImageVector? = null,
    onClick: () -> Unit,
) {
    val dark = isSystemInDarkTheme()
    val shape = RoundedCornerShape(30.dp)
    val brush = if (dark) {
        Brush.horizontalGradient(listOf(Color(0xFFF0F7FF), Color(0xFFA8C4FF)))
    } else {
        Brush.horizontalGradient(listOf(Color(0xFF336BFA), Color(0xFF6B80FA)))
    }
    val contentColor = if (dark) Color(0xFF0D1738) else Color.White
    Box(
        modifier = modifier
            .heightIn(min = 58.dp)
            .clip(shape)
            .background(brush, shape)
            .clickable(enabled = enabled, onClick = onClick)
            .alpha(if (enabled) 1f else 0.45f),
        contentAlignment = Alignment.Center,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp),
        ) {
            if (icon != null) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = contentColor,
                    modifier = Modifier.size(22.dp),
                )
                Spacer(Modifier.width(10.dp))
            }
            Text(
                text = text,
                color = contentColor,
                fontSize = 17.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center,
            )
        }
    }
}

@Composable
fun SecondaryPillButton(
    text: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    icon: ImageVector? = null,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(28.dp)
    val accent = DashboardPalette.accent
    val background = DashboardPalette.pillBackground
    val border = DashboardPalette.cardBorder
    Box(
        modifier = modifier
            .heightIn(min = 54.dp)
            .clip(shape)
            .background(background, shape)
            .border(1.dp, border, shape)
            .clickable(enabled = enabled, onClick = onClick)
            .alpha(if (enabled) 1f else 0.45f),
        contentAlignment = Alignment.Center,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp),
        ) {
            if (icon != null) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = accent,
                    modifier = Modifier.size(20.dp),
                )
                Spacer(Modifier.width(8.dp))
            }
            Text(
                text = text,
                color = accent,
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

data class DashboardTab(val title: String, val icon: ImageVector)

@Composable
fun DashboardTabBar(
    selectedIndex: Int,
    items: List<DashboardTab>,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(35.dp)
    val tabShape = RoundedCornerShape(21.dp)
    val top = DashboardPalette.cardTop.copy(alpha = 1f)
    val bottom = DashboardPalette.cardBottom.copy(alpha = 1f)
    val border = DashboardPalette.cardBorder
    val selectedBg = DashboardPalette.tabSelectedBackground
    val selectedBorder = DashboardPalette.tabSelectedBorder
    val accent = DashboardPalette.accent
    val primaryText = DashboardPalette.primaryText
    val secondaryText = DashboardPalette.secondaryText
    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(70.dp)
            .shadow(12.dp, shape, clip = false)
            .clip(shape)
            .background(Brush.verticalGradient(listOf(top, bottom)), shape)
            .border(1.dp, border, shape)
            .padding(horizontal = 6.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        items.forEachIndexed { index, item ->
            val selected = index == selectedIndex
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .clip(tabShape)
                    .background(if (selected) selectedBg else Color.Transparent, tabShape)
                    .then(
                        if (selected) Modifier.border(1.dp, selectedBorder, tabShape) else Modifier
                    )
                    .clickable { onSelect(index) },
                contentAlignment = Alignment.Center,
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Icon(
                        imageVector = item.icon,
                        contentDescription = item.title,
                        tint = if (selected) accent else secondaryText,
                        modifier = Modifier.size(22.dp),
                    )
                    Spacer(Modifier.height(3.dp))
                    Text(
                        text = item.title,
                        color = if (selected) primaryText else secondaryText,
                        fontSize = 12.sp,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(horizontal = 2.dp),
                    )
                }
            }
        }
    }
}

@Composable
fun DashboardInfoRow(
    title: String,
    value: String,
    icon: ImageVector,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val accent = DashboardPalette.accent
    val secondaryText = DashboardPalette.secondaryText
    val primaryText = DashboardPalette.primaryText
    val tertiaryText = DashboardPalette.tertiaryText
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 44.dp)
            .alpha(if (enabled) 1f else 0.45f),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = accent,
            modifier = Modifier.size(20.dp),
        )
        Spacer(Modifier.width(10.dp))
        Text(
            text = title,
            color = secondaryText,
            fontSize = 15.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        if (value.isNotEmpty()) {
            Spacer(Modifier.width(8.dp))
            Text(
                text = value,
                color = primaryText,
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                textAlign = TextAlign.End,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.widthIn(max = 160.dp),
            )
        }
        Spacer(Modifier.width(6.dp))
        Icon(
            imageVector = Icons.AutoMirrored.Outlined.KeyboardArrowRight,
            contentDescription = null,
            tint = tertiaryText,
            modifier = Modifier.size(18.dp),
        )
    }
}

@Composable
fun DashboardStatusDot(color: Color, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .size(9.dp)
            .clip(CircleShape)
            .background(color, CircleShape)
    )
}

@Composable
fun SettingsGroup(
    title: String? = null,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(modifier = modifier.fillMaxWidth()) {
        if (title != null) {
            Text(
                text = title.uppercase(),
                color = DashboardPalette.secondaryText,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = 0.6.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 2.dp, bottom = 8.dp),
            )
        }
        GlassCard(
            modifier = Modifier.fillMaxWidth(),
            cornerRadius = 20.dp,
            content = content,
        )
    }
}

@Composable
fun SettingsRow(
    title: String,
    modifier: Modifier = Modifier,
    detail: String? = null,
    icon: ImageVector? = null,
    iconBackground: Color = Color.Unspecified,
    enabled: Boolean = true,
    destructive: Boolean = false,
    trailing: (@Composable () -> Unit)? = null,
    onClick: (() -> Unit)? = null,
) {
    val primaryText = DashboardPalette.primaryText
    val secondaryText = DashboardPalette.secondaryText
    val tertiaryText = DashboardPalette.tertiaryText
    val tileColor = if (iconBackground == Color.Unspecified) DashboardPalette.accent else iconBackground
    val titleColor = if (destructive) Color(0xFFFF453A) else primaryText
    val clickableModifier = if (onClick != null) {
        Modifier.clickable(enabled = enabled, onClick = onClick)
    } else {
        Modifier
    }
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .then(clickableModifier)
            .alpha(if (enabled) 1f else 0.45f)
            .padding(horizontal = 16.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            Box(
                modifier = Modifier
                    .size(29.dp)
                    .clip(RoundedCornerShape(7.dp))
                    .background(tileColor, RoundedCornerShape(7.dp)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(18.dp),
                )
            }
            Spacer(Modifier.width(12.dp))
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                color = titleColor,
                fontSize = 15.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (detail != null) {
                Spacer(Modifier.height(2.dp))
                Text(
                    text = detail,
                    color = secondaryText,
                    fontSize = 12.5.sp,
                    lineHeight = 17.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (trailing != null) {
            Spacer(Modifier.width(8.dp))
            trailing()
        } else if (onClick != null && !destructive) {
            Spacer(Modifier.width(8.dp))
            Icon(
                imageVector = Icons.AutoMirrored.Outlined.KeyboardArrowRight,
                contentDescription = null,
                tint = tertiaryText,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}
