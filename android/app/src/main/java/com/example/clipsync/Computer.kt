package com.example.clipsync

import android.net.LocalSocket
import android.net.LocalSocketAddress
import java.io.IOException
import java.nio.ByteBuffer

/** The computer at the other end of the USB cable. The messages are described in linux/clip_sync.py. */
object Computer {
    const val MAX_BYTES = 4 * 1024 * 1024

    /** The computer got the message and refused it; [message] says why. */
    class Refused(message: String) : Exception(message)

    /** Puts [text] on the computer's clipboard; returns once the computer confirms it did. */
    fun send(text: ByteArray) {
        val answer = LocalSocket().use { socket ->
            socket.connect(LocalSocketAddress("clip-sync"))
            // With the cable out, any app could be listening under this name. Only adb gets the text.
            if (socket.peerCredentials.uid !in ADB_UIDS) throw IOException("Not adb")
            socket.soTimeout = 8000
            socket.outputStream.run {
                write(ByteBuffer.allocate(4).putInt(text.size).array())
                write(text)
                flush()
            }
            socket.inputStream.readBytes().decodeToString()
        }
        if (answer.isEmpty()) throw IOException("The receiver is not running")
        if (answer != "ok") throw Refused(answer)
    }

    private val ADB_UIDS = setOf(2000, 0)  // shell; root on some emulators
}
