package com.loom.app

import android.app.Activity
import android.app.AlertDialog
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.*
import org.json.JSONArray
import org.json.JSONObject

class MainActivity : Activity() {
    private val bg = Color.parseColor("#050507")
    private val card = Color.parseColor("#0C0C11")
    private val line = Color.parseColor("#20202A")
    private val txt = Color.parseColor("#F5F5F7")
    private val muted = Color.parseColor("#8B8B98")
    private val violet = Color.parseColor("#7B5CFA")

    private var convs: JSONArray = JSONArray()
    private var lastSeq = 0
    private var activeId: String? = null
    private var poll: Runnable? = null
    private var activeMsgs: LinearLayout? = null
    private var searchQuery: String = ""
    private var activeScroller: ScrollView? = null
    private val h = Handler(Looper.getMainLooper())

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Api.cookie = getSharedPreferences("loom", MODE_PRIVATE).getString("cookie", null)
        if (Api.cookie != null) boot() else authScreen()
    }

    // ---------- helpers ----------
    private fun dp(v: Int) = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), resources.displayMetrics).toInt()
    private fun rounded(color: Int, radius: Int): GradientDrawable {
        val d = GradientDrawable(); d.setColor(color); d.cornerRadius = dp(radius).toFloat(); return d
    }
    private fun label(t: String, size: Int, color: Int = txt) = TextView(this).apply {
        text = t; setTextColor(color); setTextSize(TypedValue.COMPLEX_UNIT_SP, size.toFloat())
    }
    private fun input(hint: String, password: Boolean = false) = EditText(this).apply {
        this.hint = hint; setTextColor(txt); setHintTextColor(muted)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
        background = rounded(card, 12)
        setPadding(dp(14), dp(12), dp(14), dp(12))
        if (password) inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(10) }
    }
    private fun button(text: String, filled: Boolean = true) = Button(this).apply {
        this.text = text; isAllCaps = false
        setTextColor(if (filled) Color.WHITE else txt)
        background = rounded(if (filled) violet else card, 12)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(8) }
    }
    private fun screen(): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setBackgroundColor(bg)
        setPadding(dp(18), dp(18), dp(18), dp(18))
    }
    private fun toast(m: String) = Toast.makeText(this, m, Toast.LENGTH_SHORT).show()
    private fun prefs() = getSharedPreferences("loom", MODE_PRIVATE)

    // ---------- auth ----------
    private fun authScreen() {
        stopPolling()
        val root = screen()
        val brand = label("L O O M", 30)
        brand.typeface = android.graphics.Typeface.create("sans-serif-condensed", android.graphics.Typeface.BOLD)
        brand.setTextColor(txt)
        root.addView(brand)
        root.addView(label("Private conversations, kept simple.", 14, muted).apply {
            setPadding(0, dp(6), 0, dp(22))
        })
        val email = input("Email")
        email.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS
        val pass = input("Password", password = true)
        root.addView(email); root.addView(pass)
        val status = label("", 13, Color.parseColor("#FCA5A5")).apply { setPadding(0, 0, 0, dp(8)) }
        root.addView(status)
        root.addView(button("Sign in").apply {
            setOnClickListener {
                status.text = ""
                Thread {
                    val r = Api.post("/api/login", JSONObject().put("email", email.text.toString()).put("password", pass.text.toString()))
                    runOnUiThread {
                        if (r.optBoolean("ok")) { saveCookie(); boot() }
                        else if (r.optString("next") == "verify") verifyScreen(r.optString("email"))
                        else status.text = r.optString("error", "Could not sign in")
                    }
                }.start()
            }
        })
        root.addView(button("Create account", filled = false).apply { setOnClickListener { signupScreen() } })
        root.addView(label("Loom keeps messages encrypted at rest. End-to-end encryption is not on yet.", 12, muted).apply { setPadding(0, dp(16), 0, 0) })
        setContentView(scroll(root))
    }

    private fun signupScreen() {
        val root = screen()
        root.addView(label("Create your account", 24).apply { setPadding(0, 0, 0, dp(16)) })
        val name = input("Name")
        val user = input("Username (letters, numbers, underscore)")
        val email = input("Email"); email.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS
        val phone = input("Mobile number, e.g. +201095418955"); phone.inputType = InputType.TYPE_CLASS_PHONE
        val pass = input("Password (8+ characters)", password = true)
        listOf(name, user, email, phone, pass).forEach { root.addView(it) }
        val status = label("", 13, Color.parseColor("#FCA5A5")).apply { setPadding(0, 0, 0, dp(8)) }
        root.addView(status)
        root.addView(button("Create account").apply {
            setOnClickListener {
                status.text = ""
                val body = JSONObject().put("name", name.text.toString()).put("username", user.text.toString())
                    .put("email", email.text.toString()).put("phone", phone.text.toString()).put("password", pass.text.toString())
                Thread {
                    val r = Api.post("/api/signup", body)
                    runOnUiThread {
                        if (r.optBoolean("ok")) verifyScreen(r.optString("email", email.text.toString()))
                        else status.text = r.optString("error", "Could not sign up")
                    }
                }.start()
            }
        })
        root.addView(button("Back to sign in", filled = false).apply { setOnClickListener { authScreen() } })
        setContentView(scroll(root))
    }

    private fun verifyScreen(email: String) {
        val root = screen()
        root.addView(label("Confirm your email", 24).apply { setPadding(0, 0, 0, dp(8)) })
        root.addView(label("Enter the 6-digit code sent to $email", 14, muted).apply { setPadding(0, 0, 0, dp(16)) })
        val code = input("Code"); code.inputType = InputType.TYPE_CLASS_NUMBER
        root.addView(code)
        val status = label("", 13, Color.parseColor("#FCA5A5")).apply { setPadding(0, 0, 0, dp(8)) }
        root.addView(status)
        root.addView(button("Confirm").apply {
            setOnClickListener {
                Thread {
                    val r = Api.post("/api/verify", JSONObject().put("email", email).put("code", code.text.toString()))
                    runOnUiThread { if (r.optBoolean("ok")) { saveCookie(); boot() } else status.text = r.optString("error", "Wrong code") }
                }.start()
            }
        })
        root.addView(button("Send a new code", filled = false).apply {
            setOnClickListener {
                Thread { Api.post("/api/resend", JSONObject().put("email", email)) }.start()
                toast("Requested a new code")
            }
        })
        setContentView(scroll(root))
    }

    private fun saveCookie() { prefs().edit().putString("cookie", Api.cookie).apply() }

    // ---------- chat list ----------
    private fun boot() {
        Thread {
            val me = Api.get("/api/me")
            if (me.optBoolean("ok")) {
                val u = me.optJSONObject("user")
                if (u != null) prefs().edit().putString("uid", u.optString("id")).apply()
                convs = me.optJSONArray("conversations") ?: JSONArray()
            } else if (me.optInt("_status", 0) == 401) {
                Api.cookie = null; prefs().edit().remove("cookie").apply()
                runOnUiThread { authScreen() }
            }
        }.start()
        val root = screen()
        val top = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val brand = label("L O O M", 22)
        brand.typeface = android.graphics.Typeface.create("sans-serif-condensed", android.graphics.Typeface.BOLD)
        top.addView(brand, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        top.addView(button("+").apply {
            layoutParams = LinearLayout.LayoutParams(dp(52), dp(44))
            setOnClickListener { newChatDialog() }
        })
        root.addView(top)
        val list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(0, dp(10), 0, 0) }
        val search = input("Search chats and messages")
        search.inputType = InputType.TYPE_CLASS_TEXT
        search.addTextChangedListener(object : android.text.TextWatcher {
            override fun afterTextChanged(e: android.text.Editable?) {
                val q = e?.toString()?.trim() ?: ""
                searchQuery = q
                if (q.length < 2) { renderList(list); return }
                Thread {
                    val r = Api.get("/api/search?q=" + java.net.URLEncoder.encode(q, "UTF-8"))
                    val hits = r.optJSONArray("results") ?: JSONArray()
                    runOnUiThread { renderSearch(list, hits) }
                }.start()
            }
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
        })
        root.addView(search)
        root.addView(list, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        setContentView(scroll(root))
        renderList(list)
        startPolling(list)
    }

    private fun renderList(list: LinearLayout) {
        list.removeAllViews()
        if (convs.length() == 0) {
            list.addView(label("No conversations yet. Tap + to start one.", 14, muted).apply { setPadding(0, dp(20), 0, 0) })
            return
        }
        for (i in 0 until convs.length()) {
            val c = convs.getJSONObject(i)
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                background = rounded(card, 14); setPadding(dp(12), dp(12), dp(12), dp(12))
            }
            val title = c.optString("title", "Conversation")
            val av = label(title.take(1).uppercase(), 16, Color.WHITE).apply {
                gravity = Gravity.CENTER; background = rounded(hueColor(title), 21)
                layoutParams = LinearLayout.LayoutParams(dp(42), dp(42)).apply { rightMargin = dp(12) }
            }
            row.addView(av)
            val mid = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            mid.addView(label(title + if (c.optString("kind") == "group") "  · group" else "", 15))
            val last = c.optJSONObject("last")
            mid.addView(label((if (last != null) last.optString("body") else "No messages yet").take(60), 13, muted))
            row.addView(mid, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            val unread = c.optInt("unread", 0)
            if (unread > 0) {
                row.addView(label(if (unread > 99) "99+" else unread.toString(), 12, Color.WHITE).apply {
                    gravity = Gravity.CENTER; background = rounded(violet, 10)
                    layoutParams = LinearLayout.LayoutParams(dp(24), dp(22))
                })
            }
            row.setOnClickListener { openConversation(c.optString("id")) }
            list.addView(row, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(8) })
        }
    }

    private fun renderSearch(list: LinearLayout, hits: JSONArray) {
        list.removeAllViews()
        if (hits.length() == 0) {
            list.addView(label("No messages match that.", 14, muted).apply { setPadding(0, dp(20), 0, 0) })
            return
        }
        for (i in 0 until hits.length()) {
            val hrow = hits.getJSONObject(i)
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL; background = rounded(card, 14)
                setPadding(dp(12), dp(10), dp(12), dp(10))
            }
            row.addView(label(hrow.optString("title", "Conversation"), 14))
            row.addView(label(hrow.optString("body", "").take(120), 13, muted))
            row.setOnClickListener { openConversation(hrow.optString("conversation_id")) }
            list.addView(row, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(8) })
        }
    }

    private fun hueColor(seed: String): Int {
        var hsh = 0
        for (ch in seed) hsh = hsh * 31 + ch.code
        val hue = (Math.abs(hsh) % 360).toFloat()
        return Color.HSVToColor(floatArrayOf(hue, 0.55f, 0.62f))
    }

    // ---------- conversation ----------
    private fun openConversation(id: String) {
        activeId = id
        val root = screen()
        val title = convTitle(id)
        val top = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        top.addView(button("<-", filled = false).apply {
            layoutParams = LinearLayout.LayoutParams(dp(56), dp(44))
            setOnClickListener { activeId = null; activeMsgs = null; activeScroller = null; boot() }
        })
        top.addView(label(title, 17), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        root.addView(top)
        val msgs = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(0, dp(10), 0, dp(10)) }
        val scroller = ScrollView(this).apply { addView(msgs) }
        root.addView(scroller, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        val composer = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val field = input("Message")
        field.layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { rightMargin = dp(8) }
        composer.addView(field)
        val send = button("Send").apply { layoutParams = LinearLayout.LayoutParams(dp(80), dp(46)) }
        composer.addView(send)
        root.addView(composer)
        setContentView(root)
        activeMsgs = msgs
        activeScroller = scroller
        loadMessages(id, msgs, scroller)
        send.setOnClickListener {
            val body = field.text.toString().trim()
            if (body.isEmpty()) return@setOnClickListener
            field.setText("")
            Thread {
                val r = Api.post("/api/conversations/$id/messages", JSONObject().put("body", body))
                runOnUiThread { if (!r.optBoolean("ok")) toast(r.optString("error", "Not sent")) else loadMessages(id, msgs, scroller) }
            }.start()
        }
    }

    private fun loadMessages(id: String, msgs: LinearLayout, scroller: ScrollView) {
        Thread {
            val r = Api.get("/api/conversations/$id/messages")
            if (!r.optBoolean("ok")) return@Thread
            val arr = r.optJSONArray("messages") ?: JSONArray()
            runOnUiThread {
                val wasAtBottom = scroller.height + scroller.scrollY >= msgs.height - dp(48)
                val firstLoad = msgs.childCount == 0
                msgs.removeAllViews()
                for (i in 0 until arr.length()) {
                    val m = arr.getJSONObject(i)
                    val mine = m.optString("sender_id") == myId()
                    val bubble = label(m.optString("body"), 15, if (mine) Color.WHITE else txt).apply {
                        background = rounded(if (mine) violet else card, 16)
                        setPadding(dp(12), dp(9), dp(12), dp(9))
                        maxWidth = resources.displayMetrics.widthPixels * 3 / 4
                    }
                    val wrap = LinearLayout(this).apply {
                        orientation = LinearLayout.VERTICAL
                        gravity = if (mine) Gravity.END else Gravity.START
                        setPadding(0, dp(2), 0, dp(2))
                    }
                    wrap.addView(bubble)
                    msgs.addView(wrap)
                    lastSeq = maxOf(lastSeq, m.optInt("seq", 0))
                }
                if (arr.length() > 0) {
                    val top = arr.getJSONObject(arr.length() - 1).optInt("seq", 0)
                    Thread { Api.post("/api/conversations/$id/read", JSONObject().put("seq", top)) }.start()
                }
                if (firstLoad || wasAtBottom) scroller.post { scroller.fullScroll(View.FOCUS_DOWN) }
            }
        }.start()
    }

    private fun myId(): String = prefs().getString("uid", "") ?: ""

    private fun convTitle(id: String): String {
        for (i in 0 until convs.length()) {
            val c = convs.getJSONObject(i)
            if (c.optString("id") == id) return c.optString("title", "Conversation")
        }
        return "Conversation"
    }

    private fun startPolling(list: LinearLayout) {
        stopPolling()
        poll = object : Runnable {
            override fun run() {
                Thread {
                    val r = Api.get("/api/poll?since=$lastSeq")
                    if (r.optBoolean("ok")) {
                        val u = r.optJSONObject("user")
                        if (u != null) prefs().edit().putString("uid", u.optString("id")).apply()
                        convs = r.optJSONArray("conversations") ?: JSONArray()
                        val fresh = r.optJSONArray("messages") ?: JSONArray()
                        for (i in 0 until fresh.length()) lastSeq = maxOf(lastSeq, fresh.getJSONObject(i).optInt("seq", 0))
                        var touchedActive = false
                        for (i in 0 until fresh.length()) {
                            if (fresh.getJSONObject(i).optString("conversation_id") == activeId) touchedActive = true
                        }
                        runOnUiThread {
                            if (activeId == null && searchQuery.length < 2) renderList(list)
                            else if (touchedActive) {
                                val m = activeMsgs; val sc = activeScroller
                                if (m != null && sc != null) loadMessages(activeId!!, m, sc)
                            }
                        }
                    } else if (r.optInt("_status", 0) == 401) {
                        runOnUiThread { Api.cookie = null; prefs().edit().remove("cookie").apply(); authScreen() }
                    }
                }.start()
                h.postDelayed(this, 3000)
            }
        }
        h.post(poll!!)
    }

    private fun stopPolling() { poll?.let { h.removeCallbacks(it) }; poll = null }

    // ---------- new chat ----------
    private fun newChatDialog() {
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(16), dp(16), dp(16), dp(16)); setBackgroundColor(bg) }
        val user = input("Start a chat with @username")
        val groupTitle = input("Or create a group: name")
        val members = input("Group members, comma separated usernames")
        box.addView(user); box.addView(groupTitle); box.addView(members)
        val dlg = AlertDialog.Builder(this).setView(box).setCancelable(true).create()
        box.addView(button("Open 1:1 chat").apply {
            setOnClickListener {
                val u = user.text.toString().trim()
                if (u.isEmpty()) return@setOnClickListener
                Thread {
                    val r = Api.post("/api/conversations", JSONObject().put("kind", "dm").put("username", u))
                    runOnUiThread {
                        dlg.dismiss()
                        if (r.optBoolean("ok")) openConversation(r.optString("id")) else toast(r.optString("error", "Could not start chat"))
                    }
                }.start()
            }
        })
        box.addView(button("Create group", filled = false).apply {
            setOnClickListener {
                val t = groupTitle.text.toString().trim()
                val names = members.text.toString().split(",").map { it.trim() }.filter { it.isNotEmpty() }
                if (t.isEmpty() || names.isEmpty()) return@setOnClickListener
                Thread {
                    val body = JSONObject().put("kind", "group").put("title", t).put("members", JSONArray(names))
                    val r = Api.post("/api/conversations", body)
                    runOnUiThread {
                        dlg.dismiss()
                        if (r.optBoolean("ok")) openConversation(r.optString("id")) else toast(r.optString("error", "Could not create group"))
                    }
                }.start()
            }
        })
        dlg.show()
    }

    private fun scroll(v: View): ScrollView = ScrollView(this).apply { setBackgroundColor(bg); addView(v) }

    override fun onDestroy() { super.onDestroy(); stopPolling() }
}
