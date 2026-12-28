package com.ipdial.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioManager
import android.media.Ringtone
import android.media.RingtoneManager
import android.os.Build
import android.os.PowerManager
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.util.Log
import androidx.core.content.ContextCompat
import com.ipdial.data.repository.AccountRepository
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import java.util.concurrent.atomic.AtomicInteger

class SipRingtonePlayer(
    private val context: Context,
    private val audioManager: AudioManager,
    private val repo: AccountRepository,
    private val onExternalSilenceRequested: (() -> Unit)? = null
) {
    private val TAG = "SipService"
    private val appContext = context.applicationContext
    private val stateLock = Any()
    private val playGeneration = AtomicInteger(0)

    private var ringtone: Ringtone? = null
    private var mediaPlayer: android.media.MediaPlayer? = null
    @Volatile private var isPlayingRingtone = false
    @Volatile private var isVibrating = false
    @Volatile private var initialRingerMode = AudioManager.RINGER_MODE_NORMAL
    @Volatile private var volumeReceiverRegistered = false
    private var ringtoneJob: Job? = null
    private var ringtoneWakeLock: PowerManager.WakeLock? = null
    private var vibrator: Vibrator? = null

    private val volumeSilenceReceiver = object : BroadcastReceiver() {
        override fun onReceive(ctx: Context?, intent: Intent?) {
            if (!isRingingOrVibrating) return
            val action = intent?.action ?: return
            val streamType = intent.getIntExtra(CallVolumePolicy.EXTRA_VOLUME_STREAM_TYPE, -1)
            val newRingerMode = intent.getIntExtra(AudioManager.EXTRA_RINGER_MODE, -1)
            if (!CallVolumePolicy.shouldSilenceOnSystemBroadcast(
                    action = action,
                    streamType = streamType,
                    newRingerMode = newRingerMode,
                    initialRingerMode = initialRingerMode
                )
            ) {
                return
            }
            Log.d(TAG, "Silencing ringtone/vibration from system broadcast: action=$action stream=$streamType mode=$newRingerMode")
            val callback = onExternalSilenceRequested
            if (callback != null) {
                callback.invoke()
            }
            stopRingtone()
        }
    }

    val isRingingOrVibrating: Boolean
        get() = isPlayingRingtone || isVibrating || ringtone?.isPlaying == true || mediaPlayer?.isPlaying == true

    private val scopeExceptionHandler = CoroutineExceptionHandler { _, throwable ->
        Log.e(TAG, "Unhandled ringtone player error: ${throwable.message}", throwable)
        isPlayingRingtone = false
        isVibrating = false
    }
    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob() + scopeExceptionHandler)

    init {
        vibrator = try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val vibratorManager = context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
                vibratorManager?.defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
            }
        } catch (_: Throwable) {
            null
        }
    }

    private fun isGenerationActive(gen: Int): Boolean =
        isPlayingRingtone && playGeneration.get() == gen

    private fun registerVolumeReceiver() {
        if (volumeReceiverRegistered) return
        try {
            val filter = IntentFilter().apply {
                addAction(CallVolumePolicy.ACTION_VOLUME_CHANGED)
                addAction(AudioManager.RINGER_MODE_CHANGED_ACTION)
            }
            ContextCompat.registerReceiver(
                appContext,
                volumeSilenceReceiver,
                filter,
                ContextCompat.RECEIVER_NOT_EXPORTED
            )
            volumeReceiverRegistered = true
        } catch (t: Throwable) {
            Log.w(TAG, "Failed to register volume silence receiver: ${t.message}")
        }
    }

    private fun unregisterVolumeReceiver() {
        if (!volumeReceiverRegistered) return
        try {
            appContext.unregisterReceiver(volumeSilenceReceiver)
        } catch (_: Throwable) {}
        volumeReceiverRegistered = false
    }

    fun playRingtone() {
        val gen: Int
        val ringerMode: Int
        synchronized(stateLock) {
            if (isPlayingRingtone || ringtone?.isPlaying == true || mediaPlayer?.isPlaying == true) return
            ringtoneJob?.cancel()

            if (SipEngine.isDndActive()) {
                Log.d(TAG, "DND active, skipping ringtone and vibration")
                return
            }

            ringerMode = try {
                audioManager.ringerMode
            } catch (_: Throwable) {
                AudioManager.RINGER_MODE_NORMAL
            }
            initialRingerMode = ringerMode
            isPlayingRingtone = true
            gen = playGeneration.incrementAndGet()
            registerVolumeReceiver()
        }

        try {
            if (ringtoneWakeLock == null) {
                val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
                ringtoneWakeLock = pm?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "IPDial:ringtone_wake")?.apply {
                    setReferenceCounted(false)
                }
            }
            ringtoneWakeLock?.acquire(30000L)
        } catch (t: Throwable) {
            Log.w(TAG, "Failed to acquire ringtone wake lock: ${t.message}")
        }

        ringtoneJob = scope.launch {
            try {
                val dndEnabled = runCatching { repo.dndEnabled.first() }.getOrDefault(false)
                if (dndEnabled || SipEngine.isDndActive()) {
                    Log.d(TAG, "DND active (repo=$dndEnabled), aborting ringtone/vibration")
                    withContext(Dispatchers.Main) {
                        if (playGeneration.get() == gen) stopRingtone()
                    }
                    return@launch
                }
                val ringtoneUriStr = runCatching { repo.globalRingtone.first() }.getOrNull()
                val vibrateEnabled = runCatching { repo.globalVibrate.first() }.getOrDefault(true)

                withContext(Dispatchers.Main) {
                    if (!isGenerationActive(gen) || ringtone?.isPlaying == true || mediaPlayer?.isPlaying == true) {
                        return@withContext
                    }

                    if (ringerMode == AudioManager.RINGER_MODE_NORMAL && ringtoneUriStr != "silent") {
                        val ringtoneUri = try {
                            if (ringtoneUriStr != null) {
                                normalizeRingtoneUri(ringtoneUriStr)
                            } else {
                                RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
                            }
                        } catch (_: Throwable) {
                            RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
                        }

                        var mp: android.media.MediaPlayer? = null
                        try {
                            synchronized(stateLock) {
                                if (!isGenerationActive(gen)) return@withContext
                                mediaPlayer?.release()
                                mediaPlayer = null
                            }
                            mp = android.media.MediaPlayer()
                            mp.setDataSource(context, ringtoneUri)
                            mp.setAudioAttributes(
                                android.media.AudioAttributes.Builder()
                                    .setUsage(android.media.AudioAttributes.USAGE_NOTIFICATION_RINGTONE)
                                    .setContentType(android.media.AudioAttributes.CONTENT_TYPE_SONIFICATION)
                                    .build()
                            )
                            mp.isLooping = true

                            withContext(Dispatchers.IO) {
                                mp.prepare()
                            }

                            var started = false
                            synchronized(stateLock) {
                                if (isGenerationActive(gen)) {
                                    mp.start()
                                    mediaPlayer = mp
                                    started = true
                                }
                            }
                            if (!started) {
                                try { mp.release() } catch (_: Throwable) {}
                                return@withContext
                            }
                        } catch (ce: CancellationException) {
                            try { mp?.release() } catch (_: Throwable) {}
                            throw ce
                        } catch (e: Throwable) {
                            Log.e(TAG, "MediaPlayer failed for ringtone, falling back to RingtoneManager", e)
                            try { mp?.release() } catch (_: Throwable) {}
                            if (!isGenerationActive(gen)) return@withContext
                            try {
                                var fallback = RingtoneManager.getRingtone(context, ringtoneUri)
                                if (fallback == null) {
                                    // Unresolvable URI (e.g. an old name-form android.resource
                                    // URI) — use a real system ringtone rather than a default
                                    // notification "ding".
                                    fallback = RingtoneManager.getRingtone(
                                        context, RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
                                    )
                                }
                                synchronized(stateLock) {
                                    if (!isGenerationActive(gen)) return@withContext
                                    ringtone = fallback
                                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                                        ringtone?.isLooping = true
                                    }
                                    ringtone?.play()
                                }
                            } catch (rtErr: Throwable) {
                                Log.e(TAG, "RingtoneManager fallback failed: ${rtErr.message}", rtErr)
                            }
                        }
                    }

                    try {
                        val shouldVibrate = vibrator?.hasVibrator() == true && (
                            ringerMode == AudioManager.RINGER_MODE_VIBRATE ||
                                (vibrateEnabled && ringerMode != AudioManager.RINGER_MODE_SILENT)
                            )
                        if (shouldVibrate) {
                            synchronized(stateLock) {
                                if (!isGenerationActive(gen)) return@withContext
                                isVibrating = true
                                val effect = VibrationEffect.createWaveform(longArrayOf(0, 800, 600), 0)
                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                    vibrator?.vibrate(
                                        effect,
                                        VibrationAttributes.createForUsage(VibrationAttributes.USAGE_RINGTONE)
                                    )
                                } else {
                                    @Suppress("DEPRECATION")
                                    val attrs = android.media.AudioAttributes.Builder()
                                        .setUsage(android.media.AudioAttributes.USAGE_NOTIFICATION_RINGTONE)
                                        .setContentType(android.media.AudioAttributes.CONTENT_TYPE_SONIFICATION)
                                        .build()
                                    @Suppress("DEPRECATION")
                                    vibrator?.vibrate(effect, attrs)
                                }
                            }
                        }
                    } catch (vibErr: Throwable) {
                        isVibrating = false
                        Log.w(TAG, "Ringtone vibration failed: ${vibErr.message}")
                    }
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Throwable) {
                Log.e(TAG, "Failed to play ringtone", e)
                synchronized(stateLock) {
                    if (playGeneration.get() == gen) {
                        isPlayingRingtone = false
                        isVibrating = false
                        unregisterVolumeReceiver()
                    }
                }
            }
        }
    }

    /** Normalizes an android.resource: URI to the numeric-resource form that
     *  MediaPlayer can actually open. Legacy name-form URIs like
     *  "android.resource://pkg/raw/name" are resolved to their resource id. */
    private fun normalizeRingtoneUri(raw: String): android.net.Uri {
        val uri = android.net.Uri.parse(raw)
        if (uri.scheme != android.content.ContentResolver.SCHEME_ANDROID_RESOURCE) return uri
        val parts = uri.pathSegments
        if (parts.isNullOrEmpty()) return uri
        val last = parts.last()
        last?.toIntOrNull()?.let { return uri }
        val name = last ?: return uri
        val id = context.resources.getIdentifier(name, "raw", uri.authority ?: context.packageName)
        if (id != 0) {
            return android.net.Uri.parse(
                android.content.ContentResolver.SCHEME_ANDROID_RESOURCE +
                    "://" + (uri.authority ?: context.packageName) + "/" + id
            )
        }
        return uri
    }

    fun stopRingtone() {
        val mpToRelease: android.media.MediaPlayer?
        val rtToStop: Ringtone?
        synchronized(stateLock) {
            playGeneration.incrementAndGet()
            ringtoneJob?.cancel()
            ringtoneJob = null
            isPlayingRingtone = false
            isVibrating = false
            unregisterVolumeReceiver()
            rtToStop = ringtone
            ringtone = null
            mpToRelease = mediaPlayer
            mediaPlayer = null
            try {
                vibrator?.cancel()
            } catch (t: Throwable) {
                Log.w(TAG, "Vibrator cancel failed: ${t.message}")
            }
        }
        try {
            ringtoneWakeLock?.let { if (it.isHeld) it.release() }
        } catch (_: Throwable) {}
        try {
            rtToStop?.stop()
        } catch (_: Throwable) {}
        try {
            mpToRelease?.stop()
        } catch (_: Throwable) {}
        try {
            mpToRelease?.release()
        } catch (_: Throwable) {}
    }
}
