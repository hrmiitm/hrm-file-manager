package com.hrm.filemanager.mcp

import android.app.KeyguardManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import com.hrm.filemanager.HrmApplication
import com.hrm.filemanager.ui.MainActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/** Shows which agent is connected, with a Stop button, and asks the user before an agent acts. */
class AgentNotifications(private val context: Context) : Approver {

    companion object {
        private const val CONNECTED_CHANNEL = "hrm_agent_connected"
        private const val QUESTION_CHANNEL = "hrm_agent_question"
        private const val CONNECTED_ID = 2028
        private const val FIRST_QUESTION_ID = 21_000
        /** How long an agent counts as connected after its last call. */
        private const val CONNECTED_MS = 5 * 60_000L
        /** Codex gives up on a call after 60 seconds. */
        private const val ANSWER_SECONDS = 40L

        private const val ACTION_STOP = "com.hrm.filemanager.AGENT_STOP"
        private const val ACTION_ANSWER = "com.hrm.filemanager.AGENT_ANSWER"
        private const val EXTRA_QUESTION = "question"
        private const val EXTRA_ALLOW = "allow"

        private val answers = ConcurrentHashMap<Int, ArrayBlockingQueue<Boolean>>()
    }

    /** Not exported, so only our own notifications can stop agents or answer a question. */
    class Receiver : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                ACTION_STOP -> HrmApplication.agentAccess.stop()
                ACTION_ANSWER -> {
                    // Before Android 12 the buttons also work on the lock screen.
                    val locked = context.getSystemService(KeyguardManager::class.java).isDeviceLocked
                    answers[intent.getIntExtra(EXTRA_QUESTION, 0)]?.offer(intent.getBooleanExtra(EXTRA_ALLOW, false) && !locked)
                }
            }
        }
    }

    private val manager = context.getSystemService(NotificationManager::class.java)
    private val questions = AtomicInteger(FIRST_QUESTION_ID)

    init {
        manager.createNotificationChannel(
            NotificationChannel(CONNECTED_CHANNEL, "AI agent connected", NotificationManager.IMPORTANCE_LOW)
        )
        manager.createNotificationChannel(
            NotificationChannel(QUESTION_CHANNEL, "AI agent asks for permission", NotificationManager.IMPORTANCE_HIGH)
        )
    }

    fun follow(access: AgentAccess, scope: CoroutineScope) {
        scope.launch {
            var shown: String? = null
            access.lastCall.collectLatest { call ->
                // Only when the agent changes: Android drops updates that come too often.
                if (call != null && shown != call.first.id) manager.notify(CONNECTED_ID, connected(call.first))
                shown = call?.first?.id
                if (call != null) delay(CONNECTED_MS)
                manager.cancel(CONNECTED_ID)
                shown = null
            }
        }
    }

    private fun connected(agent: Agent): Notification =
        NotificationCompat.Builder(context, CONNECTED_CHANNEL)
            .setSmallIcon(android.R.drawable.stat_sys_warning)
            .setContentTitle("${agent.name} is using this phone")
            .setContentText("Tap Stop to end it at once")
            // A group of its own: otherwise Android bundles the app's notifications and hides Stop.
            .setGroup(CONNECTED_CHANNEL)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC) // Keeps Stop there while the screen is captured.
            .setOngoing(true)
            .setContentIntent(openApp())
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, "Stop", broadcast(ACTION_STOP, 0, false))
            .build()

    override fun ask(question: String): Boolean {
        if (!manager.areNotificationsEnabled()) {
            throw ToolException("The user has to allow this first, but notifications are off for HRM File Manager. Ask the user to turn them on.")
        }
        val isLocked = context.getSystemService(KeyguardManager::class.java).isKeyguardLocked
        val id = questions.incrementAndGet()
        val answer = ArrayBlockingQueue<Boolean>(1)
        answers[id] = answer
        try {
            manager.notify(
                id,
                NotificationCompat.Builder(context, QUESTION_CHANNEL)
                    .setSmallIcon(android.R.drawable.ic_dialog_alert)
                    .setContentTitle("Allow this?")
                    .setGroup(QUESTION_CHANNEL)
                    .setContentText(question)
                    .setStyle(NotificationCompat.BigTextStyle().bigText(question))
                    .setPriority(NotificationCompat.PRIORITY_HIGH)
                    // While the screen is shown on a laptop, Android 15 hides the text and the buttons of a private
                    // notification. On the lock screen the question may name files or texts, so there it stays private.
                    .setVisibility(if (isLocked) NotificationCompat.VISIBILITY_PRIVATE else NotificationCompat.VISIBILITY_PUBLIC)
                    .setOngoing(true)
                    .setTimeoutAfter(ANSWER_SECONDS * 1000)
                    .addAction(android.R.drawable.ic_menu_close_clear_cancel, "Deny", broadcast(ACTION_ANSWER, id, false))
                    .addAction(
                        NotificationCompat.Action.Builder(android.R.drawable.ic_menu_send, "Allow", broadcast(ACTION_ANSWER, id, true))
                            .setAuthenticationRequired(true) // Not for whoever holds the locked phone.
                            .build()
                    )
                    .build()
            )
            return answer.poll(ANSWER_SECONDS, TimeUnit.SECONDS) ?: false
        } finally {
            answers.remove(id)
            manager.cancel(id)
        }
    }

    private fun broadcast(action: String, question: Int, allow: Boolean): PendingIntent = PendingIntent.getBroadcast(
        context, question * 2 + if (allow) 1 else 0,
        Intent(context, Receiver::class.java).setAction(action).putExtra(EXTRA_QUESTION, question).putExtra(EXTRA_ALLOW, allow),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    )

    private fun openApp(): PendingIntent = PendingIntent.getActivity(
        context, 0, Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_IMMUTABLE
    )
}
