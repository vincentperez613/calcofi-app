package cal.cofi.atlas

/**
 * El interrogatorio por fases, sin Compose: que se pregunta, en que orden, y
 * como cambia el estado con cada respuesta. PantallaPregunta solo lo dibuja.
 *
 * El primer filtro es siempre la meristica, y el orden depende de la etapa
 * ([ordenDeFases]):
 *
 * - Preflexion: miomeros (lo unico que se cuenta en todas las larvas
 *   tempranas) y los radios de la pectoral si ya los tiene, despues forma,
 *   pigmentacion y al final la talla.
 * - Flexion en adelante: radios de aletas primero, despues forma y
 *   pigmentacion; los miomeros y la talla quedan al final. En una larva con
 *   aletas los miomeros son mas dificiles de contar y separan menos que los
 *   radios: se piden solo si todavia separan a los candidatos que quedan.
 *
 * La talla (BL) ya no se captura antes de empezar: es la ultima pregunta y
 * se puede saltar. Dentro de cada fase el motor sigue eligiendo la pregunta
 * que mas reduce el conjunto, como siempre.
 */

/**
 * Las fases. El ORDEN en que se recorren no es el del enum sino el de
 * [ordenDeFases] para la etapa. [MIOMEROS] y [ALETAS] son las dos mitades
 * de lo que el tecnico ve como "Meristica" en preflexion.
 */
enum class Fase(val clases: Set<String>) {
    MIOMEROS(setOf("myomeres")),
    ALETAS(setOf("fin_rays", "pectoral", "late_fins", "branchiostegals", "fin_position", "vertebrae", "gill_rakers")),
    FORMA(setOf("shape")),
    PIGMENTACION(setOf("pigment")),
    /** La talla (BL). No es una clase de caracter: es una sola pregunta, la ultima. */
    TALLA(emptySet()),
}

/** Etapas sin radios de aleta completos (salvo, a veces, la pectoral): ahi mandan los miomeros. */
val ETAPAS_TEMPRANAS: Set<Stage> = setOf(Stage.EGG, Stage.YS, Stage.PRF)

private val ORDEN_TEMPRANO = listOf(Fase.MIOMEROS, Fase.ALETAS, Fase.FORMA, Fase.PIGMENTACION, Fase.TALLA)
private val ORDEN_CON_ALETAS = listOf(Fase.ALETAS, Fase.FORMA, Fase.PIGMENTACION, Fase.MIOMEROS, Fase.TALLA)

/** En que orden se recorren las fases en [stage]. Siempre empieza por la meristica y termina en la talla. */
fun ordenDeFases(stage: Stage): List<Fase> = if (stage in ETAPAS_TEMPRANAS) ORDEN_TEMPRANO else ORDEN_CON_ALETAS

/**
 * Etapas en que una aleta con radios casi seguro esta incompleta: la
 * pregunta de esa aleta arranca marcada como conteo parcial. En
 * postflexion arranca como completa; el tecnico la cambia si no lo esta.
 */
val ETAPAS_ALETAS_EN_FORMACION: Set<Stage> = setOf(Stage.YS, Stage.PRF, Stage.F)

/** Clases cuyos conteos pueden ser parciales: los de radios de aletas. */
val CLASES_CON_CONTEO_PARCIAL: Set<String> = setOf("fin_rays", "pectoral", "late_fins")

/**
 * Un conteo que se usa en DOS niveles: la tabla por familia de
 * coarse_filter.json ([tablaFamilia]) y el rango de la especie ([clave]).
 * Es lo que antes era el filtro grueso, que pedia estos mismos conteos en
 * una pantalla aparte y despues el interrogatorio podia volver a pedirlos.
 *
 * Abren su fase y se piden siempre que la etapa lo permita, aunque no
 * separen especies: son el chequeo a nivel familia, lo que impide que una
 * larva de una familia no cargada termine como la especie mas parecida con
 * un solo caracter a favor.
 *
 * [etapas] limita en que etapas es ancla (null = en todas). Fuera de ellas
 * el conteo se sigue pudiendo preguntar, pero como cualquier otro: solo si
 * separa.
 */
