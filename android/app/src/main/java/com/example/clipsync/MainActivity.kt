package com.example.clipsync

import android.app.Activity
import android.app.StatusBarManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.IntentFilter
import android.content.pm.PackageInstaller
import android.net.Uri
import android.provider.Settings
import android.text.InputType
import android.widget.EditText
import android.content.ComponentName
import android.content.Intent
import android.graphics.drawable.Icon
import android.os.Build
import android.os.Bundle
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView

/** Says how to send, offers to add the tile, and installs Song Studio's newest build from GitHub. */
class MainActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val pad = (24 * resources.displayMetrics.density).toInt()
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad, pad, pad)
        }
        column.addView(TextView(this).apply {
            setText(R.string.how)
            textSize = 18f
            setPadding(0, 0, 0, pad)
        })
        fun button(label: Int, onClick: () -> Unit) = column.addView(Button(this).apply {
            setText(label)
            setOnClickListener { onClick() }
        })
        button(R.string.send_clipboard) { startActivity(Intent(this, SendActivity::class.java)) }
        if (Build.VERSION.SDK_INT >= 33) button(R.string.add_tile, ::addTile)

        // Song Studio from GitHub: the newest build, downloaded and installed without the cable.
        column.addView(TextView(this).apply {
            setText(R.string.download_title); textSize = 20f; setPadding(0, pad, 0, pad / 3)
        })
        column.addView(TextView(this).apply { setText(R.string.download_how); textSize = 15f })
        val token = EditText(this).apply {
            setHint(R.string.token_hint)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            setText(AppDownload.token(this@MainActivity))
        }
        column.addView(token)
        button(R.string.save_token) {
            AppDownload.saveToken(this, token.text.toString())
            status.text = "Saved."
        }
        button(R.string.install_latest) { installLatest() }
        column.addView(status.apply { textSize = 15f; setPadding(0, pad / 3, 0, 0) })
        // Its padding moves the content clear of the system bars.
        setContentView(LinearLayout(this).apply {
            fitsSystemWindows = true
            addView(column, LinearLayout.LayoutParams(-1, -2))
        })
    }

    private val status by lazy { TextView(this) }
    private var busy = false

    /** The installer's answer: its confirmation screen to show, or how it went. */
    private val installed = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
                PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                    @Suppress("DEPRECATION")
                    (intent.getParcelableExtra<Intent>(Intent.EXTRA_INTENT))?.let { startActivity(it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                    status.text = "Tap Install to finish."
                }
                PackageInstaller.STATUS_SUCCESS -> status.text = "Installed."
                else -> status.text = "Not installed: " + (intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE) ?: "the installer said no.")
            }
        }
    }

    override fun onStart() {
        super.onStart()
        val filter = IntentFilter(AppDownload.INSTALLED)
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(installed, filter, Context.RECEIVER_NOT_EXPORTED)
        else @Suppress("UnspecifiedRegisterReceiverFlag") registerReceiver(installed, filter)
    }

    override fun onStop() {
        super.onStop()
        unregisterReceiver(installed)
    }

    private fun installLatest() {
        if (busy) return
        val token = AppDownload.token(this)
        if (token.isEmpty()) { status.text = "Save a GitHub token first."; return }
        // Android asks once to let this app install apps.
        if (!packageManager.canRequestPackageInstalls()) {
            status.text = "Allow Clip Sync to install apps, then come back and tap again."
            startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:$packageName")))
            return
        }
        busy = true
        status.text = "Looking for the newest build…"
        Thread {
            val result = runCatching {
                val build = AppDownload.latest(token)
                runOnUiThread { status.text = "Downloading the build of ${build.created} (${build.commit}, ${build.sizeMb} MB)…" }
                var shown = -1
                val apk = AppDownload.download(this, token, build) { p ->
                    if (p / 5 != shown) { shown = p / 5; runOnUiThread { status.text = "Downloading the build of ${build.created} (${build.commit}): $p%" } }
                }
                runOnUiThread { status.text = "Opening the installer…" }
                AppDownload.install(this, apk)
            }
            runOnUiThread {
                busy = false
                result.exceptionOrNull()?.let { status.text = it.message ?: "Couldn't download the build." }
            }
        }.start()
    }

    private fun addTile() {
        if (Build.VERSION.SDK_INT < 33) return
        getSystemService(StatusBarManager::class.java).requestAddTileService(
            ComponentName(this, SendTile::class.java), getString(R.string.send),
            Icon.createWithResource(this, R.drawable.ic_tile), mainExecutor) {}
    }
}
