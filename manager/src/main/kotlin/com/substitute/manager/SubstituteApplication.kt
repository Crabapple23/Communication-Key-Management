package com.substitute.manager

import android.app.Application
import com.topjohnwu.superuser.Shell

class SubstituteApplication : Application() {

    companion object {
        init {
            Shell.enableVerboseLogging = BuildConfig.DEBUG
            Shell.setDefaultBuilder(
                Shell.Builder.create()
                    .setFlags(Shell.FLAG_REDIRECT_STDERR)
                    .setTimeout(10)
            )
        }
    }

    override fun onCreate() {
        super.onCreate()
        SubstituteSettings.initialize(this)
    }
}
