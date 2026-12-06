package com.cetisasiste.ui

import android.app.AlertDialog
import android.os.Bundle
import android.text.InputType
import android.view.ViewGroup
import android.util.Patterns
import android.view.LayoutInflater
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import android.widget.Toast
import androidx.fragment.app.Fragment
import com.cetisasiste.R
import com.cetisasiste.data.Notificacion
import com.cetisasiste.data.Repo
import com.cetisasiste.data.RepoPadre
import com.cetisasiste.data.RepoPrefecto
import com.cetisasiste.data.SesionPadre
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

private val fmtHoraPadre = SimpleDateFormat("h:mm a", Locale("es", "MX"))
private val fmtDiaPadre = SimpleDateFormat("EEEE d 'de' MMMM", Locale("es", "MX"))

private fun grupoCorto(g: String) = g.substringAfter("_")

private fun Fragment.dialogoVincularHijo(alCompletar: () -> Unit) {
    val ctx = requireContext()
    val caja = LinearLayout(ctx).apply {
        orientation = LinearLayout.VERTICAL
        val m = (20 * resources.displayMetrics.density).toInt()
        setPadding(m, m / 2, m, 0)
    }
    val nc = EditText(ctx).apply { hint = "No. de control del alumno"; inputType = InputType.TYPE_CLASS_NUMBER }
    val cod = EditText(ctx).apply {
        hint = "Código de vinculación"
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS
    }
    caja.addView(nc); caja.addView(cod)
    val d = AlertDialog.Builder(ctx)
        .setTitle("Vincular otro alumno")
        .setMessage("Pide a Control Escolar el código de vinculación del alumno.")
        .setView(caja)
        .setPositiveButton("Vincular", null)
        .setNegativeButton("Cancelar", null)
        .create()
    d.setOnShowListener {
        d.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener { b ->
            val n = nc.text.toString().trim()
            val c = cod.text.toString().trim()
            if (!Regex("^[A-Za-z0-9_-]{4,30}$").matches(n) || c.length < 4) {
                Toast.makeText(ctx, "Escribe el No. de control y el código.", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            b.isEnabled = false
            RepoPadre.agregarHijo(n, c,
                ok = {
                    d.dismiss()
                    if (isAdded) {
                        Toast.makeText(ctx, "Alumno vinculado.", Toast.LENGTH_LONG).show()
                        alCompletar()
                    }
                },
                error = { msg ->
                    b.isEnabled = true
                    Toast.makeText(ctx, msg, Toast.LENGTH_LONG).show()
                }
            )
        }
    }
    d.show()
}

// ---------- Crear cuenta (se abre desde el login) ----------

class RegistroPadreFragment : Fragment(R.layout.padre_registro) {
    override fun onViewCreated(v: View, s: Bundle?) {
        conectarBarra(v)
        val nombre = v.findViewById<EditText>(R.id.reg_nombre)
        val correo = v.findViewById<EditText>(R.id.reg_correo)
        val telefono = v.findViewById<EditText>(R.id.reg_telefono)
        val contrasena = v.findViewById<EditText>(R.id.reg_contrasena)
        val confirmar = v.findViewById<EditText>(R.id.reg_confirmar)
        val noControl = v.findViewById<EditText>(R.id.reg_no_control)
        val codigo = v.findViewById<EditText>(R.id.reg_codigo)
        val error = v.findViewById<TextView>(R.id.txt_reg_error)
        val btn = v.findViewById<Button>(R.id.btn_crear)

        fun fallo(m: String) {
            error.text = m
            error.visibility = View.VISIBLE
            btn.isEnabled = true
        }

        btn.setOnClickListener {
            val n = nombre.text.toString().trim()
            val c = correo.text.toString().trim().lowercase()
            val t = telefono.text.toString().trim()
            val p = contrasena.text.toString()
            val nc = noControl.text.toString().trim()
            val cod = codigo.text.toString().trim().uppercase()

            val problema = when {
                n.length < 3 -> "Escribe tu nombre completo."
                !Patterns.EMAIL_ADDRESS.matcher(c).matches() -> "Escribe un correo válido."
                p.length < 8 -> "La contraseña debe tener al menos 8 caracteres."
                p != confirmar.text.toString() -> "Las contraseñas no coinciden."
                !Regex("^[A-Za-z0-9_-]{4,30}$").matches(nc) -> "Escribe el No. de control del alumno."
                cod.length < 4 -> "Escribe el código de vinculación."
                else -> null
            }
            if (problema != null) {
                fallo(problema)
                return@setOnClickListener
            }

            btn.isEnabled = false
            error.visibility = View.GONE
            RepoPadre.crearCuenta(
                n, c, t, p, nc, cod,
                ok = {
                    if (!isAdded) return@crearCuenta
                    Toast.makeText(
                        requireContext(),
                        "Cuenta creada. Revisa tu correo para verificarlo y recibir avisos.",
                        Toast.LENGTH_LONG
                    ).show()
                    main.cargarPerfil() // ya tiene sesión: entra directo a su pantalla
                },
                error = { msg -> if (isAdded) fallo(msg) }
            )
        }
    }
}

// ---------- Inicio ----------

class PadreInicioFragment : Fragment(R.layout.padre_inicio) {
    override fun onViewCreated(v: View, s: Bundle?) {
        conectarBarra(v)
        // La campana del padre abre SUS avisos (conectarBarra abre los del alumno)
        v.findViewById<View>(R.id.btn_notificaciones).setOnClickListener {
            main.ir(PadreNotificacionesFragment())
        }

        val estado = v.findViewById<TextView>(R.id.txt_rol)
        val varios = SesionPadre.hijos.size > 1

        fun pintar() {
            val a = SesionPadre.actual?.alumno ?: return
            v.findViewById<TextView>(R.id.txt_nombre).text = if (varios) "${a.nombre}  ⇄" else a.nombre
            estado.text = "Alumno"
            v.findViewById<ImageView>(R.id.img_foto).setImageResource(R.drawable.img_avatar_64)
            pintarFoto(a.noControl, v.findViewById(R.id.img_foto))
            v.findViewById<TextView>(R.id.txt_grupo).text = "Grupo ${grupoCorto(a.grupo)} · Vigencia: ${a.vigencia}"
            // Dónde está el alumno ahora (lo escribe el prefecto al escanear)
            RepoPadre.ubicacion(a.id) { u ->
                if (!isAdded) return@ubicacion
                estado.text = when {
                    u.equals(RepoPrefecto.DENTRO, ignoreCase = true) -> "Dentro del plantel"
                    u.equals(RepoPrefecto.FUERA, ignoreCase = true) -> "Fuera del plantel"
                    else -> "Alumno"
                }
            }
        }
        if (SesionPadre.actual == null) return
        pintar()

        // Con varios hijos, tocar el nombre permite cambiar de alumno
        if (varios) {
            v.findViewById<View>(R.id.txt_nombre).setOnClickListener {
                val nombres = SesionPadre.hijos.map { it.alumno.nombre }.toTypedArray()
                AlertDialog.Builder(requireContext())
                    .setTitle("¿De qué alumno ver la información?")
                    .setSingleChoiceItems(nombres, SesionPadre.indice) { dlg, i ->
                        SesionPadre.elegir(i)
                        pintar()
                        dlg.dismiss()
                    }
                    .setNegativeButton("Cancelar", null)
                    .show()
            }
        }

        v.findViewById<View>(R.id.tarjeta_perfil).setOnClickListener { main.ir(PadrePerfilFragment()) }
        v.findViewById<View>(R.id.card_qr).setOnClickListener { main.ir(QrFragment()) }
        v.findViewById<View>(R.id.card_credencial).setOnClickListener { main.ir(CredencialFragment()) }
        v.findViewById<View>(R.id.card_entradas).setOnClickListener { main.ir(PadreEntradasFragment()) }
        v.findViewById<View>(R.id.card_horario).setOnClickListener { main.ir(HorarioFragment()) }

        // Campana: ic_bell_badge si hay avisos de cualquiera de sus hijos sin ver
        vigilarCampana(v) { avisar -> RepoPadre.notificaciones { avisar(it.hayNuevas(requireContext())) } }

        // Banner con el anuncio más reciente
        val banner = v.findViewById<View>(R.id.banner_importante)
        RepoPadre.anuncios { lista ->
            if (!isAdded) return@anuncios
            val ultimo = lista.sinCerrados(requireContext()).firstOrNull() ?: return@anuncios
            v.findViewById<TextView>(R.id.txt_banner).text = ultimo.titulo
            banner.visibility = View.VISIBLE
            banner.setOnClickListener { main.ir(PadreAnunciosFragment()) }
        }
    }
}

// ---------- Anuncios ----------

class PadreAnunciosFragment : Fragment(R.layout.padre_anuncios) {
    override fun onViewCreated(v: View, s: Bundle?) {
        conectarBarra(v)
        val adapter = AnuncioAdapter(requireContext())
        v.findViewById<ListView>(R.id.lista_anuncios).adapter = adapter
        val vacio = v.findViewById<TextView>(R.id.txt_vacio)
        var todos = emptyList<com.cetisasiste.data.Anuncio>()

        fun mostrar() {
            val visibles = todos.sinCerrados(requireContext())
            adapter.set(visibles)
            vacio.visibility = if (visibles.isEmpty()) View.VISIBLE else View.GONE
        }

        v.findViewById<ListView>(R.id.lista_anuncios).setOnItemClickListener { _, _, i, _ ->
            dialogoAnuncio(adapter.getItem(i)) { mostrar() }
        }
        RepoPadre.anuncios {
            if (!isAdded) return@anuncios
            todos = it
            mostrar()
        }
    }
}

// ---------- Entradas y salidas ----------

class PadreEntradasFragment : Fragment(R.layout.padre_entradas_salidas) {
    private var limite = 30

    override fun onViewCreated(v: View, s: Bundle?) {
        conectarBarra(v)
        val hijo = SesionPadre.actual ?: return
        val lista = v.findViewById<LinearLayout>(R.id.lista_dias)
        val vacio = v.findViewById<TextView>(R.id.txt_vacio)
        val verMas = v.findViewById<TextView>(R.id.txt_ver_mas)

        fun cargar() {
            RepoPadre.registros(
                hijo, limite,
                ok = { registros ->
                    if (!isAdded) return@registros
                    lista.removeAllViews()
                    vacio.visibility = if (registros.isEmpty()) View.VISIBLE else View.GONE
                    verMas.visibility = if (registros.size >= limite) View.VISIBLE else View.GONE

                    val inflater = LayoutInflater.from(requireContext())
                    var diaActual = ""
                    registros.forEach { r ->
                        val dia = fmtDiaPadre.format(r.fecha).replaceFirstChar { it.uppercase() }
                        if (dia != diaActual) {
                            diaActual = dia
                            val cab = inflater.inflate(R.layout.padre_item_dia, lista, false)
                            cab.findViewById<TextView>(R.id.txt_dia).text = dia
                            lista.addView(cab)
                        }
                        val esSalida = r.tipo == RepoPrefecto.SALIDA
                        val etiqueta = if (esSalida) "Salida" else "Entrada"
                        val item = inflater.inflate(R.layout.comun_item_lista, lista, false)
                        item.findViewById<TextView>(R.id.txt_titulo).text =
                            if (r.permitido) etiqueta else "$etiqueta no permitida"
                        item.findViewById<TextView>(R.id.txt_detalle).text =
                            fmtHoraPadre.format(r.fecha) +
                                    if (!r.permitido && r.motivo.isNotBlank()) " · ${r.motivo}" else ""
                        item.findViewById<ImageView>(R.id.img_icono)
                            .setImageResource(if (esSalida) R.drawable.ic_log_out else R.drawable.ic_log_in)
                        lista.addView(item)
                    }
                },
                error = { msg ->
                    if (isAdded) Toast.makeText(requireContext(), msg, Toast.LENGTH_LONG).show()
                }
            )
        }

        verMas.setOnClickListener { limite += 30; cargar() }
        cargar()
    }
}

// ---------- Notificaciones ----------

class PadreNotificacionesFragment : Fragment(R.layout.comun_notificaciones) {
    private val fmtHora = SimpleDateFormat("h:mm a", Locale("es", "MX"))
    private val fmtFecha = SimpleDateFormat("d MMM", Locale("es", "MX"))

    private fun esHoy(d: Date): Boolean {
        val a = Calendar.getInstance().apply { time = d }
        val b = Calendar.getInstance()
        return a.get(Calendar.YEAR) == b.get(Calendar.YEAR) &&
                a.get(Calendar.DAY_OF_YEAR) == b.get(Calendar.DAY_OF_YEAR)
    }

    override fun onViewCreated(v: View, s: Bundle?) {
        conectarBarra(v)
        val listaHoy = v.findViewById<LinearLayout>(R.id.lista_hoy)
        val listaAnt = v.findViewById<LinearLayout>(R.id.lista_anteriores)
        val vacio = v.findViewById<TextView>(R.id.txt_vacio_hoy)
        val tituloAnt = v.findViewById<TextView>(R.id.txt_anteriores)
        var actuales = emptyList<Notificacion>()
        var recargar: () -> Unit = {}

        fun pintar(n: Notificacion, padre: LinearLayout, conFecha: Boolean) {
            val item = LayoutInflater.from(requireContext())
                .inflate(R.layout.comun_item_notificacion, padre, false)
            item.findViewById<TextView>(R.id.txt_titulo).text = n.titulo
            item.findViewById<TextView>(R.id.txt_texto).text = n.texto
            item.findViewById<TextView>(R.id.txt_hora).text =
                if (conFecha) fmtFecha.format(n.fecha) else fmtHora.format(n.fecha)
            item.findViewById<View>(R.id.img_sin_leer).visibility =
                if (n.leida) View.GONE else View.VISIBLE
            item.findViewById<ImageView>(R.id.img_icono).setImageResource(
                when (n.tipo) {
                    RepoPrefecto.SALIDA -> R.drawable.ic_log_out
                    RepoPrefecto.ENTRADA -> R.drawable.ic_log_in
                    else -> R.drawable.ic_bell
                }
            )
            item.setOnClickListener {
                if (!n.leida) RepoPadre.marcarLeidas(listOf(n.id)) { }
                dialogoNotificacion(n, alVolver = { recargar() }) { recargar() }
            }
            padre.addView(item)
        }

        fun cargar() {
            RepoPadre.notificaciones { todas ->
                if (!isAdded) return@notificaciones
                val lista = todas.sinCerradas(requireContext())
                actuales = lista
                // Al entrar a ver los avisos, la campana vuelve a ic_bell
                Descartados.agregarVarias(requireContext(), "visto", lista.map { it.id })
                v.findViewById<TextView>(R.id.txt_seccion_nuevas).text = "Sin leer"
                listaHoy.removeAllViews(); listaAnt.removeAllViews()
                val (nuevas, leidas) = lista.partition { !it.leida }
                nuevas.forEach { pintar(it, listaHoy, !esHoy(it.fecha)) }
                leidas.forEach { pintar(it, listaAnt, !esHoy(it.fecha)) }
                vacio.visibility = if (nuevas.isEmpty()) View.VISIBLE else View.GONE
                tituloAnt.visibility = if (leidas.isEmpty()) View.GONE else View.VISIBLE
                // "Marcar todo como leído" solo tiene sentido si hay algo sin leer
                v.findViewById<View>(R.id.txt_marcar_leidas).visibility =
                    if (nuevas.isEmpty()) View.GONE else View.VISIBLE
            }
        }

        val marcarTodo = v.findViewById<View>(R.id.txt_marcar_leidas)
        marcarTodo.setOnClickListener {
            val ids = actuales.filter { !it.leida }.map { it.id }
            if (ids.isEmpty()) {
                Toast.makeText(requireContext(), "No hay avisos sin leer.", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            marcarTodo.isEnabled = false
            RepoPadre.marcarLeidas(ids) { bien ->
                if (!isAdded) return@marcarLeidas
                marcarTodo.isEnabled = true
                if (!bien) Toast.makeText(requireContext(), "No se pudieron marcar como leídos.", Toast.LENGTH_SHORT).show()
                cargar()
            }
        }
        recargar = ::cargar
        cargar()
    }
}

// ---------- Perfil ----------

class PadrePerfilFragment : Fragment(R.layout.padre_perfil) {
    override fun onViewCreated(v: View, s: Bundle?) {
        conectarBarra(v)
        val p = SesionPadre.padre ?: return
        val h = SesionPadre.actual?.alumno

        v.findViewById<TextView>(R.id.txt_nombre).text = p.nombre
        v.findViewById<TextView>(R.id.txt_rol_grupo).text =
            if (h != null) "Padre o tutor de ${h.nombre}\nVigencia del alumno: ${h.vigencia}" else "Padre o tutor"
        v.findViewById<TextView>(R.id.txt_no_control).text = h?.noControl.orEmpty()
        v.findViewById<TextView>(R.id.txt_grupo).text = h?.let { grupoCorto(it.grupo) }.orEmpty()

        // Las cuentas creadas en la app deben verificar su correo para recibir avisos por correo
        val txtCorreo = v.findViewById<TextView>(R.id.txt_correo)
        fun pintarCorreo() {
            val sinVerificar = p.autoRegistro && Repo.auth.currentUser?.isEmailVerified == false
            txtCorreo.text = if (sinVerificar) "${p.correo} (sin verificar)" else p.correo
        }
        pintarCorreo()
        Repo.auth.currentUser?.reload()?.addOnSuccessListener { if (isAdded) pintarCorreo() }
        txtCorreo.setOnClickListener {
            val u = Repo.auth.currentUser
            if (u != null && p.autoRegistro && !u.isEmailVerified) {
                u.sendEmailVerification().addOnSuccessListener {
                    if (isAdded) Toast.makeText(
                        requireContext(), "Te enviamos el correo de verificación.", Toast.LENGTH_SHORT
                    ).show()
                }
            }
        }

        // Fila "Vincular otro alumno" (se agrega por código junto a la opción de contraseña)
        val ancla = v.findViewById<View>(R.id.opcion_contrasena)
        (ancla.parent as? ViewGroup)?.let { cont ->
            val fila = LayoutInflater.from(requireContext()).inflate(R.layout.comun_item_lista, cont, false)
            fila.findViewById<TextView>(R.id.txt_titulo).text = "Vincular otro alumno"
            fila.findViewById<TextView>(R.id.txt_detalle).text = "Agrega a otro hijo con su No. de control y código"
            fila.findViewById<ImageView>(R.id.img_icono).setImageResource(R.drawable.ic_log_in)
            fila.setOnClickListener { dialogoVincularHijo { parentFragmentManager.popBackStack() } }
            cont.addView(fila, cont.indexOfChild(ancla) + 1)
        }

        v.findViewById<View>(R.id.opcion_credencial).setOnClickListener { main.ir(CredencialFragment()) }
        v.findViewById<View>(R.id.opcion_entradas).setOnClickListener { main.ir(PadreEntradasFragment()) }
        v.findViewById<View>(R.id.opcion_contrasena).setOnClickListener { main.ir(CambiarContrasenaFragment()) }
        v.findViewById<View>(R.id.opcion_cerrar_sesion).setOnClickListener { main.confirmarCerrarSesion() }
    }
}