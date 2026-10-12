package com.qurangarden.app.data

import android.content.Context

object AppDatabase {
    fun create(context: Context): QuranGardenDatabase = QuranGardenDatabase.open(context)
}
