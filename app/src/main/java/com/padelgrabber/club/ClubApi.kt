package com.padelgrabber.club

import android.content.Context
import android.content.SharedPreferences
import com.padelgrabber.util.Prefs
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

class ClubError(message: String) : Exception(message)

/**
 * Conexión con el club en Supabase: cuenta del jugador (correo y contraseña)
 * y lectura/escritura de datos. Todas las llamadas son bloqueantes: úsalas fuera del hilo principal.
 */
object ClubApi {

    private val JSON_TYPE = "application/json; charset=utf-8".toMediaType()
    private val http = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build()

    private lateinit var sp: SharedPreferences
    private var url = ""
    private var key = ""

    fun init(ctx: Context) {
        val p = Prefs(ctx)
        url = p.supabaseUrl.trimEnd('/')
        key = p.supabaseKey
        sp = ctx.applicationContext.getSharedPreferences("club_auth", Context.MODE_PRIVATE)
    }

    val loggedIn: Boolean get() = ::sp.isInitialized && sp.getString("refresh", null) != null
    val userId: String? get() = if (::sp.isInitialized) sp.getString("uid", null) else null
    val email: String? get() = if (::sp.isInitialized) sp.getString("email", null) else null

    fun q(v: String): String = URLEncoder.encode(v, "UTF-8")

    // ------------------------------------------------------------------ Cuenta

    /** Devuelve true si ya ha entrado; false si tiene que confirmar el correo primero. */
    fun signUp(email: String, password: String, nombre: String): Boolean {
        val body = JSONObject().put("email", email.trim()).put("password", password)
            .put("data", JSONObject().put("nombre", nombre.trim()))
        val res = JSONObject(send(post("/auth/v1/signup", body), auth = false))
        if (res.has("access_token")) {
            saveSession(res)
            try { refreshRole() } catch (_: Exception) {}
            return true
        }
        return false
    }

    fun signIn(email: String, password: String) {
        val body = JSONObject().put("email", email.trim()).put("password", password)
        saveSession(JSONObject(send(post("/auth/v1/token?grant_type=password", body), auth = false)))
        try { refreshRole() } catch (_: Exception) {}
    }

    fun resetPassword(email: String) {
        send(post("/auth/v1/recover", JSONObject().put("email", email.trim())), auth = false)
    }

    fun signOut() {
        sp.edit().clear().commit()
    }

    private fun saveSession(o: JSONObject) {
        val user = o.optJSONObject("user")
        val expires = System.currentTimeMillis() / 1000 + o.optLong("expires_in", 3600)
        sp.edit()
            .putString("access", o.getString("access_token"))
            .putString("refresh", o.getString("refresh_token"))
            .putLong("expires", expires)
            .putString("uid", user?.optString("id") ?: sp.getString("uid", null))
            .putString("email", user?.optString("email") ?: sp.getString("email", null))
            .apply()
    }

    @Synchronized
    private fun refresh() {
        val rt = sp.getString("refresh", null) ?: throw ClubError("Tienes que iniciar sesión")
        try {
            val body = JSONObject().put("refresh_token", rt)
            saveSession(JSONObject(send(post("/auth/v1/token?grant_type=refresh_token", body), auth = false)))
        } catch (e: ClubError) {
            sp.edit().clear().apply()
            throw ClubError("La sesión ha caducado: vuelve a entrar")
        }
    }

    // ------------------------------------------------------------------ Datos

    /** GET /rest/v1/<path> → lista JSON. path ya lleva los filtros (valores codificados con q()). */
    fun list(path: String): JSONArray = JSONArray(send(Request.Builder().url("$url/rest/v1/$path").get()))

    fun first(path: String): JSONObject? {
        val a = list(path)
        return if (a.length() > 0) a.getJSONObject(0) else null
    }

    /** Llama a una función del club (RPC). Devuelve el texto de la respuesta. */
    fun rpc(name: String, params: JSONObject = JSONObject()): String =
        send(post("/rest/v1/rpc/$name", params))

    fun insert(table: String, row: JSONObject) {
        val b = Request.Builder().url("$url/rest/v1/$table")
            .header("Prefer", "return=minimal")
            .post(row.toString().toRequestBody(JSON_TYPE))
        send(b)
    }

