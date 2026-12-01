package cal.cofi.atlas.ui

import cal.cofi.atlas.AtlasData
import cal.cofi.atlas.AtlasRepository
import cal.cofi.atlas.CHARACTER_CLASS
import cal.cofi.atlas.EstadoCarga
import cal.cofi.atlas.PIGMENTO_PRESENTE
import cal.cofi.atlas.Parcial
import cal.cofi.atlas.REGIONES_POR_ETAPA
import cal.cofi.atlas.Species
import cal.cofi.atlas.Stage
import cal.cofi.atlas.interrogar
import cal.cofi.atlas.rangoDe
import kotlinx.coroutines.test.runTest
import kotlin.math.floor
import kotlin.math.round
import kotlin.test.Test
import kotlin.test.assertIs
import kotlin.test.assertTrue

/**
 * Cada especie del bundle hace de ejemplar y recorre el interrogatorio real
 * (REGLAS_APP), igual que en PantallaPregunta: contesta con el punto medio de
 * su ficha, "no se" a lo que su ficha no trae, y al final una talla dentro
 * de su ventana para la etapa. Reporta cuantos matches quedan y exige que la
 * especie correcta este entre ellos.
 *
 * Es el caso facil, sin errores de conteo: aca perder a la especie correcta
 * es un bug (un dato del bundle que contradice a su propia ficha, una tabla
 * de familia que la descarta), no mala suerte.
 *
 * Ademas del caso "todo completo" corre los casos realistas de cada etapa:
 * la preflexion tipica sin radios en la pectoral, la que si los tiene a
 * medio formar, la flexion con dorsal y anal incompletas (conteos
 * parciales) y la postflexion sin talla.
 */
class SimulacionAtlasTest {

    private fun ejemplarDe(sp: Species): Map<String, Any> = buildMap {
        for (clave in REGLAS_APP.preguntables) {
            val d = sp.diagnostic[clave]
            if (d?.value != null) {
                if (d.conditional == null) put(clave, d.value)
                continue
            }
            val r = rangoDe(sp, clave) ?: continue
            put(clave, round((r.min + r.max) / 2))
        }
    }

    /** Preflexion sin radios en la pectoral: lo normal. */
    private fun sinPectoral(sp: Species): Map<String, Any> = ejemplarDe(sp) - setOf("Pectoral", "Pectoral spines")

    /** Preflexion con la pectoral a medio formar: ~70% del minimo de la especie, marcado como parcial. */
    private fun pectoralFormandose(sp: Species): Map<String, Any> {
        val base = sinPectoral(sp)
        val r = rangoDe(sp, "Pectoral") ?: return base
        return base + ("Pectoral" to Parcial(floor(r.min * 0.7)))
    }

    /**
     * Flexion tipica: dorsal, anal y caudal con radios a medio formar (~70%
     * del minimo, parcial), sin espinas todavia, y sin pectoral, pelvica ni
     * pinulas.
     */
    private fun aletasFormandose(sp: Species): Map<String, Any> = buildMap {
        for ((clave, v) in ejemplarDe(sp)) {
            if (CHARACTER_CLASS[clave] !in setOf("fin_rays", "pectoral", "late_fins")) {
                put(clave, v)
                continue
            }
            if (clave in setOf("Dorsal rays", "Anal rays", "Caudal: Total")) {
                val r = rangoDe(sp, clave) ?: continue
                put(clave, Parcial(floor(r.min * 0.7)))
            }
        }
    }

    /**
     * Ademas marca pigmento en las regiones que su ficha describe para la
     * etapa (solo las que se ofrecen en ella), o en las primeras [maximo]:
     * un tecnico real no siempre ve todas.
     */
    private fun conPigmento(
        base: (Species) -> Map<String, Any>,
        stage: Stage,
        maximo: Int = Int.MAX_VALUE,
    ): (Species) -> Map<String, Any> = { sp ->
        val presentes = sp.pigmento[stage.code]?.presentes.orEmpty()
        val marcadas = REGIONES_POR_ETAPA[stage].orEmpty().filter { it in presentes }.take(maximo)
        base(sp) + marcadas.associate { it.clave to PIGMENTO_PRESENTE }
    }

