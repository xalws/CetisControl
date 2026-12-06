package com.cetisasiste.ui

import android.app.AlertDialog
import android.content.res.ColorStateList
import android.os.Bundle
import android.text.InputType
import android.widget.Toast
import android.view.LayoutInflater
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import com.cetisasiste.R
import com.cetisasiste.data.Anuncio
import com.cetisasiste.data.AlumnoGrupo
import com.cetisasiste.data.RepoProfesor
import com.cetisasiste.data.SesionProfesor
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

private val fmtHoraProf = SimpleDateFormat("h:mm a", Locale("es", "MX"))
private val fmtDiaProf = SimpleDateFormat("d MMM", Locale("es", "MX"))

private fun Fragment.filaLista(
    padre: LinearLayout, titulo: String, detalle: String, icono: Int,
    flecha: Boolean, alTocar: (() -> Unit)? = null
) {
    val item = LayoutInflater.from(requireContext()).inflate(R.layout.comun_item_lista, padre, false)
    item.findViewById<TextView>(R.id.txt_titulo).text = titulo
    item.findViewById<TextView>(R.id.txt_detalle).text = detalle
    item.findViewById<ImageView>(R.id.img_icono).setImageResource(icono)
    item.findViewById<View>(R.id.img_flecha).visibility = if (flecha) View.VISIBLE else View.GONE
    if (alTocar != null) item.setOnClickListener { alTocar() }
    padre.addView(item)
}

private fun Fragment.pintarEstado(punto: View, texto: TextView, a: AlumnoGrupo) {
    val color = ContextCompat.getColor(
        requireContext(), if (a.activo) R.color.cetis_status_success else R.color.cetis_status_danger
    )
    texto.text = a.estado
    texto.setTextColor(color)
    punto.backgroundTintList = ColorStateList.valueOf(color)
}

private fun iniciales(nombre: String) =
    nombre.split(" ").filter { it.isNotBlank() }.take(2).joinToString("") { it.first().uppercase() }

// ---------- Inicio: mis grupos ----------

class ProfesorInicioFragment : Fragment(R.layout.profesor_inicio) {
    override fun onViewCreated(v: View, s: Bundle?) {
        conectarBarra(v)
        // La campana del profesor lleva a su boletín
        v.findViewById<View>(R.id.btn_notificaciones).setOnClickListener { main.ir(ProfesorBoletinFragment()) }
        vigilarCampana(v) { avisar ->
            RepoProfesor.anuncios { l ->
                avisar(l.sinCerrados(requireContext()).any { !Descartados.esta(requireContext(), "visto", it.clave()) })
            }
        }

        val p = SesionProfesor.profesor
        v.findViewById<TextView>(R.id.txt_nombre).text = p?.nombre.orEmpty()
        val n = p?.grupos?.size ?: 0
        v.findViewById<TextView>(R.id.txt_grupos).text =
            if (n == 1) "1 grupo este semestre" else "$n grupos este semestre"

        val lista = v.findViewById<LinearLayout>(R.id.lista_grupos)
        val vacio = v.findViewById<TextView>(R.id.txt_vacio)
        vacio.visibility = if (n == 0) View.VISIBLE else View.GONE

        RepoProfesor.misGrupos { grupos ->
            if (!isAdded) return@misGrupos
            lista.removeAllViews()
            grupos.forEach { g ->
                filaLista(
                    lista, "Grupo ${RepoProfesor.grupoCorto(g.grupoId)}",
                    "${g.turno} · ${g.claseActual ?: "Sin clase en este momento"}",
                    R.drawable.ic_clock, true
                ) {
                    SesionProfesor.grupoId = g.grupoId
                    main.ir(ProfesorGrupoFragment())
                }
            }
        }
    }
}

// ---------- Grupo: alumnos, horario y dar salida ----------

