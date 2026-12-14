package com.padelgrabber.util

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.net.Uri
import android.os.Build
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/** Mira en GitHub si hay una versión nueva de la app y ofrece descargarla. */
object Updater {

    const val REPO = "tonisanchezdela/padel-grabber"
    const val APK_URL = "https://github.com/$REPO/releases/latest/download/PadelGrabber.apk"

    private var checked = false

    private fun installed(a: Activity): Long {
        val pi = a.packageManager.getPackageInfo(a.packageName, 0)
        @Suppress("DEPRECATION")
        return if (Build.VERSION.SDK_INT >= 28) pi.longVersionCode else pi.versionCode.toLong()
    }

    /** silent = true: solo avisa si hay versión nueva (al abrir la app, una vez). */
    fun check(a: Activity, silent: Boolean) {
        if (silent && checked) return
        checked = true
        Thread {
            val latest = try {
                val http = OkHttpClient.Builder().callTimeout(15, TimeUnit.SECONDS).build()
                val req = Request.Builder().url("https://api.github.com/repos/$REPO/releases/latest")
                    .header("Accept", "application/vnd.github+json").build()
                http.newCall(req).execute().use { r ->
                    if (!r.isSuccessful) null
                    else JSONObject(r.body?.string() ?: "{}").optString("tag_name").substringAfterLast('.').toLongOrNull()
                }
            } catch (_: Exception) { null }
            a.runOnUiThread {
                if (a.isFinishing || a.isDestroyed) return@runOnUiThread
                val mine = try { installed(a) } catch (_: Exception) { 0L }
                when {
                    latest != null && latest > mine ->
                        AlertDialog.Builder(a).setTitle("Hay una versión nueva")
                            .setMessage("Tienes la 1.0.$mine y ya está la 1.0.$latest. Descárgala e instálala encima (no se borra nada).")
                            .setPositiveButton("Descargar") { _, _ -> download(a) }
                            .setNegativeButton("Más tarde", null).show()
                    !silent && latest == null -> Ui.toast(a, "No se pudo comprobar. Revisa la conexión.")
                    !silent -> Ui.toast(a, "Tienes la última versión (1.0.$mine)")
                }
            }
        }.start()
    }

    fun download(a: Activity) {
        try { a.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(APK_URL))) } catch (_: Exception) {}
    }
}
