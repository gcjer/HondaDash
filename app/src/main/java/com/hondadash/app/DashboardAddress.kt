package com.hondadash.app

/** Literal IPv4 only; reject malformed values rather than falling back to another dashboard. */
internal fun isDashboardIpv4(value: String): Boolean {
    val parts = value.split('.')
    return parts.size == 4 && parts.all { part ->
        part.isNotEmpty() && part.length <= 3 && part.all { it in '0'..'9' } &&
            part.toIntOrNull()?.let { it in 0..255 } == true
    } && value != "0.0.0.0" && value != "255.255.255.255"
}
