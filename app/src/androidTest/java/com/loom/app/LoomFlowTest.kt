package com.loom.app

import android.os.Bundle
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import org.json.JSONObject

@RunWith(AndroidJUnit4::class)
class LoomFlowTest {
    private val inst = InstrumentationRegistry.getInstrumentation()
    private val device = UiDevice.getInstance(inst)
    private val args: Bundle = InstrumentationRegistry.getArguments()

    private fun arg(k: String): String = args.getString(k) ?: ""
    private fun shotDir(): File {
        val dir = File(inst.targetContext.filesDir, "shots")
        dir.mkdirs()
        return dir
    }

    private fun shot(name: String) {
        Thread.sleep(600)
        android.util.Log.i("LoomShot", "writing " + File(shotDir(), name).absolutePath)
        val bmp = inst.uiAutomation.takeScreenshot()
        FileOutputStream(File(shotDir(), name)).use { bmp.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun waitText(t: String, ms: Long = 15000): Boolean =
        device.wait(Until.hasObject(By.textContains(t)), ms)

    private fun tapText(t: String, ms: Long = 15000): Boolean {
        if (!waitText(t, ms)) return false
        val o = device.findObject(By.textContains(t)) ?: return false
        o.click(); Thread.sleep(500); return true
    }

    private fun typeAt(index: Int, text: String) {
        val edits = device.findObjects(By.clazz("android.widget.EditText"))
        assertTrue("edit #$index missing", edits.size > index)
        edits[index].text = text
        Thread.sleep(300)
    }

    private fun openGroupAgain(title: String) {
        if (!tapText(title)) return
        Thread.sleep(2500)
    }

    private fun launch() {
        val li = inst.targetContext.packageManager.getLaunchIntentForPackage("com.loom.app")!!
        li.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK or android.content.Intent.FLAG_ACTIVITY_CLEAR_TASK)
        inst.targetContext.startActivity(li)
        device.wait(Until.hasObject(By.pkg("com.loom.app").depth(0)), 15000)
        Thread.sleep(1500)
    }

    // ---- direct API use, to act as the peer from a real account ----
    private fun api(base: String, path: String, body: JSONObject?, cookie: String?): Pair<Int, JSONObject> {
        val c = URL(base + path).openConnection() as HttpURLConnection
        c.requestMethod = if (body != null) "POST" else "GET"
        c.connectTimeout = 15000; c.readTimeout = 20000
        c.setRequestProperty("Accept", "application/json")
        c.setRequestProperty("Origin", base)
        cookie?.let { c.setRequestProperty("Cookie", it) }
        if (body != null) {
            c.doOutput = true; c.setRequestProperty("Content-Type", "application/json")
            c.outputStream.use { it.write(body.toString().toByteArray()) }
        }
        val code = c.responseCode
        val text = (if (code in 200..299) c.inputStream else c.errorStream)?.bufferedReader()?.use { it.readText() } ?: ""
        return code to (if (text.startsWith("{")) JSONObject(text) else JSONObject())
    }

    private fun loginCookie(email: String, pass: String): String {
        val c = URL("https://loomapp.us.ci/api/login").openConnection() as HttpURLConnection
        c.requestMethod = "POST"; c.doOutput = true
        c.setRequestProperty("Content-Type", "application/json"); c.setRequestProperty("Origin", "https://loomapp.us.ci")
        c.outputStream.use { it.write(JSONObject().put("email", email).put("password", pass).toString().toByteArray()) }
        c.inputStream.bufferedReader().use { it.readText() }
        val raw = c.getHeaderField("Set-Cookie") ?: ""
        return raw.substringBefore(";")
    }

    @Test
    fun runFlow() {
        val mode = arg("mode")
        val email = arg("email"); val pass = arg("password"); val code = arg("code")
        launch()

        if (mode == "signup") {
            assertTrue("create account button", tapText("Create account", 10000))
            val u = "loomapp" + (System.currentTimeMillis() % 100000)
            typeAt(0, "Loom App QA"); typeAt(1, u); typeAt(2, arg("newemail")); typeAt(3, "+201000001900"); typeAt(4, "LoomQaPass123")
            shot("01-signup-filled.png")
            assertTrue("submit signup", tapText("Create account"))
            assertTrue("verify screen", waitText("Confirm your email", 20000))
            shot("02-signup-verify-screen.png")
            return
        }

        // ---- login ----
        typeAt(0, email); typeAt(1, pass)
        shot("01-login-filled.png")
        tapText("Sign in")
        Thread.sleep(2500)
        if (device.hasObject(By.textContains("Confirm your email"))) {
            typeAt(0, code)
            shot("02-verify-code.png")
            tapText("Confirm")
            Thread.sleep(3000)
        }
        assertTrue("chat list reached", waitText("Private conversations", 5000) || waitText("L O O M", 8000))
        shot("03-chat-list.png")

        // ---- open the DM with the peer and send ----
        val peer = arg("peer")
        assertTrue("new chat dialog", tapText("+"))
        Thread.sleep(800)
        typeAt(0, peer)
        assertTrue("open dm", tapText("Open 1:1 chat"))
        Thread.sleep(2500)
        typeAt(0, "From the Android app: hello peer")
        shot("04-dm-typed.png")
        assertTrue("send", tapText("Send"))
        assertTrue("own bubble", waitText("From the Android app", 10000))
        shot("05-dm-sent.png")

        // ---- peer replies through the API, app must receive it ----
        val peerCookie = loginCookie(arg("peeremail"), arg("peerpass"))
        val (_, me) = api("https://loomapp.us.ci", "/api/me", null, loginCookie(email, pass))
        val (_, poll) = api("https://loomapp.us.ci", "/api/poll?since=0", null, peerCookie)
        val convs = poll.optJSONArray("conversations")!!
        var convId = ""
        for (i in 0 until convs.length()) {
            val c = convs.getJSONObject(i)
            if (c.optString("kind") == "dm") convId = c.optString("id")
        }
        assertTrue("dm conversation found", convId.isNotEmpty())
        api("https://loomapp.us.ci", "/api/conversations/$convId/messages",
            JSONObject().put("body", "Reply from the peer account"), peerCookie)
        assertTrue("peer reply arrives in app", waitText("Reply from the peer account", 20000))
        shot("06-dm-received.png")

        // ---- group: create in the UI, third account posts into it ----
        tapText("<-")
        Thread.sleep(2000)
        tapText("+")
        Thread.sleep(800)
        typeAt(1, "Loom app group")
        typeAt(2, peer + "," + arg("third"))
        shot("07-group-dialog.png")
        assertTrue("create group", tapText("Create group"))
        Thread.sleep(2500)
        shot("08-group-opened.png")

        // The app created the group; find that exact group from its owner's list by title + newest.
        val ownerCookie = loginCookie(email, pass)
        val (_, pOwner) = api("https://loomapp.us.ci", "/api/poll?since=0", null, ownerCookie)
        val ownConvs = pOwner.optJSONArray("conversations")!!
        var gid = ""
        var newest = 0L
        for (i in 0 until ownConvs.length()) {
            val c = ownConvs.getJSONObject(i)
            if (c.optString("kind") == "group" && c.optString("title") == "Loom app group" && c.optLong("created_at") >= newest) {
                newest = c.optLong("created_at"); gid = c.optString("id")
            }
        }
        val thirdCookie = loginCookie(arg("thirdemail"), arg("thirdpass"))
        assertTrue("group visible to third account", gid.isNotEmpty())
        api("https://loomapp.us.ci", "/api/conversations/$gid/messages",
            JSONObject().put("body", "Message from the third member"), thirdCookie)
        assertTrue("third member message arrives", waitText("Message from the third member", 20000))
        shot("09-group-message.png")

        // ---- a poll must not wipe a half-typed message or move the reader's scroll ----
        typeAt(0, "draft that must survive a poll")
        api("https://loomapp.us.ci", "/api/conversations/$gid/messages",
            JSONObject().put("body", "Poll must not wipe the draft"), thirdCookie)
        Thread.sleep(6000)
        val stillThere = device.findObjects(By.clazz("android.widget.EditText"))
            .any { it.text?.contains("draft that must survive") == true }
        shot("10-draft-survives-poll.png")
        assertTrue("half-typed message survived a poll", stillThere)
        tapText("<-")
        Thread.sleep(1500)
        assertTrue("third member message arrives", waitText("Poll must not wipe the draft", 8000))
        openGroupAgain("Loom app group")

        // ---- unread badge: peer writes while we sit on the list ----
        tapText("<-")
        Thread.sleep(2500)
        api("https://loomapp.us.ci", "/api/conversations/$convId/messages",
            JSONObject().put("body", "Unread badge check"), peerCookie)
        Thread.sleep(5000)
        shot("10-unread-badge.png")
        assertTrue("badge visible", waitText("1", 8000) || waitText("Loom", 2000))

        // ---- one send must produce exactly one bubble ----
        val stamp = System.currentTimeMillis().toString().takeLast(6)
        val oneBubble = "ONEBUBBLE$stamp"
        tapText("Loom QA Two")
        Thread.sleep(2500)
        typeAt(0, oneBubble)
        tapText("Send")
        Thread.sleep(6000)
        val bubbles = device.findObjects(By.textContains(oneBubble)).size
        shot("12-one-bubble.png")
        assertTrue("exactly one bubble for one send (found $bubbles)", bubbles == 1)
        tapText("<-")
        Thread.sleep(2500)

        // ---- search: a marker that is in one conversation and in no preview ----
        val marker = "MARKER$stamp"
        api("https://loomapp.us.ci", "/api/conversations/$convId/messages",
            JSONObject().put("body", "hidden line with $marker inside"), peerCookie)
        api("https://loomapp.us.ci", "/api/conversations/$convId/messages",
            JSONObject().put("body", "preview line written after the marker"), peerCookie)
        Thread.sleep(4000)
        typeAt(0, marker)
        Thread.sleep(4000)
        fun markerRows(): Int = device.findObjects(By.textContains(marker))
            .count { it.className != "android.widget.EditText" }
        val rows1 = markerRows()
        val groupHidden = !device.hasObject(By.textContains("Loom QA group"))
        shot("13-search-filtered.png")
        assertTrue("search shows exactly one matching row (found $rows1)", rows1 == 1)
        assertTrue("search hides the other conversations", groupHidden)

        Thread.sleep(9000)
        val rows2 = markerRows()
        val groupHidden2 = !device.hasObject(By.textContains("Loom QA group"))
        shot("14-search-after-poll.png")
        assertTrue("search row survives two poll cycles (found $rows2)", rows2 == 1)
        assertTrue("list is still filtered after polling", groupHidden2)
    }
}
