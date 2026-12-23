package com.habitlock.app

import android.app.Application
import android.content.Context

class HabitlockApp : Application() {
    val container by lazy { AppContainer(this) }

    override fun onCreate() {
        super.onCreate()
        container.start()
    }
}

val Context.container get() = (applicationContext as HabitlockApp).container
