package com.aegislock.app.security

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.RingtoneManager

/**
 * Overrides silent / vibrate mode by routing the alarm through STREAM_ALARM
 * and forcing alarm volume to maximum while the siren is active.
 */
object SirenManager {
    private var mediaPlayer: MediaPlayer? = null
    private var previousVolume: Int? = null

    fun startSiren(context: Context) {
        val audio = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        if (previousVolume == null) {
            previousVolume = audio.getStreamVolume(AudioManager.STREAM_ALARM)
        }
        val maxVol = audio.getStreamMaxVolume(AudioManager.STREAM_ALARM)
        audio.setStreamVolume(AudioManager.STREAM_ALARM, maxVol, 0)

        if (mediaPlayer?.isPlaying == true) return
        val uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
            ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)

        mediaPlayer = MediaPlayer().apply {
            setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ALARM)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()
            )
            setDataSource(context, uri)
            isLooping = true
            prepare()
            start()
        }
    }

    fun stopSiren(context: Context) {
        mediaPlayer?.run {
            runCatching { stop() }
            release()
        }
        mediaPlayer = null
        previousVolume?.let { vol ->
            val audio = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
            audio.setStreamVolume(AudioManager.STREAM_ALARM, vol, 0)
            previousVolume = null
        }
    }
}
