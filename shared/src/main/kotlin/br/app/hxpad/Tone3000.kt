package br.app.hxpad

import br.app.hxpad.platform.Context
import br.app.hxpad.platform.Uri
import br.app.hxpad.platform.kept
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.security.MessageDigest
import java.security.SecureRandom
import org.json.JSONArray
import org.json.JSONObject

/**
 * TONE3000's API as it asks an app to use it: OAuth 2.0 with PKCE in the user's browser, its own "select a tone" page, then the
 * chosen tone's models, each downloaded with the user's token only when the user asks for it. Nothing is kept beyond the tokens:
 * a model goes straight to the unit.
 */
class Tone3000(context: Context, /** where the API answers; a test's own server */ private val base: String = BASE,
               private val clientId: String = BuildConfig.TONE3000_CLIENT_ID) {
    data class Model(val id: String, val name: String, val size: String, val url: String)
    data class Tone(val id: String, val title: String, val creator: String, val license: String, val models: List<Model>, val format: String = "", val gear: String = "",
                    /** the addresses of its picture, of its maker's, and of its page there; how many downloaded it */
                    val image: String = "", val avatar: String = "", val url: String = "", val downloads: Int = 0) {
        /**
         * With the models a block of this kind plays: for captures the ones of the Lite size (TONE3000's own page offers all of
         * architecture A2), or of no size told, which the converter judges.
         */
        fun playable(kind: String) = if (kind != "nam") this else copy(models = models.filter { it.size == "lite" }.ifEmpty { models.filter { it.size.isEmpty() } })
    }
    /** What the device flow shows the user: the code to type at the address, on any device they have at hand. */
    data class Pairing(val deviceCode: String, val userCode: String, val address: String, val expiresIn: Int, val interval: Int)
    class Failed(why: String) : Exception(why)
    /** The user closed TONE3000's page without picking anything. */
    class Canceled : Exception()
    /** The page ended without a tone, for a reason of its own. */
    class Declined : Exception()

    private val prefs = context.kept("tone3000")
    val available get() = clientId.isNotEmpty()
    val signedIn get() = !prefs.getString("refresh", null).isNullOrEmpty() || !prefs.getString("access", null).isNullOrEmpty()

    fun signOut() = prefs.edit().clear().apply()

    /** The device flow's first step: a code for the user to type at tone3000.com/activate, signed in there on any device. */
    fun pair(): Pairing {
        val (code, body) = raw("$base/oauth/device_authorization", "client_id=${enc(clientId)}")
        if (code !in 200..299) throw Failed("TONE3000 answered $code: ${body.take(160)}")
        val j = JSONObject(body)
        return Pairing(j.getString("device_code"), j.getString("user_code"), j.optString("verification_uri", "https://www.tone3000.com/activate"),
            j.optInt("expires_in", 600), j.optInt("interval", 5))
    }

    /** Waits for the user to approve the pairing; true when the tokens came, false when `go` said to give up. */
    fun awaitPairing(p: Pairing, go: () -> Boolean): Boolean {
        var wait = p.interval
        val end = System.currentTimeMillis() + p.expiresIn * 1000L
        while (go() && System.currentTimeMillis() < end) {
            Thread.sleep(wait * 1000L)
            val (code, body) = raw("$base/oauth/token", "grant_type=${enc("urn:ietf:params:oauth:grant-type:device_code")}&device_code=${enc(p.deviceCode)}" +
                "&client_id=${enc(clientId)}")
            val j = runCatching { JSONObject(body) }.getOrNull() ?: throw Failed("TONE3000 answered $code")
            if (code in 200..299) { keep(j); return true }
            when (j.optString("error")) {
                "authorization_pending" -> {}
                "slow_down" -> wait += 5
                "access_denied" -> throw Failed("the sign-in was declined")
                "expired_token" -> throw Failed("the code expired: ask for another")
                else -> throw Failed("TONE3000 answered $code: ${j.optString("error")}")
            }
        }
        return false
    }

    private fun keep(tokens: JSONObject) =
        prefs.edit().putString("access", tokens.getString("access_token")).apply { tokens.optString("refresh_token").takeIf { it.isNotEmpty() && it != "null" }?.let { putString("refresh", it) } }.apply()

    /** The user's own lists: what they marked as a favourite and what they downloaded, each tone once, of the format asked for. */
    fun mine(format: String): List<Tone> {
        val seen = LinkedHashMap<String, Tone>()
        for (list in listOf("favorited", "downloaded")) {
            val arr = JSONObject(get("$base/tones/$list?page_size=100")).optJSONArray("data") ?: continue
            for (i in 0 until arr.length()) tone(arr.getJSONObject(i), emptyList()).let { if (it.format == format) seen.putIfAbsent(it.id, it) }
        }
        return seen.values.toList()
    }

    /** Tones found by a text, of this format; for captures, of architecture A2 and the Lite size, the one NAM A2 Lite plays. */
    fun search(text: String, format: String): List<Tone> {
        val extra = if (format == "nam") "&architecture=2&sizes=lite" else ""
        val arr = JSONObject(get("$base/tones/search?query=${enc(text)}&format=$format$extra&page_size=25")).optJSONArray("data") ?: return emptyList()
        return List(arr.length()) { tone(arr.getJSONObject(it), emptyList()) }
    }

    /** What is trending there, when nothing was typed (at most ten, of any format: the caller keeps those of its kind). */
    fun trending(format: String): List<Tone> {
        val arr = JSONObject(get("$base/tones/trending")).optJSONArray("data") ?: return emptyList()
        return List(arr.length()) { tone(arr.getJSONObject(it), emptyList()) }.filter { it.format == format }
    }

    /** A tone with its models (architecture A2 by default, as the API lists them). */
    fun tone(id: String): Tone {
        val t = JSONObject(get("$base/tones/$id"))
        val arr = JSONObject(get("$base/models?tone_id=$id&page_size=100")).optJSONArray("data") ?: JSONArray()
        return tone(t, List(arr.length()) { arr.getJSONObject(it) }.map { Model(it.optString("id"), it.optString("name"), it.optString("size").takeIf { x -> x != "null" }.orEmpty(), it.optString("model_url")) })
    }

    private fun tone(t: JSONObject, models: List<Model>): Tone {
        val user = t.optJSONObject("user")
        val maker = user?.optString("display_name").orEmpty().takeIf { it.isNotEmpty() && it != "null" } ?: user?.optString("username").orEmpty()
        return Tone(t.optString("id"), t.optString("title"), maker, t.optString("license"), models, t.optString("format"), said(t, "gear"),
            t.optJSONArray("images")?.optString(0)?.takeIf { it != "null" }.orEmpty(), user?.let { said(it, "avatar_url") }.orEmpty(), said(t, "url"), t.optInt("downloads_count"))
    }

    private fun said(j: JSONObject, key: String) = j.optString(key).takeIf { it != "null" }.orEmpty()
    private fun b64(b: ByteArray) = java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(b)
    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")

    /** The page to open in the browser: sign in if needed, then pick a tone of this format ("nam" or "ir"). */
    fun selectUri(format: String): Uri {
        val random = SecureRandom()
        val verifier = b64(ByteArray(48).also(random::nextBytes))
        val state = b64(ByteArray(16).also(random::nextBytes))
        prefs.edit().putString("verifier", verifier).putString("state", state).putString("format", format).apply()
        val challenge = b64(MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray(Charsets.US_ASCII)))
        return Uri.parse("$base/oauth/authorize?client_id=${enc(clientId)}&redirect_uri=${enc(REDIRECT)}&response_type=code" +
            "&code_challenge=$challenge&code_challenge_method=S256&state=${enc(state)}&prompt=select_tone&preview=true&format=$format" +
            (if (format == "nam") "&architecture=2" else ""))
    }

    /** The page was opened from here and has not answered yet. */
    val awaiting get() = !prefs.getString("state", null).isNullOrEmpty()

    /**
     * What came back from the browser: the tone the user picked, with its models. Network: never on the main thread. Any page or app
     * can open such a link: only the one that carries the number given to the page is looked at, and it is good for one answer.
     */
    fun finish(callback: Uri): Tone {
        val canceled = callback.getQueryParameter("canceled") == "true"
        val said = callback.getQueryParameter("state")
        val verifier = synchronized(prefs) {
            val asked = prefs.getString("state", null).orEmpty()
            if (asked.isEmpty() || (said != null && said != asked)) throw Failed(NOT_ASKED)
            // a page closed without a pick may not say the number: it changes nothing, and what was asked still waits
            if (said == null) throw if (canceled) Canceled() else Failed(NOT_ASKED)
            prefs.getString("verifier", "")!!.also { prefs.edit().remove("verifier").remove("state").apply() }
        }
        if (callback.getQueryParameter("error") != null) throw Declined()
        if (canceled) throw Canceled()
        val code = callback.getQueryParameter("code") ?: throw Failed("no code in the answer")
        val toneId = callback.getQueryParameter("tone_id") ?: throw Failed("no tone was picked")
        val t = JSONObject(post("$base/oauth/token", "grant_type=authorization_code&code=${enc(code)}&code_verifier=${enc(verifier)}" +
            "&redirect_uri=${enc(REDIRECT)}&client_id=${enc(clientId)}"))
        keep(t)
        return tone(toneId)
    }

    /** One model's file, fetched for the user who asked for it. */
    fun download(m: Model): ByteArray = authorized { request(m.url, null) { it.inputStream.use { s -> s.readUpTo(MODEL_MAX) } } }

    private fun get(url: String) = authorized { request(url, null) { it.inputStream.use { s -> s.readBytes().toString(Charsets.UTF_8) } } }
    private fun post(url: String, form: String) = request(url, form) { it.inputStream.use { s -> s.readBytes().toString(Charsets.UTF_8) } }

    private class Unauthorized : Exception()

    /**
     * Runs a call with the access token; when the server says it is no longer good, asks for another with the refresh token, once. A
     * refresh token is good for one use: two calls at a time ask one after the other, and the second takes what the first was given.
     * Only the server's own no to that token signs the user out: a server with a fault, or no network, says nothing about it.
     */
    private fun <T> authorized(call: () -> T): T {
        val used = prefs.getString("access", null)
        try { return call() } catch (e: Unauthorized) { /* another token is asked for */ }
        synchronized(this) {
            if (prefs.getString("access", null) == used) {
                val refresh = prefs.getString("refresh", null)?.takeIf { it.isNotEmpty() } ?: throw Failed("sign in to TONE3000 again")
                val (code, body) = raw("$base/oauth/token", "grant_type=refresh_token&refresh_token=${enc(refresh)}&client_id=${enc(clientId)}")
                // what a page still open is waited for with stays: it signs in again by itself when it comes back
                if (code == 400 || code == 401) { prefs.edit().remove("access").remove("refresh").apply(); throw Failed("sign in to TONE3000 again") }
                if (code !in 200..299) throw Failed("TONE3000 answered $code")
                keep(JSONObject(body))
            }
        }
        return try { call() } catch (e: Unauthorized) { throw Failed("TONE3000 refused the request") }
    }

    /** A form posted without a token: the status and the body, whatever the status. */
    private fun raw(url: String, form: String): Pair<Int, String> {
        val c = URL(url).openConnection() as HttpURLConnection
        try {
            c.connectTimeout = 15000; c.readTimeout = 30000; c.requestMethod = "POST"; c.doOutput = true
            c.setRequestProperty("Accept", "application/json"); c.setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
            c.outputStream.use { it.write(form.toByteArray()) }
            val code = c.responseCode
            return code to ((if (code in 200..299) c.inputStream else c.errorStream)?.use { it.readBytes().toString(Charsets.UTF_8) } ?: "")
        } finally { c.disconnect() }
    }

    private fun <T> request(url: String, form: String?, read: (HttpURLConnection) -> T): T {
        val c = URL(url).openConnection() as HttpURLConnection
        try {
            c.connectTimeout = 15000; c.readTimeout = 30000
            c.setRequestProperty("Accept", "application/json")
            if (form == null) prefs.getString("access", null)?.let { c.setRequestProperty("Authorization", "Bearer $it") }
            else { c.requestMethod = "POST"; c.doOutput = true; c.setRequestProperty("Content-Type", "application/x-www-form-urlencoded"); c.outputStream.use { it.write(form.toByteArray()) } }
            if (c.responseCode == 401 && form == null) throw Unauthorized()
            if (c.responseCode !in 200..299) throw Failed("TONE3000 answered ${c.responseCode}: " + (c.errorStream?.use { it.readBytes().toString(Charsets.UTF_8) }?.take(160) ?: ""))
            return read(c)
        } finally { c.disconnect() }
    }

    companion object {
        /** a capture of the Lite size is some hundred KB, an IR a few MB at most */
        private const val MODEL_MAX = 32 * 1024 * 1024
        private const val BASE = "https://www.tone3000.com/api/v1"
        private const val NOT_ASKED = "the answer is not to this app's request"
        const val REDIRECT = "hxpad://tone3000"
        private const val ACTIVATE = "https://www.tone3000.com/activate"

        /** The page a device's code is typed at, as TONE3000 told it; one that is not a page of its own site is not opened. */
        fun page(told: String): String = told.takeIf { t -> runCatching { java.net.URI(t) }.getOrNull()?.let { u ->
            u.scheme == "https" && u.userInfo == null && (u.host == "tone3000.com" || u.host.orEmpty().endsWith(".tone3000.com")) } == true } ?: ACTIVATE
    }
}
