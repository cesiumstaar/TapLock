package app.taplock

import android.app.Application
import app.taplock.data.Repository
import app.taplock.service.Notifications

class TapLockApp : Application() {
    override fun onCreate() {
        super.onCreate()
        Repository.init(this)
        Notifications.createChannel(this)
    }
}
