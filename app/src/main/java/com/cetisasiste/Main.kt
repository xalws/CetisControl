package com.cetisasiste

import android.os.Bundle
import android.view.LayoutInflater
import android.widget.Button
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.drawerlayout.widget.DrawerLayout
import androidx.fragment.app.Fragment
import androidx.fragment.app.FragmentManager
import androidx.fragment.app.commit
import com.cetisasiste.data.Repo
import com.google.firebase.firestore.FirebaseFirestore
import com.cetisasiste.data.RepoPadre
import com.cetisasiste.data.RepoPrefecto
import com.cetisasiste.data.Sesion
import com.cetisasiste.data.SesionPadre
import com.cetisasiste.data.RepoProfesor
import com.cetisasiste.data.SesionPrefecto
import com.cetisasiste.data.SesionProfesor
import com.cetisasiste.ui.BoletinFragment
import com.cetisasiste.ui.CambiarContrasenaFragment
import com.cetisasiste.ui.FotoPerfilFragment
import com.cetisasiste.data.FotoRepo
import com.cetisasiste.ui.CredencialFragment
import com.cetisasiste.ui.HorarioFragment
import com.cetisasiste.ui.InicioFragment
import com.cetisasiste.ui.LoginFragment
import com.cetisasiste.ui.NotificacionesFragment
import com.cetisasiste.ui.PadreAnunciosFragment
import com.cetisasiste.ui.PrefectoCalendarioFragment
import com.cetisasiste.ui.PadreEntradasFragment
import com.cetisasiste.ui.PadreInicioFragment
import com.cetisasiste.ui.PadreNotificacionesFragment
import com.cetisasiste.ui.PadrePerfilFragment
import com.cetisasiste.ui.PrefectoAlertasFragment
import com.cetisasiste.ui.PrefectoEscanerFragment
import com.cetisasiste.ui.PrefectoHorariosFragment
import com.cetisasiste.ui.PrefectoInicioFragment
import com.cetisasiste.ui.ProfesorBoletinFragment
import com.cetisasiste.ui.ProfesorInicioFragment
import com.cetisasiste.ui.QrFragment

class Main : AppCompatActivity() {

    companion object {
        const val ROL_PROFESOR = "profesor"
    }

