package com.mahin.ira

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.AlarmClock
import android.speech.RecognizerIntent
import android.speech.tts.TextToSpeech
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Locale

class MainActivity : AppCompatActivity(), TextToSpeech.OnInitListener {

    private lateinit var keyBox: EditText
    private lateinit var startBtn: Button
    private lateinit var chatLog: TextView
    private lateinit var chatScroll: ScrollView
    private lateinit var inputRow: View
    private lateinit var inputBox: EditText
    private lateinit var tts: TextToSpeech

    private var running = false
    private val history = JSONArray()

    private val voiceLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
            if (r.resultCode == RESULT_OK) {
                val t = r.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()
                if (t != null) handle(t)
            }
        }

    private val system = """
Tumi ইরা, Mahin er personal voice assistant. Bangla te chhoto kore uttor dao.
Shudhu ekta JSON object e uttor dao, onno kichu likho na:
{"say":"ki bolbe","action":"none","arg":""}
action er man: none, call, alarm, timer, search, youtube, open_url.
call: arg = phone number (shudhu number). Number na jante chaile action none rakho ar number chao.
alarm: arg = "HH:MM" (24 ghonta format).
timer: arg = second er sonkha.
search: arg = Google search er kotha.
youtube: arg = YouTube e ki khujbe.
open_url: arg = pura website link.
Sadharon proshno ba lekhar kaj hole action none rekhe say te uttor dao.
""".trimIndent()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        keyBox = findViewById(R.id.keyBox)
        startBtn = findViewById(R.id.startBtn)
        chatLog = findViewById(R.id.chatLog)
        chatScroll = findViewById(R.id.chatScroll)
        inputRow = findViewById(R.id.inputRow)
        inputBox = findViewById(R.id.inputBox)
        tts = TextToSpeech(this, this)

        val prefs = getSharedPreferences("ira", MODE_PRIVATE)
        keyBox.setText(prefs.getString("key", ""))

        startBtn.setOnClickListener {
            val k = keyBox.text.toString().trim()
            if (k.isEmpty()) {
                Toast.makeText(this, "Age API key boshao", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            prefs.edit().putString("key", k).apply()
            running = true
            startBtn.visibility = View.GONE
            keyBox.visibility = View.GONE
            inputRow.visibility = View.VISIBLE
            say("আমি ইরা। বলো, কী করতে পারি?")
        }

        findViewById<Button>(R.id.sendBtn).setOnClickListener {
            val t = inputBox.text.toString()
            inputBox.setText("")
            handle(t)
        }

        findViewById<Button>(R.id.micBtn).setOnClickListener {
            val i = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE, "bn-BD")
            try {
                voiceLauncher.launch(i)
            } catch (e: ActivityNotFoundException) {
                Toast.makeText(this, "Voice option paoa jayni, keyboard e likho", Toast.LENGTH_LONG).show()
            }
        }
    }

    override fun onInit(status: Int) {
        if (status == TextToSpeech.SUCCESS) tts.language = Locale("bn", "BD")
    }

    override fun onDestroy() {
        tts.shutdown()
        super.onDestroy()
    }

    private fun log(s: String) {
        chatLog.append(s + "\n\n")
        chatScroll.post { chatScroll.fullScroll(View.FOCUS_DOWN) }
    }

    private fun say(s: String) {
        log("ইরা: $s")
        tts.speak(s, TextToSpeech.QUEUE_FLUSH, null, "ira")
    }

    private fun handle(text: String) {
        val t = text.trim()
        if (t.isEmpty() || !running) return
        log("তুমি: $t")
        val low = t.lowercase()
        if (low.contains("shut down") || low.contains("shutdown") ||
            t.contains("শাট ডাউন") || t.contains("শাটডাউন")
        ) {
            say("ঠিক আছে, বন্ধ হচ্ছি।")
            Handler(Looper.getMainLooper()).postDelayed({ finishAndRemoveTask() }, 2500)
            return
        }
        history.put(JSONObject().put("role", "user").put("content", t))
        while (history.length() > 12) {
            history.remove(0)
            history.remove(0)
        }
        Thread {
            try {
                val reply = askClaude()
                history.put(JSONObject().put("role", "assistant").put("content", reply))
                runOnUiThread { act(reply) }
            } catch (e: Exception) {
                runOnUiThread { log("Error: ${e.message}") }
            }
        }.start()
    }

    private fun askClaude(): String {
        val key = getSharedPreferences("ira", MODE_PRIVATE).getString("key", "") ?: ""
        val body = JSONObject()
            .put("model", "claude-haiku-5-5")
            .put("max_tokens", 500)
            .put("system", system)
            .put("messages", history)
        val c = URL("https://api.anthropic.com/v1/messages").openConnection() as HttpURLConnection
        c.requestMethod = "POST"
        c.setRequestProperty("x-api-key", key)
        c.setRequestProperty("anthropic-version", "2023-06-01")
        c.setRequestProperty("content-type", "application/json")
        c.doOutput = true
        c.outputStream.use { it.write(body.toString().toByteArray()) }
        val code = c.responseCode
        val stream = if (code in 200..299) c.inputStream else c.errorStream
        val resp = stream.bufferedReader().readText()
        if (code !in 200..299) throw Exception("HTTP $code: $resp")
        return JSONObject(resp).getJSONArray("content").getJSONObject(0).getString("text")
    }

       private fun askGemini(): String {
        val key = getSharedPreferences("ira", MODE_PRIVATE).getString("key", "") ?: ""
        val contents = JSONArray()
        for (i in 0 until history.length()) {
            val m = history.getJSONObject(i)
            val role = if (m.getString("role") == "assistant") "model" else "user"
            contents.put(
                JSONObject().put("role", role).put(
                    "parts", JSONArray().put(JSONObject().put("text", m.getString("content")))
                )
            )
        }
        val body = JSONObject()
            .put("systemInstruction", JSONObject().put("parts", JSONArray().put(JSONObject().put("text", system))))
            .put("contents", contents)
            .put("generationConfig", JSONObject().put("responseMimeType", "application/json"))
        val c = URL("https://generativelanguage.googleapis.com/v1beta/models/gemini-flash-latest:generateContent")
            .openConnection() as HttpURLConnection
        c.requestMethod = "POST"
        c.setRequestProperty("x-goog-api-key", key)
        c.setRequestProperty("content-type", "application/json")
        c.doOutput = true
        c.outputStream.use { it.write(body.toString().toByteArray()) }
        val code = c.responseCode
        val stream = if (code in 200..299) c.inputStream else c.errorStream
        val resp = stream.bufferedReader().readText()
        if (code !in 200..299) throw Exception("HTTP $code: $resp")
        return JSONObject(resp).getJSONArray("candidates").getJSONObject(0)
            .getJSONObject("content").getJSONArray("parts").getJSONObject(0).getString("text")
    } 
    
    private fun act(reply: String) {
        var say = reply
        var action = "none"
        var arg = ""
        try {
            val s = reply.indexOf('{')
            val e = reply.lastIndexOf('}')
            val j = JSONObject(reply.substring(s, e + 1))
            say = j.optString("say", reply)
            action = j.optString("action", "none")
            arg = j.optString("arg", "")
        } catch (e: Exception) {
        }
        say(say)
        try {
            when (action) {
                "call" -> startActivity(Intent(Intent.ACTION_DIAL, Uri.parse("tel:$arg")))
                "alarm" -> {
                    val p = arg.split(":")
                    startActivity(
                        Intent(AlarmClock.ACTION_SET_ALARM)
                            .putExtra(AlarmClock.EXTRA_HOUR, p[0].trim().toInt())
                            .putExtra(AlarmClock.EXTRA_MINUTES, p[1].trim().toInt())
                            .putExtra(AlarmClock.EXTRA_SKIP_UI, true)
                    )
                }
                "timer" -> startActivity(
                    Intent(AlarmClock.ACTION_SET_TIMER)
                        .putExtra(AlarmClock.EXTRA_LENGTH, arg.trim().toInt())
                        .putExtra(AlarmClock.EXTRA_SKIP_UI, true)
                )
                "search" -> open("https://www.google.com/search?q=" + URLEncoder.encode(arg, "UTF-8"))
                "youtube" -> open("https://www.youtube.com/results?search_query=" + URLEncoder.encode(arg, "UTF-8"))
                "open_url" -> open(arg)
            }
        } catch (e: Exception) {
            log("Kaj ta korte parlam na: ${e.message}")
        }
    }

    private fun open(url: String) {
        startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
    }
}