data class Ancla(
    val clave: String,
    val tablaFamilia: String,
    val fase: Fase,
    val etapas: Set<Stage>? = null,
)

val ANCLAS: List<Ancla> = listOf(
    // La tabla dice "vertebrae_total", pero se arma para contarse en
    // larvas: segmentos musculares o vertebras, la misma cuenta. Es ancla
    // solo en las etapas tempranas: de flexion en adelante los miomeros van
    // al final y el chequeo de familia lo hacen la anal y la dorsal.
    Ancla(MIOMEROS_TOTALES, "vertebrae_total", Fase.MIOMEROS, etapas = ETAPAS_TEMPRANAS),
    Ancla("Anal rays", "anal_rays_total", Fase.ALETAS),
    Ancla("Dorsal rays", "dorsal_rays_total", Fase.ALETAS),
)

sealed interface TipoPregunta {
    /** Un numero entero. */
    data object Conteo : TipoPregunta

    /** Presente/ausente. [valorSi]/[valorNo] son los valores del atlas, no "si"/"no". */
    data class SiNo(val valorSi: String, val valorNo: String) : TipoPregunta

    /** Una entre varias opciones categoricas (p.ej. una forma), en orden de catalogo. */
    data class Opciones(val valores: List<String>) : TipoPregunta

    /**
     * Espinas y radios blandos de [aleta], en la misma pregunta. Si ninguna
     * especie en juego reporta espinas para esa aleta ([pedirEspinas] en
     * false, p.ej. la pectoral en todo el atlas actual), solo se piden los
     * radios.
     */
    data class ConteoAleta(val aleta: Aleta, val pedirEspinas: Boolean) : TipoPregunta

    /**
     * La talla del ejemplar (BL, mm, con decimales). Se contesta con
     * [EstadoInterrogatorio.responderTalla], no con una Observation: la
     * talla no es un caracter de la ficha sino contra que ventana de etapa
     * se compara (ver TALLA_ETAPA).
     */
    data object Talla : TipoPregunta

    /**
     * Pigmento por regiones, en una sola pregunta: el tecnico marca las
     * [regiones] donde ve melanoforos. Cada region marcada es una
     * Observation "present"; las que no marca quedan como "no se".
     */
    data class Pigmento(val regiones: List<RegionPigmento>) : TipoPregunta
}

/**
 * [admiteParcial]: es un conteo de radios de aleta, que el tecnico puede
 * marcar como incompleto (ver [Observation.minimo]). [parcialPorDefecto]:
 * con que opcion arranca, segun la etapa ([ETAPAS_ALETAS_EN_FORMACION]).
 */
data class Pregunta(
    val fase: Fase,
    /** Clave canonica; para una aleta, la de sus radios blandos. */
    val clave: String,
    val tipo: TipoPregunta,
    val ancla: Ancla? = null,
    val admiteParcial: Boolean = false,
    val parcialPorDefecto: Boolean = false,
) {
    /** Lo que queda marcado como ya preguntado al responder: nunca se pide dos veces. */
    val claves: Set<String>
        get() = when (val t = tipo) {
            is TipoPregunta.ConteoAleta -> t.aleta.claves
            is TipoPregunta.Pigmento -> t.regiones.map { it.clave }.toSet() + clave
            else -> setOf(clave)
        }

    /** Lo que de verdad se le pide al tecnico: sin el campo de espinas si no se muestra. */
    val clavesPedidas: List<String>
        get() = when (val t = tipo) {
            is TipoPregunta.ConteoAleta ->
                if (t.pedirEspinas) listOf(t.aleta.espinas, t.aleta.radios) else listOf(t.aleta.radios)
            is TipoPregunta.Pigmento -> t.regiones.map { it.clave }
            else -> listOf(clave)
        }
}

