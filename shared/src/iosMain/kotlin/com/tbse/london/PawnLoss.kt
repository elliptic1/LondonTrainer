package com.tbse.london

internal actual fun formatPawnLoss(centipawns: Int): String {
    val tenths = (centipawns.toLong() + 5) / 10
    return "${tenths / 10}.${tenths % 10}"
}
