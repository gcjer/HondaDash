package com.hondadash.app.ui.components

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hondadash.app.CatalogImageCache
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** 读取 iOS 车型库打包到 Android assets 的透明底车型图；未命中时显示低对比占位。 */
@Composable
internal fun VehicleModelImage(
    path: String?,
    modifier: Modifier = Modifier,
    contentScale: ContentScale = ContentScale.Fit,
) {
    val context = LocalContext.current
    val image by produceState<ImageBitmap?>(
        initialValue = path?.takeIf { it.isNotBlank() }?.let { CatalogImageCache.peek(it) },
        key1 = path,
    ) {
        value = if (path.isNullOrBlank()) null else withContext(Dispatchers.IO) {
            CatalogImageCache.load(context.applicationContext, path)
        }
    }
    val current = image
    if (current != null) {
        Image(
            bitmap = current,
            contentDescription = "车型图片",
            modifier = modifier,
            contentScale = contentScale,
        )
    } else {
        Box(
            modifier = modifier
                .clip(RoundedCornerShape(14.dp))
                .background(DashboardPalette.pillBackground),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = "Honda",
                color = DashboardPalette.tertiaryText,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
            )
        }
    }
}
