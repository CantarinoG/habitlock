package com.habitlock.app.block

import kotlinx.coroutines.flow.MutableStateFlow

object BlockState {
    /** Whether the block covers the whole screen right now, as opposed to standing aside. */
    val covering = MutableStateFlow(false)

    /** Whether the photo screen is in front. The block stands aside for it. */
    val capturing = MutableStateFlow(false)
}
