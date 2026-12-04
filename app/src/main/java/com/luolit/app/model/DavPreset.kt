package com.luolit.app.model

import com.luolit.app.core.data.sync.WebDav

/**
 * WebDAV 网盘预设。
 *
 * 目前只有坚果云：它的地址、目录约定和「应用密码」这套说法已经踩过一遍坑，
 * 直接给一键套用，比让用户在四个输入框里猜地址省事。别的网盘走「自定义」——
 * 字段全部可编辑，预设只是替用户填一遍。
 */
enum class DavPreset(val label: String, val server: String, val directory: String) {
    Jianguoyun("坚果云", WebDav.JIANGUOYUN_URL, "/luolit"),
}
