package com.luolit.app.ui

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import com.luolit.app.data.SyncCodec
import com.luolit.app.data.SyncPayload
import kotlinx.coroutines.delay

/** 把字符串渲染成二维码位图。 */
private fun qrBitmap(text: String, size: Int = 720): Bitmap? = runCatching {
    val hints = mapOf(
        EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.M,
        EncodeHintType.MARGIN to 1,
        EncodeHintType.CHARACTER_SET to "UTF-8",
    )
    val matrix = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, size, size, hints)
    val pixels = IntArray(size * size)
    val dark = android.graphics.Color.rgb(0, 0, 0)
    val light = android.graphics.Color.rgb(255, 255, 255)
    for (y in 0 until size) {
        val offset = y * size
        for (x in 0 until size) {
            pixels[offset + x] = if (matrix[x, y]) dark else light
        }
    }
    Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888).apply {
        setPixels(pixels, 0, size, 0, 0, size, size)
    }
}.getOrNull()

/** 同步确认框：展示二维码 + 倒计时。 */
@Composable
fun SyncQrDialog(
    payload: SyncPayload,
    onDismiss: () -> Unit,
) {
    val text = remember(payload) { SyncCodec.encode(payload) }
    val bitmap = remember(text) { qrBitmap(text) }
    var remain by remember(payload) { mutableIntStateOf((SyncCodec.TTL_MILLIS / 1000).toInt()) }

    LaunchedEffect(payload) {
        while (remain > 0) {
            delay(1000)
            remain -= 1
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("账号同步") },
        text = {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    "用另一台设备上的洛lit扫这个码，即可直接使用当前登录态。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(12.dp))
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(1f)
                        .clip(RoundedCornerShape(14.dp))
                        .background(Color.White)
                        .padding(10.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    if (bitmap != null && remain > 0) {
                        Image(
                            bitmap = bitmap.asImageBitmap(),
                            contentDescription = "账号同步二维码",
                            modifier = Modifier.fillMaxWidth().aspectRatio(1f),
                        )
                    } else if (remain <= 0) {
                        Text(
                            "二维码已过期，请重新生成",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    } else {
                        CircularProgressIndicator()
                    }
                }
                Spacer(Modifier.height(10.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier
                            .size(6.dp)
                            .clip(RoundedCornerShape(50))
                            .background(if (remain > 0) LocalExtraColors.current.success else MaterialTheme.colorScheme.error),
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        if (remain > 0) "${remain} 秒后失效" else "已失效",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    "扫码方会直接沿用这条登录会话，原设备不会被顶下线。请勿截图外传。",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("完成") }
        },
    )
}

/** 「用扫码方式登录」的入口面板：未登录时也能看到。 */
@Composable
fun ScanLoginCard(
    busy: Boolean,
    message: String?,
    onScan: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(cardBackground())
            .border(1.dp, LocalExtraColors.current.hairline, RoundedCornerShape(18.dp))
            .padding(16.dp),
    ) {
        Text("扫码登录", style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(4.dp))
        Text(
            "在另一台已经登录的洛lit上打开「设置 → 账号同步」生成二维码，用这台设备扫一下即可直接登录，无需再输账号密码和验证码。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(12.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(12.dp))
                    .background(MaterialTheme.colorScheme.primary)
                    .padding(horizontal = 18.dp, vertical = 10.dp),
                contentAlignment = Alignment.Center,
            ) {
                TextButton(onClick = onScan, enabled = !busy) {
                    Text(
                        if (busy) "识别中…" else "扫描二维码",
                        color = MaterialTheme.colorScheme.onPrimary,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }
            if (message != null) {
                Spacer(Modifier.width(12.dp))
                Text(
                    message,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

/** 生成同步码前的确认（避免误触把凭据展示出来）。 */
@Composable
fun SyncConfirmDialog(
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("生成同步二维码？") },
        text = {
            Text(
                "二维码里包含当前账号的登录凭据。只在自己的设备上使用，不要截图发到群里或给他人。有效期 2 分钟，过期后需要重新生成。",
            )
        },
        confirmButton = {
            TextButton(onClick = onConfirm) { Text("生成二维码") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        },
    )
}

@Composable
private fun Spacer2() {
    Spacer(Modifier.height(0.dp))
}