class ProfesorGrupoFragment : Fragment(R.layout.profesor_grupo) {
    override fun onViewCreated(v: View, s: Bundle?) {
        conectarBarra(v)
        val grupoId = SesionProfesor.grupoId
        v.findViewById<TextView>(R.id.txt_titulo).text = "Grupo ${RepoProfesor.grupoCorto(grupoId)}"

        v.findViewById<View>(R.id.opcion_dar_salida).setOnClickListener { main.ir(ProfesorDarSalidaFragment()) }
        v.findViewById<View>(R.id.opcion_horario).setOnClickListener { main.ir(ProfesorHorarioFragment()) }

        val aviso = v.findViewById<View>(R.id.aviso_salida)
        RepoProfesor.salidaDeHoy(grupoId) { salida ->
            if (!isAdded) return@salidaDeHoy
            aviso.visibility = if (salida == null) View.GONE else View.VISIBLE
            if (salida != null) {
                v.findViewById<TextView>(R.id.txt_aviso_salida).text =
                    "Salida dada a las ${fmtHoraProf.format(salida.hora)} · ${salida.profesor}"
            }
        }

        val lista = v.findViewById<LinearLayout>(R.id.lista_alumnos)
        val vacio = v.findViewById<TextView>(R.id.txt_vacio)
        val seccion = v.findViewById<TextView>(R.id.txt_seccion_alumnos)
        seccion.text = "Alumnos"

        RepoProfesor.alumnosDe(grupoId, { alumnos ->
            if (!isAdded) return@alumnosDe
            lista.removeAllViews()
            seccion.text = "Alumnos (${alumnos.size})"
            vacio.visibility = if (alumnos.isEmpty()) View.VISIBLE else View.GONE
            alumnos.forEach { a ->
                val item = LayoutInflater.from(requireContext())
                    .inflate(R.layout.profesor_item_alumno, lista, false)
                item.findViewById<TextView>(R.id.txt_iniciales).text = iniciales(a.nombre)
                item.findViewById<TextView>(R.id.txt_nombre).text = a.nombre
                item.findViewById<TextView>(R.id.txt_detalle).text =
                    if (a.recursa) "${a.noControl} · Recursa" else a.noControl
                pintarEstado(item.findViewById(R.id.punto_estado), item.findViewById(R.id.txt_estado), a)
                item.setOnClickListener {
                    SesionProfesor.alumno = a
                    main.ir(ProfesorAlumnoFragment())
                }
                lista.addView(item)
            }
        }, { msg ->
            if (!isAdded) return@alumnosDe
            vacio.text = msg
            vacio.visibility = View.VISIBLE
        })
    }
}

// ---------- Ficha del alumno + historial de estatus ----------

