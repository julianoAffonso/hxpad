package br.app.hxpad

import android.content.Context
import android.net.Uri
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.security.MessageDigest
import java.security.SecureRandom

/**
 * TONE3000's API as it asks an app to use it: OAuth 2.0 with PKCE in the user's browser, its own "select a tone" page, then the
 * chosen tone's models, each downloaded with the user's token only when the user asks for it. Nothing is kept beyond the tokens:
 * a model goes straight to the unit.
 */
class Tone3000(context: Context) {
    data class Model(val id: String, val name: String, val size: String, val url: String)
    data class Tone(val id: String, val title: String, val creator: String, val license: String, val models: List<Model>)
    class Failed(why: String) : Exception(why)

    private val prefs = context.getSharedPreferences("tone3000", Context.MODE_PRIVATE)
    val available get() = BuildConfig.TONE3000_CLIENT_ID.isNotEmpty()

    private fun b64(b: ByteArray) = Base64.encodeToString(b, Base64.URL_SAFE or Base64.NO_PADDING or Base64.NO_WRAP)
    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")

    /** The page to open in the browser: sign in if needed, then pick a tone of this format ("nam" or "ir"). */
    fun selectUri(format: String): Uri {
        val random = SecureRandom()
        val verifier = b64(ByteArray(48).also(random::nextBytes))
        val state = b64(ByteArray(16).also(random::nextBytes))
        prefs.edit().putString("verifier", verifier).putString("state", state).putString("format", format).apply()
        val challenge = b64(MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray(Charsets.US_ASCII)))
        return Uri.parse("$BASE/oauth/authorize?client_id=${enc(BuildConfig.TONE3000_CLIENT_ID)}&redirect_uri=${enc(REDIRECT)}&response_type=code" +
            "&code_challenge=$challenge&code_challenge_method=S256&state=${enc(state)}&prompt=select_tone&format=$format" +
            (if (format == "nam") "&architecture=2" else ""))
    }

    /** What came back from the browser: the tone the user picked, with its models. Network: never on the main thread. */
    fun finish(callback: Uri): Tone {
        callback.getQueryParameter("error")?.let { throw Failed(it) }
        if (callback.getQueryParameter("canceled") == "true") throw Failed("canceled")
        if (callback.getQueryParameter("state") != prefs.getString("state", null)) throw Failed("the answer is not to this app's request")
        val code = callback.getQueryParameter("code") ?: throw Failed("no code in the answer")
        val toneId = callback.getQueryParameter("tone_id") ?: throw Failed("no tone was picked")
        val t = JSONObject(post("$BASE/oauth/token", "grant_type=authorization_code&code=${enc(code)}&code_verifier=${enc(prefs.getString("verifier", "")!!)}" +
            "&redirect_uri=${enc(REDIRECT)}&client_id=${enc(BuildConfig.TONE3000_CLIENT_ID)}"))
        prefs.edit().putString("access", t.getString("access_token")).putString("refresh", t.optString("refresh_token")).remove("verifier").remove("state").apply()
        val tone = JSONObject(get("$BASE/tones/$toneId"))
        val listed = get("$BASE/models?tone_id=$toneId&page_size=100")
        val arr = if (listed.trimStart().startsWith("[")) JSONArray(listed) else JSONObject(listed).optJSONArray("data") ?: JSONArray()
        val models = List(arr.length()) { arr.getJSONObject(it) }.map { Model(it.optString("id"), it.optString("name"), it.optString("size"), it.optString("model_url")) }
        val user = tone.optJSONObject("user")
        return Tone(toneId, tone.optString("title").ifEmpty { tone.optString("name") }, user?.optString("username").orEmpty(), tone.optString("license"), models)
    }

    /** One model's file, fetched for the user who asked for it. */
    fun download(m: Model): ByteArray = request(m.url, null) { it.inputStream.use { s -> s.readBytes() } }

    private fun get(url: String) = request(url, null) { it.inputStream.use { s -> s.readBytes().toString(Charsets.UTF_8) } }
    private fun post(url: String, form: String) = request(url, form) { it.inputStream.use { s -> s.readBytes().toString(Charsets.UTF_8) } }

    private fun <T> request(url: String, form: String?, read: (HttpURLConnection) -> T): T {
        val c = URL(url).openConnection() as HttpURLConnection
        try {
            c.connectTimeout = 15000; c.readTimeout = 30000
            c.setRequestProperty("Accept", "application/json")
            if (form == null) prefs.getString("access", null)?.let { c.setRequestProperty("Authorization", "Bearer $it") }
            else { c.requestMethod = "POST"; c.doOutput = true; c.setRequestProperty("Content-Type", "application/x-www-form-urlencoded"); c.outputStream.use { it.write(form.toByteArray()) } }
            if (c.responseCode !in 200..299) throw Failed("TONE3000 answered ${c.responseCode}: " + (c.errorStream?.use { it.readBytes().toString(Charsets.UTF_8) }?.take(160) ?: ""))
            return read(c)
        } finally { c.disconnect() }
    }

    companion object {
        private const val BASE = "https://www.tone3000.com/api/v1"
        const val REDIRECT = "hxpad://tone3000"
    }
}
