package com.cetisasiste.data

import android.util.Log
import com.google.firebase.Timestamp
import com.google.firebase.auth.FirebaseAuthInvalidCredentialsException
import com.google.firebase.auth.FirebaseAuthUserCollisionException
import com.google.firebase.auth.FirebaseAuthWeakPasswordException
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.Query
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class Padre(
    val id: String,
    val nombre: String,
    val correo: String,
    val telefono: String,
    val autoRegistro: Boolean
)

data class Hijo(val alumno: Alumno, val periodoId: String)

data class RegistroHijo(val tipo: String, val permitido: Boolean, val motivo: String, val fecha: Date)

object SesionPadre {
    var padre: Padre? = null
    var hijos: List<Hijo> = emptyList()
    var indice: Int = 0
    val actual: Hijo? get() = hijos.getOrNull(indice)

    fun elegir(i: Int) {
        if (i !in hijos.indices) return
        indice = i
        Sesion.alumno = actual?.alumno
    }

    fun limpiar() {
        padre = null; hijos = emptyList(); indice = 0
    }
}

object RepoPadre {
    private val db get() = FirebaseFirestore.getInstance()

    private fun traducir(e: Exception): String = when (e) {
        is FirebaseAuthWeakPasswordException -> "La contraseña es muy débil. Usa al menos 8 caracteres."
        is FirebaseAuthInvalidCredentialsException -> "El correo no es válido."
        is FirebaseAuthUserCollisionException -> "Ese correo ya tiene una cuenta. Inicia sesión."
        else -> e.localizedMessage ?: "Error de red"
    }

    // ---------- crear cuenta ----------

    fun crearCuenta(
        nombre: String, correo: String, telefono: String, contrasena: String,
        noControl: String, codigo: String,
        ok: () -> Unit, error: (String) -> Unit
    ) {
        Repo.auth.createUserWithEmailAndPassword(correo, contrasena)
            .addOnSuccessListener { res ->
                val usuario = res.user ?: return@addOnSuccessListener error("No se pudo crear la cuenta.")
                val perfil = hashMapOf<String, Any?>(
                    "activo" to true,
                    "autoRegistro" to true,
                    "codigoVinculo" to codigo,
                    "contrasenaVence" to null,
                    "correo" to correo,
                    "creadoEn" to FieldValue.serverTimestamp(),
                    "actualizadoEn" to FieldValue.serverTimestamp(),
                    "debeCambiarContrasena" to false,
                    "hijos" to listOf(noControl),
                    "nombre" to nombre,
                    "rol" to "padre",
                    "telefono" to telefono,
                    "usuario" to correo
                )
                db.collection("usuarios").document(usuario.uid).set(perfil)
                    .addOnSuccessListener {
                        usuario.sendEmailVerification()
                        vincular(
                            usuario.uid, noControl,
                            ok = ok,
                            error = {
                                Repo.auth.signOut()
                                error("Tu cuenta se creó, pero no se pudo vincular al alumno. Inicia sesión para reintentar.")
                            }
                        )
                    }
                    .addOnFailureListener {
                        Log.e("Padre", "perfil: ${it.message}")
                        usuario.delete().addOnCompleteListener {
                            Repo.auth.signOut()
                            error("El No. de control o el código de vinculación no son correctos.")
                        }
                    }
            }
            .addOnFailureListener { error(traducir(it)) }
    }

    private fun vincular(uid: String, noControl: String, ok: () -> Unit, error: (String) -> Unit) {
        db.collection("alumnos").document(noControl)
            .update(
                mapOf(
                    "padres" to FieldValue.arrayUnion(uid),
                    "actualizadoEn" to FieldValue.serverTimestamp()
                )
            )
            .addOnSuccessListener { ok() }
            .addOnFailureListener {
                Log.e("Padre", "vincular: ${it.message}")
                error(it.localizedMessage ?: "Error de red")
            }
    }

