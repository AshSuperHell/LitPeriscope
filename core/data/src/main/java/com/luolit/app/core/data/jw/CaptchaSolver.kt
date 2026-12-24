package com.luolit.app.core.data.jw

//识别本身依赖 ONNX 运行时与模型文件（几十 MB 的 native 库 + assets），那是平台能力，不属于数据层，所以留在这里的只是一个口子：调用方把自己的实现传进来。
fun interface CaptchaSolver {
    fun solve(jpeg: ByteArray): String?
}
