package com.tbse.london

internal actual fun formatPawnLoss(centipawns: Int): String = "%.1f".format(centipawns / 100.0)
