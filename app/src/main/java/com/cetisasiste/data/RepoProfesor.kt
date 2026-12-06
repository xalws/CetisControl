package com.cetisasiste.data

import android.util.Log
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.Query
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

data class Profesor(val id: String, val nombre: String, val correo: String, val grupos: List<String>)

data class GrupoProfe(val grupoId: String, val turno: String, val claseActual: String?)

data class AlumnoGrupo(
    val id: String,
    val nombre: String,
    val noControl: String,
    val grupoId: String,
    val grupo: String,
    val turno: String,
    val correo: String,
    val activoPorSalud: Boolean,
    val activoPorPago: Boolean,
    val vigenciaVencida: Boolean,
    val padres: List<String>,
    val recursa: Boolean = false
) {
    val activo get() = activoPorSalud && activoPorPago && !vigenciaVencida
    val estado
        get() = when {
            !activoPorSalud -> "Inactivo por salud"
            vigenciaVencida -> "Vigencia vencida"
            !activoPorPago -> "Pago pendiente"
            else -> "Activo"
        }
}

data class EstatusAlumno(
    val id: String, val tipo: String, val detalle: String, val fecha: Date, val por: String
)

data class UltimaClase(
    val materia: String, val horario: String,
    val profesorId: String = "", val profesorNombre: String = "", val inicio: String = ""
)

data class SalidaHoy(val hora: Date, val profesor: String)

object SesionProfesor {
    var profesor: Profesor? = null
    var grupoId: String = ""
    var alumno: AlumnoGrupo? = null

    fun limpiar() { profesor = null; grupoId = ""; alumno = null }
}

object RepoProfesor {
    private val db get() = FirebaseFirestore.getInstance()

    val TIPOS = linkedMapOf(
        "falta" to "Falta",
        "reporte" to "Reporte",
        "llamada_atencion" to "Llamada de atención",
        "castigo" to "Castigo"
    )

    fun etiquetaTipo(t: String) = TIPOS[t] ?: when (t) {
        "pase_salud" -> "Pase de salida (Enfermería)"
        else -> t.replace('_', ' ').replaceFirstChar { it.uppercase() }
    }

    fun grupoCorto(g: String) = g.substringAfter("_")