    /* Vincula a otro hijo a la misma cuenta (No. de control + código que da Control Escolar) */
    fun agregarHijo(noControl: String, codigo: String, ok: () -> Unit, error: (String) -> Unit) {
        val u = Repo.auth.currentUser ?: return error("Sin sesión")
        val id = noControl.trim()
        if (SesionPadre.hijos.any { it.alumno.id == id }) return error("Ese alumno ya está vinculado a tu cuenta.")
        db.collection("usuarios").document(u.uid).update(
            mapOf(
                "hijos" to FieldValue.arrayUnion(id),
                "codigoVinculo" to codigo.trim().uppercase(),
                "actualizadoEn" to FieldValue.serverTimestamp()
            )
        ).addOnSuccessListener {
            vincular(
                u.uid, id,
                ok = {
                    // Recarga la lista de hijos y deja seleccionado al nuevo
                    cargarPadre(
                        ok = { SesionPadre.elegir(SesionPadre.hijos.lastIndex); ok() },
                        error = error
                    )
                },
                error = error
            )
        }.addOnFailureListener {
            Log.e("Padre", "agregarHijo: ${it.message}")
            error("El No. de control o el código de vinculación no son correctos.")
        }
    }

    // ---------- sesión ----------

    private fun hijoDe(d: DocumentSnapshot): Hijo {
        val grupoId = d.getString("grupoId") ?: d.getString("grupo").orEmpty()
        val periodo = if (grupoId.contains("_")) grupoId.substringBefore("_")
        else RepoPrefecto.periodoPorFecha()
        return Hijo(
            Alumno(
                id = d.id,
                nombre = d.getString("nombre").orEmpty(),
                grupo = d.getString("grupo") ?: grupoId,
                noControl = d.getString("noControl") ?: d.id,
                correo = d.getString("correo").orEmpty(),
                vigencia = Repo.vigenciaDe(d),
                grupoId = grupoId,
                grupoRecursa = d.getString("grupoRecursa").orEmpty(),
                grupoRecursaId = d.getString("grupoRecursaId").orEmpty(),
                recursaMateria = d.getString("recursaMateria").orEmpty()
            ),
            periodo
        )
    }

    /* Si la cuenta tiene al alumno en "hijos" pero el alumno no la tiene en "padres" (por ejemplo,
       falló la vinculación por red), lo reintenta. Sin esto el prefecto no podría avisarle. */
    private fun repararVinculo(a: DocumentSnapshot, uid: String) {
        val padres = (a.get("padres") as? List<*>)?.filterIsInstance<String>().orEmpty()
        if (uid in padres) return
        a.reference.update(
            mapOf(
                "padres" to FieldValue.arrayUnion(uid),
                "actualizadoEn" to FieldValue.serverTimestamp()
            )
        ).addOnFailureListener { Log.e("Padre", "reparar vínculo: ${it.message}") }
    }

    fun cargarPadre(ok: (Padre) -> Unit, error: (String) -> Unit) {
        val u = Repo.auth.currentUser ?: return error("Sin sesión")
        db.collection("usuarios").document(u.uid).get()
            .addOnSuccessListener { d ->
                if (!d.exists()) return@addOnSuccessListener error("Tu cuenta no tiene perfil.")
                val padre = Padre(
                    id = u.uid,
                    nombre = d.getString("nombre").orEmpty(),
                    correo = u.email.orEmpty(),
                    telefono = d.getString("telefono").orEmpty(),
                    autoRegistro = d.getBoolean("autoRegistro") == true
                )
                val ids = (d.get("hijos") as? List<*>)?.filterIsInstance<String>().orEmpty()
                if (ids.isEmpty()) {
                    return@addOnSuccessListener error("Tu cuenta aún no tiene un alumno vinculado. Acude a Control Escolar.")
                }

                val cargados = arrayOfNulls<Hijo>(ids.size)
                var pendientes = ids.size
                ids.forEachIndexed { i, id ->
                    db.collection("alumnos").document(id).get()
                        .addOnSuccessListener { a ->
                            // Los alumnos dados de baja (egresados) ya no se muestran
                            if (a.exists() && a.getBoolean("activo") != false) {
                                cargados[i] = hijoDe(a)
                                repararVinculo(a, u.uid)
                            }
                        }
                        .addOnFailureListener { Log.e("Padre", "alumno $id: ${it.message}") }
                        .addOnCompleteListener {
                            pendientes--
                            if (pendientes > 0) return@addOnCompleteListener
                            val lista = cargados.filterNotNull()
                            if (lista.isEmpty()) {
                                error("No se pudo cargar la información de tu alumno.")
                            } else {
                                SesionPadre.padre = padre
                                SesionPadre.hijos = lista
                                SesionPadre.elegir(0)
                                ok(padre)
                            }
                        }
                }
            }
            .addOnFailureListener { error(it.localizedMessage ?: "Error de red") }
    }

