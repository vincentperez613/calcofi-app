package cal.cofi.atlas.ui

import cal.cofi.atlas.ALETAS
import cal.cofi.atlas.Fase
import cal.cofi.atlas.Pregunta
import cal.cofi.atlas.Stage
import cal.cofi.atlas.TALLA_ETAPA
import cal.cofi.atlas.TipoPregunta
import calcofilarvas.shared.generated.resources.Res
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class AyudaVisualTest {

    private fun conteo(clave: String) = Pregunta(Fase.MIOMEROS, clave, TipoPregunta.Conteo)

    private fun talla() = Pregunta(Fase.TALLA, TALLA_ETAPA, TipoPregunta.Talla)

    private fun aleta(id: String, espinas: Boolean): Pregunta {
        val a = ALETAS.first { it.id == id }
        return Pregunta(Fase.ALETAS, a.radios, TipoPregunta.ConteoAleta(a, pedirEspinas = espinas))
    }

    /**
     * Ancho y alto de un webp sin perdida (chunk VP8L), que es lo que escribe
     * help_figures.py. Leerlo del encabezado evita decodificar la imagen.
     */
    private fun medidasWebpSinPerdida(bytes: ByteArray): Pair<Int, Int> {
        assertEquals("RIFF", bytes.copyOfRange(0, 4).decodeToString())
        assertEquals("WEBP", bytes.copyOfRange(8, 12).decodeToString())
        assertEquals("VP8L", bytes.copyOfRange(12, 16).decodeToString(), "se esperaba un webp sin perdida")
        val bits = (0 until 4).fold(0L) { acc, i -> acc or ((bytes[21 + i].toLong() and 0xFF) shl (8 * i)) }
        return ((bits and 0x3FFF) + 1).toInt() to (((bits shr 14) and 0x3FFF) + 1).toInt()
    }

    @Test
    fun cadaVersionEstaEnElBundleConLasMedidasDeclaradas() = runTest {
        for (a in AyudaVisual.entries) {
            val (ancho, alto) = medidasWebpSinPerdida(Res.readBytes("files/figures/ayuda/${a.archivo}"))
            // Si help_figures.py cambia un recorte, el lugar que se reserva
            // mientras carga quedaria con otra proporcion que la imagen.
            assertEquals(a.ancho to a.alto, ancho to alto, "${a.archivo}: medidas del archivo")
        }
    }

    @Test
    fun cadaVersionSeUsaEnAlgunaPregunta() {
        val usadas = buildSet {
            for (stage in Stage.entries) {
                for (clave in PROMPTS.keys) ayudaVisual(conteo(clave), stage)?.let(::add)
                for (a in ALETAS) for (espinas in listOf(true, false)) ayudaVisual(aleta(a.id, espinas), stage)?.let(::add)
                ayudaVisual(talla(), stage)?.let(::add)
            }
        }
        assertEquals(AyudaVisual.entries.toSet(), usadas, "hay versiones en el bundle que ninguna pregunta muestra")
    }

    @Test
    fun laTallaUsaElLargoQueCorrespondeALaEtapa() {
        // Notocordio hasta la flexion (Fig. 5D), largo estandar despues (Fig. 6),
        // como dice AYUDA_TALLA.
        assertEquals(AyudaVisual.TALLA_NOTOCORDIO, ayudaVisual(talla(), Stage.PRF))
        assertEquals(AyudaVisual.TALLA_NOTOCORDIO, ayudaVisual(talla(), Stage.F))
        assertEquals(AyudaVisual.TALLA_ESTANDAR, ayudaVisual(talla(), Stage.POF))
        assertEquals(AyudaVisual.TALLA_ESTANDAR, ayudaVisual(talla(), Stage.JUV))
    }

    @Test
    fun cadaPreguntaVaALaVersionConSusRotulos() {
        assertEquals(AyudaVisual.LARGO_PREANAL, ayudaVisual(conteo("gut_length"), Stage.PRF))
        assertEquals(AyudaVisual.MIOMEROS, ayudaVisual(conteo("myomeres_total"), Stage.PRF))
        assertEquals(AyudaVisual.MIOMEROS, ayudaVisual(conteo("myomeres_preanal"), Stage.PRF))
        assertEquals(AyudaVisual.INTESTINO, ayudaVisual(conteo("hindgut_pigment"), Stage.PRF))
        assertEquals(AyudaVisual.BRANQUIOSTEGOS, ayudaVisual(conteo("Branchiostegals"), Stage.POF))
        assertEquals(AyudaVisual.INSERCION_DORSAL, ayudaVisual(conteo("D_insertion_over_A_ray"), Stage.POF))
        // La Fig. 6 no rotula la pectoral: se muestra la de preflexion en toda etapa.
        assertEquals(AyudaVisual.PECTORAL, ayudaVisual(aleta("pectoral", false), Stage.POF))
    }

    @Test
    fun lasEspinasSoloAparecenSiSePiden() {
        assertEquals(AyudaVisual.DORSAL_ESPINAS, ayudaVisual(aleta("dorsal", true), Stage.POF))
        assertEquals(AyudaVisual.DORSAL, ayudaVisual(aleta("dorsal", false), Stage.POF))
        assertEquals(AyudaVisual.ANAL_ESPINAS, ayudaVisual(aleta("anal", true), Stage.POF))
        assertEquals(AyudaVisual.ANAL, ayudaVisual(aleta("anal", false), Stage.POF))
    }

    @Test
    fun loQueNingunDiagramaMuestraNoTieneAyuda() {
        // Mejor nada que un dibujo que no muestra lo que se pide.
        assertNull(ayudaVisual(conteo("Vertebrae: Total"), Stage.TR))
        assertNull(ayudaVisual(conteo("Dorsal finlets"), Stage.POF))
    }
}
