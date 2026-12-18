package dev.meowdoku.overlay

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast

class MainActivity : Activity() {

    private val reqOverlay = 1
    private val reqNotifications = 2
    private val reqProjection = 3

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val pad = (24 * resources.displayMetrics.density).toInt()
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad * 2, pad, pad)
            setBackgroundColor(Color.parseColor("#F3F1F8"))
        }
        column.addView(TextView(this).apply {
            text = "Meowdoku Overlay"
            textSize = 28f
            setTextColor(Color.parseColor("#2E2440"))
        })
        column.addView(TextView(this).apply {
            text = "1. Tap Start and allow the permissions.\n" +
                "2. Open Meowdoku. A purple cat button floats over the game.\n" +
                "3. Tap the button. Markers appear on the squares where cats go.\n" +
                "4. Tap the button again to clear them. Drag it to move it.\n\n" +
                "When Android asks what to record, choose the entire screen, " +
                "or the Meowdoku app if you are given that choice.\n\n" +
                "Screenshots are read on your phone and are never sent anywhere."
            textSize = 16f
            setTextColor(Color.parseColor("#6D6382"))
            setPadding(0, pad / 2, 0, pad)
        })
        column.addView(Button(this).apply {
            text = "Start"
            setOnClickListener { start() }
        })
        column.addView(Button(this).apply {
            text = "Stop"
            setOnClickListener {
                startService(Intent(this@MainActivity, OverlayService::class.java).setAction(OverlayService.ACTION_STOP))
            }
        })
        setContentView(column)
    }

    private fun start() {
        if (!Settings.canDrawOverlays(this)) {
            Toast.makeText(this, "Allow \"Display over other apps\", then come back.", Toast.LENGTH_LONG).show()
            startActivityForResult(
                Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")),
                reqOverlay,
            )
            return
        }
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), reqNotifications)
            return
        }
        val manager = getSystemService(MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        startActivityForResult(manager.createScreenCaptureIntent(), reqProjection)
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        when (requestCode) {
            reqOverlay -> if (Settings.canDrawOverlays(this)) start()
            reqProjection -> {
                if (resultCode == RESULT_OK && data != null) {
                    val intent = Intent(this, OverlayService::class.java)
                        .putExtra(OverlayService.EXTRA_CODE, resultCode)
                        .putExtra(OverlayService.EXTRA_DATA, data)
                    startForegroundService(intent)
                    Toast.makeText(this, "Open Meowdoku and tap the cat button.", Toast.LENGTH_LONG).show()
                    finish()
                } else {
                    Toast.makeText(this, "Screen capture was not allowed.", Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == reqNotifications) start() // the overlay still works if notifications are refused
    }
}