class ProfesorAlumnoFragment : Fragment(R.layout.profesor_alumno) {
    override fun onViewCreated(v: View, s: Bundle?) {
        conectarBarra(v)
        val a = SesionProfesor.alumno ?: return
        pintarFoto(a.noControl, v.findViewById(R.id.img_foto))
        v.findViewById<TextView>(R.id.txt_nombre).text = a.nombre
        v.findViewById<TextView>(R.id.txt_rol_grupo).text = "Alumno · Grupo ${a.grupo}"
        v.findViewById<TextView>(R.id.txt_no_control).text = a.noControl
        v.findViewById<TextView>(R.id.txt_turno).text = a.turno
        v.findViewById<TextView>(R.id.txt_correo).text = a.correo
        pintarEstado(v.findViewById(R.id.punto_estado), v.findViewById(R.id.txt_estado), a)

        v.findViewById<View>(R.id.opcion_cambiar_estatus).setOnClickListener {
            main.ir(ProfesorCambiarEstatusFragment())
        }

        // Salida individual
        val opcionSalida = v.findViewById<View>(R.id.opcion_dar_salida_alumno)
        val txtSalida = v.findViewById<TextView>(R.id.txt_opcion_salida_alumno)
        RepoProfesor.salidaAlumnoHoy(a) { s ->
            if (!isAdded || s == null) return@salidaAlumnoHoy
            txtSalida.text = "Salida autorizada hoy a las ${fmtHoraProf.format(s.hora)}"
            opcionSalida.isEnabled = false
            opcionSalida.alpha = 0.6f
        }
        opcionSalida.setOnClickListener {
            val ctx = requireContext()
            val motivo = EditText(ctx).apply {
                hint = "Motivo de la salida (obligatorio)"
                inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES or InputType.TYPE_TEXT_FLAG_MULTI_LINE
                maxLines = 4
            }
            val caja = LinearLayout(ctx).apply {
                val m = (20 * resources.displayMetrics.density).toInt()
                setPadding(m, m / 2, m, 0)
                addView(motivo)
            }
            val dlg = AlertDialog.Builder(ctx)
                .setTitle("Dar salida a ${a.nombre}")
                .setMessage("El prefecto lo dejará salir una vez hoy y se avisará a su familia.")
                .setView(caja)
                .setPositiveButton("Dar salida", null)
                .setNegativeButton("Cancelar", null)
                .create()
            dlg.setOnShowListener {
                dlg.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener { b ->
                    val texto = motivo.text.toString().trim()
                    if (texto.length < 5) {
                        motivo.error = "Escribe el motivo (mínimo 5 letras)"
                        return@setOnClickListener
                    }
                    b.isEnabled = false
                    RepoProfesor.darSalidaAlumno(a, texto.take(200), ok = {
                        dlg.dismiss()
                        if (!isAdded) return@darSalidaAlumno
                        txtSalida.text = "Salida autorizada hoy a las ${fmtHoraProf.format(Date())}"
                        opcionSalida.isEnabled = false
                        opcionSalida.alpha = 0.6f
                        Toast.makeText(ctx, "Salida autorizada.", Toast.LENGTH_SHORT).show()
                    }, error = { msg ->
                        b.isEnabled = true
                        if (isAdded) Toast.makeText(ctx, msg, Toast.LENGTH_LONG).show()
                    })
                }
            }
            dlg.show()
        }

        val lista = v.findViewById<LinearLayout>(R.id.lista_estatus)
        val vacio = v.findViewById<TextView>(R.id.txt_vacio)
        RepoProfesor.estatusDe(a.id) { estatus ->
            if (!isAdded) return@estatusDe
            lista.removeAllViews()
            vacio.visibility = if (estatus.isEmpty()) View.VISIBLE else View.GONE
            estatus.forEach { e ->
                val extra = listOf(fmtDiaProf.format(e.fecha), e.por, e.detalle).filter { it.isNotBlank() }
                filaLista(
                    lista, RepoProfesor.etiquetaTipo(e.tipo), extra.joinToString(" · "),
                    R.drawable.ic_flag, false
                )
            }
        }
    }
}

// ---------- Cambiar estatus (falta, reporte, llamada de atención, castigo) ----------

class ProfesorCambiarEstatusFragment : Fragment(R.layout.profesor_cambiar_estatus) {
    private var tipo: String? = null

