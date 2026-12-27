package com.aegislock.app.security

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.media.ToneGenerator
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Overrides silent / vibrate mode by routing the alarm through STREAM_ALARM
 * and forcing alarm volume to maximum. Falls back to ToneGenerator if an OEM ROM
 * blocks or lacks a default alarm ringtone URI.
 */
object SirenManager {
    private var mediaPlayer: MediaPlayer? = null
    private var toneJob: Job? = null
    private var toneGenerator: ToneGenerator? = null
    private var previousVolume: Int? = null

    fun startSiren(context: Context): String? {
        runCatching {
            val audio = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
            if (previousVolume == null) {
                previousVolume = audio.getStreamVolume(AudioManager.STREAM_ALARM)
            }
            val maxVol = audio.getStreamMaxVolume(AudioManager.STREAM_ALARM)
            audio.setStreamVolume(AudioManager.STREAM_ALARM, maxVol, 0)
        }

        if (mediaPlayer?.isPlaying == true || toneJob?.isActive == true) return null

        // Primary: looping system alarm ringtone
        val primaryResult = runCatching {
            val uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
                ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
                ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
                ?: error("No ringtone URI available")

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

        if (primaryResult.isSuccess) return null

        // Guaranteed fallback: synthesized high-volume alarm tone
        return runCatching {
            toneGenerator = ToneGenerator(AudioManager.STREAM_ALARM, 100)
            toneJob = CoroutineScope(Dispatchers.Default).launch {
                while (isActive) {
                    runCatching { toneGenerator?.startTone(ToneGenerator.TONE_CDMA_EMERGENCY_RINGBACK, 450) }
                    delay(650L)
                }
            }
        }.exceptionOrNull()?.message
    }

    fun stopSiren(context: Context) {
        toneJob?.cancel()
        toneJob = null
        runCatching { toneGenerator?.release() }
        toneGenerator = null

        mediaPlayer?.let { mp ->
            runCatching { if (mp.isPlaying) mp.stop() }
            runCatching { mp.release() }
        }
        mediaPlayer = null

        previousVolume?.let { vol ->
            runCatching {
                val audio = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
                audio.setStreamVolume(AudioManager.STREAM_ALARM, vol, 0)
            }
            previousVolume = null
        }
    }
}
