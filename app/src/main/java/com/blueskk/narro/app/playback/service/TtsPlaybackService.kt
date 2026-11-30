package com.blueskk.narro.app.playback.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.IBinder
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import android.support.v4.media.session.MediaSessionCompat
import android.support.v4.media.session.PlaybackStateCompat
import com.blueskk.narro.app.MainActivity
import com.blueskk.narro.app.NarroApplication
import com.blueskk.narro.app.R
import com.blueskk.narro.app.domain.model.Document
import com.blueskk.narro.app.domain.model.ReadingPosition
import com.blueskk.narro.app.playback.model.PlaybackSnapshot
import com.blueskk.narro.app.playback.model.PlaybackStateStore
import com.blueskk.narro.app.playback.model.PlaybackStatus
import java.util.Locale
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import com.blueskk.narro.app.playback.model.speechChunks
import com.blueskk.narro.app.playback.model.isAfter
import com.blueskk.narro.app.playback.model.PlaybackWork
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

class TtsPlaybackService : Service(), TextToSpeech.OnInitListener {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val repository by lazy { (application as NarroApplication).graph.documents }
    private val settings by lazy { (application as NarroApplication).graph.settings }
    private val audioManager by lazy { getSystemService(AudioManager::class.java) }
    private lateinit var mediaSession: MediaSessionCompat
    private var tts: TextToSpeech? = null
    private var initialized = false
    private var pendingStart: StartRequest? = null
    private var activeDocument: Document? = null
    private var currentSessionId: String? = null
    private var currentPosition = ReadingPosition(0, 0)
    private var speechRate = 1.0f
    private var pauseReason: PlaybackStatus? = null
    private val playbackWork = PlaybackWork(scope)
    private var latestStartId = 0
    private var highestQueuedSegment = -1
    private val utterances = ConcurrentHashMap<String, UtteranceMeta>()
    private val queueMutex = Mutex()

    private val focusListener = AudioManager.OnAudioFocusChangeListener { change ->
        when (change) {
            AudioManager.AUDIOFOCUS_GAIN -> if (pauseReason == PlaybackStatus.PAUSED_BY_FOCUS) resumeInternal()
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT,
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> pauseInternal(PlaybackStatus.PAUSED_BY_FOCUS)
            AudioManager.AUDIOFOCUS_LOSS -> stopAndSave()
        }
    }

