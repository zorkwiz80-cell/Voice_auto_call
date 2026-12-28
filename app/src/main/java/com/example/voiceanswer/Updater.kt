package com.example.voiceanswer

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import androidx.core.content.FileProvider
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
    private const val API_URL = "https://api.github.com/repos/$REPO/releases/latest"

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
        if (!Prefs.updateCheck(ctx)) return
        if (System.currentTimeMillis() - Prefs.lastUpdateCheck(ctx) < 6 * 3600 * 1000L) return
        check(ctx) { info, _ -> if (info != null) onFound(info) }
    }

    /** Скачивает APK и запускает установку. */
    fun downloadAndInstall(ctx: Context, status: ((String) -> Unit)? = null) {
        val app = ctx.applicationContext
        if (busy) return
        busy = true
        status?.invoke("Обновляю…")
        Thread {
            var file: File? = null
            var err: String? = null
            try {
                // Получаем URL APK из GitHub API (тег релиза)
                val api = URL(API_URL).openConnection() as HttpURLConnection
                api.connectTimeout = 10000
                api.readTimeout = 15000
                api.instanceFollowRedirects = true
                if (api.responseCode != 200) {
                    err = "Не удалось получить информацию о релизе"
                } else {
                    val json = api.inputStream.use { it.readBytes() }.toString(Charsets.UTF_8)
                    api.disconnect()
                    // Ищем browser_download_url в assets
                    val urlMatch = Regex("\"browser_download_url\":\"([^\"]+VoiceAnswer\\.apk)\"").find(json)
                    val apkUrl = urlMatch?.groupValues?.get(1)
                    if (apkUrl.isNullOrEmpty()) {
                        err = "Не найден APK в релизе"
                    } else {
                        // Скачиваем APK
                        status?.invoke("Скачиваю…")
                        val f = File(app.cacheDir, "update.apk")
                        val c = URL(apkUrl).openConnection() as HttpURLConnection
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
                            c.disconnect()
                            if (f.length() < 100_000) err = "Файл обновления повреждён" else file = f
                        }
                    }
                }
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

    private fun install(app: Context, file: File) {
        try {
            val uri = FileProvider.getUriForFile(app, "${app.packageName}.fileprovider", file)
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            app.startActivity(intent)
        } catch (e: Exception) {
            main.post {
                Toast.makeText(app, "Не удалось запустить установку: " + (e.message ?: ""), Toast.LENGTH_LONG).show()
            }
        }
    }
}
