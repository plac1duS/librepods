/*
    LibrePods - AirPods liberated from Apple’s ecosystem
    Copyright (C) 2025 LibrePods contributors

    This program is free software: you can redistribute it and/or modify
    it under the terms of the GNU General Public License as published by
    the Free Software Foundation, either version 3 of the License, or
    any later version.
*/

package me.kavishdevar.librepods.services

import android.app.KeyguardManager
import android.app.Notification
import android.app.NotificationManager
import android.bluetooth.BluetoothSocket
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.Parcelable
import android.os.SystemClock
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.util.Log
import me.kavishdevar.librepods.bluetooth.BluetoothConnectionManager
import me.kavishdevar.librepods.data.AirPodsNotifications
import me.kavishdevar.librepods.notifications.AnnouncementAppFilter
import me.kavishdevar.librepods.notifications.AnnouncementAppPreferences
import me.kavishdevar.librepods.notifications.LatestNotificationAnnouncementQueue
import me.kavishdevar.librepods.notifications.NotificationAnnouncement
import me.kavishdevar.librepods.notifications.NotificationAnnouncementFormatter
import me.kavishdevar.librepods.notifications.NotificationAnnouncementPlayback
import me.kavishdevar.librepods.notifications.NotificationAnnouncementRoutePolicy
import me.kavishdevar.librepods.notifications.NotificationAnnouncementRoutePolicy.Output
import java.util.Locale

