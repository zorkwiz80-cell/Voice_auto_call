package com.example.voiceanswer

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.widget.Toast
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/**
 * Обновление приложения без Play Маркета: новая версия берётся со страницы Releases на GitHub.
 * Версия читается из app/build.gradle.kts ветки main, APK скачивается из релиза «latest».
 */
object Updater {
    private const val REPO = "zorkwiz80-cell/Voice_auto_call"
    private const val GRADLE_URL = "https://raw.githubusercontent.com/$REPO/main/app/build.gradle.kts"
    private const val APK_URL = "https://github.com/$REPO/releases/download/latest/VoiceAnswer.apk"
    const val ACTION_RESULT = "com.example.voicephone.UPDATE_RESULT"

    class Info(val code: Int, val name: String)

    private val main = Handler(Looper.getMainLooper())
    @Volatile
    private var busy = false

    fun installedCode(ctx: Context): Int = try {
        val pi = ctx.packageManager.getPackageInfo(ctx.packageName, 0)
        if (Build.VERSION.SDK_INT >= 28) pi.longVersionCode.toInt() else @Suppress("DEPRECATION") pi.versionCode
    } catch (e: Exception) {
        0
    }

    fun installedName(ctx: Context): String = try {
        ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName ?: ""
    } catch (e: Exception) {
        ""
    }

    private fun get(url: String): ByteArray? {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 10000
        c.readTimeout = 20000
        c.instanceFollowRedirects = true
        return try {
            if (c.responseCode != 200) null else c.inputStream.use { it.readBytes() }
        } finally {
            c.disconnect()
        }
    }

    /** Проверяет, есть ли версия новее установленной. [done] вызывается в главном потоке: Info — есть обновление, null — нет, error — причина сбоя. */
    fun check(ctx: Context, done: (info: Info?, error: String?) -> Unit) {
        val app = ctx.applicationContext
        Thread {
            var info: Info? = null
            var err: String? = null
            try {
                val txt = get(GRADLE_URL)?.toString(Charsets.UTF_8)
                if (txt == null) {
                    err = "Нет связи с GitHub"
                } else {
                    val code = Regex("versionCode\\s*=\\s*(\\d+)").find(txt)?.groupValues?.get(1)?.toIntOrNull()
                    val name = Regex("versionName\\s*=\\s*\"([^\"]+)\"").find(txt)?.groupValues?.get(1).orEmpty()
                    if (code == null) err = "Не удалось определить версию" else if (code > installedCode(app)) info = Info(code, name)
                }
            } catch (e: Exception) {
                err = "Нет связи с GitHub"
            }
            Prefs.setLastUpdateCheck(app, System.currentTimeMillis())
            main.post { done(info, err) }
        }.start()
    }

    /** Раз в несколько часов при запуске: если вышла новая версия — показывает предложение. */
    fun autoCheck(ctx: Context, onFound: (Info) -> Unit) {
        if (ctx.resources.getBoolean(R.bool.is_beta)) return // бета не обновляется сама
        if (!Prefs.updateCheck(ctx)) return
        if (System.currentTimeMillis() - Prefs.lastUpdateCheck(ctx) < 6 * 3600 * 1000L) return
        check(ctx) { info, _ -> if (info != null) onFound(info) }
    }

    /** Скачивает APK и запускает установку. */
    fun downloadAndInstall(ctx: Context, status: ((String) -> Unit)? = null) {
        val app = ctx.applicationContext
        if (busy) return
        if (!canInstall(app)) {
            Toast.makeText(app, "Разрешите приложению устанавливать обновления и вернитесь назад", Toast.LENGTH_LONG).show()
            try {
                val i = Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + app.packageName))
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                app.startActivity(i)
            } catch (_: Exception) {
            }
            return
        }
        busy = true
        status?.invoke("Скачиваю…")
        Thread {
            var file: File? = null
            var err: String? = null
            try {
                val f = File(app.cacheDir, "update.apk")
                val c = URL(APK_URL).openConnection() as HttpURLConnection
                c.connectTimeout = 15000
                c.readTimeout = 30000
                c.instanceFollowRedirects = true
                if (c.responseCode != 200) {
                    err = "Не удалось скачать (код ${c.responseCode})"
                } else {
                    val total = c.contentLengthLong
                    var read = 0L
                    var lastPct = -1
                    c.inputStream.use { ins ->
                        f.outputStream().use { out ->
                            val buf = ByteArray(64 * 1024)
                            while (true) {
                                val n = ins.read(buf)
                                if (n < 0) break
                                out.write(buf, 0, n)
                                read += n
                                if (total > 0) {
                                    val pct = (read * 100 / total).toInt()
                                    if (pct != lastPct && pct % 5 == 0) {
                                        lastPct = pct
                                        main.post { status?.invoke("Скачиваю… $pct%") }
                                    }
                                }
                            }
                        }
                    }
                    if (f.length() < 100_000) err = "Файл обновления повреждён" else file = f
                }
                c.disconnect()
            } catch (e: Exception) {
                err = "Ошибка загрузки: " + (e.message ?: "")
            }
            main.post {
                busy = false
                if (file == null) {
                    status?.invoke(err ?: "Ошибка")
                    Toast.makeText(app, err ?: "Ошибка", Toast.LENGTH_LONG).show()
                } else {
                    status?.invoke("Устанавливаю…")
                    install(app, file)
                }
            }
        }.start()
    }

    fun canInstall(ctx: Context): Boolean =
        Build.VERSION.SDK_INT < 26 || ctx.packageManager.canRequestPackageInstalls()

    private fun install(app: Context, file: File) {
        try {
            val pi = app.packageManager.packageInstaller
            val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
            if (Build.VERSION.SDK_INT >= 31) {
                // при повторных обновлениях система может не спрашивать подтверждение
                params.setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
            }
            val id = pi.createSession(params)
            pi.openSession(id).use { s ->
                file.inputStream().use { ins ->
                    s.openWrite("update.apk", 0, file.length()).use { out ->
                        ins.copyTo(out)
                        s.fsync(out)
                    }
                }
                val i = Intent(app, UpdateReceiver::class.java).setAction(ACTION_RESULT)
                val flags = PendingIntent.FLAG_UPDATE_CURRENT or (if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0)
                val pend = PendingIntent.getBroadcast(app, id, i, flags)
                s.commit(pend.intentSender)
            }
        } catch (e: Exception) {
            Toast.makeText(app, "Не удалось установить: " + (e.message ?: ""), Toast.LENGTH_LONG).show()
        }
    }
}

/** Получает ответ системного установщика: показывает окно подтверждения или причину ошибки. */
class UpdateReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.getIntExtra(PackageInstaller.EXTRA_STATUS, -1)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                @Suppress("DEPRECATION")
                val confirm = intent.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)
                if (confirm != null) {
                    confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    try {
                        context.startActivity(confirm)
                    } catch (_: Exception) {
                    }
                }
            }
            PackageInstaller.STATUS_SUCCESS -> {
            }
            else -> {
                val msg = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE) ?: "ошибка"
                Toast.makeText(context, "Обновление не установлено: $msg", Toast.LENGTH_LONG).show()
            }
        }
    }
}
