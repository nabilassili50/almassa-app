package com.almassa.tounsia

import android.app.Application

class AlmassaApp : Application() {
    companion object {
        /** توكن FCM جديد وصل قبل أن يفتح المستخدم MainActivity؛ تلتقطه عند فتح التطبيق */
        @Volatile
        var pendingFcmToken: String? = null
    }

    override fun onCreate() {
        super.onCreate()
    }
}