    /** Inserta o, si ya existe (mismas columnas de [conflict]), actualiza. */
    fun upsert(table: String, conflict: String, row: JSONObject) {
        val b = Request.Builder().url("$url/rest/v1/$table?on_conflict=$conflict")
            .header("Prefer", "resolution=merge-duplicates,return=minimal")
            .post(row.toString().toRequestBody(JSON_TYPE))
        send(b)
    }

    /** Sube un fichero al almacén del club (lo sustituye si ya estaba). */
    fun uploadFile(bucket: String, path: String, bytes: ByteArray, contentType: String) {
        val b = Request.Builder().url("$url/storage/v1/object/$bucket/$path")
            .header("x-upsert", "true")
            .post(bytes.toRequestBody(contentType.toMediaType()))
        send(b)
    }

    fun update(pathWithFilter: String, values: JSONObject) {
        val b = Request.Builder().url("$url/rest/v1/$pathWithFilter")
            .header("Prefer", "return=minimal")
            .patch(values.toString().toRequestBody(JSON_TYPE))
        send(b)
    }

    fun delete(pathWithFilter: String) {
        send(Request.Builder().url("$url/rest/v1/$pathWithFilter").delete())
    }

    /** Rol en el club: jugador, recepcion o admin (guardado para enseñar MASTER al gestor). */
    val role: String get() = if (::sp.isInitialized) sp.getString("rol", "jugador") ?: "jugador" else "jugador"
    val isStaff: Boolean get() = loggedIn && (role == "admin" || role == "recepcion")

    fun saveRole(r: String) {
        if (::sp.isInitialized && r.isNotBlank()) sp.edit().putString("rol", r).apply()
    }

    fun refreshRole(): String {
        val r = rpc("mi_rol").trim().trim('"').ifBlank { "jugador" }
        sp.edit().putString("rol", r).apply()
        return r
    }

    // ------------------------------------------------------------------ HTTP

    private fun post(path: String, body: JSONObject): Request.Builder =
        Request.Builder().url("$url$path").post(body.toString().toRequestBody(JSON_TYPE))

    private fun send(b: Request.Builder, auth: Boolean = true, retry: Boolean = true): String {
        if (url.isBlank() || key.isBlank()) throw ClubError("El club no está configurado")
        b.header("apikey", key)
        if (auth) {
            if (!loggedIn) throw ClubError("Tienes que iniciar sesión")
            if (retry && System.currentTimeMillis() / 1000 > sp.getLong("expires", 0) - 60) refresh()
            b.header("Authorization", "Bearer " + (sp.getString("access", "") ?: ""))
        } else if (key.startsWith("eyJ")) {
            b.header("Authorization", "Bearer $key")
        }
        val resp = try {
            http.newCall(b.build()).execute()
        } catch (e: Exception) {
            throw ClubError("Sin conexión con el club. Revisa internet.")
        }
        resp.use { r ->
            val text = r.body?.string() ?: ""
            if (r.code == 401 && auth && retry) {
                refresh()
                return send(b, auth = true, retry = false)
            }
            if (r.code !in 200..299) throw ClubError(explain(r.code, text))
            return text
        }
    }

    private fun explain(code: Int, body: String): String {
        val msg = try {
            val o = JSONObject(body)
            o.optString("message").ifBlank { o.optString("msg") }.ifBlank { o.optString("error_description") }
                .ifBlank { o.optString("error") }
        } catch (e: Exception) {
            body
        }
        return when {
            msg.contains("Invalid login credentials", true) -> "Correo o contraseña incorrectos"
            msg.contains("Email not confirmed", true) -> "Confirma tu correo: te hemos enviado un enlace"
            msg.contains("already registered", true) -> "Ese correo ya está registrado"
            msg.contains("at least 6", true) -> "La contraseña debe tener al menos 6 caracteres"
            msg.contains("rate limit", true) -> "Demasiados intentos. Espera un poco."
            msg.contains("JWT", true) -> "La sesión ha caducado: vuelve a entrar"
            msg.isNotBlank() -> msg.take(200)
            else -> "Error $code del servidor"
        }
    }
}
