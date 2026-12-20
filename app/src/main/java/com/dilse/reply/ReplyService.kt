package com.dilse.reply

import android.app.*
import android.content.*
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.widget.Toast
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors

object Gemini {
    fun ask(ctx: Context, name: String, msgs: List<String>): Result<List<Pair<String, String>>> = runCatching {
        val p = ctx.getSharedPreferences("p", 0)
        val key = (p.getString("key", "") ?: "").trim()
        require(key.isNotEmpty()) { "API key nahi daali. App kholke key save karo." }
        val model = (p.getString("model", "gemini-3.1-flash-lite") ?: "").trim()
        val me = if (p.getString("me", "m") == "m") "ladka" else "ladki"
        val ot = if (p.getString("ot", "f") == "m") "ladka" else "ladki"
        val prompt = "Tum ek dating aur chat coach ho jo Hinglish mein likhta hai (Hindi ya Urdu Roman script mein, thodi English ke saath).\n" +
            "Mera gender: $me. Samne wale ($name) ka gender: $ot.\n" +
            "Neeche unke recent messages hain (sabse naya sabse neeche). Last message ko context ke saath dhyan se samjho: mood, tone, emojis, sawaal, ishaare.\n" +
            "Mere liye 3 alag replies likho jo sach mein flirty, charming aur natural lagein, jaise ek confident aur witty insaan WhatsApp pe type karta hai.\n" +
            "Rules: har reply seedha last message ka jawab de aur uski koi specific cheez pakde, generic line bilkul nahi. Har reply 1 se 2 chhote sentences ka ho, thodi emojis theek hain. Verbs gender ke hisaab se bilkul sahi hon. Cringe, gandi, pushy ya disrespectful baat nahi. Agar samne wala udaas, naraz ya busy ho to pehle care, flirt halka. Jahan mumkin ho end mein sawaal ya hook do.\n" +
            "Teen tone: Mazaakiya (playful teasing), Pyaara (sweet aur warm), Bold (confident, thoda daring par respectful).\n" +
            "Sirf valid JSON do: {\"replies\":[{\"tone\":\"Mazaakiya\",\"text\":\"...\"},{\"tone\":\"Pyaara\",\"text\":\"...\"},{\"tone\":\"Bold\",\"text\":\"...\"}]}\n" +
            "Messages:\n" + msgs.joinToString("\n") { "- $it" }
        val body = JSONObject()
            .put("contents", JSONArray().put(JSONObject().put("parts", JSONArray().put(JSONObject().put("text", prompt)))))
            .put("generationConfig", JSONObject().put("responseMimeType", "application/json").put("temperature", 1.0))
        val c = URL("https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent").openConnection() as HttpURLConnection
        c.requestMethod = "POST"
        c.connectTimeout = 15000
        c.readTimeout = 40000
        c.doOutput = true
        c.setRequestProperty("Content-Type", "application/json")
        c.setRequestProperty("x-goog-api-key", key)
        c.outputStream.use { it.write(body.toString().toByteArray()) }
        val code = c.responseCode
        val txt = (if (code in 200..299) c.inputStream else c.errorStream).bufferedReader().use { it.readText() }
        if (code !in 200..299) error("HTTP $code: " + txt.take(200))
        val parts = JSONObject(txt).getJSONArray("candidates").getJSONObject(0)
            .getJSONObject("content").getJSONArray("parts")
        val sb = StringBuilder()
        for (i in 0 until parts.length()) sb.append(parts.getJSONObject(i).optString("text"))
        val clean = sb.toString().trim().removePrefix("```json").removeSuffix("```").trim()
        val arr = JSONObject(clean).getJSONArray("replies")
        (0 until arr.length()).map { arr.getJSONObject(it).getString("tone") to arr.getJSONObject(it).getString("text") }
    }
}

class ReplyService : NotificationListenerService() {
    private val hist = HashMap<String, ArrayList<String>>()
    private val ex = Executors.newSingleThreadExecutor()

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        if (sbn.packageName != "com.whatsapp" && sbn.packageName != "com.whatsapp.w4b") return
        val n = sbn.notification
        if (n.flags and Notification.FLAG_GROUP_SUMMARY != 0) return
        val e = n.extras
        val title = e.getCharSequence(Notification.EXTRA_TITLE)?.toString() ?: return
        val text = e.getCharSequence(Notification.EXTRA_TEXT)?.toString() ?: return
        if (e.getBoolean("android.isGroupConversation")) return
        if (title == "WhatsApp" || Regex("^\\d+ (new )?messages?").containsMatchIn(text)) return
        val h = hist.getOrPut(title) { ArrayList() }
        if (h.lastOrNull() != text) h.add(text)
        while (h.size > 6) h.removeAt(0)
        val snap = ArrayList(h)
        val id = title.hashCode()
        ex.execute { post(title, id, Gemini.ask(this, title.split(" ")[0], snap)) }
    }

    private fun post(title: String, id: Int, r: Result<List<Pair<String, String>>>) {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel("r", "Reply suggestions", NotificationManager.IMPORTANCE_HIGH))
        val b = Notification.Builder(this, "r")
            .setSmallIcon(android.R.drawable.ic_dialog_email)
            .setContentTitle("Reply for $title")
            .setAutoCancel(true)
        r.onSuccess { list ->
            val icons = listOf("😜", "🤍", "😎")
            b.setContentText(list.first().second)
            b.setStyle(Notification.BigTextStyle().bigText(list.mapIndexed { i, x -> "${icons.getOrElse(i) { "💬" }} ${x.second}" }.joinToString("\n\n")))
            list.take(3).forEachIndexed { i, x ->
                val pi = PendingIntent.getBroadcast(
                    this, id * 3 + i,
                    Intent(this, CopyReceiver::class.java).putExtra("t", x.second).putExtra("id", id),
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
                b.addAction(Notification.Action.Builder(0, "Copy " + x.first, pi).build())
            }
        }.onFailure {
            b.setContentText("Error: " + (it.message ?: "pata nahi"))
            b.setStyle(Notification.BigTextStyle().bigText("Error: " + (it.message ?: "pata nahi")))
        }
        nm.notify(id, b.build())
    }
}

class CopyReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, i: Intent) {
        val t = i.getStringExtra("t") ?: return
        val cm = ctx.getSystemService(ClipboardManager::class.java)
        cm.setPrimaryClip(ClipData.newPlainText("reply", t))
        ctx.getSystemService(NotificationManager::class.java).cancel(i.getIntExtra("id", 0))
        Toast.makeText(ctx, "Copy ho gaya, WhatsApp mein paste karo", Toast.LENGTH_SHORT).show()
    }
}
