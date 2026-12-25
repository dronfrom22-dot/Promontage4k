package com.promontage4k

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.view.ViewGroup
import android.widget.*
import android.graphics.Color
import android.graphics.Typeface

data class Clip(val uri: Uri, val name: String)

class MainActivity : Activity() {
    private val clips = mutableListOf<Clip>()
    private lateinit var list: LinearLayout
    private lateinit var preview: VideoView
    private lateinit var status: TextView
    private val pickVideos = 41

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = Color.rgb(12, 16, 28)
        window.navigationBarColor = Color.rgb(12, 16, 28)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(22, 14, 22, 12)
            setBackgroundColor(Color.rgb(12, 16, 28))
        }
        val header = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        val title = TextView(this).apply {
            text = "ProMontage 4K"
            textSize = 25f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.WHITE)
        }
        header.addView(title, LinearLayout.LayoutParams(0, -2, 1f))
        val import = button("＋  Імпорт відео") { openPicker() }
        header.addView(import)
        root.addView(header)

        val workspace = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        preview = VideoView(this).apply { setBackgroundColor(Color.BLACK) }
        workspace.addView(preview, LinearLayout.LayoutParams(0, 0, 1f).apply {
            weight = 1f
            height = 0
            width = 0
            setMargins(0, 16, 12, 10)
        })
        val side = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(14, 14, 14, 14)
            setBackgroundColor(Color.rgb(25, 32, 49))
        }
        side.addView(label("ПРОЄКТ"))
        side.addView(label("Монтажна шкала"))
        side.addView(label("Відеодоріжка"))
        side.addView(label("Аудіо / музика"))
        side.addView(label("Формат: до 4K*"))
        side.addView(label("*Експорт залежить від кодеків пристрою"))
        workspace.addView(side, LinearLayout.LayoutParams(250, -1).apply { setMargins(0, 16, 0, 10) })
        root.addView(workspace, LinearLayout.LayoutParams(-1, 0, 1f))

        status = label("Додайте відео, щоб почати монтаж.")
        root.addView(status)
        val timelineTitle = label("ТАЙМЛАЙН  •  Кліпи")
        root.addView(timelineTitle)
        val scroll = HorizontalScrollView(this)
        list = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(4, 8, 4, 8)
        }
        scroll.addView(list)
        root.addView(scroll, LinearLayout.LayoutParams(-1, 92))
        val bottom = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        bottom.addView(button("Видалити останній") {
            if (clips.isNotEmpty()) { clips.removeAt(clips.lastIndex); refreshTimeline() }
        })
        bottom.addView(button("Відтворити") {
            if (clips.isNotEmpty()) { preview.setVideoURI(clips.first().uri); preview.start() }
        })
        bottom.addView(button("Стоп") { preview.stopPlayback() })
        root.addView(bottom)
        setContentView(root)
    }

    private fun openPicker() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "video/*"
            putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
        }
        startActivityForResult(intent, pickVideos)
    }

    @Deprecated("Legacy activity result used for broad Android compatibility")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != pickVideos || resultCode != Activity.RESULT_OK || data == null) return
        val found = mutableListOf<Uri>()
        data.clipData?.let { clipData ->
            for (i in 0 until clipData.itemCount) found.add(clipData.getItemAt(i).uri)
        } ?: data.data?.let { found.add(it) }
        found.forEach { uri ->
            try { contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) } catch (_: Exception) {}
            clips.add(Clip(uri, "Відео ${clips.size + 1}"))
        }
        refreshTimeline()
    }

    private fun refreshTimeline() {
        list.removeAllViews()
        clips.forEachIndexed { index, clip ->
            val item = TextView(this).apply {
                text = "▶\n${clip.name}\nКліп ${index + 1}"
                gravity = Gravity.CENTER
                textSize = 14f
                setTextColor(Color.WHITE)
                setPadding(18, 8, 18, 8)
                setBackgroundColor(Color.rgb(42, 91, 145))
            }
            list.addView(item, LinearLayout.LayoutParams(150, 76).apply { setMargins(3, 0, 7, 0) })
        }
        status.text = if (clips.isEmpty()) "Додайте відео, щоб почати монтаж." else "У проєкті кліпів: ${clips.size}. Натисніть «Відтворити» для перегляду першого кліпу."
    }

    private fun label(value: String) = TextView(this).apply {
        text = value
        textSize = 14f
        setTextColor(Color.rgb(220, 228, 242))
        setPadding(6, 8, 6, 8)
    }

    private fun button(value: String, action: () -> Unit) = Button(this).apply {
        text = value
        textSize = 12f
        isAllCaps = false
        setOnClickListener { action() }
    }
}
