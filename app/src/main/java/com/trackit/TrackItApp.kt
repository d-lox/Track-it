package com.trackit

import android.app.Application
import com.trackit.data.AppDatabase

class TrackItApp : Application() {
    val database: AppDatabase by lazy { AppDatabase.getInstance(this) }
    val transactionDao get() = database.transactionDao()
    val quarantineSmsDao get() = database.quarantineSmsDao()

    override fun onCreate() {
        super.onCreate()
        FirebaseInit.init(this)
    }
}
