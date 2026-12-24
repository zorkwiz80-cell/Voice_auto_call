package com.example.voiceanswer

import android.Manifest
import android.content.Context
import android.provider.Telephony

/** Одна переписка (все СМС с одним номером). */
class SmsThread(
    val key: String,
    val address: String,
    val name: String?,
    val snippet: String,
    val date: Long,
    val count: Int,
    val unread: Int,
    val lastOut: Boolean
) {
    val title: String get() = if (!name.isNullOrBlank()) name else Sms.pretty(address)
}

class SmsMsg(val id: Long, val body: String, val date: Long, val out: Boolean)

/** Чтение СМС телефона (нужно разрешение READ_SMS). Только чтение: ничего не отправляем и не меняем. */
object Sms {

    fun pretty(address: String): String =
        if (address.any { it.isLetter() }) address else if (address.isBlank()) "Неизвестный номер" else Calls.formatNumber(address)

    /** Ключ переписки: последние 10 цифр номера, а для буквенных отправителей («Sber») — само имя. */
    fun key(address: String): String {
        val k = Repo.numKey(address)
        return if (k.length >= 5 && address.none { it.isLetter() }) k else address.lowercase()
    }

    private fun readPrefs(c: Context) = c.getSharedPreferences("sms_read", Context.MODE_PRIVATE)

    /** Помечает переписку прочитанной в этом приложении (системную базу СМС не меняем — для этого нужно быть приложением СМС по умолчанию). */
    fun markRead(c: Context, address: String, upToDate: Long) {
        val k = key(address)
        val p = readPrefs(c)
        if (upToDate > p.getLong(k, 0L)) p.edit().putLong(k, upToDate).apply()
    }

    fun canRead(c: Context): Boolean = Perms.has(c, Manifest.permission.READ_SMS)

    /** Переписки, новые сверху. [names] — карта «ключ номера → имя из контактов». */
    fun threads(c: Context, names: Map<String, String>): List<SmsThread> {
        if (!canRead(c)) return emptyList()
        class Acc(val address: String, val snippet: String, val date: Long, val lastOut: Boolean) {
            var count = 0
            var unread = 0
        }
        val map = LinkedHashMap<String, Acc>()
        val readUp = readPrefs(c).all
        try {
            c.contentResolver.query(
                Telephony.Sms.CONTENT_URI,
                arrayOf("address", "body", "date", "type", "read"),
                null, null, "date DESC"
            )?.use { q ->
                var n = 0
                while (q.moveToNext() && n < 4000) {
                    n++
                    val type = q.getInt(3)
                    if (type == 3) continue // черновик
                    val address = q.getString(0).orEmpty()
                    val k = key(address)
                    val acc = map.getOrPut(k) { Acc(address, q.getString(1).orEmpty(), q.getLong(2), type != 1) }
                    acc.count++
                    val seen = (readUp[k] as? Long) ?: 0L
                    if (type == 1 && q.getInt(4) == 0 && q.getLong(2) > seen) acc.unread++
                }
            }
        } catch (_: Exception) {
        }
        return map.map { (k, a) ->
            SmsThread(k, a.address, names[Repo.numKey(a.address)].takeIf { a.address.none { ch -> ch.isLetter() } }, a.snippet, a.date, a.count, a.unread, a.lastOut)
        }
    }

    /** Сообщения одной переписки по порядку (старые сверху), не больше 600 последних. */
    fun messages(c: Context, address: String): List<SmsMsg> {
        if (!canRead(c)) return emptyList()
        val want = key(address)
        val out = ArrayList<SmsMsg>()
        try {
            val digits = Repo.numKey(address)
            val sel = if (want == digits && digits.isNotEmpty()) "address LIKE ?" else "address = ?"
            val arg = if (want == digits && digits.isNotEmpty()) "%$digits%" else address
            c.contentResolver.query(
                Telephony.Sms.CONTENT_URI,
                arrayOf("_id", "address", "body", "date", "type"),
                sel, arrayOf(arg), "date DESC"
            )?.use { q ->
                while (q.moveToNext() && out.size < 600) {
                    val type = q.getInt(4)
                    if (type == 3) continue
                    if (key(q.getString(1).orEmpty()) != want) continue
                    out.add(SmsMsg(q.getLong(0), q.getString(2).orEmpty(), q.getLong(3), type != 1))
                }
            }
        } catch (_: Exception) {
        }
        out.reverse()
        return out
    }
}
