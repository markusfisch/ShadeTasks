package de.markusfisch.android.shadetasks.app

import android.app.Application
import de.markusfisch.android.shadetasks.database.Database

// Every entry point of the app needs the database, so open it with the
// application. This also gives every Application instance its own
// database, which keeps tests that create a fresh one isolated.
lateinit var db: Database
	private set

class ShadeTasksApp : Application() {
	override fun onCreate() {
		super.onCreate()
		db = Database(this)
	}
}
