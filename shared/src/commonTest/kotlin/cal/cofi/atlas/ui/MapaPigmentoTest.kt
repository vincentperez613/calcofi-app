package cal.cofi.atlas.ui

import cal.cofi.atlas.AtlasRepository
import cal.cofi.atlas.EstadoCarga
import cal.cofi.atlas.REGIONES_POR_ETAPA
import cal.cofi.atlas.RegionPigmento
import cal.cofi.atlas.Stage
import androidx.compose.ui.geometry.Offset
import calcofilarvas.shared.generated.resources.Res
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

class MapaPigmentoTest {

    @Test
    fun cadaRegionQueSeOfreceTieneDondeTocarEnElMapaDeSuEtapa() = runTest {
        val texto = Res.readBytes("files/figures/ayuda/regiones_mapa.json").decodeToString()
        for ((stage, regiones) in REGIONES_POR_ETAPA) {
            val mapa = mapaDesdeJson(texto, stage)
            val dibujadas = mapa.regiones.map { it.first }.toSet()
            assertEquals(emptySet(), regiones.toSet() - dibujadas, "regiones sin poligono en ${mapa.archivo} ($stage)")
            for ((r, pols) in mapa.regiones) {
                for (pol in pols) {
                    assertTrue(pol.size >= 3, "$r: poligono de menos de 3 puntos")
                    assertTrue(pol.all { it.x in 0f..1f && it.y in 0f..1f }, "$r: poligono fuera de la imagen")
                }
            }
            // El archivo del mapa esta en el bundle.
            assertTrue(Res.readBytes("files/figures/ayuda/${mapa.archivo}").size > 1000)
        }
    }

    @Test
    fun elToqueCaeEnLaRegionMasChicaQueLoContiene() = runTest {
        val texto = Res.readBytes("files/figures/ayuda/regiones_mapa.json").decodeToString()
        val mapa = mapaDesdeJson(texto, Stage.F)
        // La aleta caudal en formacion esta dentro de la membrana: gana la aleta.
        val (_, caudal) = mapa.regiones.first { it.first == RegionPigmento.ALETA_CAUDAL }
        val centro = caudal.first().let { pol ->
            Offset(pol.map { it.x }.average().toFloat(), pol.map { it.y }.average().toFloat())
        }
        assertEquals(RegionPigmento.ALETA_CAUDAL, mapa.regionEn(centro.x, centro.y, REGIONES_POR_ETAPA.getValue(Stage.F)))
        // En preflexion la aleta no se ofrece: el mismo toque cae en lo que la rodea.
        val enPreflexion = mapaDesdeJson(texto, Stage.PRF)
            .regionEn(centro.x, centro.y, REGIONES_POR_ETAPA.getValue(Stage.PRF))
        assertTrue(enPreflexion != RegionPigmento.ALETA_CAUDAL)
    }

    @Test
    fun puntoEnPoligono() {
        val cuadrado = listOf(Offset(0f, 0f), Offset(1f, 0f), Offset(1f, 1f), Offset(0f, 1f))
        assertTrue(contiene(cuadrado, 0.5f, 0.5f))
        assertFalse(contiene(cuadrado, 1.5f, 0.5f))
    }

    @Test
    fun elAtlasRealTraePigmentoPorRegionEnLasEtapasQuePreguntaLaApp() = runTest {
        val data = assertIs<EstadoCarga.Listo>(AtlasRepository().cargar()).data
        for (stage in listOf(Stage.PRF, Stage.F, Stage.POF)) {
            val con = data.species.count { stage.code in it.pigmento }
            assertTrue(con > data.species.size / 2, "$stage: solo $con especies con pigmento por region")
        }
        val anchoveta = data.species.first { it.id == "engraulis_mordax" }
        assertTrue(RegionPigmento.ISTMO in anchoveta.pigmento.getValue(Stage.PRF.code).presentes)
    }
}