class NotificationAnnouncementService : NotificationListenerService() {
    private val handler = Handler(Looper.getMainLooper())
    private val pendingAnnouncements = LatestNotificationAnnouncementQueue(
        MAX_PENDING_CONVERSATIONS
    )
    private val recentAnnouncements = LinkedHashMap<String, Long>()
    private val audioAttributes = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_ASSISTANCE_ACCESSIBILITY)
        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
        .build()

    private val audioFocusRequest: AudioFocusRequest by lazy {
        AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
            .setAudioAttributes(audioAttributes)
            .setAcceptsDelayedFocusGain(false)
            .setOnAudioFocusChangeListener { change ->
                trace("audio_focus_changed", "change=$change")
                if (audioFocusHeld &&
                    (change == AudioManager.AUDIOFOCUS_LOSS || change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT)
                ) {
                    cancelPlayback()
                }
            }
            .build()
    }

    private lateinit var keyguardManager: KeyguardManager
    private lateinit var audioManager: AudioManager
    private val preferences by lazy { getSharedPreferences(PREFERENCES_NAME, MODE_PRIVATE) }
    private var appFilter = AnnouncementAppFilter()
    private var textToSpeech: TextToSpeech? = null
    private var ttsReady = false
    private var listenerConnected = false
    private var ttsGeneration = 0
    private var preferSystemEngine = false
    private var initTimeout: Runnable? = null
    private var utteranceSequence = 0L
    private var activeUtteranceId: String? = null
    private var activeAnnouncement: NotificationAnnouncement? = null
    private var announcementSocket: BluetoothSocket? = null
    private var speechStarted = false
    private var audioFocusHeld = false
    private var pendingFlushScheduled = false
    private val pendingFlush = Runnable {
        pendingFlushScheduled = false
        flushPendingAnnouncements()
    }
    private val speechTimeout = Runnable {
        val id = activeUtteranceId ?: return@Runnable
        Log.w(TAG, "Speech timed out, resetting engine and restoring audio focus")
        finishUtterance(id, "timeout", resetEngine = true)
    }
    private val routeReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action == AirPodsNotifications.AIRPODS_DISCONNECTED &&
                announcementSocket === BluetoothConnectionManager.aacpSocket
            ) return
            announcementSocket = null
            recentAnnouncements.clear()
            if (activeAnnouncement != null || pendingAnnouncements.size() > 0) {
                trace("playback_cancelled", "reason=${intent.action}")
                cancelPlayback()
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        keyguardManager = getSystemService(KeyguardManager::class.java)
        audioManager = getSystemService(AudioManager::class.java)
        appFilter = AnnouncementAppPreferences.read(preferences)
        preferences.registerOnSharedPreferenceChangeListener(preferenceListener)
        registerReceiver(routeReceiver, IntentFilter().apply {
            addAction(Intent.ACTION_USER_PRESENT)
            addAction(AudioManager.ACTION_AUDIO_BECOMING_NOISY)
            addAction(AirPodsNotifications.AIRPODS_DISCONNECTED)
        }, RECEIVER_NOT_EXPORTED)
        trace("service_created", "featureEnabled=${announcementsEnabled()}")
    }

    override fun onListenerConnected() {
        super.onListenerConnected()
        listenerConnected = true
        val enabled = announcementsEnabled()
        trace("listener_connected", "featureEnabled=$enabled")
        if (!enabled) {
            releaseListenerBinding()
            return
        }
        initializeTextToSpeech(preferredEnginePackage())
    }

    private fun releaseListenerBinding() {
        // A duplicate ROM binding can arrive after an earlier unbind set the snoozed
        // flag. Clear that flag while still bound so the next unbind is not a no-op.
        trace("listener_unbound", "reason=disabled_or_user_stopped")
        listenerConnected = false
        requestRebind(ComponentName(this, NotificationAnnouncementService::class.java))
        requestUnbind()
    }

    override fun onListenerDisconnected() {
        listenerConnected = false
        stopAnnouncements()
        trace("listener_disconnected")
        super.onListenerDisconnected()
        resumeIfEnabled(this)
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        if (sbn == null || !listenerConnected || !announcementsEnabled()) return
        val notificationToken = token(sbn.key)
        ineligibilityReason(sbn)?.let { reason ->
            trace("notification_ignored", "notification=$notificationToken app=${sbn.packageName} reason=$reason")
            return
        }
        val socket = BluetoothConnectionManager.aacpSocket
        if (announcementSocket !== socket) {
            cancelPlayback()
            recentAnnouncements.clear()
            announcementSocket = socket
        }
        if (!canAnnounceNow("notification_received", notificationToken, sbn.packageName)) return

        val announcement = buildAnnouncement(sbn) ?: run {
            trace("notification_ignored", "notification=$notificationToken reason=no_speakable_content")
            return
        }
        // Listener callbacks are on the main thread. Serialize TTS callbacks here too.
        if (isDuplicate(announcement)) {
            trace("notification_ignored", "notification=$notificationToken reason=duplicate")
            return
        }
        val result = pendingAnnouncements.offer(announcement)
        trace("queue_offer", "notification=$notificationToken app=${sbn.packageName} result=$result")
        flushPendingAnnouncements()
    }

    private val preferenceListener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { prefs, key ->
        if ((key == PREFERENCE_ENABLED || key == null) && !announcementsEnabled()) {
            stopAnnouncements()
            if (listenerConnected) releaseListenerBinding()
        } else if (AnnouncementAppPreferences.isFilterKey(key)) {
            appFilter = AnnouncementAppPreferences.read(prefs)
            pendingAnnouncements.removeBlocked(appFilter)
            val active = activeAnnouncement
            if (active != null && !appFilter.allows(active.sourcePackage)) {
                textToSpeech?.stop()
                finishUtterance(activeUtteranceId, "app_filtered")
            }
        }
    }

    override fun onDestroy() {
        unregisterReceiver(routeReceiver)
        preferences.unregisterOnSharedPreferenceChangeListener(preferenceListener)
        trace("service_destroyed")
        listenerConnected = false
        stopAnnouncements()
        super.onDestroy()
    }

    private fun stopAnnouncements() {
        handler.removeCallbacksAndMessages(null)
        cancelPlayback()
        announcementSocket = null
        recentAnnouncements.clear()
        preferSystemEngine = false
        resetTextToSpeech()
    }

    private fun cancelPlayback() {
        handler.removeCallbacks(pendingFlush)
        pendingFlushScheduled = false
        pendingAnnouncements.clear()
        if (activeAnnouncement != null) textToSpeech?.stop()
        clearActiveUtterance()
    }

    private fun resetTextToSpeech() {
        ++ttsGeneration
        initTimeout?.let { handler.removeCallbacks(it) }
        initTimeout = null
        ttsReady = false
        textToSpeech?.shutdown()
        textToSpeech = null
    }

    private fun initializeTextToSpeech(enginePackage: String?) {
        if (!listenerConnected || !announcementsEnabled() || textToSpeech != null) return
        val generation = ++ttsGeneration
        trace("tts_initialization_requested", "engine=${enginePackage ?: "system_default"} generation=$generation")
        initTimeout = Runnable {
            if (generation == ttsGeneration && !ttsReady) {
                onEngineFailure(enginePackage, "timeout")
            }
        }.also { handler.postDelayed(it, TTS_INIT_TIMEOUT_MS) }

        try {
            textToSpeech = TextToSpeech(this, { status ->
                // An engine can call back before its constructor returns, or after shutdown.
                handler.post {
                    if (generation != ttsGeneration || ttsReady) return@post
                    initTimeout?.let { handler.removeCallbacks(it) }
                    initTimeout = null
                    val engine = textToSpeech ?: return@post
                    if (status != TextToSpeech.SUCCESS) {
                        onEngineFailure(enginePackage, "status_$status")
                        return@post
                    }
                    if (engine.setAudioAttributes(audioAttributes) != TextToSpeech.SUCCESS) {
                        onEngineFailure(enginePackage, "audio_attributes")
                        return@post
                    }
                    val languageResult = engine.setLanguage(Locale.SIMPLIFIED_CHINESE)
                    if (languageResult < 0 && enginePackage != null) {
                        onEngineFailure(enginePackage, "language_$languageResult")
                        return@post
                    }
                    engine.setOnUtteranceProgressListener(utteranceProgressListener)
                    ttsReady = true
                    trace("tts_ready", "engine=${engine.defaultEngine} languageResult=$languageResult")
                    flushPendingAnnouncements()
                }
            }, enginePackage)
        } catch (error: RuntimeException) {
            onEngineFailure(enginePackage, error.javaClass.simpleName)
        }
    }

    private fun onEngineFailure(enginePackage: String?, reason: String) {
        trace("tts_initialization_failed", "reason=$reason fallback=${enginePackage != null}")
        resetTextToSpeech()
        if (enginePackage != null) {
            preferSystemEngine = true
            initializeTextToSpeech(null)
        } else {
            // Both engines failed. Do not read old notifications on a later connection.
            pendingAnnouncements.clear()
        }
    }

    private val utteranceProgressListener = object : UtteranceProgressListener() {
        override fun onStart(utteranceId: String?) {
            handler.post {
                if (utteranceId == null || utteranceId != activeUtteranceId) return@post
                if (!canAnnounceNow("tts_started")) {
                    cancelPlayback()
                    return@post
                }
                speechStarted = true
                handler.removeCallbacks(speechTimeout)
                handler.postDelayed(speechTimeout, AUDIO_FOCUS_SAFETY_TIMEOUT_MS)
                trace("tts_started")
            }
        }

        override fun onDone(utteranceId: String?) {
            handler.post { finishUtterance(utteranceId, "done") }
        }

        @Deprecated("Deprecated in Java")
        override fun onError(utteranceId: String?) {
            handler.post { finishUtterance(utteranceId, "error_legacy", resetEngine = true) }
        }

        override fun onError(utteranceId: String?, errorCode: Int) {
            handler.post { finishUtterance(utteranceId, "error_$errorCode", resetEngine = true) }
        }

        override fun onStop(utteranceId: String?, interrupted: Boolean) {
            handler.post { finishUtterance(utteranceId, "stopped") }
        }
    }

    private fun clearActiveUtterance() {
        handler.removeCallbacks(speechTimeout)
        activeUtteranceId = null
        activeAnnouncement = null
        speechStarted = false
        if (audioFocusHeld) {
            audioManager.abandonAudioFocusRequest(audioFocusRequest)
            audioFocusHeld = false
            NotificationAnnouncementPlayback.end()
        }
    }

    private fun finishUtterance(utteranceId: String?, outcome: String, resetEngine: Boolean = false) {
        if (utteranceId == null || utteranceId != activeUtteranceId) return
        val announcement = activeAnnouncement ?: return
        trace("tts_finished", "conversation=${token(announcement.conversationKey)} outcome=$outcome")
        if (speechStarted || outcome == "done") {
            rememberSpoken(announcement)
        } else if (resetEngine && appFilter.allows(announcement.sourcePackage)) {
            trace("queue_retry", "reason=$outcome queued=${pendingAnnouncements.retry(announcement)}")
        }
        if (resetEngine) {
            textToSpeech?.stop()
            preferSystemEngine = true
            resetTextToSpeech()
        }
        clearActiveUtterance()
        schedulePendingFlush()
    }

    private fun flushPendingAnnouncements() {
        if (pendingFlushScheduled || activeAnnouncement != null || pendingAnnouncements.size() == 0) return
        if (!canAnnounceNow("queue_flush")) {
            pendingAnnouncements.clear()
            return
        }
        pendingAnnouncements.removeBlocked(appFilter)
        if (pendingAnnouncements.size() == 0) return
        if (!ttsReady) {
            initializeTextToSpeech(preferredEnginePackage())
            return
        }
        val engine = textToSpeech ?: return
        val announcement = pendingAnnouncements.poll() ?: return
        NotificationAnnouncementPlayback.begin()
        val focusResult = runCatching { audioManager.requestAudioFocus(audioFocusRequest) }
            .getOrDefault(AudioManager.AUDIOFOCUS_REQUEST_FAILED)
        if (focusResult != AudioManager.AUDIOFOCUS_REQUEST_GRANTED) {
            NotificationAnnouncementPlayback.end()
            trace("queue_retry", "reason=audio_focus_denied queued=${pendingAnnouncements.retry(announcement)}")
            schedulePendingFlush()
            return
        }
        audioFocusHeld = true
        val utteranceId = "notification-${++utteranceSequence}"
        activeUtteranceId = utteranceId
        activeAnnouncement = announcement
        val result = runCatching {
            engine.speak(
                announcement.spokenText,
                TextToSpeech.QUEUE_ADD,
                Bundle().apply { putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, 1.0f) },
                utteranceId
            )
        }.getOrDefault(TextToSpeech.ERROR)
        trace("tts_speak_requested", "conversation=${token(announcement.conversationKey)} result=$result")
        if (result == TextToSpeech.SUCCESS) {
            handler.postDelayed(speechTimeout, TTS_START_TIMEOUT_MS)
        } else {
            finishUtterance(utteranceId, "rejected_$result", resetEngine = true)
        }
    }

    private fun schedulePendingFlush() {
        if (pendingAnnouncements.size() == 0 || pendingFlushScheduled) return
        pendingFlushScheduled = true
        handler.postDelayed(pendingFlush, LATEST_MESSAGE_SETTLE_MS)
    }

    private fun ineligibilityReason(sbn: StatusBarNotification): String? {
        val notification = sbn.notification
        return when {
            sbn.packageName == packageName -> "self_notification"
            !appFilter.allows(sbn.packageName) -> "app_filtered"
            notification.visibility == Notification.VISIBILITY_SECRET -> "secret_visibility"
            notification.flags and Notification.FLAG_GROUP_SUMMARY != 0 -> "group_summary"
            notification.flags and Notification.FLAG_ONGOING_EVENT != 0 -> "ongoing_event"
            !sbn.isClearable -> "not_clearable"
            notification.category in EXCLUDED_CATEGORIES ->
                "excluded_category_${notification.category}"
            else -> null
        }
    }

    private fun buildAnnouncement(sbn: StatusBarNotification): NotificationAnnouncement? {
        val notification = sbn.notification
        val extras = notification.extras
        val appName = runCatching {
            val applicationInfo = packageManager.getApplicationInfo(sbn.packageName, 0)
            packageManager.getApplicationLabel(applicationInfo)
        }.getOrElse { sbn.packageName }.toString()

        val messages = Notification.MessagingStyle.Message.getMessagesFromBundleArray(
            extras.getParcelableArray(Notification.EXTRA_MESSAGES, Parcelable::class.java)
        )
        val latestMessage = messages.lastOrNull()
        if (latestMessage != null) {
            val sender = latestMessage.senderPerson?.name
                ?: extras.getCharSequence(Notification.EXTRA_CONVERSATION_TITLE)
                ?: extras.getCharSequence(Notification.EXTRA_TITLE)
            val spokenText = NotificationAnnouncementFormatter.format(
                appName,
                sender,
                latestMessage.text
            ) ?: return null
            return NotificationAnnouncement(
                conversationKey = conversationKey(sbn, sender),
                spokenText = spokenText,
                sourcePackage = sbn.packageName,
                notificationKey = sbn.key
            )
        }

        val title = extras.getCharSequence(Notification.EXTRA_TITLE)
        val text = extras.getCharSequence(Notification.EXTRA_BIG_TEXT)
            ?: extras.getCharSequenceArray(Notification.EXTRA_TEXT_LINES)?.lastOrNull()
            ?: extras.getCharSequence(Notification.EXTRA_TEXT)
        val spokenText = NotificationAnnouncementFormatter.format(appName, title, text)
            ?: return null
        return NotificationAnnouncement(
            conversationKey = conversationKey(sbn, title),
            spokenText = spokenText,
            sourcePackage = sbn.packageName,
            notificationKey = sbn.key
        )
    }

    private fun conversationKey(
        sbn: StatusBarNotification,
        fallbackTitle: CharSequence?
    ): String {
        val notification = sbn.notification
        val identity = notification.shortcutId
            ?: notification.extras
                .getCharSequence(Notification.EXTRA_CONVERSATION_TITLE)
                ?.toString()
            ?: fallbackTitle?.toString()
            ?: sbn.key
        return "${sbn.packageName}\u0000$identity"
    }

    private fun isDuplicate(announcement: NotificationAnnouncement): Boolean {
        val now = SystemClock.elapsedRealtime()
        recentAnnouncements.entries.removeAll { now - it.value > DEDUPE_WINDOW_MS }
        return announcement.signature == activeAnnouncement?.signature ||
            pendingAnnouncements.contains(announcement) ||
            announcement.signature in recentAnnouncements
    }

    private fun rememberSpoken(announcement: NotificationAnnouncement) {
        recentAnnouncements[announcement.signature] = SystemClock.elapsedRealtime()
        while (recentAnnouncements.size > MAX_RECENT_ANNOUNCEMENTS) {
            recentAnnouncements.remove(recentAnnouncements.keys.first())
        }
    }

    private fun canAnnounceNow(
        trigger: String,
        notificationToken: String = "none",
        sourcePackage: String = "none"
    ): Boolean {
        fun blocked(reason: String): Boolean {
            trace("gate_blocked", "trigger=$trigger notification=$notificationToken app=$sourcePackage reason=$reason")
            return false
        }

        if (!listenerConnected || !announcementsEnabled()) return blocked("disabled_or_disconnected")
        if (!keyguardManager.isKeyguardLocked) return blocked("keyguard_unlocked")
        val service = ServiceManager.getService() ?: return blocked("airpods_service_unavailable")
        val socket = announcementSocket ?: return blocked("airpods_socket_unavailable")
        if (socket !== BluetoothConnectionManager.aacpSocket) return blocked("connection_changed")
        val address = socket.remoteDevice.address
        val name = preferences.getString("name", null)

        // Connected outputs include inactive headphones. Prefer the device Android
        // actually selected for this TTS usage and reject mixed/speaker routes.
        val selected = runCatching { audioManager.getAudioDevicesForAttributes(audioAttributes) }
            .getOrDefault(emptyList())
        if (selected.size > 1) return blocked("multiple_speech_outputs")
        val outputs = selected.ifEmpty { audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS).toList() }
        val device = outputs.filter {
            it.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP ||
                it.type == AudioDeviceInfo.TYPE_BLE_HEADSET
        }.singleOrNull() ?: return blocked("no_unique_bluetooth_output")
        val match = NotificationAnnouncementRoutePolicy.matchOutput(
            address, name, device.address, device.productName.toString()
        )
        if (match == Output.OTHER) return blocked("no_airpods_audio_output")
        val confirmedRoute = selected.isNotEmpty() && match == Output.EXACT
        if (!service.canPlayNotificationAnnouncement(confirmedRoute)) return blocked("route_not_locally_owned")
        trace("gate_allowed", "trigger=$trigger confirmedSpeechRoute=$confirmedRoute")
        return true
    }

    private fun announcementsEnabled(): Boolean =
        !me.kavishdevar.librepods.utils.BackgroundStartGuard.isBlocked(this) &&
        getSharedPreferences(PREFERENCES_NAME, MODE_PRIVATE)
            .getBoolean(PREFERENCE_ENABLED, false)

    private fun trace(event: String, details: String = "") {
        if (event in setOf("service_created", "listener_connected", "listener_disconnected",
                "listener_unbound", "service_destroyed")) {
            me.kavishdevar.librepods.utils.ProcessLifecycleTrace.record("notification_$event", details)
        }
        Log.d(
            TRACE_TAG,
            if (details.isBlank()) "event=$event" else "event=$event $details"
        )
    }

    private fun token(value: String?): String =
        value?.let { Integer.toHexString(it.hashCode()) } ?: "none"

    private fun preferredEnginePackage(): String? =
        XIAOMI_TTS_PACKAGE.takeIf { !preferSystemEngine && isXiaomiTtsAvailable(this) }

    companion object {
        fun resumeIfEnabled(context: Context) {
            if (!me.kavishdevar.librepods.utils.BackgroundStartGuard.isBlocked(context) &&
                context.getSharedPreferences(PREFERENCES_NAME, MODE_PRIVATE)
                    .getBoolean(PREFERENCE_ENABLED, false)
            ) {
                runCatching {
                    val component = ComponentName(context, NotificationAnnouncementService::class.java)
                    if (context.getSystemService(NotificationManager::class.java)
                            .isNotificationListenerAccessGranted(component)
                    ) {
                        me.kavishdevar.librepods.utils.ProcessLifecycleTrace.record("notification_rebind_requested",
                            "source=enabled_listener_recovery")
                        requestRebind(component)
                    }
                }.onFailure { Log.w(TAG, "Notification listener rebind failed", it) }
            }
        }

        private const val TAG = "NotificationAnnounce"
        private const val TRACE_TAG = "NotificationAnnounceTrace"
        private const val PREFERENCES_NAME = "settings"
        const val PREFERENCE_ENABLED = "announce_notifications_on_lock_screen"
        const val XIAOMI_TTS_PACKAGE = "com.xiaomi.mibrain.speech"
        private const val DEDUPE_WINDOW_MS = 30_000L
        private const val TTS_INIT_TIMEOUT_MS = 8_000L
        private const val TTS_START_TIMEOUT_MS = 10_000L
        private const val AUDIO_FOCUS_SAFETY_TIMEOUT_MS = 60_000L
        private const val LATEST_MESSAGE_SETTLE_MS = 1_200L
        private const val MAX_RECENT_ANNOUNCEMENTS = 64
        private const val MAX_PENDING_CONVERSATIONS = 3

        private val EXCLUDED_CATEGORIES = setOf(
            Notification.CATEGORY_ALARM,
            Notification.CATEGORY_CALL,
            Notification.CATEGORY_LOCATION_SHARING,
            Notification.CATEGORY_NAVIGATION,
            Notification.CATEGORY_PROGRESS,
            Notification.CATEGORY_SERVICE,
            Notification.CATEGORY_STOPWATCH,
            Notification.CATEGORY_SYSTEM,
            Notification.CATEGORY_TRANSPORT,
            Notification.CATEGORY_WORKOUT
        )

        fun isXiaomiTtsAvailable(context: Context): Boolean {
            val intent = Intent(TextToSpeech.Engine.INTENT_ACTION_TTS_SERVICE)
                .setPackage(XIAOMI_TTS_PACKAGE)
            return context.packageManager.queryIntentServices(intent, 0).isNotEmpty()
        }
    }
}
