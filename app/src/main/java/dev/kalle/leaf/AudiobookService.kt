package dev.kalle.leaf

import android.app.*
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.MediaMetadata
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.*
import kotlinx.coroutines.*
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.collectLatest

/** Media controls and a CPU wake lock keep local synthesis and playback alive with the screen off. */
class AudiobookService: Service() {
    private val scope=CoroutineScope(SupervisorJob()+Dispatchers.Main.immediate)
    private lateinit var audiobook: Audiobook
    private lateinit var session: MediaSession
    private lateinit var wake: PowerManager.WakeLock
    private var observer: Job?=null
    override fun onCreate() {
        super.onCreate()
        AppLanguage.load(this)
        audiobook=Audiobook.get(this)
        updateChannel(this, create = true)
        wake=getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK,"Readwing:Audiobook").apply { setReferenceCounted(false) }
        session=MediaSession(this,"Readwing audiobook").apply {
            setSessionActivity(openBook())
            setCallback(object: MediaSession.Callback() {
                override fun onPlay()=audiobook.resume()
                override fun onPause()=audiobook.pause()
                override fun onStop()=audiobook.stop()
                override fun onRewind()=audiobook.seek(-30)
                override fun onFastForward()=audiobook.seek(30)
                override fun onSkipToPrevious()=audiobook.seek(-30)
                override fun onSkipToNext()=audiobook.seek(30)
            })
            isActive=true
        }
    }
    override fun onStartCommand(intent: Intent?,flags: Int,startId: Int): Int {
        // Foreground status must precede requesting audio focus on Android 15+.
        foreground(audiobook.state.value)
        when(intent?.action) {
            "pause" -> audiobook.pause()
            "play" -> audiobook.resumeForeground()
            "back" -> audiobook.seek(-30)
            "forward" -> audiobook.seek(30)
            "stop" -> audiobook.stop()
            else -> audiobook.beginForeground()
        }
        if(observer==null) observer=scope.launch {
            audiobook.controls.combine(snapshotFlow { AppLanguage.locale }) { state, _ -> state }.collectLatest { state ->
                if(!state.active) {
                    if(wake.isHeld) wake.release()
                    // Let an immediate replacement session reuse this service without a teardown race.
                    delay(250)
                    stopForeground(STOP_FOREGROUND_REMOVE); stopSelf(); return@collectLatest
                }
                if(!state.paused && !wake.isHeld) wake.acquire()
                if(state.paused && wake.isHeld) wake.release()
                val code=when { state.paused -> PlaybackState.STATE_PAUSED; state.preparing -> PlaybackState.STATE_BUFFERING; else -> PlaybackState.STATE_PLAYING }
                session.setMetadata(MediaMetadata.Builder().putString(MediaMetadata.METADATA_KEY_TITLE,state.title).build())
                session.setPlaybackState(PlaybackState.Builder().setActions(PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PAUSE or
                    PlaybackState.ACTION_PLAY_PAUSE or PlaybackState.ACTION_STOP or PlaybackState.ACTION_REWIND or PlaybackState.ACTION_FAST_FORWARD or
                    PlaybackState.ACTION_SKIP_TO_PREVIOUS or PlaybackState.ACTION_SKIP_TO_NEXT)
                    .setState(code,PlaybackState.PLAYBACK_POSITION_UNKNOWN,if(state.paused) 0f else 1f).build())
                foreground(state)
            }
        }
        return START_NOT_STICKY
    }
    private fun foreground(state: AudiobookState) {
        if(Build.VERSION.SDK_INT>=29) startForeground(ID,notification(state),ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
        else startForeground(ID,notification(state))
    }
    private fun openBook(): PendingIntent=PendingIntent.getActivity(this,0,Intent(this,MainActivity::class.java)
        .setAction("dev.kalle.leaf.OPEN_PASSAGE").putExtra("reading_book",audiobook.state.value.bookId)
        .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    private fun action(name: String)=PendingIntent.getService(this,name.hashCode(),Intent(this,AudiobookService::class.java).setAction(name),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    private fun notification(state: AudiobookState): Notification=Notification.Builder(this,CHANNEL)
        .setSmallIcon(R.drawable.ic_audio).setContentTitle(state.title.ifBlank { "Audiobook".ui() }).setContentText(state.message?.messageText())
        .setContentIntent(openBook()).setOnlyAlertOnce(true).setOngoing(!state.paused).setVisibility(Notification.VISIBILITY_PUBLIC)
        .addAction(Notification.Action.Builder(android.R.drawable.ic_media_rew,"Back about 30 seconds".ui(),action("back")).build())
        .addAction(Notification.Action.Builder(if(state.paused) android.R.drawable.ic_media_play else android.R.drawable.ic_media_pause,
            if(state.paused) "Play".ui() else "Pause".ui(),action(if(state.paused) "play" else "pause")).build())
        .addAction(Notification.Action.Builder(android.R.drawable.ic_media_ff,"Forward about 30 seconds".ui(),action("forward")).build())
        .addAction(Notification.Action.Builder(android.R.drawable.ic_menu_close_clear_cancel,"Stop".ui(),action("stop")).build())
        .setDeleteIntent(action("stop"))
        .setStyle(Notification.MediaStyle().setMediaSession(session.sessionToken).setShowActionsInCompactView(0,1,2)).build()
    override fun onDestroy() {
        observer?.cancel(); scope.cancel(); if(wake.isHeld) wake.release(); session.release()
        if(audiobook.state.value.active) audiobook.stop()
        super.onDestroy()
    }
    override fun onBind(intent: Intent?)=null
    companion object {
        private const val CHANNEL = "audiobook"
        private const val ID = 31

        internal fun updateChannel(context: android.content.Context, create: Boolean) {
            val manager = context.getSystemService(NotificationManager::class.java)
            if (create || manager.getNotificationChannel(CHANNEL) != null) {
                manager.createNotificationChannel(NotificationChannel(CHANNEL, "Audiobook playback".ui(), NotificationManager.IMPORTANCE_LOW))
            }
        }
    }
}
