package com.flowstate.app.data

import android.content.Context
import androidx.room.Room

object FlowStateDatabaseProvider {
    @Volatile private var instance: FlowStateDatabase? = null

    fun get(context: Context): FlowStateDatabase =
        instance ?: synchronized(this) {
            instance ?: Room.databaseBuilder(
                context.applicationContext,
                FlowStateDatabase::class.java,
                "flowstate-native.db"
            ).build().also { instance = it }
        }
}
