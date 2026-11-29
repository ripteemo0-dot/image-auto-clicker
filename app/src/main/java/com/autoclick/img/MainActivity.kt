package com.autoclick.img

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast

object BotState {
    var targetBitmap: Bitmap? = null
    var isRunning: Boolean = false
}

class MainActivity : Activity() {
    private lateinit var statusText: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 100)
        }

        statusText = TextView(this).apply {
            text = "Status: Belum ada gambar target"
            textSize = 16f
            setPadding(0, 0, 0, 32)
        }

        val btnPickImage = Button(this).apply {
            text = "1. Pilih Gambar Tombol Target"
            setOnClickListener {
                val intent = Intent(Intent.ACTION_GET_CONTENT).apply { type = "image/*" }
                startActivityForResult(intent, 101)
            }
        }

        val btnAccessibility = Button(this).apply {
            text = "2. Aktifkan Izin Aksesibilitas"
            setOnClickListener {
                startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
            }
        }

        val btnToggle = Button(this).apply {
            text = "3. Mulai / Stop Auto Click"
            setOnClickListener {
                val service = AutoClickService.instance
                if (BotState.isRunning) {
                    service?.stopBot()
                    updateStatus("Status: Berhenti")
                    return@setOnClickListener
                }
                if (BotState.targetBitmap == null) {
                    Toast.makeText(this@MainActivity, "Pilih gambar target dulu!", Toast.LENGTH_SHORT).show()
                    return@setOnClickListener
                }
                if (service == null) {
                    Toast.makeText(this@MainActivity, "Aktifkan Aksesibilitas dulu!", Toast.LENGTH_SHORT).show()
                    return@setOnClickListener
                }
                val mpm = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
                startActivityForResult(mpm.createScreenCaptureIntent(), 102)
            }
        }

        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 64, 48, 48)
            addView(statusText)
            addView(btnPickImage)
            addView(btnAccessibility)
            addView(btnToggle)
        }
        setContentView(layout)
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == 101 && resultCode == RESULT_OK && data?.data != null) {
            contentResolver.openInputStream(data.data!!)?.use { stream ->
                val raw = BitmapFactory.decodeStream(stream)
                BotState.targetBitmap = raw?.copy(Bitmap.Config.ARGB_8888, false)
                raw?.recycle()
                val bmp = BotState.targetBitmap
                if (bmp != null) {
                    updateStatus("Target siap (${bmp.width}x${bmp.height} px)")
                }
            }
        } else if (requestCode == 102 && resultCode == RESULT_OK && data != null) {
            AutoClickService.instance?.startBot(resultCode, data)
            updateStatus("Status: Berjalan memindai layar...")
        }
    }

    private fun updateStatus(msg: String) {
        statusText.text = msg
    }
}
