package com.example.imageclicker

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.text.InputType
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.io.File

class MainActivity : Activity() {
    private val dir get() = Presets.dir(this) // folder gambar milik preset aktif
    private lateinit var info: TextView

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(48, 96, 48, 48) }
        info = TextView(this).also { box.addView(it) }
        fun btn(t: String, a: () -> Unit) = box.addView(Button(this).apply { text = t; setOnClickListener { a(); refresh() } })

        btn("1. Aktifkan Accessibility") { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
        btn("2. Tambah gambar tombol (ke preset aktif)") { pick() }
        btn("3. Mulai") { start() }
        btn("Berhenti") { ClickService.instance?.stopScan() }
        btn("Pilih preset") { choosePreset() }
        btn("Preset baru") { newPreset() }
        btn("Hapus preset ini") { removePreset() }
        btn("Hapus semua gambar di preset ini") { dir.listFiles()?.forEach { it.delete() } }
        setContentView(ScrollView(this).apply { addView(box) })

        if (Build.VERSION.SDK_INT >= 33) requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 0)
        handleExtras(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleExtras(intent)
    }

    // dipicu tombol mengambang
    private fun handleExtras(i: Intent) {
        if (i.getBooleanExtra("add", false)) pick()
    }

    private fun pick() = startActivityForResult(Intent(Intent.ACTION_GET_CONTENT).setType("image/*"), 2)

    override fun onResume() { super.onResume(); ClickService.instance?.showOverlay(); refresh() }

    private fun refresh() {
        info.text = "Accessibility: ${if (ClickService.instance != null) "aktif" else "mati"}\n" +
            "Preset aktif: ${Presets.active(this)}\n" +
            "Gambar tombol: ${dir.listFiles()?.size ?: 0}"
    }

    // ---- Preset ----

    private fun choosePreset() {
        val names = Presets.names(this).toTypedArray()
        AlertDialog.Builder(this).setTitle("Pilih preset")
            .setSingleChoiceItems(names, names.indexOf(Presets.active(this))) { d, i ->
                Presets.setActive(this, names[i]); d.dismiss(); refresh()
            }.show()
    }

    private fun newPreset() {
        val et = EditText(this).apply { hint = "Nama preset"; inputType = InputType.TYPE_CLASS_TEXT; setSingleLine() }
        AlertDialog.Builder(this).setTitle("Preset baru").setView(et)
            .setPositiveButton("Buat") { _, _ ->
                if (Presets.create(this, et.text.toString()) == null) toast("Nama tidak valid")
                refresh()
            }
            .setNegativeButton("Batal", null).show()
    }

    private fun removePreset() {
        val a = Presets.active(this)
        AlertDialog.Builder(this).setTitle("Hapus preset \"$a\"?")
            .setMessage("Semua gambar di dalamnya ikut terhapus.")
            .setPositiveButton("Hapus") { _, _ -> Presets.delete(this, a); refresh() }
            .setNegativeButton("Batal", null).show()
    }

    private fun start() {
        val svc = ClickService.instance ?: return toast("Aktifkan Accessibility dulu")
        if (dir.listFiles().isNullOrEmpty()) return toast("Preset ini belum punya gambar")
        svc.startScan()
        moveTaskToBack(true) // kembali ke aplikasi sebelumnya
    }

    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_SHORT).show()

    @Deprecated("pakai API lama agar tanpa dependensi AndroidX")
    override fun onActivityResult(req: Int, res: Int, data: Intent?) {
        if (res != RESULT_OK || data == null) return
        if (req == 2) contentResolver.openInputStream(data.data!!)!!.use { i ->
            File(dir, "${System.currentTimeMillis()}.png").outputStream().use { i.copyTo(it) }
        }
        refresh()
    }
}
