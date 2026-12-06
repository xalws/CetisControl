package com.cetisasiste.ui

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.os.Bundle
import android.view.View
import android.widget.Button
import android.widget.ImageView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.core.graphics.drawable.RoundedBitmapDrawableFactory
import androidx.fragment.app.Fragment
import com.cetisasiste.R
import com.cetisasiste.data.FotoRepo

fun Fragment.pintarFoto(noControl: String, destino: View?) {
    if (destino == null || noControl.isBlank()) return
    FotoRepo.cargar(noControl) { bmp ->
        if (!isAdded || bmp == null) return@cargar
        val redonda = RoundedBitmapDrawableFactory.create(resources, bmp).apply { isCircular = true }
        when (destino) {
            is ImageView -> destino.setImageDrawable(redonda)
            is TextView -> { destino.text = ""; destino.background = redonda }
        }
    }
}

class FotoPerfilFragment : Fragment(R.layout.alumno_foto) {
    private var foto: Bitmap? = null

    private val tomar = registerForActivityResult(ActivityResultContracts.TakePicturePreview()) { bmp ->
        if (bmp != null && isAdded) {
            foto = FotoRepo.cuadrada(bmp)
            mostrar()
        }
    }
    private val pedirPermiso = registerForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) tomar.launch(null)
        else if (isAdded) Toast.makeText(requireContext(), "Necesitamos la cámara para tomar tu foto.", Toast.LENGTH_LONG).show()
    }

    private fun mostrar() {
        val v = view ?: return
        val img = v.findViewById<ImageView>(R.id.img_foto_preview)
        foto?.let {
            img.setImageDrawable(RoundedBitmapDrawableFactory.create(resources, it).apply { isCircular = true })
        }
        v.findViewById<Button>(R.id.btn_tomar).text = if (foto == null) "Tomar foto" else "Repetir foto"
        v.findViewById<Button>(R.id.btn_guardar_foto).isEnabled = foto != null
    }

    override fun onViewCreated(v: View, s: Bundle?) {
        val noControl = arguments?.getString(NO_CONTROL).orEmpty()
        val mensaje = v.findViewById<TextView>(R.id.txt_mensaje_foto)
        val guardar = v.findViewById<Button>(R.id.btn_guardar_foto)
        mostrar()

        v.findViewById<Button>(R.id.btn_tomar).setOnClickListener {
            val ok = ContextCompat.checkSelfPermission(requireContext(), Manifest.permission.CAMERA) ==
                    PackageManager.PERMISSION_GRANTED
            if (ok) tomar.launch(null) else pedirPermiso.launch(Manifest.permission.CAMERA)
        }

        guardar.setOnClickListener {
            val f = foto ?: return@setOnClickListener
            guardar.isEnabled = false
            mensaje.visibility = View.GONE
            FotoRepo.guardar(noControl, f,
                ok = { if (isAdded) main.cargarPerfil() },
                error = { msg ->
                    if (!isAdded) return@guardar
                    guardar.isEnabled = true
                    mensaje.text = msg
                    mensaje.visibility = View.VISIBLE
                }
            )
        }
    }

    companion object {
        const val NO_CONTROL = "noControl"
    }
}