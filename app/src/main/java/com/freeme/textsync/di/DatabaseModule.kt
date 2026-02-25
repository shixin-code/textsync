package com.freeme.textsync.di

import android.content.Context
import androidx.room.Room
import com.freeme.textsync.data.local.AppDatabase
import com.freeme.textsync.data.local.dao.DeviceAuthDao
import com.freeme.textsync.data.local.dao.SyncDao
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object DatabaseModule {

    @Provides
    @Singleton
    fun provideAppDatabase(@ApplicationContext context: Context): AppDatabase {
        return Room.databaseBuilder(context, AppDatabase::class.java, "textsync_database")
                .fallbackToDestructiveMigration()
                .build()
    }

    @Provides
    fun provideSyncDao(database: AppDatabase): SyncDao {
        return database.syncDao()
    }

    @Provides
    fun provideDeviceAuthDao(database: AppDatabase): DeviceAuthDao {
        return database.deviceAuthDao()
    }
}