    private fun tallaDentro(sp: Species, stage: Stage): Double? {
        val v = sp.stageSizes[stage.code] ?: return null
        val lo = v.min
        val hi = v.max
        return when {
            lo != null && hi != null -> (lo + hi) / 2
            hi != null -> hi * 0.8
            else -> lo!! * 1.2
        }
    }

    private fun escenario(
        data: AtlasData,
        nombre: String,
        stage: Stage,
        ejemplar: (Species) -> Map<String, Any>,
        conTalla: Boolean = true,
    ) {
        val matches = mutableListOf<Int>()
        val preguntas = mutableListOf<Int>()
        val perdidas = mutableListOf<String>()
        var sinEvidencia = 0
        for (sp in data.species) {
            val talla = if (conTalla) tallaDentro(sp, stage) ?: 5.0 else null
            val r = interrogar(data, stage, REGLAS_APP, ejemplar(sp), talla)
            // Ni ventana de talla ni nada que se pueda preguntar en esta
            // etapa (macruridos en preflexion: solo traen radios de
            // aletas): no hay con que identificarla, y no es un error.
            if (r.identificacion.candidates.single { it.species.id == sp.id }.evaluated == 0) {
                sinEvidencia++
                continue
            }
            matches += r.identificacion.tied.size
            preguntas += r.preguntas.size
            if (r.identificacion.tied.none { it.species.id == sp.id }) perdidas += sp.species
        }
        val orden = matches.sorted()
        println(
            "$nombre: ${orden.size} ejemplares ($sinEvidencia sin evidencia), " +
                "matches mediana=${orden[orden.size / 2]} p90=${orden[orden.size * 9 / 10]}, " +
                "un solo match=${orden.count { it == 1 } * 100 / orden.size}%, " +
                "<=5=${orden.count { it <= 5 } * 100 / orden.size}%, " +
                "preguntas media=${"%.1f".format(preguntas.average())} max=${preguntas.max()}, perdidas=${perdidas.size}",
        )
        assertTrue(perdidas.isEmpty(), "$nombre: la especie correcta no quedo entre los matches en $perdidas")
    }

    @Test
    fun laEspecieCorrectaQuedaEntreLosMatches() = runTest {
        val data = assertIs<EstadoCarga.Listo>(AtlasRepository().cargar()).data
        escenario(data, "PRF todo completo", Stage.PRF, ::ejemplarDe)
        escenario(data, "PRF sin radios en la pectoral", Stage.PRF, ::sinPectoral)
        escenario(data, "PRF pectoral formandose (parcial)", Stage.PRF, ::pectoralFormandose)
        escenario(data, "F aletas completas", Stage.F, ::ejemplarDe)
        escenario(data, "F aletas formandose (parcial)", Stage.F, ::aletasFormandose)
        escenario(data, "POF", Stage.POF, ::ejemplarDe)
        escenario(data, "POF sin talla", Stage.POF, ::ejemplarDe, conTalla = false)
    }

    /**
     * Lo mismo con la pregunta de pigmento contestada con la propia ficha.
     * Es optimista (el ejemplar marca justo lo que el parser leyo), pero
     * mide cuanto separa la pregunta y exige que no le haga perder a nadie
     * su especie: marcar lo que la ficha dice nunca puede contradecirla.
     */
    @Test
    fun elPigmentoPorRegionesSeparaSinPerderALaEspecieCorrecta() = runTest {
        val data = assertIs<EstadoCarga.Listo>(AtlasRepository().cargar()).data
        escenario(data, "PRF sin radios + pigmento", Stage.PRF, conPigmento(::sinPectoral, Stage.PRF))
        escenario(data, "PRF sin radios + 3 regiones", Stage.PRF, conPigmento(::sinPectoral, Stage.PRF, 3))
        escenario(data, "F formandose + pigmento", Stage.F, conPigmento(::aletasFormandose, Stage.F))
        escenario(data, "POF + pigmento", Stage.POF, conPigmento(::ejemplarDe, Stage.POF))
    }
}
