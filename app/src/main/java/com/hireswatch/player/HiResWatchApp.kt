package com.hireswatch.player

import android.app.Application
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import com.hireswatch.player.audio.MasteringAudioProcessor
import com.hireswatch.player.data.db.AppDatabase
import com.hireswatch.player.data.model.EqPresets
import com.hireswatch.player.data.prefs.AudioSettingsStore
import com.hireswatch.player.data.repository.MusicRepository
import com.hireswatch.player.data.repository.PlatformImportRepository

@OptIn(UnstableApi::class)
class HiResWatchApp : Application() {

    lateinit var database: AppDatabase
        private set
    lateinit var settingsStore: AudioSettingsStore
        private set
    lateinit var masteringAudioProcessor: MasteringAudioProcessor
        private set
    lateinit var musicRepository: MusicRepository
        private set
    lateinit var platformImportRepository: PlatformImportRepository
        private set

    override fun onCreate() {
        super.onCreate()
        database = AppDatabase.getInstance(this)
        settingsStore = AudioSettingsStore(this)
        masteringAudioProcessor = MasteringAudioProcessor()
        musicRepository = MusicRepository(this, database)
        platformImportRepository = PlatformImportRepository(settingsStore, database, musicRepository)

        // Restore persisted DSP settings immediately before playback starts
        val savedPreset = EqPresets.findById(settingsStore.selectedPresetId)
        val effectivePreset = if (savedPreset.id == "custom") {
            savedPreset.copy(bandGainsDb = settingsStore.customBandGainsDb.copyOf())
        } else {
            savedPreset
        }
        masteringAudioProcessor.updatePreset(effectivePreset)
        masteringAudioProcessor.updateExtraBassDb(settingsStore.extraBassDb)
        masteringAudioProcessor.updateLimiterEnabled(settingsStore.limiterEnabled)
    }
}
