package com.example.service.tasks

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.example.core.tasks.AssistantMemoryRepository
import com.example.core.tasks.MessageDraftEntity
import com.example.service.StardiveNotificationListenerService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/** Handles Send / Discard notification buttons on reply drafts created by scheduled tasks. */
class NotificationReplyReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val draftId = intent.getStringExtra(EXTRA_DRAFT_ID) ?: return
        val action = intent.action ?: return
        val pendingResult = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val memory = AssistantMemoryRepository.forContext(context.applicationContext)
                val draft = memory.getDraftById(draftId) ?: return@launch
                when (action) {
                    ACTION_SEND_DRAFT -> {
                        val key = draft.notificationKey
                        if (!key.isNullOrBlank()) {
                            val sent = StardiveNotificationListenerService.sendReplyNow(context, key, draft.draftText)
                            if (sent) {
                                memory.updateDraftStatus(draftId, MessageDraftEntity.DRAFT_STATUS_SENT)
                                TaskNotificationHelper.cancelDraftAlert(context, draftId)
                            }
                        }
                    }
                    ACTION_DISCARD_DRAFT -> {
                        memory.updateDraftStatus(draftId, MessageDraftEntity.DRAFT_STATUS_DISCARDED)
                        TaskNotificationHelper.cancelDraftAlert(context, draftId)
                    }
                }
            } finally {
                pendingResult.finish()
            }
        }
    }

    companion object {
        const val ACTION_SEND_DRAFT = "com.example.action.SEND_REPLY_DRAFT"
        const val ACTION_DISCARD_DRAFT = "com.example.action.DISCARD_REPLY_DRAFT"
        const val EXTRA_DRAFT_ID = "draft_id"
    }
}
