package com.openlit.litkoi.model

import com.openlit.litkoi.core.data.sync.WebDav

enum class DavPreset(val label: String, val server: String, val directory: String) {
    Jianguoyun("坚果云", WebDav.JIANGUOYUN_URL, "/luolit"),
}
