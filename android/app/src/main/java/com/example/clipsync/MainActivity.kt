package com.example.clipsync

import android.app.Activity
import android.app.StatusBarManager
import android.content.ComponentName
import android.content.Intent
import android.graphics.drawable.Icon
import android.os.Build
import android.os.Bundle
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView

/** Says how to send, and offers to add the tile. */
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
        // Its padding moves the content clear of the system bars.
        setContentView(LinearLayout(this).apply {
            fitsSystemWindows = true
            addView(column, LinearLayout.LayoutParams(-1, -2))
        })
    }

    private fun addTile() {
        if (Build.VERSION.SDK_INT < 33) return
        getSystemService(StatusBarManager::class.java).requestAddTileService(
            ComponentName(this, SendTile::class.java), getString(R.string.send),
            Icon.createWithResource(this, R.drawable.ic_tile), mainExecutor) {}
    }
}
