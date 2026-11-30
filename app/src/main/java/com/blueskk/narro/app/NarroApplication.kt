package com.blueskk.narro.app

import android.app.Application
import androidx.room.Room
import com.blueskk.narro.app.data.local.datastore.SettingsRepository
import com.blueskk.narro.app.data.local.db.NarroDatabase
import com.blueskk.narro.app.data.repository.DocumentRepositoryImpl
import com.blueskk.narro.app.domain.repository.DocumentRepository
import com.blueskk.narro.app.security.PinStore

class NarroApplication : Application() {
    lateinit var graph: AppGraph
        private set

    override fun onCreate() {
        super.onCreate()
        graph = AppGraph(this)
    }
}

class AppGraph(application: Application) {
    val applicationContext = application.applicationContext
    val database: NarroDatabase = Room.databaseBuilder(
        application,
        NarroDatabase::class.java,
        "narro.db",
    ).build()

    val documents: DocumentRepository = DocumentRepositoryImpl(
        contentResolver = application.contentResolver,
        database = database,
        filesDir = application.filesDir,
    )
    val settings = SettingsRepository(application)
    val pinStore = PinStore(application)
}
