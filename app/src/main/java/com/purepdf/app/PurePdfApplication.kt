package com.purepdf.app

import android.app.Application
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader

class PurePdfApplication : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        PDFBoxResourceLoader.init(applicationContext)
        container = AppContainer(this)
    }
}
