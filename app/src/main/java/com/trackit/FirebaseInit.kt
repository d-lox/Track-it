package com.trackit

import android.content.Context
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions

object FirebaseInit {
    fun init(context: Context) {
        if (FirebaseApp.getApps(context).isEmpty()) {
            val options = FirebaseOptions.Builder()
                .setApplicationId("1:000000000000:android:placeholder0000000000")
                .setApiKey("AIzaSyPLACEHOLDER-REPLACE-ME-0000000000")
                .setProjectId("trackit-placeholder")
                .setDatabaseUrl("https://trackit-placeholder.firebaseio.com")
                .setStorageBucket("trackit-placeholder.appspot.com")
                .build()
            FirebaseApp.initializeApp(context, options)
        }
    }
}
