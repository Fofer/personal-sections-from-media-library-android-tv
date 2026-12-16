package com.fofer.personalsections

import android.app.Activity
import android.app.Application
import android.os.Bundle

/**
 * Counts how many times the app has come to the front. Screens compare this
 * number with the one they last loaded at, and refresh from the server when it changes.
 */
class App : Application() {
    companion object {
        @Volatile
        var foregroundGen = 0
            private set

        /** How many of the app's screens are showing. 0 means the app is out of view (or not running). */
        @Volatile
        var visibleScreens = 0
            private set
    }

    override fun onCreate() {
        super.onCreate()
        registerActivityLifecycleCallbacks(object : ActivityLifecycleCallbacks {
            override fun onActivityStarted(activity: Activity) {
                if (visibleScreens == 0) {
                    Repo.stale()
                    foregroundGen++
                    Reach.appForeground(activity)
                }
                visibleScreens++
            }
            override fun onActivityStopped(activity: Activity) {
                visibleScreens = (visibleScreens - 1).coerceAtLeast(0)
                // No screen of the app is showing any more (moving between screens never gets
                // here, because the next screen starts before the last one stops).
                if (visibleScreens == 0 && !activity.isChangingConfigurations) Reach.appBackground(activity)
            }
            override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) {}
            override fun onActivityResumed(activity: Activity) { ScreenClock.attach(activity) }
            override fun onActivityPaused(activity: Activity) {}
            override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) {}
            override fun onActivityDestroyed(activity: Activity) {}
        })
    }
}
