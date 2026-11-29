package app.cleanswap

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.ComponentName
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaMetadata
import android.media.MediaPlayer
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper

/** Следит за плеером и вместо выбранных треков играет файлы пользователя. */
class SwapService : Service() {

    companion object {
        const val ACTION_STOP = "app.cleanswap.STOP"
        private const val CHANNEL = "swap"
        private const val ID = 1

        /** Что играет в отслеживаемом плеере: (исполнитель, название). */
        @Volatile
        var current: Pair<String, String>? = null
    }

    private lateinit var sessions: MediaSessionManager
    private lateinit var audio: AudioManager
    private var controller: MediaController? = null
    private var player: MediaPlayer? = null
    private var handledKey: String? = null
    private var pauseSeen = false
    private var listening = false

    private val attributes = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_MEDIA)
        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
        .build()

    private val focus by lazy {
        AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
            .setAudioAttributes(attributes)
            .setOnAudioFocusChangeListener { change ->
                // Звонок или другой плеер: убираем свой звук.
                if (change < 0) stopReplacement()
            }
            .build()
    }

    private val sessionsListener =
        MediaSessionManager.OnActiveSessionsChangedListener { attach(it.orEmpty()) }

    private val callback = object : MediaController.Callback() {
        override fun onMetadataChanged(metadata: MediaMetadata?) = evaluate()
        override fun onPlaybackStateChanged(state: PlaybackState?) = evaluate()
        override fun onSessionDestroyed() {
            stopReplacement()
            controller = null
            current = null
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        sessions = getSystemService(MediaSessionManager::class.java)
        audio = getSystemService(AudioManager::class.java)
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL, "Подмена треков", NotificationManager.IMPORTANCE_LOW)
        )
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopSelf()
            return START_NOT_STICKY
        }
        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(ID, notification("Ожидаю трек"),
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
        } else {
            startForeground(ID, notification("Ожидаю трек"))
        }
        if (!listening) {
            val component = ComponentName(this, MediaAccessService::class.java)
            try {
                sessions.addOnActiveSessionsChangedListener(
                    sessionsListener, component, Handler(Looper.getMainLooper()))
                listening = true
                attach(sessions.getActiveSessions(component))
            } catch (e: SecurityException) {
                Rules.log(this, "Нет доступа к уведомлениям")
                stopSelf()
            }
        }
        return START_NOT_STICKY
    }

    private fun attach(list: List<MediaController>) {
        val target = list.firstOrNull { it.packageName == Rules.player(this) }
        if (target?.sessionToken == controller?.sessionToken) return
        controller?.unregisterCallback(callback)
        stopReplacement()
        controller = target
        handledKey = null
        current = null
        target?.registerCallback(callback, Handler(Looper.getMainLooper()))
        evaluate()
    }

    private fun evaluate() {
        val c = controller ?: return
        val meta = c.metadata ?: return
        val title = meta.getString(MediaMetadata.METADATA_KEY_TITLE) ?: return
        val artist = meta.getString(MediaMetadata.METADATA_KEY_ARTIST)
            ?: meta.getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST) ?: ""
        current = artist to title
        val key = Matcher.normalize(artist) + "|" + Matcher.normalize(title)
        val state = c.playbackState?.state

        if (key == handledKey) {
            if (player != null) {
                if (state == PlaybackState.STATE_PAUSED) pauseSeen = true
                // Пользователь сам снова включил оригинал.
                else if (state == PlaybackState.STATE_PLAYING && pauseSeen) stopReplacement()
            }
            return
        }

        // Сменился трек.
        stopReplacement()
        handledKey = null
        if (state != PlaybackState.STATE_PLAYING) return
        val rule = Matcher.find(Rules.load(this), artist, title) ?: return
        handledKey = key
        play(rule, "$artist — $title")
    }

    private fun play(rule: Rule, name: String) {
        val mp = MediaPlayer()
        try {
            mp.setAudioAttributes(attributes)
            mp.setDataSource(this, Uri.parse(rule.uri))
            mp.prepare()
        } catch (e: Exception) {
            mp.release()
            Rules.log(this, "Не открылся файл: $name")
            return
        }
        if (audio.requestAudioFocus(focus) != AudioManager.AUDIOFOCUS_REQUEST_GRANTED) {
            mp.release()
            Rules.log(this, "Система не дала включить звук: $name")
            return
        }
        mp.setOnCompletionListener {
            stopReplacement()
            controller?.transportControls?.skipToNext()
            controller?.transportControls?.play()
        }
        pauseSeen = false
        player = mp
        controller?.transportControls?.pause()
        mp.start()
        Rules.log(this, "Заменён: $name")
        update("Играет замена: $name")
    }

    private fun stopReplacement() {
        val mp = player ?: return
        player = null
        mp.release()
        audio.abandonAudioFocusRequest(focus)
        update("Ожидаю трек")
    }

    private fun update(text: String) {
        getSystemService(NotificationManager::class.java).notify(ID, notification(text))
    }

    private fun notification(text: String): Notification {
        val stop = PendingIntent.getService(
            this, 0, Intent(this, SwapService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE)
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        return Notification.Builder(this, CHANNEL)
            .setSmallIcon(android.R.drawable.ic_media_play)
            .setContentTitle("CleanSwap")
            .setContentText(text)
            .setContentIntent(open)
            .setOngoing(true)
            .addAction(Notification.Action.Builder(null, "Выключить", stop).build())
            .build()
    }

    override fun onDestroy() {
        if (listening) sessions.removeOnActiveSessionsChangedListener(sessionsListener)
        controller?.unregisterCallback(callback)
        stopReplacement()
        current = null
        super.onDestroy()
    }
}
