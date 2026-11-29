package app.cleanswap

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast

class MainActivity : Activity() {

    private companion object {
        const val PICK_AUDIO = 1
    }

    private lateinit var artist: EditText
    private lateinit var title: EditText
    private lateinit var playerPackage: EditText
    private lateinit var rulesBox: LinearLayout
    private lateinit var history: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(40, 40, 40, 40)
        }

        root.label("CleanSwap", 26f)
        root.label("1. Приложение плеера (имя пакета)")
        playerPackage = root.field("ru.yandex.music").apply { setText(Rules.player(context)) }
        root.button("2. Дать доступ к уведомлениям") {
            startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
        }
        root.button("3. Включить подмену") { startSwap() }
        root.button("Выключить") { stopService(Intent(this, SwapService::class.java)) }

        root.label("Новая замена", 20f)
        root.button("Взять трек, который играет сейчас") {
            val track = SwapService.current
            if (track == null) {
                toast("Включите подмену и запустите трек в плеере")
            } else {
                artist.setText(track.first)
                title.setText(track.second)
            }
        }
        artist = root.field("Исполнитель (можно пусто)")
        title = root.field("Название трека")
        root.button("Выбрать файл и сохранить") { pickAudio() }

        root.label("Мои замены (нажмите, чтобы удалить)", 20f)
        rulesBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(rulesBox)

        root.label("История", 20f)
        history = root.label("")

        setContentView(ScrollView(this).apply {
            fitsSystemWindows = true
            addView(root)
        })

        if (Build.VERSION.SDK_INT >= 33) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 0)
        }
    }

    override fun onResume() {
        super.onResume()
        refresh()
    }

    private fun startSwap() {
        Rules.setPlayer(this, playerPackage.text.toString())
        val enabled = Settings.Secure.getString(contentResolver, "enabled_notification_listeners")
        if (enabled?.contains("$packageName/") != true) {
            toast("Сначала дайте доступ к уведомлениям (шаг 2)")
            return
        }
        // Перезапуск, чтобы применилось новое имя пакета.
        val intent = Intent(this, SwapService::class.java)
        stopService(intent)
        startForegroundService(intent)
        toast("Подмена включена")
    }

    private fun pickAudio() {
        if (title.text.isBlank()) {
            toast("Укажите название трека")
            return
        }
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT)
            .addCategory(Intent.CATEGORY_OPENABLE)
            .setType("audio/*")
        startActivityForResult(intent, PICK_AUDIO)
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        val uri = data?.data
        if (requestCode != PICK_AUDIO || resultCode != RESULT_OK || uri == null) return
        // Сохраняем право читать файл после перезагрузки телефона.
        contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        val rule = Rule(artist.text.toString().trim(), title.text.toString().trim(), uri.toString())
        val others = Rules.load(this).filterNot {
            Matcher.normalize(it.artist) == Matcher.normalize(rule.artist) &&
                Matcher.normalize(it.title) == Matcher.normalize(rule.title)
        }
        Rules.save(this, others + rule)
        artist.setText("")
        title.setText("")
        refresh()
    }

    private fun refresh() {
        rulesBox.removeAllViews()
        Rules.load(this).forEach { rule ->
            rulesBox.button("${rule.artist} — ${rule.title}") {
                AlertDialog.Builder(this)
                    .setMessage("Удалить замену «${rule.title}»?")
                    .setPositiveButton("Удалить") { _, _ ->
                        Rules.save(this, Rules.load(this) - rule)
                        refresh()
                    }
                    .setNegativeButton("Отмена", null)
                    .show()
            }
        }
        history.text = Rules.history(this)
    }

    private fun LinearLayout.label(value: String, size: Float = 15f) =
        TextView(context).also {
            it.text = value
            it.textSize = size
            it.setPadding(0, 24, 0, 8)
            addView(it)
        }

    private fun LinearLayout.field(hintText: String) =
        EditText(context).also {
            it.hint = hintText
            it.setSingleLine()
            addView(it)
        }

    private fun LinearLayout.button(value: String, action: () -> Unit) =
        Button(context).also {
            it.text = value
            it.isAllCaps = false
            it.setOnClickListener { action() }
            addView(it)
        }

    private fun toast(message: String) = Toast.makeText(this, message, Toast.LENGTH_LONG).show()
}
