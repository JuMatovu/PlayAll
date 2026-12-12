package com.example

import android.app.Application
import com.example.data.football.FootballRepository
import com.example.data.iptv.IptvDirectoryRepository
import com.example.data.local.PlayAllDatabase
import com.example.data.media.LocalMediaRepository
import com.example.data.preferences.SettingsRepository
import com.example.playback.PlayAllPlaybackController

class PlayAllApplication : Application() {

    lateinit var settingsRepository: SettingsRepository
        private set

    lateinit var database: PlayAllDatabase
        private set

    lateinit var iptvRepository: IptvDirectoryRepository
        private set

    lateinit var localMediaRepository: LocalMediaRepository
        private set

    lateinit var footballRepository: FootballRepository
        private set

    lateinit var playbackController: PlayAllPlaybackController
        private set

    override fun onCreate() {
        super.onCreate()
        settingsRepository = SettingsRepository(this)
        database = PlayAllDatabase.getInstance(this)
        iptvRepository = IptvDirectoryRepository(this, database.liveTvDao())
        localMediaRepository = LocalMediaRepository(this, database.localMediaDao())
        footballRepository = FootballRepository(this, database.footballDao(), database.liveTvDao())
        playbackController = PlayAllPlaybackController(
            context = this,
            settingsRepository = settingsRepository,
            iptvRepository = iptvRepository,
            localMediaRepository = localMediaRepository
        )
    }
}
