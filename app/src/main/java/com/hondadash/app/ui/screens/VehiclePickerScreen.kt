package com.hondadash.app.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hondadash.app.VehicleBrand
import com.hondadash.app.VehicleCatalog
import com.hondadash.app.VehicleColor
import com.hondadash.app.VehicleModel
import com.hondadash.app.VehicleSelection
import com.hondadash.app.ui.components.DashboardPalette
import com.hondadash.app.ui.components.GlassCard
import com.hondadash.app.ui.components.VehicleModelImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private data class VehiclePickEntry(val brand: VehicleBrand, val model: VehicleModel)

@Composable
internal fun VehiclePickerScreen(
    selected: VehicleSelection,
    onSelect: (VehicleModel, VehicleColor) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    var query by rememberSaveable { mutableStateOf("") }
    var brandFilter by rememberSaveable { mutableStateOf<String?>(null) }
    var colorPicker by remember { mutableStateOf<VehicleModel?>(null) }
    var reloadKey by rememberSaveable { mutableStateOf(0) }
    var loadError by remember { mutableStateOf<String?>(null) }
    val brands by produceState<List<VehicleBrand>?>(initialValue = null, reloadKey) {
        value = null
        loadError = null
        val result = withContext(Dispatchers.IO) {
            runCatching { VehicleCatalog.load(context.applicationContext, forceRefresh = reloadKey > 0) }
        }
        value = result.getOrElse { emptyList() }
        loadError = result.exceptionOrNull()?.message
    }

    Column(modifier = modifier.fillMaxSize()) {
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp),
            singleLine = true,
            shape = RoundedCornerShape(18.dp),
            placeholder = { Text("搜索车型或型号") },
            leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
        )
        val loaded = brands
        if (loaded != null) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                FilterChip(
                    selected = brandFilter == null,
                    onClick = { brandFilter = null },
                    label = { Text("全部") },
                )
                loaded.forEach { brand ->
                    FilterChip(
                        selected = brandFilter == brand.id,
                        onClick = { brandFilter = brand.id },
                        label = { Text(brand.name) },
                    )
                }
            }
        }
        if (loaded == null) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = DashboardPalette.accent)
            }
        } else if (loaded.isEmpty()) {
            Box(Modifier.fillMaxSize().padding(horizontal = 32.dp), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = loadError ?: "暂无车型数据",
                        style = MaterialTheme.typography.bodyMedium,
                        color = DashboardPalette.secondaryText,
                    )
                    Spacer(Modifier.height(10.dp))
                    TextButton(onClick = { reloadKey++ }) {
                        Text("重新加载", color = DashboardPalette.accent)
                    }
                }
            }
        } else {
            val keyword = query.trim().lowercase()
            val entries = loaded
                .filter { brandFilter == null || it.id == brandFilter }
                .flatMap { brand ->
                    brand.models
                        .filter { model ->
                            keyword.isEmpty() ||
                                model.name.lowercase().contains(keyword) ||
                                model.code.lowercase().contains(keyword) ||
                                model.category.lowercase().contains(keyword) ||
                                model.group.lowercase().contains(keyword)
                        }
                        .map { VehiclePickEntry(brand, it) }
                }
            LazyColumn(
                modifier = Modifier.fillMaxWidth().weight(1f),
                contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 4.dp, bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(entries, key = { it.brand.id + "/" + it.model.id }) { entry ->
                    val model = entry.model
                    val isSelected = model.brandId == selected.brandId && model.id == selected.modelId
                    GlassCard(modifier = Modifier.fillMaxWidth(), cornerRadius = 18.dp) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    if (model.colors.size <= 1) {
                                        model.colors.firstOrNull()?.let { onSelect(model, it) }
                                    } else {
                                        colorPicker = model
                                    }
                                }
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            VehicleModelImage(
                                path = model.image,
                                modifier = Modifier.width(82.dp).height(56.dp),
                            )
                            Spacer(Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = model.name,
                                    color = DashboardPalette.primaryText,
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Spacer(Modifier.height(2.dp))
                                val detail = buildList {
                                    if (model.code.isNotBlank() && model.code != model.name) add(model.code)
                                    val group = model.group.ifBlank { model.category }
                                    if (group.isNotBlank()) add(group)
                                    if (model.colors.size > 1) add("${model.colors.size} 种颜色")
                                }.joinToString(" · ")
                                Text(
                                    text = "${entry.brand.name} · $detail",
                                    color = DashboardPalette.secondaryText,
                                    fontSize = 12.sp,
                                    lineHeight = 17.sp,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            if (isSelected) {
                                Spacer(Modifier.width(8.dp))
                                Icon(
                                    imageVector = Icons.Filled.CheckCircle,
                                    contentDescription = "当前车型",
                                    tint = DashboardPalette.accent,
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    colorPicker?.let { model ->
        AlertDialog(
            onDismissRequest = { colorPicker = null },
            title = { Text("选择颜色 · ${model.name}") },
            text = {
                Column(
                    modifier = Modifier
                        .heightIn(max = 420.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    model.colors.forEach { color ->
                        val isSelected = model.brandId == selected.brandId &&
                            model.id == selected.modelId && color.imagePath == selected.imagePath
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .clickable {
                                    colorPicker = null
                                    onSelect(model, color)
                                }
                                .padding(horizontal = 6.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            VehicleModelImage(
                                path = color.imagePath,
                                modifier = Modifier.width(72.dp).height(48.dp),
                            )
                            Spacer(Modifier.width(12.dp))
                            Text(
                                text = color.name,
                                modifier = Modifier.weight(1f),
                                style = MaterialTheme.typography.bodyLarge,
                                fontWeight = FontWeight.Medium,
                                color = DashboardPalette.primaryText,
                            )
                            if (isSelected) {
                                Icon(
                                    imageVector = Icons.Filled.CheckCircle,
                                    contentDescription = "当前颜色",
                                    tint = DashboardPalette.accent,
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { colorPicker = null }) { Text("取消") }
            },
        )
    }
}