/**
 * Todo lo que hace falta para retomar el interrogatorio en un punto. Es
 * inmutable a proposito: "Atras" guarda una copia por respuesta y restaura
 * la anterior, sea de la misma fase o de otra.
 *
 * [fase] es la de la ULTIMA pregunta hecha (null antes de la primera): las
 * fases solo avanzan, en el orden de [ordenDeFases]. Una pregunta de una
 * fase anterior que se volviera util despues no se vuelve a ofrecer — el
 * orden es parte del metodo, no una sugerencia.
 *
 * [tallaMm] es la respuesta a la pregunta de talla: null mientras no se
 * llega a ella, o si el tecnico no la midio. Hasta entonces el motor
 * compara sin talla, que es lo conservador (ver condicionalAplica).
 */
data class EstadoInterrogatorio(
    val observaciones: List<Observation> = emptyList(),
    val preguntadas: Set<String> = emptySet(),
    val familias: Set<String>? = null,
    val fase: Fase? = null,
    val tallaMm: Double? = null,
) {
    fun responder(
        pregunta: Pregunta,
        respuestas: List<Observation>,
        familiasNuevas: Set<String>? = familias,
    ): EstadoInterrogatorio = copy(
        observaciones = observaciones + respuestas,
        preguntadas = preguntadas + pregunta.claves,
        familias = familiasNuevas,
        fase = pregunta.fase,
    )

    /** [talla] null es "no se midio": se registra igual que un "no se". */
    fun responderTalla(pregunta: Pregunta, talla: Double?): EstadoInterrogatorio = copy(
        preguntadas = preguntadas + pregunta.claves,
        fase = pregunta.fase,
        tallaMm = talla,
    )
}

sealed interface PasoInterrogatorio {
    val plausibles: List<Candidate>

    data class Preguntar(val pregunta: Pregunta, override val plausibles: List<Candidate>) : PasoInterrogatorio

    data class Terminar(val identificacion: Identification, override val plausibles: List<Candidate>) :
        PasoInterrogatorio
}

/**
 * Lo que el interrogatorio necesita saber del mundo. Todo inyectable para
 * poder probar con especies y caracteres sinteticos (p.ej. una forma de tres
 * opciones, que el bundle todavia no trae).
 *
 * [preguntables]: caracteres con redaccion en lenguaje llano (PROMPTS).
 * [opcionesConocidas]: para cada caracter de opciones, los valores con
 * redaccion llana, en el orden en que se muestran. Un caracter categorico
 * con algun valor fuera de este catalogo (y que no sea presente/ausente) no
 * se pregunta: no hay como ofrecerle esa opcion al tecnico sin jerga.
 */
data class ReglasInterrogatorio(
    val preguntables: Set<String>,
    val opcionesConocidas: Map<String, List<String>> = emptyMap(),
    val disponiblesPorEtapa: Map<Stage, Set<String>> = AVAILABLE_AT_STAGE,
    val clases: Map<String, String> = CHARACTER_CLASS,
    val anclas: List<Ancla> = ANCLAS,
    val ordenFases: (Stage) -> List<Fase> = ::ordenDeFases,
    val regionesPigmento: Map<Stage, List<RegionPigmento>> = REGIONES_POR_ETAPA,
)

private val VALORES_SI_NO = setOf("present", "absent")

/**
 * El siguiente paso: la proxima pregunta, o el resultado si ya no queda
 * ninguna util en ninguna fase.
 *
 * Recorre las fases desde la actual, en el orden de la etapa. En cada una:
 * primero sus anclas pendientes, despues la pregunta que mas reduce
 * (nextQuestion con las clases restringidas a las de la fase). Una fase sin
 * nada que preguntar se salta sola — el tecnico nunca ve una pantalla
 * vacia. La ultima, la talla, se pide siempre (una vez): es un chequeo
 * contra la ventana de la etapa aunque la especie ya este resuelta.
 *
 * Las preguntas se eligen sobre [IdentificationEngine.plausibles], no sobre
 * el ranking completo; resolve() si usa el ranking completo.
 */