    override fun onViewCreated(v: View, s: Bundle?) {
        conectarBarra(v)
        val a = SesionProfesor.alumno ?: return
        v.findViewById<TextView>(R.id.txt_nombre).text = a.nombre
        v.findViewById<TextView>(R.id.txt_detalle).text = "${a.noControl} · Grupo ${a.grupo}"

        val chips = mapOf(
            "falta" to v.findViewById<TextView>(R.id.chip_falta),
            "reporte" to v.findViewById<TextView>(R.id.chip_reporte),
            "llamada_atencion" to v.findViewById<TextView>(R.id.chip_llamada_atencion),
            "castigo" to v.findViewById<TextView>(R.id.chip_castigo)
        )
        val descripcion = v.findViewById<EditText>(R.id.edit_descripcion)
        val mensaje = v.findViewById<TextView>(R.id.txt_mensaje)
        val guardar = v.findViewById<Button>(R.id.btn_guardar)
        val avisoPadre = v.findViewById<TextView>(R.id.txt_aviso_padre)

        if (a.padres.isNotEmpty()) {
            avisoPadre.text = "Se avisará a los padres de familia en la app y por correo."
            avisoPadre.visibility = View.VISIBLE
        }

        fun pintar() {
            chips.forEach { (t, c) ->
                val activo = t == tipo
                c.setBackgroundResource(if (activo) R.drawable.shape_chip_activo else R.drawable.shape_chip)
                c.setTextColor(
                    ContextCompat.getColor(
                        requireContext(),
                        if (activo) R.color.cetis_text_on_brand else R.color.cetis_brand_900
                    )
                )
            }
        }
        chips.forEach { (t, c) -> c.setOnClickListener { tipo = t; mensaje.visibility = View.GONE; pintar() } }
        pintar()

        guardar.setOnClickListener {
            val t = tipo
            val texto = descripcion.text.toString().trim()
            when {
                t == null -> { mensaje.text = "Elige el tipo de estatus."; mensaje.visibility = View.VISIBLE }
                texto.isEmpty() -> { mensaje.text = "Escribe una descripción."; mensaje.visibility = View.VISIBLE }
                else -> {
                    mensaje.visibility = View.GONE
                    guardar.isEnabled = false
                    RepoProfesor.crearEstatus(a, t, texto, ok = { avisados ->
                        if (!isAdded) return@crearEstatus
                        android.widget.Toast.makeText(
                            requireContext(),
                            if (a.padres.isEmpty()) "Estatus guardado (el alumno no tiene padres vinculados)"
                            else if (avisados < a.padres.size) "Estatus guardado (avisó a $avisados de ${a.padres.size} padres)"
                            else "Estatus guardado y padres avisados",
                            android.widget.Toast.LENGTH_LONG
                        ).show()
                        parentFragmentManager.popBackStack()
                    }, error = { msg ->
                        if (!isAdded) return@crearEstatus
                        guardar.isEnabled = true
                        mensaje.text = msg
                        mensaje.visibility = View.VISIBLE
                    })
                }
            }
        }
    }
}

// ---------- Dar salida al grupo ----------

class ProfesorDarSalidaFragment : Fragment(R.layout.profesor_dar_salida) {
    override fun onViewCreated(v: View, s: Bundle?) {
        conectarBarra(v)
        val grupoId = SesionProfesor.grupoId
        v.findViewById<TextView>(R.id.txt_grupo).text = RepoProfesor.grupoCorto(grupoId)
        v.findViewById<TextView>(R.id.txt_fecha).text =
            SimpleDateFormat("EEEE d 'de' MMMM", Locale("es", "MX")).format(Date()).replaceFirstChar { it.uppercase() }

        val materia = v.findViewById<TextView>(R.id.txt_materia)
        val horario = v.findViewById<TextView>(R.id.txt_horario)
        val aviso = v.findViewById<View>(R.id.aviso_salida)
        val txtAviso = v.findViewById<TextView>(R.id.txt_aviso_salida)
        val mensaje = v.findViewById<TextView>(R.id.txt_mensaje)
        val boton = v.findViewById<Button>(R.id.btn_dar_salida)
        var ultima: com.cetisasiste.data.UltimaClase? = null
        boton.isEnabled = false

        fun yaDada(hora: Date, quien: String) {
            aviso.visibility = View.VISIBLE
            txtAviso.text = "Salida dada a las ${fmtHoraProf.format(hora)} · $quien"
            boton.isEnabled = false
        }

        RepoProfesor.ultimaClaseHoy(grupoId) { u ->
            if (!isAdded) return@ultimaClaseHoy
            ultima = u
            materia.text = u?.materia ?: "Sin clases hoy"
            horario.text = u?.horario ?: "—"
            RepoProfesor.salidaDeHoy(grupoId) { salida ->
                if (!isAdded) return@salidaDeHoy
                val yo = SesionProfesor.profesor?.id.orEmpty()
                val ahora = SimpleDateFormat("HH:mm", Locale.US).format(Date())
                if (salida != null) yaDada(salida.hora, salida.profesor)
                else if (u == null) {
                    mensaje.text = "Este grupo no tiene clases hoy."
                    mensaje.visibility = View.VISIBLE
                } else if (u.profesorId != yo) {
                    // Solo el profesor de la última clase del día libera al grupo
                    mensaje.text = "Solo el profesor de la última clase del día (${u.profesorNombre.ifBlank { "otro profesor" }}) puede dar la salida al grupo."
                    mensaje.visibility = View.VISIBLE
                } else if (u.inicio.isNotBlank() && ahora < u.inicio) {
                    mensaje.text = "Podrás dar la salida cuando empiece tu clase (${u.inicio})."
                    mensaje.visibility = View.VISIBLE
                } else boton.isEnabled = true
            }
        }

        boton.setOnClickListener {
            AlertDialog.Builder(requireContext())
                .setTitle("Dar salida al grupo ${RepoProfesor.grupoCorto(grupoId)}")
                .setMessage("Los alumnos podrán salir hoy sin pase individual. ¿Confirmas?")
                .setPositiveButton("Dar salida") { _, _ ->
                    boton.isEnabled = false
                    RepoProfesor.darSalida(grupoId, ultima, ok = {
                        if (!isAdded) return@darSalida
                        mensaje.visibility = View.GONE
                        yaDada(Date(), SesionProfesor.profesor?.nombre.orEmpty())
                    }, error = { msg ->
                        if (!isAdded) return@darSalida
                        boton.isEnabled = true
                        mensaje.text = msg
                        mensaje.visibility = View.VISIBLE
                    })
                }
                .setNegativeButton("Cancelar", null)
                .show()
        }
    }
}

