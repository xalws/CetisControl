package com.cetisasiste.ui

import android.app.AlertDialog
import android.content.Context
import android.widget.ImageButton
import androidx.fragment.app.Fragment
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.cetisasiste.R
import com.cetisasiste.data.Anuncio
import com.cetisasiste.data.Notificacion
import com.cetisasiste.data.Repo

object Descartados {
    private fun prefs(ctx: Context) = ctx.getSharedPreferences("descartados", Context.MODE_PRIVATE)
    private fun llave(tipo: String) = "${Repo.auth.currentUser?.uid.orEmpty()}_$tipo"

    fun esta(ctx: Context, tipo: String, clave: String) =
        prefs(ctx).getStringSet(llave(tipo), emptySet())?.contains(clave) == true

    fun agregarVarias(ctx: Context, tipo: String, claves: Collection<String>) {
        if (claves.isEmpty()) return
        val nuevo = (prefs(ctx).getStringSet(llave(tipo), emptySet()) ?: emptySet()).toMutableSet()
        nuevo.addAll(claves)
        prefs(ctx).edit().putStringSet(llave(tipo), nuevo.toList().takeLast(300).toSet()).apply()
    }

    fun agregar(ctx: Context, tipo: String, clave: String) {
        val nuevo = (prefs(ctx).getStringSet(llave(tipo), emptySet()) ?: emptySet()).toMutableSet()
        nuevo.add(clave)
        // Evita que crezca sin límite: conserva las últimas 300
        prefs(ctx).edit().putStringSet(llave(tipo), nuevo.toList().takeLast(300).toSet()).apply()
    }
}

fun Anuncio.clave(): String {
    val t = if (etiqueta == "Calendario escolar") titulo.substringAfter(": ") else titulo
    return "$etiqueta|$fecha|$t"
}

fun List<Anuncio>.sinCerrados(ctx: Context) = filterNot { Descartados.esta(ctx, "anuncio", it.clave()) }
fun List<Notificacion>.sinCerradas(ctx: Context) = filterNot { Descartados.esta(ctx, "notif", it.id) }

fun Fragment.dialogoNotificacion(n: Notificacion, alVolver: () -> Unit = {}, alCerrar: () -> Unit) {
    AlertDialog.Builder(requireContext())
        .setTitle(n.titulo)
        .setMessage(n.texto)
        .setPositiveButton("Cerrar notificación") { _, _ ->
            Descartados.agregar(requireContext(), "notif", n.id)
            alCerrar()
        }
        .setNegativeButton("Volver") { _, _ -> alVolver() }
        .setOnCancelListener { alVolver() }
        .show()
}

fun Fragment.vigilarCampana(v: android.view.View, hayNuevo: ((Boolean) -> Unit) -> Unit) {
    val boton = v.findViewById<android.view.View>(R.id.btn_notificaciones) as? ImageButton ?: return
    viewLifecycleOwner.lifecycle.addObserver(LifecycleEventObserver { _, e ->
        if (e == Lifecycle.Event.ON_RESUME) {
            hayNuevo { hay ->
                if (isAdded) boton.setImageResource(if (hay) R.drawable.ic_bell_badge else R.drawable.ic_bell)
            }
        }
    })
}

fun List<Notificacion>.hayNuevas(ctx: Context) =
    sinCerradas(ctx).any { !it.leida && !Descartados.esta(ctx, "visto", it.id) }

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