fun siguientePaso(
    engine: IdentificationEngine,
    stage: Stage,
    estado: EstadoInterrogatorio,
    reglas: ReglasInterrogatorio,
): PasoInterrogatorio {
    val tallaMm = estado.tallaMm
    val ranked = engine.rank(stage, estado.observaciones, estado.familias, tallaMm)
    val activos = engine.plausibles(ranked)
    val terminar = {
        PasoInterrogatorio.Terminar(
            engine.resolve(stage, estado.observaciones, estado.familias, tallaMm),
            activos,
        )
    }
    // Pool vacio: el filtro de familia dejo afuera a todas las especies
    // cargadas. No hay nada que preguntar; el resultado lo explica.
    if (ranked.isEmpty()) return terminar()

    val disponibles = reglas.disponiblesPorEtapa[stage].orEmpty()
    val preguntables = reglas.preguntables - categoricosSinRedaccion(activos, reglas.opcionesConocidas)

    val orden = reglas.ordenFases(stage)
    val desde = estado.fase?.let { orden.indexOf(it) }?.coerceAtLeast(0) ?: 0
    for (fase in orden.drop(desde)) {
        if (fase == Fase.TALLA) {
            if (TALLA_ETAPA in estado.preguntadas) continue
            return PasoInterrogatorio.Preguntar(Pregunta(fase, TALLA_ETAPA, TipoPregunta.Talla), activos)
        }
        val clasesFase = disponibles intersect fase.clases
        if (clasesFase.isEmpty()) continue

        pigmentoPorRegiones(fase, stage, estado, activos, reglas)?.let {
            return PasoInterrogatorio.Preguntar(it, activos)
        }

        for (ancla in reglas.anclas) {
            if (ancla.fase != fase || ancla.clave in estado.preguntadas) continue
            if (ancla.etapas != null && stage !in ancla.etapas) continue
            if ((reglas.clases[ancla.clave] ?: DEFAULT_CHARACTER_CLASS) !in clasesFase) continue
            if (ancla.clave !in preguntables) continue
            return PasoInterrogatorio.Preguntar(
                construirPregunta(ancla.clave, fase, stage, ranked, activos, reglas, ancla),
                activos,
            )
        }

        val clave = engine.nextQuestion(
            activos, stage, estado.preguntadas, clasesFase, reglas.clases, preguntables, tallaMm,
        ) ?: continue
        return PasoInterrogatorio.Preguntar(
            construirPregunta(clave, fase, stage, ranked, activos, reglas, null),
            activos,
        )
    }
    return terminar()
}

/**
 * La pregunta de pigmento por regiones, si toca: abre la fase de
 * pigmentacion, una sola vez, y solo si a alguno de los candidatos que
 * quedan el atlas le describe el pigmento en esta etapa (si no, marcar
 * regiones no le diria nada al motor). No pasa por nextQuestion: no es un
 * caracter sino un grupo, y su valor no se puede estimar con un barrido
 * como un conteo.
 */
private fun pigmentoPorRegiones(
    fase: Fase,
    stage: Stage,
    estado: EstadoInterrogatorio,
    activos: List<Candidate>,
    reglas: ReglasInterrogatorio,
): Pregunta? {
    if (fase != Fase.PIGMENTACION || PIGMENTO_POR_REGIONES in estado.preguntadas) return null
    val regiones = reglas.regionesPigmento[stage].orEmpty()
    if (regiones.isEmpty() || activos.size <= 1) return null
    if (activos.none { stage.code in it.species.pigmento }) return null
    return Pregunta(fase, PIGMENTO_POR_REGIONES, TipoPregunta.Pigmento(regiones))
}

