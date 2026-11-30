package de.markusfisch.android.today.app

import android.app.Application
import android.content.Context
import de.markusfisch.android.today.database.Database

val db: Database by lazy {
	Database(appContext)
}

// Required for the lazy initialization of Database.
// It's okay to keep a reference to the application context as this
// can never be garbage collected, of course.
private lateinit var appContext: Context

class TodayApp : Application() {
	override fun onCreate() {
		super.onCreate()
		appContext = this
	}
}
