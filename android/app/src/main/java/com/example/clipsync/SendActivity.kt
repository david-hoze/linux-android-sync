package com.example.clipsync

import android.app.Activity
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Intent
import android.os.Bundle
import android.util.Log
import android.widget.Toast
import java.io.IOException
import kotlin.concurrent.thread

/**
 * Sends text to the computer, showing nothing but a toast. The text is what was shared or
 * selected; opened any other way, it is the clipboard's. Android only lets the app in front read
 * the clipboard, so this has to be an activity, and has to wait until it has the focus.
 */
class SendActivity : Activity() {
    private var started = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        when (intent.action) {
            Intent.ACTION_SEND -> send(intent.getCharSequenceExtra(Intent.EXTRA_TEXT))
            Intent.ACTION_PROCESS_TEXT -> send(intent.getCharSequenceExtra(Intent.EXTRA_PROCESS_TEXT))
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus && !started) send(clipboardText())
    }

    private fun clipboardText(): CharSequence? {
        val clip = getSystemService(ClipboardManager::class.java).primaryClip ?: return null
        val isText = clip.description.hasMimeType("text/*") &&
            !clip.description.hasMimeType(ClipDescription.MIMETYPE_TEXT_URILIST)
        return if (isText && clip.itemCount > 0) clip.getItemAt(0).coerceToText(this) else null
    }

    private fun send(chars: CharSequence?) {
        started = true
        val text = chars?.toString().orEmpty().toByteArray()
        when {
            text.isEmpty() -> finish(getString(R.string.empty))
            text.size > Computer.MAX_BYTES -> finish(getString(R.string.too_long))
            else -> thread {
                val result = deliver(text)
                runOnUiThread { finish(result) }
            }
        }
    }

    private fun deliver(text: ByteArray): String = try {
        Computer.send(text)
        getString(R.string.sent)
    } catch (e: Computer.Refused) {
        e.message!!
    } catch (e: IOException) {
        Log.w("ClipSync", "Could not send", e)
        getString(R.string.unreachable)
    }

    private fun finish(message: String) {
        Toast.makeText(applicationContext, message, Toast.LENGTH_SHORT).show()
        finish()
    }
}
