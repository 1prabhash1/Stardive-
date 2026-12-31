package com.example.service

import android.app.Notification
import android.app.PendingIntent
import android.app.RemoteInput
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.util.Log
import com.example.core.protocol.AppWebFallback
import com.example.core.safety.MessageSafetyFilter
import com.example.core.tasks.AssistantMemoryRepository
import com.example.core.tasks.TaskExecutionCoordinator
import com.example.core.tasks.TriggerNode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap

/**
 * STRICTLY TASK-GATED NotificationListenerService.
 *
 * Monitoring rule:
 * - Monitors notifications ONLY for target apps present in currently ARMED scheduled tasks.
 * - For any app NOT present in an armed scheduled task, returns IMMEDIATELY with zero logging,
 *   zero storage, zero dedup entries, and zero AI wakeups.
 * - When zero notification scheduled tasks are armed, clears cached reply actions & dedup table.
 */
class StardiveNotificationListenerService : NotificationListenerService() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onListenerConnected() {
        super.onListenerConnected()
        _instance.value = this
    }

    override fun onListenerDisconnected() {
        if (_instance.value === this) _instance.value = null
        replyActionCache.clear()
        super.onListenerDisconnected()
    }

    override fun onDestroy() {
        if (_instance.value === this) _instance.value = null
        replyActionCache.clear()
        scope.cancel()
        super.onDestroy()
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        val statusBarNotif = sbn ?: return
        val pkg = statusBarNotif.packageName ?: return
        if (pkg == packageName) return

        val notif = statusBarNotif.notification ?: return
        // Skip ongoing or group summary notifications to prevent duplicate/system spam.
        if ((notif.flags and Notification.FLAG_ONGOING_EVENT) != 0) return
        if ((notif.flags and Notification.FLAG_GROUP_SUMMARY) != 0) return

        val proactiveCfg = com.example.core.system.NotificationRulesStore.current(applicationContext)
        val activeTargets = _monitoredTargets.value
        val matchingTargets = activeTargets.filter { it.matchesPackage(pkg) }

        // Hard gate when proactive mode is OFF: zero passive monitoring for non-task apps!
        if (!proactiveCfg.enabled && matchingTargets.isEmpty()) return

        val parsed = extractNotificationInfo(statusBarNotif) ?: return
        if (parsed.messageText.isBlank()) return

        val safeSnippet = MessageSafetyFilter.sanitizeSnippet(parsed.messageText, 240)
        if (proactiveCfg.enabled) {
            val matchedRule = com.example.core.system.NotificationRulesStore.evaluate(
                context = applicationContext,
                appName = parsed.appName,
                packageName = pkg,
                sender = parsed.sender,
                text = parsed.messageText,
            )
            val triage = when (matchedRule?.action) {
                com.example.core.system.NotificationRuleAction.PRIORITY -> "PRIORITY"
                com.example.core.system.NotificationRuleAction.MUTE_DISMISS -> {
                    runCatching { cancelNotification(statusBarNotif.key) }
                    "DISMISSED"
                }
                com.example.core.system.NotificationRuleAction.SNOOZE -> {
                    if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
                        runCatching { snoozeNotification(statusBarNotif.key, 30L * 60L * 1000L) }
                    }
                    "SNOOZED"
                }
                null -> "NORMAL"
            }
            com.example.core.system.NotificationRulesStore.recordDigest(
                com.example.core.system.TriagedNotificationEntry(
                    key = parsed.key,
                    appName = parsed.appName,
                    sender = parsed.sender,
                    snippet = safeSnippet,
                    triage = triage,
                    matchedRule = matchedRule?.keyword.orEmpty(),
                    postTimeMs = parsed.postTimeMs,
                )
            )
        }

        if (matchingTargets.isEmpty()) return

        // Skip group chats unless at least one matching armed task explicitly allows groups.
        val allowGroupMatch = matchingTargets.filter { !parsed.isGroupChat || it.allowGroups }
        if (allowGroupMatch.isEmpty()) return

        // Cache RemoteInput reply action strictly in memory for this monitored notification key.
        findReplyAction(notif)?.let { replyAction ->
            replyActionCache[parsed.key] = replyAction
        }

        val dedupKey = computeDedupKey(pkg, parsed.sender, parsed.messageText, statusBarNotif.postTime)
        val appCtx = applicationContext
        scope.launch {
            val memory = AssistantMemoryRepository.forContext(appCtx)
            val isNew = memory.markNotificationSeenIfNew(dedupKey, pkg)
            if (!isNew) return@launch

            val safePayload = parsed.copy(
                dedupKey = dedupKey,
                sanitizedText = MessageSafetyFilter.sanitizeSnippet(parsed.messageText, 300),
            )
            for (target in allowGroupMatch) {
                TaskExecutionCoordinator.handleMonitoredNotification(
                    context = appCtx,
                    taskId = target.taskId,
                    payload = safePayload,
                )
            }
        }
    }

    private fun extractNotificationInfo(sbn: StatusBarNotification): IncomingNotificationPayload? {
        val extras = sbn.notification.extras ?: return null
        val pkg = sbn.packageName.orEmpty()
        val appLabel = runCatching {
            val info = packageManager.getApplicationInfo(pkg, 0)
            packageManager.getApplicationLabel(info).toString()
        }.getOrDefault(pkg.substringAfterLast('.'))

        val conversationTitle = extras.getCharSequence(Notification.EXTRA_CONVERSATION_TITLE)?.toString()?.trim().orEmpty()
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.trim().orEmpty()
        val isGroup = extras.getBoolean(Notification.EXTRA_IS_GROUP_CONVERSATION, false) ||
            (conversationTitle.isNotEmpty() && conversationTitle != title)

        val text = extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString()?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?: extras.getCharSequence(Notification.EXTRA_TEXT)?.toString()?.trim()
            ?: return null

        val sender = when {
            conversationTitle.isNotEmpty() && title.isNotEmpty() && conversationTitle != title ->
                "$title ($conversationTitle)"
            title.isNotEmpty() -> title
            else -> appLabel
        }
        val canReply = findReplyAction(sbn.notification) != null

        return IncomingNotificationPayload(
            key = sbn.key,
            packageName = pkg,
            appName = appLabel,
            sender = sender,
            messageText = text,
            sanitizedText = MessageSafetyFilter.sanitizeSnippet(text, 300),
            isGroupChat = isGroup,
            postTimeMs = sbn.postTime,
            canReply = canReply,
            dedupKey = "",
        )
    }

    data class MonitoredTarget(
        val taskId: String,
        val targetApp: String,
        val targetPackage: String,
        val allowGroups: Boolean,
    ) {
        private val knownPackages: Set<String> = buildSet {
            if (targetPackage.isNotBlank()) add(targetPackage.lowercase())
            AppWebFallback.knownPackagesFor(targetApp).forEach { add(it.lowercase()) }
        }
        private val normalizedApp = targetApp.trim().lowercase()

        fun matchesPackage(pkg: String): Boolean {
            val p = pkg.trim().lowercase()
            if (p.isEmpty()) return false
            if (p in knownPackages) return true
            if (normalizedApp.length >= 3 && p.contains(normalizedApp.replace(" ", ""))) return true
            return false
        }
    }

    data class IncomingNotificationPayload(
        val key: String,
        val packageName: String,
        val appName: String,
        val sender: String,
        val messageText: String,
        val sanitizedText: String,
        val isGroupChat: Boolean,
        val postTimeMs: Long,
        val canReply: Boolean,
        val dedupKey: String,
    )

    data class CachedReplyAction(
        val actionIntent: PendingIntent,
        val remoteInput: RemoteInput,
    )

    companion object {
        private const val TAG = "StardiveNotifListener"
        private val _instance = MutableStateFlow<StardiveNotificationListenerService?>(null)
        val instance: StateFlow<StardiveNotificationListenerService?> = _instance.asStateFlow()

        private val _monitoredTargets = MutableStateFlow<List<MonitoredTarget>>(emptyList())
        val monitoredTargets: StateFlow<List<MonitoredTarget>> = _monitoredTargets.asStateFlow()

        private val replyActionCache = ConcurrentHashMap<String, CachedReplyAction>()

        /** Synchronizes monitored target apps strictly from currently ARMED notification tasks. */
        suspend fun syncMonitoredTargets(context: Context, targets: List<MonitoredTarget>) {
            _monitoredTargets.value = targets
            if (targets.isEmpty()) {
                replyActionCache.clear()
                AssistantMemoryRepository.forContext(context.applicationContext).clearNotificationDedup()
            }
        }

        fun updateMonitoredTargetsForTest(targets: List<MonitoredTarget>) {
            _monitoredTargets.value = targets
            if (targets.isEmpty()) replyActionCache.clear()
        }

        fun isPackageMonitored(packageName: String): Boolean =
            _monitoredTargets.value.any { it.matchesPackage(packageName) }

        fun isAccessEnabled(context: Context): Boolean {
            val flat = Settings.Secure.getString(context.contentResolver, "enabled_notification_listeners").orEmpty()
            val expected = ComponentName(context, StardiveNotificationListenerService::class.java).flattenToString()
            return flat.split(':').any { it.equals(expected, ignoreCase = true) || it.contains(context.packageName) }
        }

        fun monitoredTargetsFromTask(taskId: String, trigger: TriggerNode): List<MonitoredTarget> =
            com.example.core.tasks.TriggerEvaluator.extractNotificationNodes(trigger).map { node ->
                MonitoredTarget(
                    taskId = taskId,
                    targetApp = node.targetApp,
                    targetPackage = node.targetPackage,
                    allowGroups = node.allowGroups,
                )
            }

        /** Sends a reply through the notification's built-in RemoteInput action. */
        fun sendReplyNow(context: Context, notificationKey: String, replyText: String): Boolean {
            val cached = replyActionCache[notificationKey] ?: run {
                // Attempt on-demand lookup from active notifications if listener is connected.
                val liveNotif = _instance.value?.activeNotifications?.firstOrNull { it.key == notificationKey }?.notification
                liveNotif?.let { findReplyAction(it) }
            } ?: return false

            return try {
                val replyIntent = Intent()
                val bundle = Bundle().apply {
                    putCharSequence(cached.remoteInput.resultKey, replyText)
                }
                RemoteInput.addResultsToIntent(arrayOf(cached.remoteInput), replyIntent, bundle)
                cached.actionIntent.send(context, 0, replyIntent)
                true
            } catch (e: Exception) {
                Log.w(TAG, "Failed sending RemoteInput reply", e)
                false
            }
        }

        /**
         * On-demand read of currently active OS notifications (does NOT enable passive background monitoring).
         */
        fun readActiveNotificationsOnDemand(
            appFilter: String = "",
            limit: Int = 10,
        ): List<IncomingNotificationPayload> {
            val svc = _instance.value ?: return emptyList()
            val filterLower = appFilter.trim().lowercase()
            return svc.activeNotifications.orEmpty()
                .filter { it.packageName != svc.packageName }
                .filter { (it.notification.flags and Notification.FLAG_ONGOING_EVENT) == 0 }
                .filter { (it.notification.flags and Notification.FLAG_GROUP_SUMMARY) == 0 }
                .mapNotNull { svc.extractNotificationInfo(it) }
                .filter { payload ->
                    filterLower.isEmpty() ||
                        payload.appName.lowercase().contains(filterLower) ||
                        payload.packageName.lowercase().contains(filterLower)
                }
                .sortedByDescending { it.postTimeMs }
                .take(limit.coerceIn(1, 25))
        }

        fun dismissNotificationNow(notificationKey: String): Boolean {
            val svc = _instance.value ?: return false
            return runCatching {
                svc.cancelNotification(notificationKey)
                true
            }.getOrDefault(false)
        }

        fun snoozeNotificationNow(notificationKey: String, durationMinutes: Int = 30): Boolean {
            val svc = _instance.value ?: return false
            if (android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.O) return false
            return runCatching {
                svc.snoozeNotification(notificationKey, durationMinutes.coerceIn(5, 240) * 60_000L)
                true
            }.getOrDefault(false)
        }

        fun computeDedupKey(packageName: String, sender: String, message: String, postTimeMs: Long): String {
            // Bucket within 10 seconds so quick identical OS re-posts collapse cleanly.
            val bucket = postTimeMs / 10_000L
            val raw = "$packageName|$sender|$message|$bucket"
            val digest = MessageDigest.getInstance("SHA-256").digest(raw.toByteArray())
            return digest.joinToString("") { "%02x".format(it) }.take(24)
        }

        internal fun findReplyAction(notification: Notification): CachedReplyAction? {
            val actions = notification.actions ?: return null
            for (action in actions) {
                val remoteInputs = action.remoteInputs ?: continue
                val textInput = remoteInputs.firstOrNull { it.allowFreeFormInput } ?: remoteInputs.firstOrNull()
                if (textInput != null && action.actionIntent != null) {
                    return CachedReplyAction(action.actionIntent, textInput)
                }
            }
            return null
        }
    }
}