    private val noisyReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == AudioManager.ACTION_AUDIO_BECOMING_NOISY) stopAndSave()
        }
    }

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
        mediaSession = MediaSessionCompat(this, "NarroPlayback").apply {
            setCallback(
                object : MediaSessionCompat.Callback() {
                    override fun onPlay() = resumeInternal()
                    override fun onPause() = pauseInternal(PlaybackStatus.PAUSED_BY_USER)
                    override fun onStop() = stopAndSave()
                },
            )
            isActive = true
        }
        ContextCompat.registerReceiver(
            this,
            noisyReceiver,
            IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY),
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
        tts = TextToSpeech(this, this)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        latestStartId = startId
        when (intent?.action) {
            ACTION_PLAY -> {
                val documentId = intent.getStringExtra(EXTRA_DOCUMENT_ID) ?: return START_NOT_STICKY
                val request = StartRequest(
                    documentId = documentId,
                    sentenceIndex = intent.getIntExtra(EXTRA_SENTENCE_INDEX, 0),
                    characterOffset = intent.getLongExtra(EXTRA_CHARACTER_OFFSET, 0),
                    speechRate = intent.getFloatExtra(EXTRA_SPEECH_RATE, 1f),
                )
                startForeground(NOTIFICATION_ID, buildNotification(PlaybackStatus.INITIALIZING, "Narro"))
                if (initialized) startDocument(request) else {
                    pendingStart = request
                    PlaybackStateStore.set(PlaybackSnapshot(documentId = documentId,
                        status = PlaybackStatus.INITIALIZING,
                        position = ReadingPosition(request.sentenceIndex, request.characterOffset)))
                }
            }
            ACTION_PAUSE -> pauseInternal(PlaybackStatus.PAUSED_BY_USER)
            ACTION_RESUME -> resumeInternal()
            ACTION_TOGGLE -> if (PlaybackStateStore.state.value.status == PlaybackStatus.PLAYING) {
                pauseInternal(PlaybackStatus.PAUSED_BY_USER)
            } else {
                resumeInternal()
            }
            ACTION_STOP_SAVE -> stopAndSave()
        }
        return START_NOT_STICKY
    }

    override fun onInit(status: Int) {
        scope.launch {
            initialized = status == TextToSpeech.SUCCESS
            if (!initialized) {
                fail("tts_init")
                return@launch
            }
            tts?.setOnUtteranceProgressListener(listener)
            pendingStart?.also(::startDocument)
            pendingStart = null
        }
    }

    private fun cancelPlaybackWork() {
        playbackWork.cancel()
        currentSessionId = null
    }

    private fun launchPlayback(block: suspend CoroutineScope.() -> Unit) {
        playbackWork.launch {
            try {
                block()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                fail("document_read")
            }
        }
    }

    private fun canQueue(session: String, documentId: String): Boolean =
        currentSessionId == session && activeDocument?.id == documentId &&
            PlaybackStateStore.state.value.status == PlaybackStatus.PLAYING

    private fun startDocument(request: StartRequest) {
        cancelPlaybackWork()
        tts?.stop()
        utterances.clear()
        activeDocument = null
        val session = UUID.randomUUID().toString()
        currentSessionId = session
        currentPosition = ReadingPosition(request.sentenceIndex, request.characterOffset)
        speechRate = request.speechRate.coerceIn(0.5f, 2f)
        pauseReason = null
        highestQueuedSegment = -1
        PlaybackStateStore.set(PlaybackSnapshot(sessionId = session, documentId = request.documentId,
            status = PlaybackStatus.INITIALIZING, position = currentPosition))
        launchPlayback {
            val document = repository.getDocument(request.documentId)
            if (document == null) {
                fail("document_missing")
                return@launchPlayback
            }
            activeDocument = document
            if (!configureVoice(document)) {
                fail("tts_language")
                return@launchPlayback
            }
            tts?.setSpeechRate(speechRate)
            if (!requestAudioFocus()) {
                fail("audio_focus")
                return@launchPlayback
            }
            val segmentIndex = repository.findSegmentIndex(document.id, request.sentenceIndex)
            highestQueuedSegment = segmentIndex - 1
            PlaybackStateStore.update { it.copy(documentName = document.displayName, status = PlaybackStatus.PLAYING) }
            updateNotification(PlaybackStatus.PLAYING)
            queueFrom(session, segmentIndex, currentPosition, firstQueue = true)
        }
    }

    private suspend fun queueFrom(session: String, segmentIndex: Int, position: ReadingPosition, firstQueue: Boolean) {
        queueMutex.withLock {
            val document = activeDocument ?: return@withLock
            var nextIndex = segmentIndex
            var queueMode = if (firstQueue) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD
            while (canQueue(session, document.id)) {
                val window = repository.loadSegmentWindow(document.id, nextIndex)
                // A pause/stop/new document can arrive while the file is being loaded.
                if (!canQueue(session, document.id)) return@withLock
                val pending = window.filter { it.index >= nextIndex && it.index > highestQueuedSegment }
                if (pending.isEmpty()) {
                    if (utterances.isEmpty()) completeDocument(session, document)
                    return@withLock
                }
                var added = false
                for (segment in pending) {
                    val chunks = speechChunks(segment, minOf(MAX_UTTERANCE, TextToSpeech.getMaxSpeechInputLength()))
                        .filter { it.isAfter(position) }
                    for (chunk in chunks) {
                        val id = "$session:${segment.index}:${UUID.randomUUID()}"
                        utterances[id] = UtteranceMeta(session, chunk.start, chunk.end)
                        if (tts?.speak(chunk.text, queueMode, null, id) != TextToSpeech.SUCCESS) {
                            utterances.remove(id)
                            fail("tts_speak")
                            return@withLock
                        }
                        queueMode = TextToSpeech.QUEUE_ADD
                        added = true
                    }
                    highestQueuedSegment = maxOf(highestQueuedSegment, segment.index)
                }
                if (added) return@withLock
                nextIndex = highestQueuedSegment + 1
                if (nextIndex >= document.totalSegmentCount) {
                    if (utterances.isEmpty()) completeDocument(session, document)
                    return@withLock
                }
            }
        }
    }

    // Android TTS callbacks may arrive on binder threads. Serialize every state change on Main.
    private val listener = object : UtteranceProgressListener() {
        override fun onStart(utteranceId: String?) {
            scope.launch {
                val meta = utteranceId?.let(utterances::get) ?: return@launch
                if (meta.sessionId != currentSessionId) return@launch
                currentPosition = meta.start
                PlaybackStateStore.update { it.copy(position = currentPosition) }
            }
        }

        override fun onDone(utteranceId: String?) {
            scope.launch {
                val meta = utteranceId?.let(utterances::remove) ?: return@launch
                if (meta.sessionId != currentSessionId) return@launch
                currentPosition = meta.end
                PlaybackStateStore.update { it.copy(position = currentPosition) }
                if (utterances.size <= PRELOAD_THRESHOLD) {
                    val session = meta.sessionId
                    launchPlayback {
                        val document = activeDocument ?: return@launchPlayback
                        if (!canQueue(session, document.id)) return@launchPlayback
                        val next = highestQueuedSegment + 1
                        if (next < document.totalSegmentCount) {
                            queueFrom(session, next, currentPosition, firstQueue = false)
                        } else if (utterances.isEmpty()) {
                            completeDocument(session, document)
                        }
                    }
                }
            }
        }

        override fun onError(utteranceId: String?) {
            scope.launch {
                if (utteranceId?.let(utterances::get)?.sessionId == currentSessionId && currentSessionId != null) {
                    fail("tts_playback")
                }
            }
        }

        override fun onError(utteranceId: String?, errorCode: Int) = onError(utteranceId)
    }

    private fun pauseInternal(reason: PlaybackStatus) {
        if (PlaybackStateStore.state.value.status != PlaybackStatus.PLAYING) return
        cancelPlaybackWork()
        tts?.stop()
        utterances.clear()
        pauseReason = reason
        PlaybackStateStore.update { it.copy(sessionId = null, status = reason) }
        updateNotification(reason)
    }

    private fun resumeInternal() {
        val document = activeDocument ?: return
        if (PlaybackStateStore.state.value.status !in setOf(PlaybackStatus.PAUSED_BY_USER, PlaybackStatus.PAUSED_BY_FOCUS)) return
        if (!requestAudioFocus()) return
        cancelPlaybackWork()
        pauseReason = null
        val session = UUID.randomUUID().toString()
        currentSessionId = session
        highestQueuedSegment = -1
        PlaybackStateStore.update { it.copy(sessionId = session, status = PlaybackStatus.PLAYING) }
        updateNotification(PlaybackStatus.PLAYING)
        launchPlayback {
            val segment = repository.findSegmentIndex(document.id, currentPosition.sentenceIndex)
            queueFrom(session, segment, currentPosition, firstQueue = true)
        }
    }

    private fun stopAndSave() {
        val document = activeDocument
        val position = currentPosition
        val stoppingStartId = latestStartId
        pendingStart = null
        activeDocument = null
        cancelPlaybackWork()
        tts?.stop()
        utterances.clear()
        abandonAudioFocus()
        PlaybackStateStore.update { it.copy(sessionId = null, status = PlaybackStatus.STOPPED) }
        scope.launch {
            try {
                if (document != null) repository.saveConfirmedPosition(document.id, position)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                if (latestStartId == stoppingStartId) {
                    PlaybackStateStore.update { it.copy(status = PlaybackStatus.ERROR, error = "position_save") }
                }
            } finally {
                // An old save must never stop a newer playback request.
                if (latestStartId == stoppingStartId) stopServiceNow()
            }
        }
    }

    private suspend fun completeDocument(session: String, document: Document) {
        if (!canQueue(session, document.id)) return
        val completed = ReadingPosition(document.totalSentenceCount, document.totalCharacterCount)
        repository.saveConfirmedPosition(document.id, completed)
        if (!canQueue(session, document.id)) return
        currentPosition = completed
        currentSessionId = null
        abandonAudioFocus()
        PlaybackStateStore.update { it.copy(sessionId = null, status = PlaybackStatus.COMPLETED, position = completed) }
        stopServiceNow()
    }

    private fun fail(error: String) {
        pendingStart = null
        cancelPlaybackWork()
        tts?.stop()
        utterances.clear()
        abandonAudioFocus()
        PlaybackStateStore.update { it.copy(sessionId = null, status = PlaybackStatus.ERROR, error = error) }
        stopServiceNow()
    }

    private suspend fun configureVoice(document: Document): Boolean {
        val engine = tts ?: return false
        val preference = settings.settings.first()
        val localeTag = preference.voiceLocaleTag ?: document.speechLocaleTag
        val voice = engine.voices?.firstOrNull {
            it.name == preference.voiceName && !it.features.orEmpty().contains(TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED)
        }
        val preferredApplied = voice != null && engine.setVoice(voice) == TextToSpeech.SUCCESS
        val configured = preferredApplied || engine.setLanguage(Locale.forLanguageTag(localeTag)) >= TextToSpeech.LANG_AVAILABLE
        if (!configured) return false
        repository.setSpeechLocale(document.id, engine.voice?.locale?.toLanguageTag() ?: localeTag)
        if (preference.voiceName != null && !preferredApplied) {
            settings.setVoice(null, localeTag)
            PlaybackStateStore.update { it.copy(warning = "voice_fallback") }
        }
        return true
    }

    private fun requestAudioFocus(): Boolean {
        val result = audioManager.requestAudioFocus(audioFocusRequest)
        return result == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
    }

    private fun abandonAudioFocus() {
        audioManager.abandonAudioFocusRequest(audioFocusRequest)
    }

    private val audioFocusRequest: AudioFocusRequest by lazy {
        AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build(),
            )
            .setOnAudioFocusChangeListener(focusListener)
            .setWillPauseWhenDucked(true)
            .build()
    }

    private fun buildNotification(status: PlaybackStatus, documentName: String): Notification {
        val paused = status != PlaybackStatus.PLAYING
        val toggleAction = if (paused) ACTION_RESUME else ACTION_PAUSE
        val toggleIcon = if (paused) android.R.drawable.ic_media_play else android.R.drawable.ic_media_pause
        val toggleLabel = getString(if (paused) R.string.play else R.string.pause)
        val toggle = PendingIntent.getService(
            this,
            1,
            Intent(this, TtsPlaybackService::class.java).setAction(toggleAction),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val stop = PendingIntent.getService(
            this,
            2,
            Intent(this, TtsPlaybackService::class.java).setAction(ACTION_STOP_SAVE),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val open = PendingIntent.getActivity(
            this,
            3,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val title = if (paused) getString(R.string.notification_paused, documentName)
        else getString(R.string.notification_playing, documentName)
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_media_play)
            .setContentTitle(title)
            .setContentText(getString(R.string.app_name))
            .setContentIntent(open)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setOnlyAlertOnce(true)
            .setOngoing(true)
            .addAction(toggleIcon, toggleLabel, toggle)
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, getString(R.string.stop), stop)
            .setStyle(
                androidx.media.app.NotificationCompat.MediaStyle()
                    .setMediaSession(mediaSession.sessionToken)
                    .setShowActionsInCompactView(0, 1),
            )
            .build()
    }

    private fun updateNotification(status: PlaybackStatus) {
        val name = activeDocument?.displayName ?: "Narro"
        getSystemService(NotificationManager::class.java)
            .notify(NOTIFICATION_ID, buildNotification(status, name))
        updateMediaSession(status)
    }

    private fun updateMediaSession(status: PlaybackStatus) {
        val playbackState = when (status) {
            PlaybackStatus.PLAYING -> PlaybackStateCompat.STATE_PLAYING
            PlaybackStatus.PAUSED_BY_USER, PlaybackStatus.PAUSED_BY_FOCUS -> PlaybackStateCompat.STATE_PAUSED
            PlaybackStatus.COMPLETED -> PlaybackStateCompat.STATE_STOPPED
            else -> PlaybackStateCompat.STATE_NONE
        }
        mediaSession.setPlaybackState(
            PlaybackStateCompat.Builder()
                .setActions(
                    PlaybackStateCompat.ACTION_PLAY or
                        PlaybackStateCompat.ACTION_PAUSE or
                        PlaybackStateCompat.ACTION_STOP,
                )
                .setState(playbackState, PlaybackStateCompat.PLAYBACK_POSITION_UNKNOWN, 1f)
                .build(),
        )
    }

    private fun createNotificationChannel() {
        val channel = NotificationChannel(
            CHANNEL_ID,
            getString(R.string.notification_channel_name),
            NotificationManager.IMPORTANCE_LOW,
        ).apply { description = getString(R.string.notification_channel_description) }
        getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
    }

    private fun stopServiceNow() {
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        stopAndSave()
        super.onTaskRemoved(rootIntent)
    }

    override fun onDestroy() {
        currentSessionId = null
        pendingStart = null
        playbackWork.close()
        abandonAudioFocus()
        runCatching { unregisterReceiver(noisyReceiver) }
        mediaSession.release()
        tts?.shutdown()
        scope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private data class StartRequest(
        val documentId: String,
        val sentenceIndex: Int,
        val characterOffset: Long,
        val speechRate: Float,
    )

    private data class UtteranceMeta(
        val sessionId: String,
        val start: ReadingPosition,
        val end: ReadingPosition,
    )

    companion object {
        private const val CHANNEL_ID = "narro_playback"
        private const val NOTIFICATION_ID = 1001
        private const val MAX_UTTERANCE = 3_000
        private const val PRELOAD_THRESHOLD = 3
        const val ACTION_PLAY = "com.blueskk.narro.app.action.PLAY"
        const val ACTION_PAUSE = "com.blueskk.narro.app.action.PAUSE"
        const val ACTION_RESUME = "com.blueskk.narro.app.action.RESUME"
        const val ACTION_TOGGLE = "com.blueskk.narro.app.action.TOGGLE"
        const val ACTION_STOP_SAVE = "com.blueskk.narro.app.action.STOP_SAVE"
        const val EXTRA_DOCUMENT_ID = "document_id"
        const val EXTRA_SENTENCE_INDEX = "sentence_index"
        const val EXTRA_CHARACTER_OFFSET = "character_offset"
        const val EXTRA_SPEECH_RATE = "speech_rate"

        fun play(
            context: Context,
            documentId: String,
            position: ReadingPosition,
            speechRate: Float,
        ) {
            val intent = Intent(context, TtsPlaybackService::class.java)
                .setAction(ACTION_PLAY)
                .putExtra(EXTRA_DOCUMENT_ID, documentId)
                .putExtra(EXTRA_SENTENCE_INDEX, position.sentenceIndex)
                .putExtra(EXTRA_CHARACTER_OFFSET, position.characterOffset)
                .putExtra(EXTRA_SPEECH_RATE, speechRate)
            ContextCompat.startForegroundService(context, intent)
        }

        fun command(context: Context, action: String) {
            context.startService(Intent(context, TtsPlaybackService::class.java).setAction(action))
        }
    }
}

internal fun utteranceStartPosition(
    sentenceIndex: Int,
    characterOffset: Long,
): ReadingPosition = ReadingPosition(sentenceIndex, characterOffset)