private fun construirPregunta(
    clave: String,
    fase: Fase,
    stage: Stage,
    ranked: List<Candidate>,
    activos: List<Candidate>,
    reglas: ReglasInterrogatorio,
    ancla: Ancla?,
): Pregunta {
    val admiteParcial = (reglas.clases[clave] ?: DEFAULT_CHARACTER_CLASS) in CLASES_CON_CONTEO_PARCIAL
    val parcialPorDefecto = admiteParcial && stage in ETAPAS_ALETAS_EN_FORMACION

    val aleta = aletaDe(clave)
    if (aleta != null) {
        // Sobre el ranking completo, no solo los plausibles: si alguna
        // especie en juego tiene espinas en esa aleta, el campo tiene que
        // estar para que el tecnico pueda decir cuantas ve (o "0").
        val pedirEspinas = ranked.any { aleta.espinas in it.species.meristics }
        return Pregunta(
            fase, aleta.radios, TipoPregunta.ConteoAleta(aleta, pedirEspinas), ancla,
            admiteParcial, parcialPorDefecto,
        )
    }

    val valores = activos.mapNotNull { it.species.diagnostic[clave]?.value }.toSet()
    val tipo = when {
        valores.isEmpty() -> TipoPregunta.Conteo
        clave in reglas.opcionesConocidas -> TipoPregunta.Opciones(reglas.opcionesConocidas.getValue(clave))
        else -> valoresSiNo(valores)
    }
    val esConteo = tipo == TipoPregunta.Conteo
    return Pregunta(fase, clave, tipo, ancla, admiteParcial && esConteo, parcialPorDefecto && esConteo)
}

private fun valoresSiNo(valores: Set<String>): TipoPregunta.SiNo {
    val valorSi = valores.firstOrNull { it.equals("present", ignoreCase = true) }
        ?: valores.firstOrNull()
        ?: "present"
    val valorNo = valores.firstOrNull { it.equals("absent", ignoreCase = true) }
        ?: valores.firstOrNull { it != valorSi }
        ?: "absent"
    return TipoPregunta.SiNo(valorSi, valorNo)
}

/**
 * Caracteres categoricos del pool que no se pueden ofrecer en lenguaje
 * llano: tienen algun valor que no esta en el catalogo de opciones y no son
 * un simple presente/ausente.
 */
private fun categoricosSinRedaccion(
    pool: List<Candidate>,
    opcionesConocidas: Map<String, List<String>>,
): Set<String> {
    val valores = mutableMapOf<String, MutableSet<String>>()
    for (c in pool) {
        for ((clave, d) in c.species.diagnostic) {
            val v = d.value ?: continue
            valores.getOrPut(clave) { mutableSetOf() }.add(v)
        }
    }
    return valores.filter { (clave, vs) ->
        val catalogo = opcionesConocidas[clave]
        if (catalogo != null) !catalogo.containsAll(vs) else !vs.all { it.lowercase() in VALORES_SI_NO }
    }.keys
}

// ----------------------------------------------------------- nivel familia

/**
 * Como quedaria el filtro de familias con un conteo de tabla.
 *
 * [familias] es el filtro nuevo, listo para rank(). [deLaTabla] son las que
 * la tabla da por compatibles, y [conEspeciesCargadas] cuantas de esas
 * tienen especies en el bundle. [noListadasConservadas] son familias
 * cargadas que la tabla no menciona y por eso siguen en juego (ver
 * CoarseFilter.noListadas). [respaldadasPorFicha] son las que la tabla
 * descartaria pero siguen porque la ficha de alguna de sus especies admite
 * el conteo (ver [familiasRespaldadas]).
 */
data class EfectoEnFamilias(
    val familias: Set<String>,
    val deLaTabla: Set<String>,
    val conEspeciesCargadas: Set<String>,
    val noListadasConservadas: Set<String>,
    val respaldadasPorFicha: Set<String> = emptySet(),
) {
    /**
     * Ni la tabla ni la ficha de ninguna especie cargada aguantan ese numero:
     * casi siempre es un error de conteo.
     */
    val sinFamiliaCompatible: Boolean get() = deLaTabla.isEmpty() && respaldadasPorFicha.isEmpty()

    /** Hay familias compatibles, pero ninguna tiene especies en esta version de la app. */
    val sinEspeciesCargadas: Boolean
        get() = deLaTabla.isNotEmpty() && conEspeciesCargadas.isEmpty() && respaldadasPorFicha.isEmpty()
}

