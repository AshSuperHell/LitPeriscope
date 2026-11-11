package com.luolit.app.scan

import com.journeyapps.barcodescanner.ScanOptions

/**
 * 扫码入口。用 ZXing 的 CaptureActivity 起独立扫码界面，
 * 权限申请、对焦、闪光灯都由它处理，比自己接 CameraX 省事。
 */
fun buildScanOptions(): ScanOptions = ScanOptions().apply {
    setDesiredBarcodeFormats(ScanOptions.QR_CODE)
    setPrompt("对准另一台设备上的洛理Lite二维码")
    setBeepEnabled(false)
    setOrientationLocked(false)
    setBarcodeImageEnabled(false)
}

const val SCAN_REQUEST_CODE = 0x5CA1
