package com.example.questsapp

import android.app.Application
import com.example.questsapp.di.appModule
import org.koin.android.ext.koin.androidContext
import org.koin.core.context.startKoin

class QuestsApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        startKoin {
            androidContext(this@QuestsApplication)
            modules(appModule)
        }
    }
}