/**
 * Familias con alguna especie de [especies] cuya PROPIA ficha admite [valor]
 * en el conteo de [ancla]. La tabla por familia no puede descartarlas: la
 * ficha es mas especifica que la tabla, y cuando no coinciden la que se
 * equivoca es la tabla — los miomeros del texto de Leptocephalus holti
 * (95-120) contra las vertebras de Cyematidae (70-80), o una aleta cuyas
 * espinas y blandos vienen cada uno con su error de conteo. Es la misma
 * regla que [CoarseFilter.noListadas]: la tabla no le gana a un dato mas
 * especifico.
 */
fun familiasRespaldadas(especies: List<Species>, ancla: Ancla, valor: Double): Set<String> =
    especies.filter { admiteConteoDeTabla(it, ancla, valor) }.mapTo(mutableSetOf()) { it.family }

private fun admiteConteoDeTabla(sp: Species, ancla: Ancla, valor: Double): Boolean {
    val aleta = ALETAS.firstOrNull { it.tablaFamilia == ancla.tablaFamilia }
        ?: return rangoDe(sp, ancla.clave)?.contains(valor, toleranciaConteo(sp, ancla.clave)) ?: false
    // La tabla va contra espinas + blandos: dos conteos, cada uno con su error.
    val radios = sp.rangeFor(aleta.radios) ?: return false
    val espinas = sp.rangeFor(aleta.espinas) ?: return false
    return Range(radios.min + espinas.min, radios.max + espinas.max).contains(valor, 2 * TOLERANCIA_CONTEO)
}

/**
 * Efecto de aplicar [valor] a la tabla [tabla], sobre el filtro [previas]
 * (null = todavia sin filtrar). null si el bundle no trae esa tabla: sin
 * tabla, el conteo solo sirve a nivel especie. [respaldadas] son las
 * familias que la tabla nunca descarta (ver [familiasRespaldadas]).
 */
fun efectoEnFamilias(
    coarse: CoarseFilter,
    tabla: String,
    valor: Double,
    previas: Set<String>?,
    familiasCargadas: Set<String>,
    respaldadas: Set<String> = emptySet(),
): EfectoEnFamilias? {
    if (tabla !in coarse.tables) return null
    val compatibles = coarse.families(tabla, valor)
    val noListadas = coarse.noListadas(tabla, familiasCargadas)
    val base = compatibles + noListadas + respaldadas
    val nuevas = previas?.let { it intersect base } ?: base
    val deLaTabla = nuevas intersect compatibles
    return EfectoEnFamilias(
        familias = nuevas,
        deLaTabla = deLaTabla,
        conEspeciesCargadas = deLaTabla intersect familiasCargadas,
        noListadasConservadas = nuevas intersect noListadas,
        respaldadasPorFicha = (nuevas intersect respaldadas) - compatibles - noListadas,
    )
}

/**
 * El numero que va contra la tabla por familia, o null si no se puede
 * armar. Para una aleta es espinas + blandos (asi estan hechas las Tablas
 * Intro 3-5); si el tecnico no pudo contar una de las dos partes, la suma
 * no existe y esa aleta no filtra familias — pero lo que si conto se sigue
 * comparando a nivel especie.
 *
 * Un conteo parcial ([Observation.minimo]) tampoco va contra la tabla: la
 * tabla es de aletas completas, y un minimo no la puede contradecir.
 */
fun valorParaTabla(pregunta: Pregunta, respuestas: List<Observation>): Double? {
    if (respuestas.any { it.minimo }) return null
    val porClave = respuestas.associateBy { it.character }
    return when (val tipo = pregunta.tipo) {
        is TipoPregunta.ConteoAleta -> {
            val radios = porClave[tipo.aleta.radios]?.value ?: return null
            val espinas = if (tipo.pedirEspinas) porClave[tipo.aleta.espinas]?.value ?: return null else 0.0
            radios + espinas
        }
        else -> porClave[pregunta.clave]?.value
    }
}