    private fun inicioDeHoy(): Date = Calendar.getInstance().apply {
        set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0)
        set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
    }.time

    private fun esHoy(t: Timestamp?) = t != null && !t.toDate().before(inicioDeHoy())

    private fun diaDeHoy() = Calendar.getInstance().get(Calendar.DAY_OF_WEEK) - Calendar.MONDAY + 1 // lunes = 1

    private fun periodoDe(grupoId: String) =
        if (grupoId.contains("_")) grupoId.substringBefore("_") else RepoPrefecto.periodoPorFecha()

    // ---------- sesión ----------

    fun cargarProfesor(ok: (Profesor) -> Unit, error: (String) -> Unit) {
        val u = Repo.auth.currentUser ?: return error("Sin sesión")
        db.collection("usuarios").document(u.uid).get()
            .addOnSuccessListener { d ->
                if (!d.exists()) return@addOnSuccessListener error("Tu cuenta no tiene perfil.")
                val p = Profesor(
                    id = u.uid,
                    nombre = d.getString("nombre").orEmpty(),
                    correo = u.email.orEmpty(),
                    grupos = (d.get("grupos") as? List<*>)?.filterIsInstance<String>().orEmpty().sorted()
                )
                SesionProfesor.profesor = p
                ok(p)
            }
            .addOnFailureListener { error(it.localizedMessage ?: "Error de red") }
    }

    // ---------- horarios ----------
    @Suppress("UNCHECKED_CAST")
    private fun bloquesDe(grupoId: String, cb: (List<Map<String, Any>>, String?) -> Unit) {
        fun leer(d: DocumentSnapshot) =
            cb(d.get("bloques") as? List<Map<String, Any>> ?: emptyList(), d.getString("turno"))
        db.collection("horarios").document(grupoId).get()
            .addOnSuccessListener { d ->
                if (d.exists() || grupoCorto(grupoId) == grupoId) return@addOnSuccessListener leer(d)
                db.collection("horarios").document(grupoCorto(grupoId)).get()
                    .addOnSuccessListener { leer(it) }
                    .addOnFailureListener { cb(emptyList(), null) }
            }
            .addOnFailureListener { Log.e("Profesor", "horario: ${it.message}"); cb(emptyList(), null) }
    }

    // Grupos del profesor con su turno y la clase que están tomando ahora
    fun misGrupos(cb: (List<GrupoProfe>) -> Unit) {
        val grupos = SesionProfesor.profesor?.grupos.orEmpty()
        if (grupos.isEmpty()) return cb(emptyList())
        val ahora = Calendar.getInstance()
        val hora = SimpleDateFormat("HH:mm", Locale.US).format(ahora.time)
        val dia = diaDeHoy()
        val res = arrayOfNulls<GrupoProfe>(grupos.size)
        var faltan = grupos.size
        grupos.forEachIndexed { i, g ->
            bloquesDe(g) { bloques, turnoDoc ->
                val primero = bloques.mapNotNull { it["inicio"] as? String }.minOrNull() ?: "00:00"
                val turno = turnoDoc?.lowercase() ?: if (primero < "13:00") "matutino" else "vespertino"
                val actual = bloques.firstOrNull {
                    (it["dia"] as? Number)?.toInt() == dia &&
                            (it["inicio"] as? String ?: "99:99") <= hora && hora < (it["fin"] as? String ?: "00:00")
                }
                res[i] = GrupoProfe(
                    g, turno.replaceFirstChar { it.uppercase() },
                    actual?.let { "${it["materia"]} · ${it["inicio"]} - ${it["fin"]}" }
                )
                if (--faltan == 0) cb(res.filterNotNull())
            }
        }
    }

    fun horario(grupoId: String, dia: Int, cb: (List<Clase>) -> Unit) {
        bloquesDe(grupoId) { bloques, _ ->
            cb(bloques
                .filter { (it["dia"] as? Number)?.toInt() == dia }
                .sortedBy { it["inicio"] as? String }
                .map { Clase(it["materia"] as? String ?: "", "${it["inicio"]} - ${it["fin"]}") })
        }
    }

    // Última clase del grupo hoy
    fun ultimaClaseHoy(grupoId: String, cb: (UltimaClase?) -> Unit) {
        val dia = diaDeHoy()
        bloquesDe(grupoId) { bloques, _ ->
            val ultima = bloques
                .filter { (it["dia"] as? Number)?.toInt() == dia }
                .maxByOrNull { it["fin"] as? String ?: "" }
            cb(ultima?.let {
                UltimaClase(
                    it["materia"] as? String ?: "", "${it["inicio"]} - ${it["fin"]}",
                    it["profesor"] as? String ?: "", it["profesorNombre"] as? String ?: "",
                    it["inicio"] as? String ?: ""
                )
            })
        }
    }

    // ---------- alumnos y estatus ----------

    fun alumnosDe(grupoId: String, cb: (List<AlumnoGrupo>) -> Unit, error: (String) -> Unit) {
        val propios = db.collection("alumnos").whereEqualTo("grupoId", grupoId)
        val recursan = db.collection("alumnos").whereEqualTo("grupoRecursaId", grupoId)
        propios.get()
            .addOnSuccessListener { s0 ->
                recursan.get().addOnCompleteListener { t ->
                    val extra = if (t.isSuccessful) t.result.documents.filter { e -> s0.documents.none { it.id == e.id } } else emptyList()
                    val docs = s0.documents.map { it to false } + extra.map { it to true }
                    cb(docs.map { (it, esRecursa) ->
                        AlumnoGrupo(
                            id = it.id,
                            nombre = it.getString("nombre").orEmpty(),
                            noControl = it.getString("noControl") ?: it.id,
                            // Si recursa aquí, para este profesor su grupo es este
                            grupoId = if (esRecursa) grupoId else it.getString("grupoId") ?: grupoId,
                            grupo = if (esRecursa) grupoCorto(grupoId) else it.getString("grupo") ?: grupoCorto(grupoId),
                            turno = it.getString("turno").orEmpty(),
                            correo = it.getString("correo").orEmpty(),
                            activoPorSalud = it.getBoolean("activoPorSalud") != false,
                            activoPorPago = it.getBoolean("pagado") != false && it.getBoolean("activoPorPago") != false,
                            vigenciaVencida = it.getTimestamp("vigenciaHasta")?.toDate()?.before(Date()) == true,
                            padres = (it.get("padres") as? List<*>)?.filterIsInstance<String>().orEmpty(),
                            recursa = esRecursa
                        )
                    }.sortedBy { it.nombre })
                }
            }
            .addOnFailureListener { error(it.localizedMessage ?: "Error de red") }
    }

    fun estatusDe(alumnoId: String, cb: (List<EstatusAlumno>) -> Unit) {
        db.collection("alumnos").document(alumnoId).collection("estatus")
            .orderBy("fecha", Query.Direction.DESCENDING).limit(30).get()
            .addOnSuccessListener { s ->
                cb(s.documents.map {
                    EstatusAlumno(
                        it.id,
                        it.getString("tipo").orEmpty(),
                        it.getString("detalle") ?: it.getString("descripcion") ?: it.getString("motivo") ?: "",
                        it.getTimestamp("fecha")?.toDate() ?: Date(),
                        it.getString("asignadoPorNombre").orEmpty()
                    )
                })
            }
            .addOnFailureListener { Log.e("Profesor", "estatus: ${it.message}"); cb(emptyList()) }
    }

    fun crearEstatus(
        a: AlumnoGrupo, tipo: String, detalle: String,
        ok: (Int) -> Unit, error: (String) -> Unit
    ) {
        val yo = SesionProfesor.profesor ?: return error("Sin sesión")
        db.collection("alumnos").document(a.id).collection("estatus").add(
            mapOf(
                "tipo" to tipo,
                "detalle" to detalle,
                "asignadoPor" to yo.id,
                "asignadoPorNombre" to yo.nombre,
                "fecha" to FieldValue.serverTimestamp(),
                "periodoId" to periodoDe(a.grupoId),
                "grupoId" to a.grupoId
            )
        ).addOnSuccessListener {
            val etiqueta = etiquetaTipo(tipo)
            var avisados = 0
            var faltan = a.padres.size
            if (faltan == 0) return@addOnSuccessListener ok(0)
            a.padres.forEach { padre ->
                db.collection("usuarios").document(padre).collection("notificaciones").add(
                    mapOf(
                        "tipo" to "estatus",
                        "titulo" to "$etiqueta: ${a.nombre}".take(120),
                        "mensaje" to "El profesor ${yo.nombre} registró: $etiqueta. $detalle".take(500),
                        "fecha" to FieldValue.serverTimestamp(),
                        "leida" to false,
                        "alumnoId" to a.id,
                        "creadaPor" to yo.id
                    )
                ).addOnSuccessListener { avisados++ }
                    .addOnFailureListener { Log.e("Profesor", "aviso a $padre: ${it.message}") }
                    .addOnCompleteListener { if (--faltan == 0) ok(avisados) }
            }
        }.addOnFailureListener { error(it.localizedMessage ?: "No se pudo guardar (revisa permisos)") }
    }

    // ---------- salida de grupo ----------

    fun salidaDeHoy(grupoId: String, cb: (SalidaHoy?) -> Unit) {
        db.collection("periodos").document(periodoDe(grupoId)).collection("salidasDeGrupo")
            .whereEqualTo("grupoId", grupoId).get()
            .addOnSuccessListener { s ->
                val hoy = s.documents
                    .filter { it.getString("alumnoId") == null } // las salidas por alumno no son del grupo
                    .filter { esHoy(it.getTimestamp("fecha")) }
                    .maxByOrNull { it.getTimestamp("fecha")?.seconds ?: 0L }
                cb(hoy?.let {
                    SalidaHoy(it.getTimestamp("fecha")?.toDate() ?: Date(), it.getString("autorizadaPorNombre").orEmpty())
                })
            }
            .addOnFailureListener { Log.e("Profesor", "salidaDeHoy: ${it.message}"); cb(null) }
    }

    fun darSalida(grupoId: String, ultima: UltimaClase?, ok: () -> Unit, error: (String) -> Unit) {
        val yo = SesionProfesor.profesor ?: return error("Sin sesión")
        db.collection("periodos").document(periodoDe(grupoId)).collection("salidasDeGrupo").add(
            mapOf(
                "grupoId" to grupoId,
                "grupo" to grupoCorto(grupoId),
                "autorizadaPor" to yo.id,
                "autorizadaPorNombre" to yo.nombre,
                "fecha" to FieldValue.serverTimestamp(),
                "motivo" to (ultima?.let { "Terminó la última clase (${it.materia})" } ?: "Salida de grupo")
            )
        ).addOnSuccessListener { ok() }
            .addOnFailureListener { error(it.localizedMessage ?: "No se pudo dar la salida (revisa permisos)") }
    }

    // ---------- salida de un alumno ----------
    fun salidaAlumnoHoy(a: AlumnoGrupo, cb: (SalidaHoy?) -> Unit) {
        db.collection("periodos").document(periodoDe(a.grupoId)).collection("salidasDeGrupo")
            .whereEqualTo("alumnoId", a.id).get()
            .addOnSuccessListener { s ->
                val hoy = s.documents.filter { esHoy(it.getTimestamp("fecha")) }
                    .maxByOrNull { it.getTimestamp("fecha")?.seconds ?: 0L }
                cb(hoy?.let {
                    SalidaHoy(it.getTimestamp("fecha")?.toDate() ?: Date(), it.getString("autorizadaPorNombre").orEmpty())
                })
            }
            .addOnFailureListener { Log.e("Profesor", "salidaAlumnoHoy: ${it.message}"); cb(null) }
    }

    // Autoriza la salida de UN alumno, con el motivo. Avisa a sus padres.
    fun darSalidaAlumno(a: AlumnoGrupo, motivo: String, ok: () -> Unit, error: (String) -> Unit) {
        val yo = SesionProfesor.profesor ?: return error("Sin sesión")
        db.collection("periodos").document(periodoDe(a.grupoId)).collection("salidasDeGrupo").add(
            mapOf(
                "grupoId" to a.grupoId,
                "grupo" to grupoCorto(a.grupoId),
                "alumnoId" to a.id,
                "alumnoNombre" to a.nombre,
                "autorizadaPor" to yo.id,
                "autorizadaPorNombre" to yo.nombre,
                "fecha" to FieldValue.serverTimestamp(),
                "motivo" to motivo
            )
        ).addOnSuccessListener {
            a.padres.forEach { padre ->
                db.collection("usuarios").document(padre).collection("notificaciones").add(
                    mapOf(
                        "tipo" to "salida_grupo",
                        "titulo" to "Salida autorizada: ${a.nombre}".take(120),
                        "mensaje" to "El profesor ${yo.nombre} autorizó la salida de ${a.nombre}. Motivo: $motivo".take(500),
                        "fecha" to FieldValue.serverTimestamp(),
                        "leida" to false,
                        "alumnoId" to a.id,
                        "creadaPor" to yo.id
                    )
                ).addOnFailureListener { Log.e("Profesor", "aviso a $padre: ${it.message}") }
            }
            ok()
        }.addOnFailureListener { error(it.localizedMessage ?: "No se pudo autorizar la salida (revisa permisos)") }
    }

    // ---------- boletín ----------

    fun anuncios(cb: (List<Anuncio>) -> Unit) {
        val fmt = SimpleDateFormat("d MMM", Locale("es", "MX"))
        db.collection("anuncios").orderBy("fecha", Query.Direction.DESCENDING).limit(50).get()
            .addOnSuccessListener { s ->
                RepoCalendario.mezclar(s.documents.map {
                    Anuncio(
                        it.getString("area").orEmpty(),
                        it.getTimestamp("fecha")?.toDate()?.let(fmt::format).orEmpty(),
                        it.getString("titulo").orEmpty(),
                        it.getString("texto") ?: it.getString("mensaje").orEmpty()
                    )
                }, cb)
            }
            .addOnFailureListener { Log.e("Profesor", "anuncios: ${it.message}"); RepoCalendario.mezclar(emptyList(), cb) }
    }
}