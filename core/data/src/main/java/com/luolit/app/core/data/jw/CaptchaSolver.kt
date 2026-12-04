package com.luolit.app.core.data.jw

/**
 * 验证码识别端口。
 *
 * 识别本身依赖 ONNX 运行时与模型文件（几十 MB 的 native 库 + assets），那是平台能力，
 * 不属于数据层，所以留在这里的只是一个口子：调用方把自己的实现传进来。
 * 没有实现时 [JwAuth] 直接判定为「识别失败，请手动登录」，不会静默跳过验证码。
 */
fun interface CaptchaSolver {
    /** 识别一张验证码 JPEG，返回 4 位文本；认不出来返回 null。实现允许阻塞。 */
    fun solve(jpeg: ByteArray): String?
}
