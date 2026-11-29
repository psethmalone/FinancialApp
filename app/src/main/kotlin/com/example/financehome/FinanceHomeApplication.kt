package com.example.financehome

import android.app.Application
import com.example.financehome.util.CrashHandler
import dagger.hilt.android.HiltAndroidApp

@HiltAndroidApp
class FinanceHomeApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        CrashHandler.init(this)
    }
}
