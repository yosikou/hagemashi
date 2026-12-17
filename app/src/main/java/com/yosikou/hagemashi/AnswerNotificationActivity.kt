package com.yosikou.hagemashi

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import java.util.concurrent.atomic.AtomicReference

class AnswerNotificationActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        try {
            val id = answerIdFromNavigation(intent.action, intent.dataString, packageName) ?: return
            val delivery = Delivery(randomSecret(), id)
            pending.set(delivery)
            val target = Intent(this, MainActivity::class.java)
                .setAction("$packageName.OPEN_NOTIFIED_ANSWER")
                .putExtra(TOKEN, delivery.token)
                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            try {
                startActivity(target)
            } catch (error: RuntimeException) {
                pending.compareAndSet(delivery, null)
                throw error
            }
        } finally {
            finish()
        }
    }

    companion object {
        private const val TOKEN = "answer_delivery_token"
        private data class Delivery(val token: String, val answerId: String)
        // Only the newest notification tap is pending, and MainActivity can consume it once.
        private val pending = AtomicReference<Delivery?>()

        internal fun consume(intent: Intent?, packageName: String): String? {
            if (intent?.action != "$packageName.OPEN_NOTIFIED_ANSWER") return null
            val token = runCatching { intent.getStringExtra(TOKEN) }.getOrNull() ?: return null
            val delivery = pending.get() ?: return null
            return delivery.answerId.takeIf { sameSecret(delivery.token, token) && pending.compareAndSet(delivery, null) }
        }
    }
}
