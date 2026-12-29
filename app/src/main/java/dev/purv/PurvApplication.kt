package dev.purv

import android.app.Application
import android.content.Context
import androidx.room.Room
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.HiltAndroidApp
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import dev.purv.data.PurvDatabase
import dev.purv.recording.AudioCaptureEngine
import dev.purv.recording.Microphone
import javax.inject.Singleton

@HiltAndroidApp
class PurvApplication : Application()

@Module
@InstallIn(SingletonComponent::class)
object Components {
    @Provides @Singleton
    fun database(@ApplicationContext context: Context): PurvDatabase =
        Room.databaseBuilder(context, PurvDatabase::class.java, "purv.db").build()

    @Provides @Singleton
    fun engine(@ApplicationContext context: Context) =
        AudioCaptureEngine(open = { Microphone.open(context) }, callActive = { Microphone.callActive(context) })
}
