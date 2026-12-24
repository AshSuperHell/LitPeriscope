package com.luolit.app.model

import com.luolit.app.core.data.sync.WebDav

enum class DavPreset(val label: String, val server: String, val directory: String) {
    Jianguoyun("坚果云", WebDav.JIANGUOYUN_URL, "/luolit"),
}
