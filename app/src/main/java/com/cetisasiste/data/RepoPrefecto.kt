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

data class Personal(val id: String, val nombre: String, val correo: String, val rol: String)

data class Registro(
    val nombre: String, val grupo: String, val noControl: String,
    val tipo: String, val fecha: Date
)

data class AlertaPrefecto(
    val id: String, val nombre: String, val grupo: String,
    val motivo: String, val fecha: Date
)

data class SalidaAutorizada(
    val nombre: String, val grupo: String, val motivo: String, val fecha: Date
)

data class GrupoTurno(val grupo: String, val turno: String, val claseActual: String?)

data class ResultadoAcceso(
    val ok: Boolean,
    val tipo: String,
    val nombre: String,
    val grupo: String,
    val noControl: String,
    val hora: Date,
    val alerta: String?,
    val motivo: String?,
    val aviso: String
)

/* Estado en memoria de la sesión del prefecto*/
object SesionPrefecto {
    var personal: Personal? = null
    var tipoRegistro: String = RepoPrefecto.ENTRADA
    var resultado: ResultadoAcceso? = null

    /* Periodo escola*/
    var periodoId: String = ""
}

object RepoPrefecto {
    private val db get() = FirebaseFirestore.getInstance()
    const val ENTRADA = "entrada"
    const val SALIDA = "salida"

    const val DENTRO = "Dentro"
    const val FUERA = "Fuera"

    fun periodoPorFecha(): String {
        val c = Calendar.getInstance()
        val m = c.get(Calendar.MONTH)
        val y = c.get(Calendar.YEAR)
        return when {
            m >= Calendar.AUGUST -> "$y-${y + 1}-1"
            m == Calendar.JANUARY -> "${y - 1}-$y-1"
            else -> "${y - 1}-$y-2"
        }
    }

    private fun periodo() = SesionPrefecto.periodoId.ifBlank { periodoPorFecha() }

    private fun registrosDe(periodo: String) =
        db.collection("periodos").document(periodo).collection("registros")

