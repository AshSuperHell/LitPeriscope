package com.openlit.litkoi.data

import com.openlit.litkoi.core.data.auth.CampusSession
import com.openlit.litkoi.core.data.campus.XsfwService
import com.openlit.litkoi.core.data.card.CardApi

internal fun Store.applyCampusSession(campus: CampusSession, manual: Boolean) {
    val stored = this.session
    if (campus.edu.isNotBlank() && (manual || stored.eduExpected || stored.loggedIn)) {
        if (manual || !stored.eduExpected || stored.cookie.isBlank()) {
            stored.startEduSession(campus.edu)
        } else {
            stored.renewEduSession(campus.edu)
        }
    }
    if (CardApi.hasSession(campus.card)) {
        stored.cardCookie = campus.card
        stored.cardEverBound = true
    }
    if (campus.power.isNotBlank()) {
        stored.zhydCookie = campus.power
    }
    if (XsfwService.hasSession(campus.checkin)) {
        stored.xsfwCookie = campus.checkin
        stored.attendanceCookie = campus.checkin
    }
}