// ---------- Horario del grupo (reutiliza la pantalla de horario del alumno) ----------

class ProfesorHorarioFragment : Fragment(R.layout.alumno_horario) {
    private val dias = listOf("Lunes", "Martes", "Miércoles", "Jueves", "Viernes")

    override fun onViewCreated(v: View, s: Bundle?) {
        conectarBarra(v)
        val grupoId = SesionProfesor.grupoId
        val chips = listOf(R.id.chip_lunes, R.id.chip_martes, R.id.chip_miercoles, R.id.chip_jueves, R.id.chip_viernes)
            .map { v.findViewById<TextView>(it) }
        val encabezado = v.findViewById<TextView>(R.id.txt_encabezado)
        val adapter = ClaseAdapter(requireContext())
        v.findViewById<ListView>(R.id.lista_clases).adapter = adapter

        fun seleccionar(i: Int) {
            chips.forEachIndexed { j, c ->
                val activo = j == i
                c.setBackgroundResource(if (activo) R.drawable.shape_chip_activo else R.drawable.shape_chip)
                c.setTextColor(
                    ContextCompat.getColor(
                        requireContext(), if (activo) R.color.cetis_text_on_brand else R.color.cetis_brand_900
                    )
                )
            }
            encabezado.text = "Grupo ${RepoProfesor.grupoCorto(grupoId)} · ${dias[i]}"
            RepoProfesor.horario(grupoId, i + 1) { if (isAdded) adapter.set(it) }
        }
        chips.forEachIndexed { i, c -> c.setOnClickListener { seleccionar(i) } }

        val hoy = Calendar.getInstance().get(Calendar.DAY_OF_WEEK)
        seleccionar(if (hoy in Calendar.MONDAY..Calendar.FRIDAY) hoy - Calendar.MONDAY else 0)
    }
}

// ---------- Boletín: anuncios de la escuela ----------

class ProfesorBoletinFragment : Fragment(R.layout.profesor_boletin) {
    override fun onViewCreated(v: View, s: Bundle?) {
        conectarBarra(v)
        val adapter = AnuncioAdapter(requireContext())
        val lista = v.findViewById<ListView>(R.id.lista_anuncios)
        val vacio = v.findViewById<TextView>(R.id.txt_vacio)
        lista.adapter = adapter
        var todos = emptyList<Anuncio>()

        fun mostrar() {
            val visibles = todos.sinCerrados(requireContext())
            adapter.set(visibles)
            vacio.visibility = if (visibles.isEmpty()) View.VISIBLE else View.GONE
        }
        lista.setOnItemClickListener { _, _, i, _ -> dialogoAnuncio(adapter.getItem(i)) { mostrar() } }
        RepoProfesor.anuncios {
            if (!isAdded) return@anuncios
            todos = it
            // Al entrar al boletín, la campana vuelve a ic_bell
            Descartados.agregarVarias(requireContext(), "visto", it.map { a -> a.clave() })
            mostrar()
        }
    }
}