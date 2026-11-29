package com.cetisasiste.ui

import android.app.AlertDialog
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import com.cetisasiste.R
import com.cetisasiste.data.EventoCal
import com.cetisasiste.data.RepoCalendario
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/* Calendario escolar (solo lectura) para el prefecto: cuadrícula del mes + próximos eventos. */
class PrefectoCalendarioFragment : Fragment(R.layout.prefecto_calendario) {
    private var eventos = emptyList<EventoCal>()
    private val mes = Calendar.getInstance().apply { set(Calendar.DAY_OF_MONTH, 1) }
    private val iso = SimpleDateFormat("yyyy-MM-dd", Locale.US)

    private fun eventosDe(dia: String) = eventos.filter { it.inicio <= dia && it.fin >= dia }

    private fun detalle(e: EventoCal) {
        AlertDialog.Builder(requireContext())
            .setTitle(e.titulo)
            .setMessage(
                "${RepoCalendario.etiquetaTipo(e.tipo)}\n${RepoCalendario.rango(e)}" +
                        if (e.descripcion.isNotBlank()) "\n\n${e.descripcion}" else ""
            )
            .setPositiveButton("Cerrar", null)
            .show()
    }

    /* Un solo evento: lo abre; varios el mismo día: primero deja elegir */
    private fun abrirDia(dia: String) {
        val lista = eventosDe(dia)
        when (lista.size) {
            0 -> {}
            1 -> detalle(lista[0])
            else -> AlertDialog.Builder(requireContext())
                .setTitle("Eventos del día")
                .setItems(lista.map { it.titulo }.toTypedArray()) { _, i -> detalle(lista[i]) }
                .setNegativeButton("Cerrar", null)
                .show()
        }
    }

    override fun onViewCreated(v: View, s: Bundle?) {
        conectarBarra(v)
        val cuadricula = v.findViewById<LinearLayout>(R.id.cuadricula)
        val txtMes = v.findViewById<TextView>(R.id.txt_mes)
        val lista = v.findViewById<LinearLayout>(R.id.lista_eventos)
        val vacio = v.findViewById<TextView>(R.id.txt_vacio)
        val resumen = v.findViewById<TextView>(R.id.txt_resumen)
        val dp = resources.displayMetrics.density
        val colorTexto = ContextCompat.getColor(requireContext(), R.color.cetis_brand_900)
        val hoy = iso.format(Date())

        fun celda(texto: String, bold: Boolean = false): TextView = TextView(requireContext()).apply {
            layoutParams = LinearLayout.LayoutParams(0, (44 * dp).toInt(), 1f)
            gravity = Gravity.CENTER
            this.text = texto
            setTextColor(colorTexto)
            if (bold) setTypeface(typeface, android.graphics.Typeface.BOLD)
        }

        fun pintarMes() {
            txtMes.text = SimpleDateFormat("MMMM yyyy", Locale("es", "MX")).format(mes.time)
                .replaceFirstChar { it.uppercase() }
            cuadricula.removeAllViews()

            val encabezado = LinearLayout(requireContext()).apply { orientation = LinearLayout.HORIZONTAL }
            listOf("L", "M", "M", "J", "V", "S", "D").forEach { encabezado.addView(celda(it, true)) }
            cuadricula.addView(encabezado)

            val primero = (mes.get(Calendar.DAY_OF_WEEK) + 5) % 7 // lunes = 0
            val total = mes.getActualMaximum(Calendar.DAY_OF_MONTH)
            var semana: LinearLayout? = null
            for (i in 0 until Math.ceil((primero + total) / 7.0).toInt() * 7) {
                if (i % 7 == 0) {
                    semana = LinearLayout(requireContext()).apply { orientation = LinearLayout.HORIZONTAL }
                    cuadricula.addView(semana)
                }
                val numero = i - primero + 1
                if (numero < 1 || numero > total) { semana!!.addView(celda("")); continue }

                val dia = String.format(Locale.US, "%04d-%02d-%02d", mes.get(Calendar.YEAR), mes.get(Calendar.MONTH) + 1, numero)
                val evs = eventosDe(dia)
                val c = celda(numero.toString(), dia == hoy)
                if (evs.isNotEmpty()) {
                    c.background = GradientDrawable().apply {
                        shape = GradientDrawable.OVAL
                        setColor(RepoCalendario.color(evs[0].tipo))
                        setStroke((2 * dp).toInt(), Color.WHITE)
                    }
                    c.setTextColor(Color.WHITE)
                    c.setOnClickListener { abrirDia(dia) }
                } else if (dia == hoy) {
                    c.background = GradientDrawable().apply {
                        shape = GradientDrawable.OVAL
                        setStroke((2 * dp).toInt(), colorTexto)
                    }
                }
                semana!!.addView(c)
            }
        }

        fun pintarLista() {
            val proximos = eventos.filter { it.fin >= hoy }
            lista.removeAllViews()
            vacio.visibility = if (proximos.isEmpty()) View.VISIBLE else View.GONE
            resumen.text = when (proximos.size) {
                0 -> "Sin eventos próximos"
                1 -> "1 evento próximo"
                else -> "${proximos.size} eventos próximos"
            }
            proximos.forEach { e ->
                val item = LayoutInflater.from(requireContext())
                    .inflate(R.layout.comun_item_lista, lista, false)
                item.findViewById<TextView>(R.id.txt_titulo).text = e.titulo
                item.findViewById<TextView>(R.id.txt_detalle).text =
                    "${RepoCalendario.rango(e)} · ${RepoCalendario.etiquetaTipo(e.tipo)} · ${RepoCalendario.cuando(e)}"
                item.findViewById<ImageView>(R.id.img_icono).setImageResource(R.drawable.ic_calendar_event)
                item.setOnClickListener { detalle(e) }
                lista.addView(item)
            }
        }

        v.findViewById<View>(R.id.btn_mes_anterior).setOnClickListener { mes.add(Calendar.MONTH, -1); pintarMes() }
        v.findViewById<View>(R.id.btn_mes_siguiente).setOnClickListener { mes.add(Calendar.MONTH, 1); pintarMes() }

        pintarMes()
        RepoCalendario.todos {
            if (!isAdded) return@todos
            eventos = it
            pintarMes()
            pintarLista()
        }
    }
}