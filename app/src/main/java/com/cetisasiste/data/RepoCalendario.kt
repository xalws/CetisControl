package com.cetisasiste.data

import android.util.Log
import com.google.firebase.firestore.FirebaseFirestore
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
data class EventoCal(
    val id: String,
    val titulo: String,
    val tipo: String,
    val inicio: String,   // "YYYY-MM-DD"
    val fin: String,      // "YYYY-MM-DD"
    val descripcion: String
)

object RepoCalendario {
    private val db = FirebaseFirestore.getInstance()
    private val iso = SimpleDateFormat("yyyy-MM-dd", Locale.US)
    private val corto = SimpleDateFormat("d MMM", Locale("es", "MX"))

    // Con cuántos días de anticipación aparece como anuncio en padre y alumno
    const val DIAS_AVISO = 7

    private val TIPOS = mapOf(
        "vacaciones" to "Vacaciones",
        "suspension" to "Suspensión de clases",
        "evento" to "Evento",
        "examen" to "Exámenes",
        "tramite" to "Inscripciones / trámites",
        "otro" to "Otro"
    )

    fun etiquetaTipo(t: String) = TIPOS[t] ?: "Otro"

    private fun dia(s: String): Date? = try { iso.parse(s) } catch (_: Exception) { null }

    fun rango(e: EventoCal): String {
        val i = dia(e.inicio)?.let(corto::format) ?: e.inicio
        val f = dia(e.fin)?.let(corto::format) ?: e.fin
        return if (e.fin == e.inicio) i else "$i – $f"
    }

    private fun mapear(s: com.google.firebase.firestore.QuerySnapshot) = s.documents.map {
        EventoCal(
            it.id,
            it.getString("titulo").orEmpty(),
            it.getString("tipo").orEmpty(),
            it.getString("inicio").orEmpty(),
            it.getString("fin") ?: it.getString("inicio").orEmpty(),
            it.getString("descripcion").orEmpty()
        )
    }.sortedBy { it.inicio }

    /** Todos los eventos (para pintar cualquier mes del calendario) */
    fun todos(cb: (List<EventoCal>) -> Unit) {
        db.collection("eventos").get()
            .addOnSuccessListener { cb(mapear(it)) }
            .addOnFailureListener { Log.e("Calendario", "todos: ${it.message}"); cb(emptyList()) }
    }

    // Color del evento según su tipo
    fun color(tipo: String): Int = android.graphics.Color.parseColor(
        when (tipo) {
            "vacaciones" -> "#1D6B3A"
            "suspension" -> "#9B1C1C"
            "evento" -> "#1E3F8F"
            "examen" -> "#B07400"
            "tramite" -> "#6B2A8F"
            else -> "#666666"
        }
    )

    /** Eventos que aún no terminan (fin >= hoy), del más próximo al más lejano */
    fun eventos(cb: (List<EventoCal>) -> Unit) {
        val hoy = iso.format(Date())
        db.collection("eventos").whereGreaterThanOrEqualTo("fin", hoy).get()
            .addOnSuccessListener { cb(mapear(it)) }
            .addOnFailureListener { Log.e("Calendario", "eventos: ${it.message}"); cb(emptyList()) }
    }

    // Cuándo es: "Hoy", "En curso", "Mañana" o "En N días"
    fun cuando(e: EventoCal): String {
        val hoy = Calendar.getInstance().apply { set(Calendar.HOUR_OF_DAY, 12) }.time
        val ini = dia(e.inicio) ?: return ""
        val dias = Math.round((ini.time - dia(iso.format(hoy))!!.time) / 86_400_000.0).toInt()
        return when {
            dias < 0 -> "En curso"
            dias == 0 -> "Hoy"
            dias == 1 -> "Mañana"
            else -> "En $dias días"
        }
    }

    // Eventos que empiezan dentro de DIAS_AVISO días (o ya están en curso) como anuncios
    fun comoAnuncios(eventos: List<EventoCal>): List<Anuncio> {
        val limite = Calendar.getInstance().apply { add(Calendar.DAY_OF_YEAR, DIAS_AVISO) }
            .time.let(iso::format)
        return eventos.filter { it.inicio <= limite }.map {
            Anuncio(
                "Calendario escolar",
                rango(it),
                "${cuando(it)}: ${it.titulo}",
                listOf(etiquetaTipo(it.tipo), it.descripcion).filter { t -> t.isNotBlank() }.joinToString(". ")
            )
        }
    }

    // Pone los avisos del calendario arriba de los anuncios normales
    fun mezclar(anuncios: List<Anuncio>, cb: (List<Anuncio>) -> Unit) {
        eventos { cb(comoAnuncios(it) + anuncios) }
    }

    // Anuncios del alumno + avisos del calendario
    fun anunciosAlumno(cb: (List<Anuncio>) -> Unit) {
        Repo.anuncios { mezclar(it, cb) }
    }
}