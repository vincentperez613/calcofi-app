package cal.cofi.atlas

/**
 * Pigmentacion por REGIONES del cuerpo, al estilo de la clave de Alaska
 * (MerSearchPre: "check if present"). El tecnico marca donde ve
 * melanoforos; lo que no marca es "no se", nunca "ausente".
 *
 * El dato sale del campo "Pigmentation:" de cada ficha, que es texto libre
 * dividido por etapa. extract_pigment.py (pipeline) lo lee con patrones y
 * escribe pigmento.json; no paso por revision humana (ver
 * revisiones/pigmento.csv). Por eso el motor es indulgente con lo que el
 * texto NO dice (ver [PigmentoEtapa]).
 */

/** Region de la pregunta de pigmento. El id es el de pigmento.json. */
enum class RegionPigmento(val id: String) {
    BOCA("mouth"),
    CORONA("crown"),
    NUCA("nape"),
    MEJILLA("cheek"),
    ISTMO("isthmus"),
    INTESTINO_DORSAL("gut_dorsal"),
    INTESTINO_LATERAL("gut_lateral"),
    INTESTINO_VENTRAL("gut_ventral"),
    DORSAL("dorsal"),
    MEDIOLATERAL("mediolateral"),
    VENTRAL("ventral"),
    CAUDAL("caudal"),
    MEMBRANA("finfold"),
    ALETA_PECTORAL("pectoral_fin"),
    ALETA_DORSAL("dorsal_fin"),
    ALETA_ANAL("anal_fin"),
    ALETA_CAUDAL("caudal_fin"),
    ALETA_PELVICA("pelvic_fin"),
    ;

    /** La clave de la Observation de esta region. */
    val clave: String get() = PREFIJO_PIGMENTO + id

    companion object {
        private val porId = entries.associateBy { it.id }
        fun deId(id: String): RegionPigmento? = porId[id]
        fun deClave(clave: String): RegionPigmento? =
            if (clave.startsWith(PREFIJO_PIGMENTO)) porId[clave.removePrefix(PREFIJO_PIGMENTO)] else null
    }
}

/** Prefijo de las claves de pigmento por region: "pigmento:gut_dorsal". */
const val PREFIJO_PIGMENTO = "pigmento:"

/**
 * Clave de la PREGUNTA de pigmento (una sola, con todas las regiones de la
 * etapa). Queda en "preguntadas" para que no se haga dos veces.
 */
const val PIGMENTO_POR_REGIONES = "pigmento"

/** Lo que marca el tecnico en una region: vio pigmento ahi. */
const val PIGMENTO_PRESENTE = "present"

private val CUERPO = listOf(
    RegionPigmento.BOCA, RegionPigmento.CORONA, RegionPigmento.NUCA, RegionPigmento.MEJILLA, RegionPigmento.ISTMO,
    RegionPigmento.INTESTINO_DORSAL, RegionPigmento.INTESTINO_LATERAL, RegionPigmento.INTESTINO_VENTRAL,
    RegionPigmento.DORSAL, RegionPigmento.MEDIOLATERAL, RegionPigmento.VENTRAL, RegionPigmento.CAUDAL,
)

/**
 * Que regiones se ofrecen en cada etapa. En preflexion todavia no hay
 * aletas impares: la membrana embrionaria (finfold) en su lugar. En
 * flexion se estan formando dorsal, anal y caudal sobre la membrana. De
 * postflexion en adelante ya no hay membrana y aparece la pelvica.
 *
 * SUPUESTO A CONFIRMAR CON UN ICTIOLOGO, como AVAILABLE_AT_STAGE: hay
 * familias que forman aletas antes o despues.
 */
val REGIONES_POR_ETAPA: Map<Stage, List<RegionPigmento>> = mapOf(
    Stage.PRF to CUERPO + listOf(RegionPigmento.MEMBRANA, RegionPigmento.ALETA_PECTORAL),
    Stage.F to CUERPO + listOf(
        RegionPigmento.MEMBRANA, RegionPigmento.ALETA_PECTORAL,
        RegionPigmento.ALETA_DORSAL, RegionPigmento.ALETA_ANAL, RegionPigmento.ALETA_CAUDAL,
    ),
    Stage.POF to CUERPO + listOf(
        RegionPigmento.ALETA_PECTORAL, RegionPigmento.ALETA_DORSAL, RegionPigmento.ALETA_ANAL,
        RegionPigmento.ALETA_CAUDAL, RegionPigmento.ALETA_PELVICA,
    ),
).let { base -> base + (Stage.TR to base.getValue(Stage.POF)) + (Stage.JUV to base.getValue(Stage.POF)) }

/**
 * Lo que la ficha dice del pigmento en una etapa.
 *
 * Como evalua el motor una region que el tecnico marco:
 *  - en [presentes]: a favor.
 *  - en [ausentes]: en contra. Solo pasa cuando el atlas dice que la etapa
 *    no tiene pigmento ("None", "Unpigmented"): una ausencia leida de una
 *    clausula suelta podria estar mal y descartaria a la especie correcta.
 *  - ni una ni otra, con la etapa [completo]: "sin respaldo"
 *    ([Candidate.unsupported]). Baja el puntaje pero no descarta: el texto
 *    describe donde hay pigmento y no lo menciona ahi, pero el texto puede
 *    omitir algo, o el parser no haberlo reconocido.
 *  - ni una ni otra, con la etapa incompleta ("Similar to L. steinbecki"):
 *    nada. Lo que falta esta en la ficha de otra especie.
 * Sin entrada para la etapa (la ficha no describe esa etapa): nada.
 */
data class PigmentoEtapa(
    val presentes: Set<RegionPigmento>,
    val ausentes: Set<RegionPigmento> = emptySet(),
    val completo: Boolean = true,
)
