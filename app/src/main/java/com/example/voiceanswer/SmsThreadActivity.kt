@file:Suppress("DEPRECATION")

package com.example.voiceanswer

import android.Manifest
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.net.Uri
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/** Переписка с одним номером: СМС в виде пузырей, можно позвонить и прослушать последнее сообщение. */
class SmsThreadActivity : BaseActivity() {

    companion object {
        const val EXTRA_ADDRESS = "address"
        const val EXTRA_NAME = "name"
    }

    private lateinit var address: String
    private var title = ""
    private var tts: TextToSpeech? = null
    private var messages: List<SmsMsg> = emptyList()
    private lateinit var scroll: ScrollView
    private lateinit var box: LinearLayout

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        address = intent.getStringExtra(EXTRA_ADDRESS).orEmpty()
        title = intent.getStringExtra(EXTRA_NAME)?.takeIf { it.isNotBlank() } ?: Sms.pretty(address)
        build()
        Thread {
            val m = Sms.messages(this, address)
            runOnUiThread {
                if (isDestroyed) return@runOnUiThread
                messages = m
                fill()
                // открыли и показали — значит прочитано (в бете); список «СМС» обновится при возврате
                m.lastOrNull { !it.out }?.let { Sms.markRead(this, address, it.date) }
            }
        }.start()
    }

    private fun build() {
        val a = this
        val root = LinearLayout(a)
        root.orientation = LinearLayout.VERTICAL

        val top = LinearLayout(a)
        top.gravity = Gravity.CENTER_VERTICAL
        val back = Ui.roundButton(a, 46, ColorDrawable(Color.TRANSPARENT), R.drawable.ic_arrow_back, Theme.text, 24)
        back.setOnClickListener { finish() }
        top.addView(back)
        val col = LinearLayout(a)
        col.orientation = LinearLayout.VERTICAL
        val t = Ui.text(a, title, 22f, Theme.text, true)
        t.maxLines = 1
        t.ellipsize = android.text.TextUtils.TruncateAt.END
        col.addView(t, Ui.lp(Ui.MATCH, Ui.WRAP))
        if (title != Sms.pretty(address)) col.addView(Ui.text(a, Sms.pretty(address), 13f, Theme.sub), Ui.lp(Ui.MATCH, Ui.WRAP))
        top.addView(col, Ui.margins(Ui.lp(0, Ui.WRAP, 1f), Ui.dp(a, 6), 0, 0, 0))
        val speak = Ui.roundButton(a, 46, ColorDrawable(Color.TRANSPARENT), R.drawable.ic_volume_up, Theme.text, 24)
        speak.setOnClickListener { readAloud() }
        top.addView(speak)
        val call = Ui.roundButton(a, 46, ColorDrawable(Color.TRANSPARENT), R.drawable.ic_call, Theme.text, 24)
        call.setOnClickListener { callNumber() }
        top.addView(call)
        root.addView(top, Ui.margins(Ui.lp(Ui.MATCH, Ui.WRAP), Ui.dp(a, 6), Ui.dp(a, 8), Ui.dp(a, 8), Ui.dp(a, 4)))

        scroll = ScrollView(a)
        scroll.isVerticalScrollBarEnabled = false
        box = LinearLayout(a)
        box.orientation = LinearLayout.VERTICAL
        box.setPadding(Ui.dp(a, 14), Ui.dp(a, 6), Ui.dp(a, 14), Ui.dp(a, 24))
        scroll.addView(box, FrameLayout.LayoutParams(Ui.MATCH, Ui.WRAP))
        root.addView(scroll, Ui.lp(Ui.MATCH, 0, 1f))
        setContentView(root)
    }

    private fun fill() {
        val a = this
        box.removeAllViews()
        if (messages.isEmpty()) {
            val e = Ui.text(a, if (Sms.canRead(a)) "Сообщений нет" else "Нет доступа к СМС", 16f, Theme.sub)
            e.gravity = Gravity.CENTER
            box.addView(e, Ui.margins(Ui.lp(Ui.MATCH, Ui.WRAP), 0, Ui.dp(a, 60), 0, 0))
            return
        }
        val dayFmt = SimpleDateFormat("d MMMM yyyy", Locale("ru"))
        val timeFmt = SimpleDateFormat("HH:mm", Locale.getDefault())
        var lastDay = -1
        val cal = Calendar.getInstance()
        val maxW = (resources.displayMetrics.widthPixels * 0.78f).toInt()
        for (m in messages) {
            cal.timeInMillis = m.date
            val day = cal.get(Calendar.YEAR) * 1000 + cal.get(Calendar.DAY_OF_YEAR)
            if (day != lastDay) {
                lastDay = day
                val d = Ui.text(a, dayFmt.format(Date(m.date)), 13f, Theme.sub)
                d.gravity = Gravity.CENTER
                box.addView(d, Ui.margins(Ui.lp(Ui.MATCH, Ui.WRAP), 0, Ui.dp(a, 12), 0, Ui.dp(a, 6)))
            }
            val bubble = LinearLayout(a)
            bubble.orientation = LinearLayout.VERTICAL
            bubble.setPadding(Ui.dp(a, 14), Ui.dp(a, 9), Ui.dp(a, 14), Ui.dp(a, 7))
            bubble.background = if (m.out) Ui.accentFill(Ui.dpf(a, 20f)) else Ui.rounded(Theme.card, Ui.dpf(a, 20f))
            val body = Ui.text(a, m.body, 16f, if (m.out) Color.WHITE else Theme.text)
            body.setTextIsSelectable(true)
            body.maxWidth = maxW
            bubble.addView(body, Ui.lp(Ui.WRAP, Ui.WRAP))
            val tm = Ui.text(a, timeFmt.format(Date(m.date)), 11f, if (m.out) 0xB3FFFFFF.toInt() else Theme.sub)
            bubble.addView(tm, Ui.margins(Ui.lp(Ui.WRAP, Ui.WRAP), 0, Ui.dp(a, 2), 0, 0))
            val lp = Ui.margins(Ui.lp(Ui.WRAP, Ui.WRAP), 0, Ui.dp(a, 3), 0, Ui.dp(a, 3))
            lp.gravity = if (m.out) Gravity.END else Gravity.START
            box.addView(bubble, lp)
        }
        scroll.post { scroll.fullScroll(View.FOCUS_DOWN) }
    }

    private fun callNumber() {
        if (address.any { it.isLetter() }) {
            Toast.makeText(this, "Это буквенный отправитель, ему нельзя позвонить", Toast.LENGTH_SHORT).show()
            return
        }
        val uri = Uri.parse("tel:" + Uri.encode(address))
        try {
            if (Perms.has(this, Manifest.permission.CALL_PHONE)) startActivity(Intent(Intent.ACTION_CALL, uri))
            else startActivity(Intent(Intent.ACTION_DIAL, uri))
        } catch (e: Exception) {
            Toast.makeText(this, "Не удалось позвонить", Toast.LENGTH_SHORT).show()
        }
    }

    /** Проговаривает последнее входящее сообщение выбранным голосом озвучивания. */
    private fun readAloud() {
        val last = messages.lastOrNull { !it.out }
        if (last == null) {
            Toast.makeText(this, "Нет входящих сообщений", Toast.LENGTH_SHORT).show()
            return
        }
        val text = "Сообщение от $title. ${last.body}"
        tts?.let { try { it.stop(); it.shutdown() } catch (_: Exception) {} }
        var t: TextToSpeech? = null
        t = TextToSpeech(applicationContext) { st ->
            val tt = t ?: return@TextToSpeech
            if (st != TextToSpeech.SUCCESS) return@TextToSpeech
            TtsVoices.apply(this, tt)
            tt.speak(text, TextToSpeech.QUEUE_FLUSH, TtsVoices.loud(), "sms")
        }
        tts = t
    }

    override fun onDestroy() {
        tts?.let { try { it.stop(); it.shutdown() } catch (_: Exception) {} }
        tts = null
        super.onDestroy()
    }
}