    private fun inicioDeHoy(): Date = Calendar.getInstance().apply {
        set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0)
        set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
    }.time

    private fun esHoy(t: Timestamp?) = t != null && !t.toDate().before(inicioDeHoy())

    fun cargarPersonal(ok: (Personal) -> Unit, error: (String) -> Unit) {
        val u = Repo.auth.currentUser ?: return error("Sin sesión")
        db.collection("usuarios").document(u.uid).get()
            .addOnSuccessListener { d ->
                if (!d.exists()) return@addOnSuccessListener error("Tu cuenta no tiene perfil.")
                val p = Personal(
                    id = u.uid,
                    nombre = d.getString("nombre").orEmpty(),
                    correo = u.email.orEmpty(),
                    rol = d.getString("rol").orEmpty().lowercase()
                )
                SesionPrefecto.personal = p
                ok(p)
            }
            .addOnFailureListener { error(it.localizedMessage ?: "Error de red") }
    }

    // ---------- registrar entrada / salida ----------
    private fun buscarAlumno(
        codigo: String,
        cb: (DocumentSnapshot?) -> Unit,
        fallo: (String) -> Unit
    ) {
        val c = codigo.trim()
        fun porNoControl() {
            db.collection("alumnos").whereEqualTo("noControl", c).limit(1).get()
                .addOnSuccessListener { cb(it.documents.firstOrNull()) }
                .addOnFailureListener { fallo(it.localizedMessage ?: "Error de red") }
        }
        if (c.isEmpty() || c.contains("/")) return porNoControl()
        db.collection("alumnos").document(c).get()
            .addOnSuccessListener { d -> if (d.exists()) cb(d) else porNoControl() }
            .addOnFailureListener { fallo(it.localizedMessage ?: "Error de red") }
    }

    private fun paseVigente(d: DocumentSnapshot): Boolean {
        val p = d.get("paseSalida") as? Map<*, *> ?: return false
        return p["estado"] == "autorizado" && esHoy(p["fecha"] as? Timestamp)
    }

    private fun salidaAutorizada(
        d: DocumentSnapshot,
        periodo: String,
        grupoId: String,
        recursa: Boolean,
        cb: (Boolean, Boolean) -> Unit,
        fallo: (String) -> Unit
    ) {
        if (paseVigente(d)) return cb(true, true)

        val salidas = db.collection("periodos").document(periodo).collection("salidasDeGrupo")
        salidas.whereEqualTo("grupoId", grupoId).get()
            .addOnSuccessListener { grupo ->
                val liberado = grupo.documents.any {
                    val para = it.getString("alumnoId")
                    esHoy(it.getTimestamp("fecha") ?: it.getTimestamp("creadoEn")) && (para == null || para == d.id)
                }
                if (liberado || !recursa) return@addOnSuccessListener cb(liberado, false)
                salidas.whereEqualTo("alumnoId", d.id).get()
                    .addOnSuccessListener { own ->
                        cb(own.documents.any { esHoy(it.getTimestamp("fecha")) }, false)
                    }
                    .addOnFailureListener { fallo(it.localizedMessage ?: "Error de red") }
            }
            .addOnFailureListener { fallo(it.localizedMessage ?: "Error de red") }
    }

    private fun avisarPadres(d: DocumentSnapshot, tipo: String, titulo: String, mensaje: String) {
        val yo = Repo.auth.currentUser?.uid ?: return
        val padres = (d.get("padres") as? List<*>)?.filterIsInstance<String>().orEmpty()
        padres.forEach { padreUid ->
            db.collection("usuarios").document(padreUid).collection("notificaciones").add(
                mapOf(
                    "tipo" to tipo,
                    "titulo" to titulo,
                    "mensaje" to mensaje,
                    "fecha" to FieldValue.serverTimestamp(),
                    "leida" to false,
                    "alumnoId" to d.id,
                    "creadaPor" to yo
                )
            ).addOnFailureListener { Log.e("Aviso", "No se avisó a $padreUid: ${it.message}") }
        }
    }

    fun registrarAcceso(
        codigo: String,
        tipo: String,
        ok: (ResultadoAcceso) -> Unit,
        error: (String) -> Unit
    ) {
        buscarAlumno(codigo, { d ->
            if (d == null) {
                error("Alumno no encontrado")
                return@buscarAlumno
            }
            val uid = Repo.auth.currentUser?.uid.orEmpty()
            val nombre = d.getString("nombre").orEmpty()
            val noControl = d.getString("noControl") ?: d.id
            val grupoId = d.getString("grupoId") ?: d.getString("grupo").orEmpty()
            val grupo = d.getString("grupo") ?: grupoId
            val ahora = Date()
            val etiqueta = if (tipo == SALIDA) "Salida" else "Entrada"

            val periodo = if (grupoId.contains("_")) {
                grupoId.substringBefore("_").also { SesionPrefecto.periodoId = it }
            } else periodo()

            var enRecursa = false

            fun registro(permitido: Boolean, motivo: String?): Map<String, Any> {
                val m = mutableMapOf<String, Any>(
                    "alumnoId" to d.id,
                    "noControl" to noControl,
                    "nombre" to nombre,
                    "grupo" to grupo,
                    "grupoId" to grupoId,
                    "tipo" to tipo,
                    "permitido" to permitido,
                    "registradoPor" to uid,
                    "registradoPorNombre" to SesionPrefecto.personal?.nombre.orEmpty(),
                    "fecha" to FieldValue.serverTimestamp()
                )
                if (motivo != null) m["motivo"] = motivo
                if (enRecursa) {
                    m["grupoRecursaId"] = d.getString("grupoRecursaId").orEmpty()
                    m["materiaRecursa"] = d.getString("recursaMateria").orEmpty()
                }
                return m
            }

            // guardar = false: el intento no se anota (ej. segundo escaneo del día) para no llenar alertas ni avisos
            fun bloquear(alerta: String, motivo: String, guardar: Boolean = true) {
                if (guardar) registrosDe(periodo).add(registro(false, motivo))
                    .addOnFailureListener { Log.e("Registro", "Bloqueo sin guardar: ${it.message}") }
                // Salida negada: se avisa a los padres (llega a su app y por correo). Los escaneos repetidos no avisan.
                if (tipo == SALIDA && guardar) {
                    val hora = SimpleDateFormat("h:mm a", Locale("es", "MX")).format(ahora)
                    avisarPadres(
                        d, "alerta", "Salida no permitida: $nombre".take(120),
                        "A las $hora $nombre intentó salir del plantel y no se le permitió. $motivo"
                    )
                }
                ok(
                    ResultadoAcceso(
                        false, tipo, nombre, grupo, noControl, ahora, alerta, motivo,
                        "No se registró la ${etiqueta.lowercase()}."
                    )
                )
            }

            fun registrar(usaPase: Boolean = false) {
                registrosDe(periodo).add(registro(true, null))
                    .addOnSuccessListener {
                        // Dónde está el alumno ahora
                        val cambios = mutableMapOf<String, Any>(
                            "ubicacion" to (if (tipo == SALIDA) FUERA else DENTRO),
                            "actualizadoEn" to FieldValue.serverTimestamp(),
                            // Una entrada y una salida por día: se revisan con estas marcas
                            "ultimoRegistro.${if (enRecursa) "recursa_" else ""}$tipo" to FieldValue.serverTimestamp()
                        )
                        // El pase de Enfermería sirve para una sola salida
                        if (usaPase) {
                            cambios["paseSalida.estado"] = "utilizado"
                            cambios["paseSalida.usadoEn"] = FieldValue.serverTimestamp()
                            cambios["paseSalida.usadoPor"] = uid
                        }
                        d.reference.update(cambios)
                            .addOnFailureListener { Log.e("Registro", "Ubicación sin actualizar: ${it.message}") }

                        val hora = SimpleDateFormat("h:mm a", Locale("es", "MX")).format(ahora)
                        // Se crea el aviso en la app del padre; servidor.js lo manda también por correo
                        avisarPadres(
                            d, tipo, "$etiqueta registrada: $nombre",
                            "$nombre ${if (tipo == SALIDA) "salió del plantel" else "entró al plantel"} a las $hora" +
                                    (if (enRecursa) " (turno ${d.getString("recursaTurno").orEmpty().lowercase()}, recursa de ${d.getString("recursaMateria").orEmpty()})." else ".")
                        )
                        ok(
                            ResultadoAcceso(
                                true, tipo, nombre, grupo, noControl, ahora, null, null,
                                "$etiqueta registrada. Se avisará a su familia por correo."
                            )
                        )
                    }
                    .addOnFailureListener { error(it.localizedMessage ?: "No se pudo registrar") }
            }

            fun procesar(pEntrada: String, pSalida: String) {
                // ---- Sesiones del día: grupo principal y, solo los días que tiene su materia, el grupo donde recursa ----
                val horaAhora = SimpleDateFormat("HH:mm", Locale.US).format(ahora)
                val dia = Calendar.getInstance().get(Calendar.DAY_OF_WEEK) - 1 // lunes = 1 … viernes = 5
                val recursa = d.getBoolean("recursa") == true && !d.getString("grupoRecursaId").isNullOrBlank()
                val bloquesRecursaHoy = (d.get("recursaBloques") as? List<*>).orEmpty()
                    .filterIsInstance<Map<*, *>>().filter { (it["dia"] as? Number)?.toInt() == dia }
                val recursaHoy = recursa && bloquesRecursaHoy.isNotEmpty()
                val rEntrada = d.getString("recursaEntrada").orEmpty()
                val rSalida = d.getString("recursaSalida").orEmpty()

                enRecursa = recursaHoy && rEntrada.isNotBlank() && when {
                    pEntrada.isBlank() -> true
                    horaAhora >= rEntrada && (rSalida.isBlank() || horaAhora < rSalida) -> true
                    horaAhora >= pEntrada && (pSalida.isBlank() || horaAhora < pSalida) -> false
                    else -> if (horaAhora < minOf(pEntrada, rEntrada)) rEntrada < pEntrada
                    else (if (rSalida.isNotBlank() && pSalida.isNotBlank()) rSalida > pSalida else false)
                }
                val grupoSesion = if (enRecursa) d.getString("grupoRecursaId").orEmpty() else grupoId
                val entradaSesion = if (enRecursa) rEntrada else pEntrada
                val clave = if (enRecursa) "recursa_" else ""

                // ---- Una entrada y una salida por turno ----
                if (tipo == ENTRADA && esHoy(d.getTimestamp("ultimoRegistro.$clave$tipo"))) {
                    return bloquear("Entrada ya registrada", "Ya registró su entrada de este turno.", guardar = false)
                }
                if (tipo == SALIDA && esHoy(d.getTimestamp("ultimoRegistro.$clave$tipo"))) {
                    return bloquear("Salida ya registrada", "Ya registró su salida de este turno.", guardar = false)
                }

                if (tipo == ENTRADA) {
                    // No se puede entrar antes de que empiece su turno
                    if (entradaSesion.isNotBlank() && horaAhora < entradaSesion) {
                        return bloquear("Aún no es su turno", "Su turno${if (enRecursa) " de recursa" else ""} empieza a las $entradaSesion.")
                    }
                    val vence = d.getTimestamp("vigenciaHasta")?.toDate()
                    if (vence != null && vence.before(ahora)) {
                        return bloquear("Vigencia vencida", "Su vigencia venció. Debe acudir a Control Escolar para renovarla.")
                    }
                    if (d.getBoolean("pagado") == false || d.getBoolean("activoPorPago") == false) {
                        return bloquear("Pago pendiente", "Su entrada está deshabilitada por pagos. Debe acudir a Control Escolar.")
                    }
                    if (d.getBoolean("activoPorSalud") == false) {
                        return bloquear("Restricción de salud", "Su entrada está deshabilitada por salud. Debe acudir a Enfermería.")
                    }
                }

                if (tipo == SALIDA) {
                    salidaAutorizada(d, periodo, grupoSesion, false, { autorizada, conPase ->
                        if (autorizada) registrar(conPase)
                        else bloquear(
                            "Salida sin autorización",
                            "No hay salida de grupo ni pase de salud de hoy${if (enRecursa) " para su grupo de recursa" else ""}. Debe autorizarlo su profesor o Enfermería."
                        )
                    }, error)
                } else {
                    registrar()
                }
            }

            if (d.getBoolean("activo") == false) {
                return@buscarAlumno bloquear("Alumno inactivo", "El alumno está dado de baja o suspendido.")
            }
            db.collection("horarios").document(grupoId).get().addOnCompleteListener { t ->
                val h = if (t.isSuccessful) t.result else null
                procesar(h?.getString("entrada").orEmpty(), h?.getString("salida").orEmpty())
            }
        }, error)
    }

    fun registrosHoy(max: Int = 5, cb: (List<Registro>) -> Unit) {
        registrosDe(periodo())
            .whereGreaterThanOrEqualTo("fecha", Timestamp(inicioDeHoy()))
            .orderBy("fecha", Query.Direction.DESCENDING)
            .limit(30).get()
            .addOnSuccessListener { s ->
                cb(s.documents.filter { it.getBoolean("permitido") != false }.take(max).map {
                    Registro(
                        it.getString("nombre").orEmpty(),
                        it.getString("grupo").orEmpty(),
                        it.getString("noControl").orEmpty(),
                        it.getString("tipo").orEmpty(),
                        it.getTimestamp("fecha")?.toDate() ?: Date()
                    )
                })
            }
            .addOnFailureListener { Log.e("Registro", "registrosHoy: ${it.message}"); cb(emptyList()) }
    }

    /* intentos bloqueados de hoy */
    fun alertasHoy(cb: (List<AlertaPrefecto>) -> Unit) {
        registrosDe(periodo()).whereEqualTo("permitido", false).limit(100).get()
            .addOnSuccessListener { s ->
                cb(s.documents
                    .filter { esHoy(it.getTimestamp("fecha")) }
                    .map {
                        AlertaPrefecto(
                            it.id,
                            it.getString("nombre").orEmpty(),
                            it.getString("grupo").orEmpty(),
                            it.getString("motivo").orEmpty(),
                            it.getTimestamp("fecha")?.toDate() ?: Date()
                        )
                    }.sortedByDescending { it.fecha })
            }
            .addOnFailureListener { Log.e("Registro", "alertasHoy: ${it.message}"); cb(emptyList()) }
    }

    fun salidasAutorizadas(cb: (List<SalidaAutorizada>) -> Unit) {
        val todas = mutableListOf<SalidaAutorizada>()
        var pendientes = 2
        fun listo() {
            pendientes--
            if (pendientes == 0) cb(todas.sortedByDescending { it.fecha })
        }

        db.collection("periodos").document(periodo()).collection("salidasDeGrupo").limit(50).get()
            .addOnSuccessListener { s ->
                s.documents
                    .filter { esHoy(it.getTimestamp("fecha") ?: it.getTimestamp("creadoEn")) }
                    .mapTo(todas) {
                        SalidaAutorizada(
                            it.getString("alumnoNombre") ?: "Salida de grupo",
                            it.getString("grupoId").orEmpty(),
                            it.getString("motivo").orEmpty(),
                            (it.getTimestamp("fecha") ?: it.getTimestamp("creadoEn"))?.toDate() ?: Date()
                        )
                    }
            }
            .addOnFailureListener { Log.e("Registro", "salidas de grupo: ${it.message}") }
            .addOnCompleteListener { listo() }

        db.collection("alumnos").whereEqualTo("paseSalida.estado", "autorizado").limit(50).get()
            .addOnSuccessListener { s ->
                s.documents
                    .filter { paseVigente(it) }
                    .mapTo(todas) { a ->
                        val p = a.get("paseSalida") as? Map<*, *>
                        SalidaAutorizada(
                            a.getString("nombre").orEmpty(),
                            a.getString("grupoId") ?: a.getString("grupo").orEmpty(),
                            "Salud: ${p?.get("motivo") ?: ""}",
                            (p?.get("fecha") as? Timestamp)?.toDate() ?: Date()
                        )
                    }
            }
            .addOnFailureListener { Log.e("Registro", "pases de salud: ${it.message}") }
            .addOnCompleteListener { listo() }
    }

    @Suppress("UNCHECKED_CAST")
    fun gruposConClase(cb: (List<GrupoTurno>) -> Unit) {
        val ahora = Calendar.getInstance()
        val dia = ahora.get(Calendar.DAY_OF_WEEK) - Calendar.MONDAY + 1 // lunes = 1
        val hora = SimpleDateFormat("HH:mm", Locale.US).format(ahora.time)
        db.collection("horarios").get()
            .addOnSuccessListener { s ->
                cb(s.documents.map { d ->
                    val bloques = d.get("bloques") as? List<Map<String, Any>> ?: emptyList()
                    val primero = bloques.mapNotNull { it["inicio"] as? String }.minOrNull() ?: "00:00"
                    val turno = d.getString("turno")?.lowercase()
                        ?: if (primero < "13:00") "matutino" else "vespertino"
                    val actual = bloques.firstOrNull {
                        (it["dia"] as? Number)?.toInt() == dia &&
                                (it["inicio"] as? String ?: "99:99") <= hora &&
                                hora < (it["fin"] as? String ?: "00:00")
                    }
                    GrupoTurno(
                        d.id, turno,
                        actual?.let { "${it["materia"]} · ${it["inicio"]} - ${it["fin"]}" }
                    )
                }.sortedBy { it.grupo })
            }
            .addOnFailureListener { cb(emptyList()) }
    }

    fun alertasPendientes(cb: (List<AlertaPrefecto>) -> Unit) {
        registrosDe(periodo()).whereEqualTo("permitido", false).get()
            .addOnSuccessListener { s ->
                cb(s.documents
                    .filter { esHoy(it.getTimestamp("fecha")) && it.getBoolean("atendida") != true }
                    .map {
                        AlertaPrefecto(
                            it.id,
                            it.getString("nombre").orEmpty(),
                            it.getString("grupo").orEmpty(),
                            it.getString("motivo").orEmpty(),
                            it.getTimestamp("fecha")?.toDate() ?: Date()
                        )
                    }.sortedByDescending { it.fecha })
            }
            .addOnFailureListener { Log.e("RepoPrefecto", "alertasPendientes: ${it.message}"); cb(emptyList()) }
    }

    fun marcarAtendida(id: String, listo: () -> Unit, error: (String) -> Unit) {
        registrosDe(periodo()).document(id)
            .update(
                mapOf(
                    "atendida" to true,
                    "atendidaPor" to Repo.auth.currentUser?.uid.orEmpty(),
                    "atendidaEn" to FieldValue.serverTimestamp()
                )
            )
            .addOnSuccessListener { listo() }
            .addOnFailureListener { error(it.localizedMessage ?: "No se pudo marcar como atendida") }
    }
}