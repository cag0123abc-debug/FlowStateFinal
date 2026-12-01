package com.flowstate.app.data

import android.content.Context
import androidx.room.Room
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

object FlowStateDatabaseProvider {
    private val MIGRATION_1_2 = object : Migration(1, 2) {
        override fun migrate(database: SupportSQLiteDatabase) {
            database.execSQL("ALTER TABLE flow_items ADD COLUMN deletedAtMillis INTEGER")
        }
    }

    @Volatile private var instance: FlowStateDatabase? = null

    fun get(context: Context): FlowStateDatabase =
        instance ?: synchronized(this) {
            instance ?: Room.databaseBuilder(
                context.applicationContext,
                FlowStateDatabase::class.java,
                "flowstate-native.db"
            ).addMigrations(MIGRATION_1_2).build().also { instance = it }
        }
}
