package com.hondadash.app

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

/**
 * 仪表显示区域四边留白（像素）。用来处理不同本田车型的黑边、安全区和边缘裁切。
 * 不改变投屏画布尺寸，只改变画面在画布内的落点。
 */
internal data class OutputDisplayArea(
    val left: Int = 0,
    val right: Int = 0,
    val top: Int = 0,
    val bottom: Int = 0,
) {
    fun encode(): String = "$left,$right,$top,$bottom"

    fun bounded(width: Int, height: Int): OutputDisplayArea {
        val w = width.coerceAtLeast(MIN_SIZE)
        val h = height.coerceAtLeast(MIN_SIZE)
        val l = left.coerceIn(0, w - MIN_SIZE)
        val t = top.coerceIn(0, h - MIN_SIZE)
        return OutputDisplayArea(
            l,
            right.coerceIn(0, w - MIN_SIZE - l),
            t,
            bottom.coerceIn(0, h - MIN_SIZE - t),
        )
    }

    fun isEmpty(): Boolean = left == 0 && right == 0 && top == 0 && bottom == 0

    companion object {
        const val MIN_SIZE = 64

        fun decode(value: String?): OutputDisplayArea {
            val margins = value?.split(",")?.mapNotNull(String::toIntOrNull)
            return if (margins?.size == 4) {
                OutputDisplayArea(margins[0], margins[1], margins[2], margins[3])
            } else {
                OutputDisplayArea()
            }
        }
    }
}

@Composable
internal fun OutputDisplayAreaDialog(
    width: Int,
    height: Int,
    initial: OutputDisplayArea,
    dismiss: () -> Unit,
    apply: (OutputDisplayArea) -> Unit,
) {
    val safeWidth = width.coerceAtLeast(OutputDisplayArea.MIN_SIZE * 2)
    val safeHeight = height.coerceAtLeast(OutputDisplayArea.MIN_SIZE * 2)
    var area by remember(initial, safeWidth, safeHeight) {
        mutableStateOf(initial.bounded(safeWidth, safeHeight))
    }
    AlertDialog(
        onDismissRequest = dismiss,
        title = { Text("显示区域") },
        text = {
            val green = MaterialTheme.colorScheme.tertiary
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Canvas(Modifier.fillMaxWidth().aspectRatio(safeWidth.toFloat() / safeHeight)) {
                    val sx = size.width / safeWidth
                    val sy = size.height / safeHeight
                    drawRect(Color.Black)
                    drawRect(
                        green,
                        Offset(area.left * sx, area.top * sy),
                        Size(
                            (safeWidth - area.left - area.right) * sx,
                            (safeHeight - area.top - area.bottom) * sy,
                        ),
                    )
                }
                MarginControl("左", area.left, safeWidth - area.right - OutputDisplayArea.MIN_SIZE) {
                    area = area.copy(left = it)
                }
                MarginControl("右", area.right, safeWidth - area.left - OutputDisplayArea.MIN_SIZE) {
                    area = area.copy(right = it)
                }
                MarginControl("上", area.top, safeHeight - area.bottom - OutputDisplayArea.MIN_SIZE) {
                    area = area.copy(top = it)
                }
                MarginControl("下", area.bottom, safeHeight - area.top - OutputDisplayArea.MIN_SIZE) {
                    area = area.copy(bottom = it)
                }
                Text(
                    "绿色为可用显示区域。增加留白会缩小区域；减少留白会扩大区域。停止投送后调整，下次投送生效。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                TextButton(onClick = { area = OutputDisplayArea() }) { Text("恢复默认") }
            }
        },
        confirmButton = { TextButton(onClick = { apply(area) }) { Text("应用") } },
        dismissButton = { TextButton(onClick = dismiss) { Text("取消") } },
    )
}

@Composable
private fun MarginControl(label: String, value: Int, maximum: Int, set: (Int) -> Unit) {
    Row(Modifier.fillMaxWidth()) {
        Text("$label  $value px", Modifier.weight(1f).padding(top = 12.dp))
        TextButton(enabled = value > 0, onClick = { set((value - 8).coerceAtLeast(0)) }) { Text("减少") }
        TextButton(enabled = value < maximum, onClick = { set((value + 8).coerceAtMost(maximum)) }) { Text("增加") }
    }
}
