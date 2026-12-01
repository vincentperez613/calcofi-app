package cal.cofi.atlas

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PigmentoTest {

    private val gutDorsal = RegionPigmento.INTESTINO_DORSAL
    private val ventral = RegionPigmento.VENTRAL

    private fun conPigmento(id: String, vararg etapas: Pair<Stage, PigmentoEtapa>) =
        especieSintetica(id).copy(pigmento = etapas.associate { (s, p) -> s.code to p })

    /** Las cinco situaciones de una region marcada (ver PigmentoEtapa). */
    private val lo_menciona = conPigmento("menciona", Stage.PRF to PigmentoEtapa(setOf(gutDorsal, ventral)))
    private val no_lo_menciona = conPigmento("calla", Stage.PRF to PigmentoEtapa(setOf(ventral)))
    private val sin_pigmento = conPigmento(
        "ninguno", Stage.PRF to PigmentoEtapa(emptySet(), ausentes = RegionPigmento.entries.toSet()),
    )
    private val incompleta = conPigmento("remite", Stage.PRF to PigmentoEtapa(setOf(ventral), completo = false))
    private val sin_dato = especieSintetica("sindato")

    private val data = atlasSintetico(lo_menciona, no_lo_menciona, sin_pigmento, incompleta, sin_dato)
    private val engine = IdentificationEngine(data)
    private val marcado = listOf(Observation(gutDorsal.clave, categorical = PIGMENTO_PRESENTE))

    private fun candidato(stage: Stage, sp: Species, obs: List<Observation> = marcado) =
        engine.rank(stage, obs).first { it.species.id == sp.id }

    @Test
    fun unaRegionMarcadaSeEvaluaContraLoQueDiceLaFichaEnEsaEtapa() {
        assertEquals(listOf(gutDorsal.clave), candidato(Stage.PRF, lo_menciona).supporting)
        // Solo una ausencia explicita ("None") contradice.
        assertEquals(listOf(gutDorsal.clave), candidato(Stage.PRF, sin_pigmento).contradicting)
        // Describe la etapa y no lo menciona: sin respaldo, no contradiccion.
        val calla = candidato(Stage.PRF, no_lo_menciona)
        assertEquals(listOf(gutDorsal.clave), calla.unsupported)
        assertTrue(calla.contradicting.isEmpty())
        // Remite a otra especie, o no describe la etapa: no se evalua.
        assertEquals(0, candidato(Stage.PRF, incompleta).evaluated)
        assertEquals(0, candidato(Stage.PRF, sin_dato).evaluated)
    }

    @Test
    fun sinRespaldoBajaElPuntajeSinSacarDeLosPlausibles() {
        val ranked = engine.rank(Stage.PRF, marcado)
        val plausibles = engine.plausibles(ranked).map { it.species.id }
        assertTrue("calla" in plausibles, "no mencionar una region no es evidencia de ausencia")
        assertTrue("ninguno" !in plausibles, "una etapa sin pigmento si contradice")
        assertTrue(candidato(Stage.PRF, lo_menciona).score > candidato(Stage.PRF, no_lo_menciona).score)
    }

    @Test
    fun otraEtapaNoUsaElPigmentoDePreflexion() {
        assertEquals(0, candidato(Stage.POF, lo_menciona).evaluated)
        assertEquals(0, candidato(Stage.POF, sin_pigmento).evaluated)
    }

    @Test
    fun soloCuentaLoMarcadoComoPresente() {
        // Saltar la pregunta deja una sola Observation sin valor: no es nada.
        val salto = listOf(Observation(PIGMENTO_POR_REGIONES), Observation(gutDorsal.clave))
        assertEquals(0, candidato(Stage.PRF, sin_pigmento, salto).evaluated)
    }

    // ------------------------------------------------------- interrogatorio

    private val reglas = ReglasInterrogatorio(preguntables = PREGUNTABLES_PRUEBA)

    @Test
    fun laPreguntaSeHaceUnaVezEnLaFaseDePigmentacion() {
        val r = interrogar(atlasSintetico(lo_menciona, no_lo_menciona), Stage.PRF, reglas, emptyMap())
        val dePigmento = r.preguntas.filter { it.tipo is TipoPregunta.Pigmento }
        assertEquals(1, dePigmento.size)
        assertEquals(Fase.PIGMENTACION, dePigmento.single().fase)
        val tipo = dePigmento.single().tipo as TipoPregunta.Pigmento
        assertEquals(REGIONES_POR_ETAPA.getValue(Stage.PRF), tipo.regiones)
        assertTrue(PIGMENTO_POR_REGIONES in r.final.preguntadas)
    }

    @Test
    fun noSePreguntaSiNingunCandidatoTienePigmentoEnLaEtapa() {
        val r = interrogar(atlasSintetico(lo_menciona, no_lo_menciona), Stage.POF, reglas, emptyMap())
        assertTrue(r.preguntas.none { it.tipo is TipoPregunta.Pigmento })
        val sinDatos = interrogar(atlasSintetico(sin_dato, especieSintetica("otra")), Stage.PRF, reglas, emptyMap())
        assertTrue(sinDatos.preguntas.none { it.tipo is TipoPregunta.Pigmento })
    }

    @Test
    fun marcarUnaRegionDecideEntreDosEspeciesQueSoloDifierenEnPigmento() {
        val r = interrogar(
            atlasSintetico(lo_menciona, no_lo_menciona), Stage.PRF, reglas,
            mapOf(gutDorsal.clave to PIGMENTO_PRESENTE),
        )
        assertEquals(TaxonLevel.SPECIES, r.identificacion.level)
        assertEquals(lo_menciona.species, r.identificacion.label)
    }

    @Test
    fun lasRegionesDependenDeLaEtapa() {
        val prf = REGIONES_POR_ETAPA.getValue(Stage.PRF)
        val pof = REGIONES_POR_ETAPA.getValue(Stage.POF)
        assertTrue(RegionPigmento.MEMBRANA in prf && RegionPigmento.MEMBRANA !in pof)
        assertTrue(RegionPigmento.ALETA_PELVICA in pof && RegionPigmento.ALETA_PELVICA !in prf)
        assertTrue(RegionPigmento.ALETA_DORSAL in REGIONES_POR_ETAPA.getValue(Stage.F))
        assertNull(REGIONES_POR_ETAPA[Stage.YS], "en saco vitelino no hay fase de pigmentacion")
    }

    // ---------------------------------------------------------------- carga

    private val speciesJson = """[{"id":"a","species":"Aus bus","family":"Testidae","pdf_page":1}]"""

    @Test
    fun cargaElPigmentoYIgnoraRegionesDesconocidas() {
        val pigmento = """{"especies":{"a":{"texto":"Preflexion-On isthmus.","etapas":{
            "PrF":{"presentes":["isthmus","region_futura"]},
            "F":{"presentes":["region_futura"]},
            "PoF":{"presentes":[],"ausentes":["mouth"],"completo":false}}}}}"""
        val data = AtlasLoader.parse { path ->
            when (path) {
                "data/species.json" -> speciesJson
                "data/pigmento.json" -> pigmento
                "data/coarse_filter.json" -> "{}"
                else -> "[]"
            }
        }
        val sp = data.species.single()
        assertEquals(setOf(RegionPigmento.ISTMO), sp.pigmento.getValue("PrF").presentes)
        assertTrue("F" !in sp.pigmento, "una etapa sin ninguna region conocida queda sin dato")
        assertEquals(false, sp.pigmento.getValue("PoF").completo)
        assertEquals("Preflexion-On isthmus.", sp.textoPigmento)
    }

    @Test
    fun sinPigmentoJsonLasEspeciesQuedanSinPigmento() {
        val data = AtlasLoader.parse { path ->
            when (path) {
                "data/species.json" -> speciesJson
                "data/coarse_filter.json" -> "{}"
                "data/figures.json" -> "[]"
                else -> error("no existe: $path")
            }
        }
        assertTrue(data.species.single().pigmento.isEmpty())
    }
}