    // ---------- datos para las pantallas ----------

    fun ubicacion(alumnoId: String, cb: (String?) -> Unit) {
        db.collection("alumnos").document(alumnoId).get()
            .addOnSuccessListener { cb(it.getString("ubicacion")) }
            .addOnFailureListener { cb(null) }
    }

    fun anuncios(cb: (List<Anuncio>) -> Unit) {
        val fmt = SimpleDateFormat("d MMM", Locale("es", "MX"))
        db.collection("anuncios").orderBy("fecha", Query.Direction.DESCENDING).limit(50).get()
            .addOnSuccessListener { s ->
                val lista = s.documents
                    .filter {
                        val para = it.get("dirigidoA") as? List<*>
                        para?.contains("padre") == true || para?.contains("padres") == true
                    }
                    .map {
                        Anuncio(
                            it.getString("area").orEmpty(),
                            it.getTimestamp("fecha")?.toDate()?.let(fmt::format).orEmpty(),
                            it.getString("titulo").orEmpty(),
                            it.getString("texto").orEmpty()
                        )
                    }
                // + fechas del calendario escolar que empiezan en una semana o menos
                RepoCalendario.mezclar(lista, cb)
            }
            .addOnFailureListener { Log.e("Padre", "anuncios: ${it.message}"); RepoCalendario.mezclar(emptyList(), cb) }
    }

    /** Avisos de esta cuenta: usuarios/{uid}/notificaciones (los crea el prefecto en cada escaneo) */
    fun notificaciones(cb: (List<Notificacion>) -> Unit) {
        val uid = Repo.auth.currentUser?.uid ?: return cb(emptyList())
        db.collection("usuarios").document(uid).collection("notificaciones")
            .orderBy("fecha", Query.Direction.DESCENDING).limit(100).get()
            .addOnSuccessListener { s ->
                cb(s.documents.map {
                    Notificacion(
                        it.id,
                        it.getString("titulo").orEmpty(),
                        it.getString("mensaje").orEmpty(),
                        (it.getTimestamp("fecha") ?: Timestamp.now()).toDate(),
                        it.getBoolean("leida") ?: false,
                        it.getString("tipo").orEmpty()
                    )
                })
            }
            .addOnFailureListener { Log.e("Padre", "notificaciones: ${it.message}"); cb(emptyList()) }
    }

    fun marcarLeidas(ids: List<String>, listo: (Boolean) -> Unit) {
        val uid = Repo.auth.currentUser?.uid ?: return listo(false)
        val batch = db.batch()
        ids.forEach {
            batch.update(
                db.collection("usuarios").document(uid).collection("notificaciones").document(it),
                "leida", true
            )
        }
        batch.commit()
            .addOnSuccessListener { listo(true) }
            .addOnFailureListener { Log.e("Padre", "marcarLeidas: ${it.message}"); listo(false) }
    }

    fun registros(
        hijo: Hijo, limite: Int,
        ok: (List<RegistroHijo>) -> Unit, error: (String) -> Unit
    ) {
        // Sin orderBy: ordenar en Firestore pediría un índice compuesto (alumnoId + fecha)
        db.collection("periodos").document(hijo.periodoId).collection("registros")
            .whereEqualTo("alumnoId", hijo.alumno.id)
            .get()
            .addOnSuccessListener { s ->
                ok(s.documents.map {
                    RegistroHijo(
                        it.getString("tipo").orEmpty(),
                        it.getBoolean("permitido") != false,
                        it.getString("motivo").orEmpty(),
                        it.getTimestamp("fecha")?.toDate() ?: Date()
                    )
                }.sortedByDescending { it.fecha }.take(limite))
            }
            .addOnFailureListener {
                Log.e("Padre", "registros: ${it.message}")
                error("No se pudieron cargar los registros.")
            }
    }
}