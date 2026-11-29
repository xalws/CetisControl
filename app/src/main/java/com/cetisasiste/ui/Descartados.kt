package com.cetisasiste.ui

import android.app.AlertDialog
import android.content.Context
import androidx.fragment.app.Fragment
import com.cetisasiste.data.Anuncio
import com.cetisasiste.data.Notificacion
import com.cetisasiste.data.Repo

object Descartados {
    private fun prefs(ctx: Context) = ctx.getSharedPreferences("descartados", Context.MODE_PRIVATE)
    private fun llave(tipo: String) = "${Repo.auth.currentUser?.uid.orEmpty()}_$tipo"

    fun esta(ctx: Context, tipo: String, clave: String) =
        prefs(ctx).getStringSet(llave(tipo), emptySet())?.contains(clave) == true

    fun agregar(ctx: Context, tipo: String, clave: String) {
        val nuevo = (prefs(ctx).getStringSet(llave(tipo), emptySet()) ?: emptySet()).toMutableSet()
        nuevo.add(clave)
        // Evita que crezca sin límite
        prefs(ctx).edit().putStringSet(llave(tipo), nuevo.toList().takeLast(300).toSet()).apply()
    }
}

fun Anuncio.clave(): String {
    val t = if (etiqueta == "Calendario escolar") titulo.substringAfter(": ") else titulo
    return "$etiqueta|$fecha|$t"
}

fun List<Anuncio>.sinCerrados(ctx: Context) = filterNot { Descartados.esta(ctx, "anuncio", it.clave()) }
fun List<Notificacion>.sinCerradas(ctx: Context) = filterNot { Descartados.esta(ctx, "notif", it.id) }

fun Fragment.dialogoNotificacion(n: Notificacion, alCerrar: () -> Unit) {
    AlertDialog.Builder(requireContext())
        .setTitle(n.titulo)
        .setMessage(n.texto)
        .setPositiveButton("Cerrar notificación") { _, _ ->
            Descartados.agregar(requireContext(), "notif", n.id)
            alCerrar()
        }
        .setNegativeButton("Volver", null)
        .show()
}

fun Fragment.dialogoAnuncio(a: Anuncio, alCerrar: () -> Unit) {
    AlertDialog.Builder(requireContext())
        .setTitle(a.titulo)
        .setMessage("${a.etiqueta} · ${a.fecha}\n\n${a.texto}")
        .setPositiveButton("Cerrar anuncio") { _, _ ->
            Descartados.agregar(requireContext(), "anuncio", a.clave())
            alCerrar()
        }
        .setNegativeButton("Volver", null)
        .show()
}