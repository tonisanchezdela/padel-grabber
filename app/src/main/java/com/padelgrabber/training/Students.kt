package com.padelgrabber.training

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.text.InputType
import android.widget.EditText
import com.padelgrabber.util.dp
import org.json.JSONArray
import org.json.JSONObject

/** Alumnos a los que se les analizan los golpes (guardados en el móvil). "Yo" siempre existe. */
object Students {

    class Student(val id: String, val name: String, val rightHanded: Boolean)

    const val ME = "yo"

    private fun sp(ctx: Context) = ctx.getSharedPreferences("padel_grabber", Context.MODE_PRIVATE)

    private fun others(ctx: Context): List<Student> {
        val a = try { JSONArray(sp(ctx).getString("students", "[]")) } catch (_: Exception) { JSONArray() }
        return (0 until a.length()).mapNotNull { i ->
            val o = a.optJSONObject(i) ?: return@mapNotNull null
            Student(o.optString("id"), o.optString("name"), o.optBoolean("right", true))
        }.filter { it.id.isNotBlank() }
    }

    private fun saveOthers(ctx: Context, list: List<Student>) {
        val a = JSONArray()
        list.forEach { a.put(JSONObject().put("id", it.id).put("name", it.name).put("right", it.rightHanded)) }
        sp(ctx).edit().putString("students", a.toString()).apply()
    }

    fun all(ctx: Context): List<Student> =
        listOf(Student(ME, "Yo", sp(ctx).getBoolean("right_handed", true))) + others(ctx).sortedBy { it.name.lowercase() }

    fun byId(ctx: Context, id: String?): Student? = all(ctx).firstOrNull { it.id == id }

    fun current(ctx: Context): Student = byId(ctx, sp(ctx).getString("student_current", ME)) ?: all(ctx).first()

    fun setCurrent(ctx: Context, id: String) {
        sp(ctx).edit().putString("student_current", id).apply()
    }

    fun add(ctx: Context, name: String): Student {
        val s = Student("a" + System.currentTimeMillis(), name.trim(), true)
        saveOthers(ctx, others(ctx) + s)
        return s
    }

    fun setRightHanded(ctx: Context, id: String, right: Boolean) {
        if (id == ME) { sp(ctx).edit().putBoolean("right_handed", right).apply(); return }
        saveOthers(ctx, others(ctx).map { if (it.id == id) Student(it.id, it.name, right) else it })
    }

    fun remove(ctx: Context, id: String) {
        if (id == ME) return
        saveOthers(ctx, others(ctx).filter { it.id != id })
        if (current(ctx).id == id) setCurrent(ctx, ME)
    }

    /** Lista para elegir alumno, con «Nuevo alumno…» al final. */
    fun pick(act: Activity, onPicked: (Student) -> Unit) {
        val list = all(act)
        val names = list.map { it.name } + "＋ Nuevo alumno…"
        AlertDialog.Builder(act)
            .setTitle("¿A quién analizas?")
            .setItems(names.toTypedArray()) { _, i ->
                if (i < list.size) {
                    setCurrent(act, list[i].id)
                    onPicked(list[i])
                } else {
                    askName(act) { s -> setCurrent(act, s.id); onPicked(s) }
                }
            }
            .show()
    }

    private fun askName(act: Activity, done: (Student) -> Unit) {
        val input = EditText(act)
        input.hint = "Nombre y apellido"
        input.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_WORDS
        input.setPadding(act.dp(20), act.dp(12), act.dp(20), act.dp(12))
        AlertDialog.Builder(act)
            .setTitle("Nuevo alumno")
            .setView(input)
            .setPositiveButton("Guardar") { _, _ ->
                val n = input.text.toString().trim()
                if (n.isNotEmpty()) done(add(act, n))
            }
            .setNegativeButton("Cancelar", null)
            .show()
    }
}