    // Menu lateral
    private lateinit var drawer: DrawerLayout

    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        super.onCreate(savedInstanceState)
        // contenedor
        setContentView(R.layout.activity_main)
        drawer = findViewById(R.id.drawer)
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                when {
                    drawer.isDrawerOpen(androidx.core.view.GravityCompat.START) -> drawer.closeDrawers()
                    supportFragmentManager.backStackEntryCount > 0 -> supportFragmentManager.popBackStack()
                    else -> finish()
                }
            }
        })

        if (savedInstanceState == null) {
            if (Repo.auth.currentUser == null) mostrarLogin() else cargarPerfil()
        }
    }

    //  Suma a la pila
    fun ir(f: Fragment) {
        supportFragmentManager.commit { replace(R.id.contenedor, f); addToBackStack(null) }
    }

    // Limpia la pila
    fun irRaiz(f: Fragment) {
        supportFragmentManager.popBackStack(null, FragmentManager.POP_BACK_STACK_INCLUSIVE)
        supportFragmentManager.commit { replace(R.id.contenedor, f) }
        drawer.closeDrawers()
    }

    private fun irSobreInicio(inicio: Fragment, f: Fragment) {
        irRaiz(inicio)
        ir(f)
    }

    fun abrirMenu() = drawer.openDrawer(androidx.core.view.GravityCompat.START)

    fun mostrarLogin() {
        drawer.setDrawerLockMode(DrawerLayout.LOCK_MODE_LOCKED_CLOSED)
        irRaiz(LoginFragment())
    }

    fun cargarPerfil() {
        Repo.cargarRol(ok = ::irAHomeSegunRol, error = ::fallarSesion)
    }

    private fun irAHomeSegunRol(rol: String) {
        when (rol) {
            Repo.Roles.ALUMNO -> exigirCambioDeContrasena {
                Repo.cargarAlumno(
                    ok = { alumno ->
                        // Primer ingreso: sin foto no se pasa de aquí
                        exigirFoto(alumno.id) {
                            Sesion.alumno = alumno
                            findViewById<TextView>(R.id.txt_nombre).text = alumno.nombre
                            findViewById<TextView>(R.id.txt_rol).text = alumno.rol
                            armarOpciones(rol)
                            drawer.setDrawerLockMode(DrawerLayout.LOCK_MODE_UNLOCKED)
                            irRaiz(InicioFragment())
                        }
                    },
                    error = ::fallarSesion
                )
            }
            Repo.Roles.PADRE -> RepoPadre.cargarPadre(
                ok = { padre ->
                    findViewById<TextView>(R.id.txt_nombre).text = padre.nombre
                    findViewById<TextView>(R.id.txt_rol).text = "Padre o tutor"
                    armarOpciones(rol)
                    drawer.setDrawerLockMode(DrawerLayout.LOCK_MODE_UNLOCKED)
                    irRaiz(PadreInicioFragment())
                },
                error = ::fallarSesion
            )
            Repo.Roles.PREFECTO -> RepoPrefecto.cargarPersonal(
                ok = { personal ->
                    findViewById<TextView>(R.id.txt_nombre).text = personal.nombre
                    findViewById<TextView>(R.id.txt_rol).text = "Prefecto"
                    armarOpciones(rol)
                    drawer.setDrawerLockMode(DrawerLayout.LOCK_MODE_UNLOCKED)
                    irRaiz(PrefectoInicioFragment())
                },
                error = ::fallarSesion
            )
            ROL_PROFESOR, Repo.Roles.MAESTRO -> RepoProfesor.cargarProfesor(
                ok = { profesor ->
                    findViewById<TextView>(R.id.txt_nombre).text = profesor.nombre
                    findViewById<TextView>(R.id.txt_rol).text = "Profesor"
                    armarOpciones(ROL_PROFESOR)
                    drawer.setDrawerLockMode(DrawerLayout.LOCK_MODE_UNLOCKED)
                    irRaiz(ProfesorInicioFragment())
                },
                error = ::fallarSesion
            )
            else -> fallarSesion("Tu rol no tiene pantalla en la app.")
        }
    }

    private fun exigirCambioDeContrasena(seguir: () -> Unit) {
        val uid = Repo.auth.currentUser?.uid ?: return seguir()
        FirebaseFirestore.getInstance().collection("usuarios").document(uid).get()
            .addOnSuccessListener { d ->
                if (d.getBoolean("debeCambiarContrasena") == true) {
                    drawer.setDrawerLockMode(DrawerLayout.LOCK_MODE_LOCKED_CLOSED)
                    irRaiz(CambiarContrasenaFragment().apply {
                        arguments = Bundle().apply { putBoolean(CambiarContrasenaFragment.OBLIGATORIO, true) }
                    })
                } else seguir()
            }
            .addOnFailureListener { seguir() }
    }

    private fun exigirFoto(noControl: String, seguir: () -> Unit) {
        FotoRepo.existe(noControl) { existe ->
            when (existe) {
                false -> {
                    drawer.setDrawerLockMode(DrawerLayout.LOCK_MODE_LOCKED_CLOSED)
                    irRaiz(FotoPerfilFragment().apply {
                        arguments = Bundle().apply { putString(FotoPerfilFragment.NO_CONTROL, noControl) }
                    })
                }
                null -> {
                    Toast.makeText(this, "No se pudo revisar tu foto ", Toast.LENGTH_LONG).show()
                    seguir()
                }
                else -> seguir()
            }
        }
    }

    private fun limpiarSesion() {
        FotoRepo.limpiarMemoria()
        Sesion.alumno = null
        SesionPrefecto.personal = null
        SesionPrefecto.resultado = null
        SesionProfesor.limpiar()
        SesionPadre.limpiar()
    }

    private fun fallarSesion(mensaje: String) {
        Toast.makeText(this, mensaje, Toast.LENGTH_LONG).show()
        Repo.auth.signOut()
        limpiarSesion()
        mostrarLogin()
    }

    // Padres con más de un alumno vinculado
    private fun elegirHijo() {
        drawer.closeDrawers()
        val nombres = SesionPadre.hijos.map { it.alumno.nombre }.toTypedArray()
        AlertDialog.Builder(this)
            .setTitle("¿De qué alumno quieres ver la información?")
            .setItems(nombres) { _, i ->
                SesionPadre.elegir(i)
                irRaiz(PadreInicioFragment())
            }
            .show()
    }

    //  Menu hamburgesa
    private fun armarOpciones(rol: String) {
        val lista = findViewById<LinearLayout>(R.id.lista_opciones)
        lista.removeAllViews()
        val opciones: List<Triple<String, Int, () -> Unit>> =
            when (rol) {
                Repo.Roles.ALUMNO -> listOf(
                    Triple("Inicio", R.drawable.ic_home) { irRaiz(InicioFragment()) },
                    Triple("Horario", R.drawable.ic_clock) { irRaiz(HorarioFragment()) },
                    Triple("Boletín", R.drawable.ic_announcements) { irRaiz(BoletinFragment()) },
                    Triple("Código QR", R.drawable.ic_qr) { irRaiz(QrFragment()) },
                    Triple("Credencial digital", R.drawable.ic_id_card) { irRaiz(CredencialFragment()) },
                    Triple("Notificaciones", R.drawable.ic_bell) { irRaiz(NotificacionesFragment()) }
                )

                Repo.Roles.PADRE -> {
                    val l = mutableListOf<Triple<String, Int, () -> Unit>>(
                        Triple("Inicio", R.drawable.ic_home) { irRaiz(PadreInicioFragment()) },
                        Triple("Horario", R.drawable.ic_clock) { irRaiz(HorarioFragment()) },
                        Triple("Entradas y salidas", R.drawable.ic_inbox) {
                            irSobreInicio(PadreInicioFragment(), PadreEntradasFragment())
                        },
                        Triple("Anuncios", R.drawable.ic_announcements) { irRaiz(PadreAnunciosFragment()) },
                        Triple("Notificaciones", R.drawable.ic_bell) { irRaiz(PadreNotificacionesFragment()) },
                        Triple("Mi perfil", R.drawable.ic_id_card) { irRaiz(PadrePerfilFragment()) }
                    )
                    if (SesionPadre.hijos.size > 1) {
                        l.add(Triple("Cambiar de alumno", R.drawable.ic_log_in) { elegirHijo() })
                    }
                    l
                }

                Repo.Roles.PREFECTO -> listOf(
                    Triple("Inicio", R.drawable.ic_home) { irRaiz(PrefectoInicioFragment()) },
                    Triple("Escanear QR", R.drawable.ic_scan) { irRaiz(PrefectoEscanerFragment()) },
                    Triple("Horarios", R.drawable.ic_clock) { irRaiz(PrefectoHorariosFragment()) },
                    Triple("Alertas", R.drawable.ic_bell) { irRaiz(PrefectoAlertasFragment()) },
                    Triple("Calendario", R.drawable.ic_calendar_event) { irRaiz(PrefectoCalendarioFragment()) }
                )

                ROL_PROFESOR, Repo.Roles.MAESTRO -> listOf(
                    Triple("Inicio", R.drawable.ic_home) { irRaiz(ProfesorInicioFragment()) },
                    Triple("Boletín", R.drawable.ic_announcements) { irRaiz(ProfesorBoletinFragment()) },
                    Triple("Calendario", R.drawable.ic_calendar_event) { irRaiz(PrefectoCalendarioFragment()) }
                )

                else -> emptyList()
            }
        opciones.forEach { (texto, icono, accion) ->
            val item = LayoutInflater.from(this).inflate(R.layout.comun_item_menu, lista, false)
            item.findViewById<TextView>(R.id.txt_texto).text = texto
            item.findViewById<ImageView>(R.id.img_icono).setImageResource(icono)
            item.setOnClickListener { accion() }
            lista.addView(item)
        }
        findViewById<LinearLayout>(R.id.opcion_cerrar_sesion).setOnClickListener {
            drawer.closeDrawers(); confirmarCerrarSesion()
        }
    }


    fun confirmarCerrarSesion() {
        val v = layoutInflater.inflate(R.layout.alumno_dialogo_cerrar_sesion, null)
        val dialogo = AlertDialog.Builder(this).setView(v).create()
        dialogo.window?.setBackgroundDrawableResource(android.R.color.transparent)
        v.findViewById<Button>(R.id.btn_cancelar).setOnClickListener { dialogo.dismiss() }
        v.findViewById<Button>(R.id.btn_confirmar).setOnClickListener {
            dialogo.dismiss()
            Repo.auth.signOut()
            limpiarSesion()
            mostrarLogin()
        }
        dialogo.show()
    }
}