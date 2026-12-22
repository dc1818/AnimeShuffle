package com.animeshuffle.app.data

import android.content.Context
import android.net.Uri
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

data class Identity(val id: String, val name: String, val provider: String, val linked: Boolean) {
    val key get() = "account:$id"
}
internal class AccountError(val userMessage: String, val status: Int = 0) : IOException(userMessage)

internal interface CloudClient {
    fun request(path: String, body: JSONObject? = null): JSONObject
}

// Only the site session is retained. Passwords and provider tokens are never stored by the app.
internal class AccountApi(
    context: Context,
    private val openConnection: (URL) -> HttpURLConnection = { it.openConnection() as HttpURLConnection }
) : CloudClient {
    private val prefs = context.getSharedPreferences("session-v1", Context.MODE_PRIVATE)
    private val alias = "AnimeShuffle.Session.v1"
    private fun deviceKey(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        return store.getKey(alias, null) as? SecretKey ?: KeyGenerator.getInstance("AES", "AndroidKeyStore").run {
            init(KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256).build())
            generateKey()
        }
    }
    private var session = JSONObject()
    private var csrf = ""
    fun restore() {
        val saved = prefs.getString("session", null) ?: return
        session = runCatching {
            val bytes = Base64.decode(saved, Base64.NO_WRAP)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, deviceKey(), GCMParameterSpec(128, bytes, 0, 12))
            JSONObject(String(cipher.doFinal(bytes, 12, bytes.size - 12), Charsets.UTF_8))
        }.getOrElse { JSONObject() }
    }
    private fun persist() {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, deviceKey())
        val data = cipher.iv + cipher.doFinal(session.toString().toByteArray())
        check(prefs.edit().putString("session", Base64.encodeToString(data, Base64.NO_WRAP)).commit())
    }
    fun clear() {
        session = JSONObject()
        csrf = ""
        check(prefs.edit().clear().commit())
    }
    fun identity(): Identity? = session.optJSONObject("account")?.let {
        Identity(it.getString("id"),it.getString("name"),it.optString("provider"),session.optBoolean("linked"))
    }
    private val origin = "https://animeshuffle.com"
    private fun call(path: String, body: JSONObject? = null, redirect: Boolean = false): Pair<JSONObject,String?> {
        val conn = openConnection(URL(origin + path))
        try {
            conn.instanceFollowRedirects = false
            conn.connectTimeout = 12000
            conn.readTimeout = 25000
            conn.useCaches = false
            conn.setRequestProperty("Accept","application/json")
            if (session.has("cookie")) conn.setRequestProperty("Cookie",session.getString("cookie"))
            if (body != null) {
                require(csrf.isNotEmpty())
                conn.requestMethod = "POST"
                conn.doOutput = true
                conn.setRequestProperty("Origin",origin)
                conn.setRequestProperty("X-CSRF-Token",csrf)
                conn.setRequestProperty("Content-Type","application/json")
                val bytes = body.toString().toByteArray()
                conn.setFixedLengthStreamingMode(bytes.size)
                conn.outputStream.use { it.write(bytes) }
            }
            val status = conn.responseCode
            val cookie = conn.getHeaderField("Set-Cookie")?.substringBefore(';')
            if (cookie != null && Regex("__Host-as_session=[A-Za-z0-9_-]{43}").matches(cookie)) {
                session.put("cookie",cookie)
                csrf = ""
                persist()
            }
            if (redirect && status == 302) return JSONObject() to conn.getHeaderField("Location")
            if (status !in 200..299) {
                val message = when(status) {
                    401 -> if(path=="/api/account/login") "Incorrect username or password." else "Sign in again or reconnect MyAnimeList."
                    403 -> "The session could not be verified. Try signing in again."
                    409 -> if(path.endsWith("register")) "This username is taken." else "Your account changed. Sync again."
                    429 -> "Too many requests. Try again later."
                    else -> "The service could not complete this request ($status)."
                }
                throw AccountError(message,status)
            }
            val result = JSONObject(conn.inputStream.bufferedReader().use { it.readText() })
            if (result.has("csrf")) csrf = result.getString("csrf")
            return result to null
        } finally { conn.disconnect() }
    }
    override fun request(path: String, body: JSONObject?) = call(path,body).first
    private fun adopt(info: JSONObject): Identity {
        val account = info.optJSONObject("account") ?: throw AccountError("Session expired. Sign in again.",401)
        session.put("account",account).put("linked",info.optBoolean("connected"))
        persist()
        return requireNotNull(identity())
    }
    fun refresh(): Identity {
        val before = identity()
        val info = request("/api/session")
        if (before != null && info.optJSONObject("account")?.optString("id") != before.id) {
            clear()
            throw AccountError("Session expired. Sign in again to resume sync.",401)
        }
        return adopt(info)
    }
    fun login(username: String, password: String, register: Boolean): Identity {
        clear()
        request("/api/session")
        return adopt(request(if(register) "/api/account/register" else "/api/account/login",
            JSONObject().put("username",username.trim()).put("password",password)))
    }
    fun logout() {
        try {
            if(identity()!=null) { request("/api/session"); request("/api/logout",JSONObject()) }
        } finally { clear() }
    }
    fun unlink(): Identity {
        refresh()
        return adopt(request("/api/mal/disconnect",JSONObject()))
    }
    fun startMal(): String {
        if(identity()!=null) refresh() else request("/api/session")
        val url = Uri.parse(requireNotNull(call("/auth/start", redirect=true).second))
        require(url.scheme=="https" && url.encodedAuthority=="myanimelist.net" && url.path=="/v1/oauth2/authorize")
        session.put("pending",requireNotNull(url.getQueryParameter("state")))
            .put("until",System.currentTimeMillis()+600000L)
        persist()
        return url.toString()
    }
    fun matches(url: Uri): Boolean = url.scheme=="https" && url.encodedAuthority=="animeshuffle.com" &&
        url.path=="/auth/callback" && session.has("pending") &&
        session.getString("pending")==url.getQueryParameter("state") && session.optLong("until")>System.currentTimeMillis()
    fun finishMal(url: Uri): Identity {
        require(matches(url))
        session.remove("pending")
        persist()
        val code = url.getQueryParameter("code")
        if (code.isNullOrBlank() || url.getQueryParameter("error")!=null) throw AccountError("MyAnimeList sign-in canceled.")
        val path = "/auth/callback?state="+Uri.encode(url.getQueryParameter("state"))+"&code="+Uri.encode(code)
        val location = call(path,redirect=true).second
        if(location!="/?connected=1" && location!=origin+"/?connected=1") throw AccountError("MyAnimeList could not connect. Check the linked account and retry.")
        return refresh()
    }
}
