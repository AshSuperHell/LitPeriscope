package com.openlit.litkoi.core.data.net

import org.json.JSONArray
import org.json.JSONObject

fun String?.nonNullText(): String = this?.trim()?.takeUnless { it.equals("null", ignoreCase = true) }.orEmpty()

fun JSONObject.text(key: String): String = opt(key).jsonText()

fun JSONArray.text(index: Int): String = opt(index).jsonText()

private fun Any?.jsonText(): String = when (this) {
    is String, is Number, is Boolean -> toString().nonNullText()
    else -> ""
}
