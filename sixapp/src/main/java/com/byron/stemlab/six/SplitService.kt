package com.byron.stemlab.six

import android.app.*
import android.content.Intent
import android.os.*

class SplitService : Service() {
    private val session get() = (application as SixApp).session
    private val manager get() = getSystemService(NotificationManager::class.java)!!
    private val handler = Handler(Looper.getMainLooper())
    private var wake: PowerManager.WakeLock? = null
    private var running = false

    override fun onBind(intent: Intent?) = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (running) return START_NOT_STICKY
        try {
            val uri = requireNotNull(intent?.data)
            manager.createNotificationChannel(NotificationChannel(
                "split", "六轨分轨", NotificationManager.IMPORTANCE_LOW))
            startForeground(42, notification())
            wake = getSystemService(PowerManager::class.java)!!
                .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "StemLab:Split")
            wake?.acquire(6 * 60 * 60 * 1000L)
            session.wakeLock=wake
            running = true
            session.begin(uri) { finishJob() }
            handler.postDelayed(refresh, 1000L)
        } catch (e: Exception) {
            session.startFailed(e)
            finishJob()
        }
        return START_NOT_STICKY
    }

    private val refresh = object : Runnable {
        override fun run() {
            if (!running) return
            if (manager.areNotificationsEnabled()) {
                try { manager.notify(42, notification()) }
                catch (_: SecurityException) { /* Permission revoked during the job. */ }
            }
            handler.postDelayed(this, 1000L)
        }
    }

    private fun notification(): Notification {
        val open = Intent(this, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        val percent = if (session.inferring && !session.cancelled)
            (Native.progress() * 100).toInt().coerceIn(0, 100) else null
        return Notification.Builder(this, "split")
            .setSmallIcon(android.R.drawable.stat_notify_sync)
            .setContentTitle(if(session.cloudRunning) "StemLab Six · 云端分轨" else "StemLab Six · 本地分轨")
            .setContentText(percent?.let { "六轨推理 $it% · 点按返回" } ?: session.status)
            .setProgress(100, percent ?: 0, percent == null)
            .setOnlyAlertOnce(true).setOngoing(true)
            .setContentIntent(PendingIntent.getActivity(this, 0, open, PendingIntent.FLAG_IMMUTABLE))
            .build()
    }

    private fun releaseResources() {
        running = false
        handler.removeCallbacks(refresh)
        wake?.let { if (it.isHeld) it.release() }
        session.wakeLock=null
        wake = null
    }

    private fun finishJob() {
        releaseResources()
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        if (running) session.cancel()
        releaseResources()
        super.onDestroy()
    }
}
