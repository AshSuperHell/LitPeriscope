package com.openlit.litkoi.model

import com.openlit.litkoi.core.data.sync.WebDav

data class DavUiState(
    val server: String = WebDav.JIANGUOYUN_URL,
    val directory: String = "/luolit",
    val user: String = "",
    val hasPassword: Boolean = false,
    val autoUpload: Boolean = true,
    val remoteStats: List<RemoteStat>? = null,
    val lastAt: Long = 0L,
    val busy: Boolean = false,
    val busyLabel: String = "",
    val message: String? = null,
    val messageOk: Boolean = true,
    val tested: Boolean? = null,

) {
    val configured: Boolean
        get() = server.isNotBlank() && user.isNotBlank() && hasPassword
}

data class RemoteStat(val label: String, val value: String)
