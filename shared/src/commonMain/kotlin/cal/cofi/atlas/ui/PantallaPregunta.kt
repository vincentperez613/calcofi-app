package cal.cofi.atlas.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import cal.cofi.atlas.Ancla
import cal.cofi.atlas.AtlasData
import cal.cofi.atlas.Candidate
import cal.cofi.atlas.Distribucion
import cal.cofi.atlas.ETAPAS_TEMPRANAS
import cal.cofi.atlas.EfectoEnFamilias
import cal.cofi.atlas.EstadoInterrogatorio
import cal.cofi.atlas.Fase
import cal.cofi.atlas.Identification
import cal.cofi.atlas.IdentificationEngine
import cal.cofi.atlas.Observation
import cal.cofi.atlas.PasoInterrogatorio
import cal.cofi.atlas.Pregunta
import cal.cofi.atlas.Stage
import cal.cofi.atlas.TipoPregunta
import cal.cofi.atlas.aletaDe
import cal.cofi.atlas.efectoEnFamilias
import cal.cofi.atlas.evaluarRiesgo
import cal.cofi.atlas.familiasRespaldadas
import cal.cofi.atlas.ordenDeFases
import cal.cofi.atlas.siguientePaso
import cal.cofi.atlas.valorParaTabla
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Segunda pantalla del flujo: el interrogatorio completo, por fases, en el
 * orden de la etapa (Meristica primero, la talla al final; ver
 * ordenDeFases en Interrogatorio.kt). Una pregunta a la vez; cuando ya no
 * queda ninguna util en ninguna fase entrega el resultado via [onTerminar],
 * con la talla que se contesto al final (null si no se midio).
 *
 * Absorbe lo que antes era PantallaFiltroGrueso: los conteos con tabla por
 * familia (miomeros, anal, dorsal) son ahora preguntas "ancla" de la fase
 * Meristica, que se usan en los dos niveles — familia y especie — y se
 * piden UNA sola vez. Conservan lo que el filtro grueso hacia bien: la vista
 * previa de cuantas familias quedan, el aviso cuando ninguna familia
 * compatible tiene especies cargadas, y el de "casi siempre es un error de
 * conteo".
 *
 * Una sola pila de "Atras" para todo: deshace la ultima respuesta aunque eso
 * cruce de una fase a otra. [sesionId] ya existe (App.kt la crea al salir de
 * la captura); cada respuesta se guarda en el momento.
 */
@Composable
fun PantallaPregunta(
    data: AtlasData,
    stage: Stage,
    sesionId: String,
    mesColecta: Int?,
    familyFilter: Set<String>? = null,
    onAtras: () -> Unit,
    onTerminar: (Identification, List<Observation>, familias: Set<String>?, tallaMm: Double?) -> Unit,
    modifier: Modifier = Modifier,
) {
    val ancho = LocalAncho.current
    val dimensiones = LocalDimensiones.current
    val engine = remember(data) { IdentificationEngine(data) }
    val familiasCargadas = remember(data) { data.species.map { it.family }.toSet() }

    var estado by remember(familyFilter) { mutableStateOf(EstadoInterrogatorio(familias = familyFilter)) }
    // Un estado completo por cada respuesta, tomado justo antes de
    // incorporarla: "Atras" restaura el ultimo y el motor recalcula
    // exactamente la misma pregunta. Si no queda nada (primera pregunta),
    // "Atras" vuelve a la captura via onAtras.
    var historial by remember { mutableStateOf<List<EstadoInterrogatorio>>(emptyList()) }
    var pregunta by remember { mutableStateOf<Pregunta?>(null) }
    var plausibles by remember { mutableStateOf<List<Candidate>>(emptyList()) }
    var mostrarIndicador by remember { mutableStateOf(false) }
    var version by remember { mutableStateOf(0) }
    // Respuesta a un ancla que todavia no se aplica porque hay que avisar
    // algo antes (ver AvisoFamilias). Se avisa ANTES de aplicar: despues,
    // el resultado ya perdio el conteo crudo para explicar el porque.
    var pendiente by remember { mutableStateOf<RespuestaPendiente?>(null) }
    // Fuera de key(version): mostrar u ocultar el diagrama vale para todas
    // las preguntas, y se guarda para la proxima vez.
    var mostrarAyuda by remember { mutableStateOf(Preferencias.mostrarAyudaVisual()) }

    // siguientePaso() nunca en la composicion: con el atlas completo son
    // ~230 especies x ~30 caracteres por pregunta, en cada respuesta. Si
    // tarda mas de 150ms se avisa en vez de congelar la UI en silencio.
    LaunchedEffect(version) {
        mostrarIndicador = false
        val avisoLento = launch {
            delay(150)
            mostrarIndicador = true
        }
        val actual = estado
        val paso = withContext(Dispatchers.Default) {
            siguientePaso(engine, stage, actual, REGLAS_APP)
        }
        avisoLento.cancel()
        mostrarIndicador = false

        plausibles = paso.plausibles
        when (paso) {
            is PasoInterrogatorio.Preguntar -> pregunta = paso.pregunta
            is PasoInterrogatorio.Terminar -> {
                pregunta = null
                // La distribucion la marca el tecnico en el resultado; aca
                // todavia nadie la marco.
                val riesgos = paso.identificacion.candidates.take(3).associate {
                    it.species.species to evaluarRiesgo(mesColecta, it.species.lifeHistory, Distribucion.NO_SE)
                }
                Almacen.registrarResultado(sesionId, paso.identificacion, riesgos)
                onTerminar(paso.identificacion, actual.observaciones, actual.familias, actual.tallaMm)
            }
        }
    }

    fun aplicar(p: Pregunta, respuestas: List<Observation>, familias: Set<String>?) {
        for (r in respuestas) Almacen.agregarObservacion(sesionId, r)
        historial = historial + estado
        estado = estado.responder(p, respuestas, familias)
        pendiente = null
        version++
    }

    /** La talla va a su propio campo de la sesion, no a las observaciones. */
    fun aplicarTalla(p: Pregunta, talla: Double?) {
        Almacen.registrarTalla(sesionId, talla)
        historial = historial + estado
        estado = estado.responderTalla(p, talla)
        pendiente = null
        version++
    }

    /**
     * Un ancla primero pasa por la tabla por familia; si el resultado
     * merece un aviso, la respuesta queda pendiente hasta que el tecnico
     * decida. Lo que no es ancla (o no se pudo contar) se aplica directo.
     */
    fun responder(p: Pregunta, respuestas: List<Observation>) {
        val ancla = p.ancla
        val valor = valorParaTabla(p, respuestas)
        val efecto = if (ancla != null && valor != null) {
            efectoEnFamilias(
                data.coarse, ancla.tablaFamilia, valor, estado.familias, familiasCargadas,
                familiasRespaldadas(data.species, ancla, valor),
            )
        } else {
            null
        }
        when {
            efecto == null -> aplicar(p, respuestas, estado.familias)
            efecto.sinFamiliaCompatible || efecto.sinEspeciesCargadas ->
                pendiente = RespuestaPendiente(p, respuestas, efecto)
            else -> aplicar(p, respuestas, efecto.familias)
        }
    }

    fun retroceder() {
        if (pendiente != null) {
            pendiente = null
            return
        }
        val previo = historial.lastOrNull()
        if (previo != null) {
            // Si lo que se deshace es la talla, la sesion tambien la pierde:
            // el historial no puede mostrar una medida que ya no cuenta.
            if (previo.tallaMm != estado.tallaMm) Almacen.registrarTalla(sesionId, previo.tallaMm)
            estado = previo
            historial = historial.dropLast(1)
            version++
        } else {
            onAtras()
        }
    }

    ContenedorPantalla(modifier) {
        IndicadorFases(stage, pregunta?.fase ?: estado.fase ?: ordenDeFases(stage).first(), dimensiones)
        Text("${conteo(plausibles.size, "candidate", "candidates")} remaining", fontSize = dimensiones.tamanoTextoBase)
        BotonSecundario(texto = "Back", onClick = ::retroceder)

        if (mostrarIndicador) {
            IndicadorCalculo(dimensiones)
        }

        val panelPregunta: @Composable () -> Unit = {
            val actual = pregunta
            if (actual != null) {
                // version en la clave: el texto tecleado es de ESTA pregunta;
                // al avanzar o retroceder se empieza en blanco.
                key(version) {
                    PanelPregunta(
                        data = data,
                        stage = stage,
                        pregunta = actual,
                        familiasPrevias = estado.familias,
                        familiasCargadas = familiasCargadas,
                        bloqueado = pendiente != null,
                        dimensiones = dimensiones,
                        onEditar = { pendiente = null },
                        onResponder = { respuestas -> responder(actual, respuestas) },
                        onTalla = { talla -> aplicarTalla(actual, talla) },
                        ayuda = {
                            PanelAyudaVisual(
                                ayuda = ayudaVisual(actual, stage),
                                visible = mostrarAyuda,
                                onVisibleCambia = {
                                    mostrarAyuda = it
                                    Preferencias.guardarAyudaVisual(it)
                                },
                            )
                        },
                    )
                }
                pendiente?.let { p ->
                    AvisoFamilias(
                        pendiente = p,
                        dimensiones = dimensiones,
                        onRevisar = { pendiente = null },
                        onSoloEspecie = { aplicar(p.pregunta, p.respuestas, estado.familias) },
                        onAplicarDeTodosModos = { aplicar(p.pregunta, p.respuestas, p.efecto.familias) },
                    )
                }
            }
        }

        if (ancho == Ancho.AMPLIO) {
            Row(horizontalArrangement = Arrangement.spacedBy(dimensiones.espaciado)) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(dimensiones.espaciado),
                ) { panelPregunta() }
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(dimensiones.espaciado / 2),
                ) { PanelCandidatos(plausibles, dimensiones) }
            }
        } else {
            panelPregunta()
        }
    }
}

private data class RespuestaPendiente(
    val pregunta: Pregunta,
    val respuestas: List<Observation>,
    val efecto: EfectoEnFamilias,
)

// ---------------------------------------------------------------- fases

/**
 * Nombre que ve el tecnico para cada fase. En preflexion los miomeros y la
 * pectoral son las dos mitades de "Meristics"; de flexion en adelante los
 * miomeros van aparte, casi al final.
 */
private fun nombreFase(fase: Fase, stage: Stage): String = when (fase) {
    Fase.ALETAS -> "Meristics"
    Fase.MIOMEROS -> if (ordenDeFases(stage).first() == Fase.MIOMEROS) "Meristics" else "Myomeres"
    Fase.FORMA -> "Body shape"
    Fase.PIGMENTACION -> "Pigmentation"
    Fase.TALLA -> "Body length"
}

/** Las fases visibles de [stage], en orden, con las fases internas que agrupa cada una. */
private fun fasesVisibles(stage: Stage): List<Pair<String, List<Fase>>> {
    val grupos = mutableListOf<Pair<String, MutableList<Fase>>>()
    for (f in ordenDeFases(stage)) {
        val nombre = nombreFase(f, stage)
        val ultimo = grupos.lastOrNull()
        if (ultimo != null && ultimo.first == nombre) {
            ultimo.second.add(f)
        } else {
            grupos.add(nombre to mutableListOf(f))
        }
    }
    return grupos
}

private fun detalleFase(fase: Fase, stage: Stage): String? = when (fase) {
    Fase.MIOMEROS ->
        if (stage in ETAPAS_TEMPRANAS) "Myomeres first."
        else "Myomeres, only if they still separate the remaining candidates."
    Fase.ALETAS ->
        if (stage in ETAPAS_TEMPRANAS) "Pectoral-fin rays, only if they have already formed."
        else "Fin-ray counts first. Myomeres and body length come at the end."
    Fase.TALLA -> "Last step. Optional: it checks the size range of the stage."
    else -> null
}

/**
 * Las fases en una sola linea que se parte sola: con cinco nombres no
 * caben en una fila de telefono, y un Row las cortaria.
 */
@Composable
private fun IndicadorFases(stage: Stage, fase: Fase, dimensiones: Dimensiones) {
    val visibles = fasesVisibles(stage)
    val actual = visibles.indexOfFirst { fase in it.second }
    val colorActual = MaterialTheme.colorScheme.primary
    val colorHecha = MaterialTheme.colorScheme.onSurface
    val colorPendiente = MaterialTheme.colorScheme.outline
    val texto = buildAnnotatedString {
        visibles.forEachIndexed { i, (nombre, _) ->
            if (i > 0) withStyle(SpanStyle(color = colorPendiente)) { append("  ›  ") }
            val estilo = when {
                i == actual -> SpanStyle(color = colorActual, fontWeight = FontWeight.Bold)
                i < actual -> SpanStyle(color = colorHecha)
                else -> SpanStyle(color = colorPendiente)
            }
            withStyle(estilo) { append(nombre) }
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(dimensiones.espaciado / 4)) {
        Text(texto, fontSize = dimensiones.tamanoTextoBase)
        detalleFase(fase, stage)?.let {
            Text(it, fontSize = dimensiones.tamanoTextoBase, fontStyle = FontStyle.Italic)
        }
    }
}

@Composable
private fun IndicadorCalculo(dimensiones: Dimensiones) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(dimensiones.espaciado / 2),
    ) {
        CircularProgressIndicator()
        Text("Calculating...", fontSize = dimensiones.tamanoTextoBase)
    }
}

// ------------------------------------------------------------- preguntas

/**
 * [ayuda] es el diagrama de la pregunta (PanelAyudaVisual): cada panel lo
 * pone justo despues del enunciado, antes de los campos.
 */
@Composable
private fun PanelPregunta(
    data: AtlasData,
    stage: Stage,
    pregunta: Pregunta,
    familiasPrevias: Set<String>?,
    familiasCargadas: Set<String>,
    bloqueado: Boolean,
    dimensiones: Dimensiones,
    onEditar: () -> Unit,
    onResponder: (List<Observation>) -> Unit,
    onTalla: (Double?) -> Unit,
    ayuda: @Composable () -> Unit,
) {
    val noSe = { onResponder(pregunta.clavesPedidas.map { Observation(it) }) }

    Column(verticalArrangement = Arrangement.spacedBy(dimensiones.espaciado)) {
        // La pectoral de una preflexion casi nunca tiene radios todavia: la
        // salida tiene que decirlo, no sonar a "no pude ver".
        val pectoralTemprana = stage in ETAPAS_TEMPRANAS && aletaDe(pregunta.clave)?.id == "pectoral"
        val textoNoSe = if (pectoralTemprana) "No rays yet / not visible" else "Unknown / not visible"
        when (val tipo = pregunta.tipo) {
            TipoPregunta.Talla -> PanelTalla(dimensiones, ayuda, onTalla)
            // Trae su propio dibujo (el mapa de regiones): no usa [ayuda].
            // Saltarla guarda una sola Observation "no se", no una por region.
            is TipoPregunta.Pigmento -> PanelPigmento(
                stage = stage,
                regiones = tipo.regiones,
                dimensiones = dimensiones,
                onResponder = onResponder,
                onNoSe = { onResponder(listOf(Observation(pregunta.clave))) },
            )
            is TipoPregunta.SiNo -> {
                Text(PROMPTS.getValue(pregunta.clave), fontSize = dimensiones.tamanoTextoBase)
                ayuda()
                BotonPrincipal(
                    texto = "Present",
                    onClick = { onResponder(listOf(Observation(pregunta.clave, categorical = tipo.valorSi))) },
                )
                BotonPrincipal(
                    texto = "Absent",
                    onClick = { onResponder(listOf(Observation(pregunta.clave, categorical = tipo.valorNo))) },
                )
                BotonSecundario(texto = "Unknown / not visible", onClick = noSe)
            }
            is TipoPregunta.Opciones -> {
                Text(PROMPTS.getValue(pregunta.clave), fontSize = dimensiones.tamanoTextoBase)
                ayuda()
                SelectorOpciones(
                    clave = pregunta.clave,
                    valores = tipo.valores,
                    onElegir = { onResponder(listOf(Observation(pregunta.clave, categorical = it))) },
                )
                BotonSecundario(texto = "Unknown / not visible", onClick = noSe)
            }
            TipoPregunta.Conteo -> PanelConteo(
                data, pregunta, familiasPrevias, familiasCargadas, bloqueado, dimensiones, onEditar, onResponder, noSe,
                ayuda,
            )
            is TipoPregunta.ConteoAleta -> PanelAleta(
                data, pregunta, tipo, familiasPrevias, familiasCargadas, bloqueado, dimensiones,
                onEditar, onResponder, noSe, textoNoSe,
                prompt = if (pectoralTemprana) PROMPT_PECTORAL_TEMPRANA else PROMPTS_ALETA.getValue(tipo.aleta.id),
                ayuda = ayuda,
            )
        }
    }
}

/**
 * La talla, al final. Decimal, con la misma validacion que tenia en la
 * captura; "no medida" es una respuesta valida y no penaliza a nadie.
 */
@Composable
private fun PanelTalla(dimensiones: Dimensiones, ayuda: @Composable () -> Unit, onTalla: (Double?) -> Unit) {
    var texto by remember { mutableStateOf("") }
    val resultado = validarTalla(texto)
    val valor = (resultado as? ResultadoValidacion.Valido)?.valor

    Text(PROMPT_TALLA, fontSize = dimensiones.tamanoTextoBase)
    Text(AYUDA_TALLA, fontSize = dimensiones.tamanoTextoBase, fontStyle = FontStyle.Italic)
    ayuda()
    CampoNumerico(
        valor = texto,
        onValorCambia = { texto = it },
        etiqueta = "Body length, BL (mm)",
        mensajeError = explicarTalla(resultado),
    )
    BotonPrincipal(texto = "Submit", habilitado = valor != null, onClick = { if (valor != null) onTalla(valor) })
    BotonSecundario(texto = "Not measured / skip", onClick = { onTalla(null) })
}

/**
 * Si la aleta ya termino de formarse. "Still forming" convierte el conteo
 * en un minimo (Observation.minimo): solo descarta a las especies que no
 * llegan a tener tantos radios. Dos botones y no una casilla: se ven igual
 * que el selector de mes y se tocan bien con guantes.
 */
@Composable
private fun SelectorParcial(parcial: Boolean, onCambio: (Boolean) -> Unit, dimensiones: Dimensiones) {
    Column(verticalArrangement = Arrangement.spacedBy(dimensiones.espaciado / 2)) {
        Row(horizontalArrangement = Arrangement.spacedBy(dimensiones.espaciado / 2)) {
            BotonSeleccionable(
                texto = "All rays formed",
                seleccionado = !parcial,
                onClick = { onCambio(false) },
                modifier = Modifier.weight(1f),
            )
            BotonSeleccionable(
                texto = "Still forming",
                seleccionado = parcial,
                onClick = { onCambio(true) },
                modifier = Modifier.weight(1f),
            )
        }
        if (parcial) {
            Text(AYUDA_CONTEO_PARCIAL, fontSize = dimensiones.tamanoTextoBase, fontStyle = FontStyle.Italic)
        }
    }
}

@Composable
private fun PanelConteo(
    data: AtlasData,
    pregunta: Pregunta,
    familiasPrevias: Set<String>?,
    familiasCargadas: Set<String>,
    bloqueado: Boolean,
    dimensiones: Dimensiones,
    onEditar: () -> Unit,
    onResponder: (List<Observation>) -> Unit,
    noSe: () -> Unit,
    ayuda: @Composable () -> Unit,
) {
    var texto by remember { mutableStateOf("") }
    var parcial by remember { mutableStateOf(pregunta.parcialPorDefecto) }
    // Se valida el texto ACTUAL en cada recomposicion, no el ultimo valor
    // que llego a parsear bien.
    val resultado = validarConteo(texto)
    val valor = (resultado as? ResultadoValidacion.Valido)?.valor
    val esParcial = pregunta.admiteParcial && parcial

    Text(PROMPTS.getValue(pregunta.clave), fontSize = dimensiones.tamanoTextoBase)
    ayuda()
    CampoNumerico(
        valor = texto,
        onValorCambia = {
            texto = it
            onEditar()
        },
        etiqueta = "Count",
        mensajeError = explicarConteo(resultado),
    )
    if (pregunta.admiteParcial) {
        SelectorParcial(parcial, { parcial = it; onEditar() }, dimensiones)
    }
    pregunta.ancla?.let { ancla ->
        VistaPreviaFamilias(
            data, ancla, valor.takeUnless { esParcial }, familiasPrevias, familiasCargadas,
            faltaParte = false, parcial = esParcial && valor != null, dimensiones = dimensiones,
        )
    }
    BotonPrincipal(
        texto = "Submit",
        habilitado = valor != null && !bloqueado,
        onClick = { valor?.let { onResponder(listOf(Observation(pregunta.clave, value = it, minimo = esParcial))) } },
    )
    BotonSecundario(texto = "Unknown / not visible", onClick = noSe, habilitado = !bloqueado)
}

/**
 * Espinas y radios blandos de una aleta, en una sola pregunta. Cada campo
 * vacio es "no se" para esa parte: lo que si se conto se compara igual. Solo
 * hace falta uno de los dos para responder.
 */
@Composable
private fun PanelAleta(
    data: AtlasData,
    pregunta: Pregunta,
    tipo: TipoPregunta.ConteoAleta,
    familiasPrevias: Set<String>?,
    familiasCargadas: Set<String>,
    bloqueado: Boolean,
    dimensiones: Dimensiones,
    onEditar: () -> Unit,
    onResponder: (List<Observation>) -> Unit,
    noSe: () -> Unit,
    textoNoSe: String,
    prompt: String,
    ayuda: @Composable () -> Unit,
) {
    val aleta = tipo.aleta
    var textoEspinas by remember { mutableStateOf("") }
    var textoRadios by remember { mutableStateOf("") }
    var parcial by remember { mutableStateOf(pregunta.parcialPorDefecto) }
    val esParcial = pregunta.admiteParcial && parcial
    val resultadoEspinas = validarConteo(textoEspinas)
    val resultadoRadios = validarConteo(textoRadios)

    fun parte(resultado: ResultadoValidacion): Double? = (resultado as? ResultadoValidacion.Valido)?.valor
    fun aceptable(resultado: ResultadoValidacion) =
        resultado is ResultadoValidacion.Valido || resultado == ResultadoValidacion.Vacio

    val espinas = if (tipo.pedirEspinas) parte(resultadoEspinas) else null
    val radios = parte(resultadoRadios)
    val listo = (radios != null || espinas != null) &&
        aceptable(resultadoRadios) && (!tipo.pedirEspinas || aceptable(resultadoEspinas))

    val respuestas = buildList {
        if (tipo.pedirEspinas) add(Observation(aleta.espinas, value = espinas, minimo = esParcial && espinas != null))
        add(Observation(aleta.radios, value = radios, minimo = esParcial && radios != null))
    }

    Text(prompt, fontSize = dimensiones.tamanoTextoBase)
    if (tipo.pedirEspinas) {
        Text(AYUDA_ESPINAS_Y_RADIOS, fontSize = dimensiones.tamanoTextoBase, fontStyle = FontStyle.Italic)
    }
    ayuda()
    if (tipo.pedirEspinas) {
        CampoNumerico(
            valor = textoEspinas,
            onValorCambia = {
                textoEspinas = it
                onEditar()
            },
            etiqueta = "Spines",
            mensajeError = explicarConteo(resultadoEspinas),
        )
    }
    CampoNumerico(
        valor = textoRadios,
        onValorCambia = {
            textoRadios = it
            onEditar()
        },
        etiqueta = "Soft rays",
        mensajeError = explicarConteo(resultadoRadios),
    )
    if (pregunta.admiteParcial) {
        SelectorParcial(parcial, { parcial = it; onEditar() }, dimensiones)
    }
    pregunta.ancla?.let { ancla ->
        val total = valorParaTabla(pregunta, respuestas)
        val algoContado = espinas != null || radios != null
        VistaPreviaFamilias(
            data, ancla, total, familiasPrevias, familiasCargadas,
            faltaParte = total == null && algoContado && !esParcial,
            parcial = esParcial && algoContado,
            dimensiones = dimensiones,
        )
    }
    BotonPrincipal(
        texto = "Submit",
        habilitado = listo && !bloqueado,
        onClick = { if (listo) onResponder(respuestas) },
    )
    BotonSecundario(texto = textoNoSe, onClick = noSe, habilitado = !bloqueado)
}

/**
 * Cuantas familias quedarian con el numero que se esta tecleando. Con
 * debounce: sin el, cada digito dispara un recorrido de las ~170 familias
 * mientras el tecnico todavia esta escribiendo. Corre en Dispatchers.Default.
 */
@OptIn(FlowPreview::class)
@Composable
private fun VistaPreviaFamilias(
    data: AtlasData,
    ancla: Ancla,
    valor: Double?,
    familiasPrevias: Set<String>?,
    familiasCargadas: Set<String>,
    faltaParte: Boolean,
    dimensiones: Dimensiones,
    parcial: Boolean = false,
) {
    var efecto by remember { mutableStateOf<EfectoEnFamilias?>(null) }
    val valorActual by rememberUpdatedState(valor)

    LaunchedEffect(ancla) {
        snapshotFlow { valorActual }
            .debounce(300)
            .collectLatest { v ->
                efecto = v?.let {
                    withContext(Dispatchers.Default) {
                        efectoEnFamilias(
                            data.coarse, ancla.tablaFamilia, it, familiasPrevias, familiasCargadas,
                            familiasRespaldadas(data.species, ancla, it),
                        )
                    }
                }
            }
    }

    if (parcial) {
        Text(
            "A count from a fin that is still forming does not filter families: it is compared " +
                "against species ranges as a minimum.",
            fontSize = dimensiones.tamanoTextoBase,
            fontStyle = FontStyle.Italic,
        )
        return
    }
    if (faltaParte) {
        Text(
            "Filtering by family needs both counts (spines and soft rays). " +
                "With only one, it is compared against species ranges only.",
            fontSize = dimensiones.tamanoTextoBase,
            fontStyle = FontStyle.Italic,
        )
        return
    }
    val e = efecto ?: return
    if (valor == null) return
    val ademas = buildList {
        if (e.noListadasConservadas.isNotEmpty()) {
            add("${conteo(e.noListadasConservadas.size, "loaded family", "loaded families")} not listed in the family table")
        }
        if (e.respaldadasPorFicha.isNotEmpty()) {
            add("${conteo(e.respaldadasPorFicha.size, "family", "families")} outside the table whose species ranges admit this count")
        }
    }
    Text(
        "With this count, ${conteo(e.deLaTabla.size, "family", "families")} would remain, " +
            "${e.conEspeciesCargadas.size} of them with species loaded." +
            if (ademas.isNotEmpty()) " Also still in play: ${ademas.joinToString("; ")}." else "",
        fontSize = dimensiones.tamanoTextoBase,
    )
}

@Composable
private fun AvisoFamilias(
    pendiente: RespuestaPendiente,
    dimensiones: Dimensiones,
    onRevisar: () -> Unit,
    onSoloEspecie: () -> Unit,
    onAplicarDeTodosModos: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(dimensiones.espaciado)) {
        if (pendiente.efecto.sinFamiliaCompatible) {
            Text(
                "No family is compatible with this count. This is almost always a counting " +
                    "error, not an unknown species.",
                fontSize = dimensiones.tamanoTextoBase,
                color = MaterialTheme.colorScheme.error,
            )
            BotonPrincipal(texto = "Recheck the count", onClick = onRevisar)
            // El conteo crudo nunca se pierde: si el tecnico esta seguro, se
            // guarda y se compara contra las especies, solo que no filtra
            // familias.
            BotonSecundario(texto = "Use it without the family filter", onClick = onSoloEspecie)
        } else {
            // Las familias que quedan SI existen, pero ninguna tiene especies
            // en species.json todavia.
            Text(
                "None of the compatible families has species in this version of the app. " +
                    "You can continue without this filter or recheck the count.",
                fontSize = dimensiones.tamanoTextoBase,
                color = MaterialTheme.colorScheme.error,
            )
            BotonPrincipal(texto = "Skip this filter", onClick = onSoloEspecie)
            BotonSecundario(texto = "Apply anyway", onClick = onAplicarDeTodosModos)
            BotonSecundario(texto = "Recheck the count", onClick = onRevisar)
        }
    }
}

// --------------------------------------------------------------- opciones

/**
 * Dibujo de cada opcion categorica, por (caracter, valor). Una opcion sin
 * dibujo muestra el espacio reservado ([DibujoPendiente]).
 */
val DIBUJOS_OPCION: Map<Pair<String, String>, @Composable (Color, Modifier) -> Unit> = mapOf(
    ("gut_length" to "short") to { color, mod -> DibujoIntestino(color, mod, fraccionAno = 0.33f) },
    ("gut_length" to "long") to { color, mod -> DibujoIntestino(color, mod, fraccionAno = 0.72f) },
)

/**
 * Larva de perfil, de punta a punta del dibujo: contorno, ojo, el intestino
 * a lo largo del borde ventral hasta el ano (el punto) y la mitad del cuerpo
 * marcada con una linea punteada, que es contra lo que se compara.
 */
@Composable
private fun DibujoIntestino(color: Color, modifier: Modifier = Modifier, fraccionAno: Float) {
    Canvas(modifier = modifier) {
        if (size.minDimension <= 0f) return@Canvas
        val w = size.width
        val h = size.height
        val grosor = size.minDimension * 0.035f
        val hocico = 0.04f
        val cola = 0.96f
        // Borde ventral: de la garganta (x=0.2, y=0.68) a la cola (x=0.96, y=0.54).
        fun ventral(x: Float) = 0.68f - (x - 0.2f) / (cola - 0.2f) * 0.14f

        val cuerpo = Path().apply {
            moveTo(w * hocico, h * 0.5f)
            quadraticTo(w * 0.06f, h * 0.3f, w * 0.2f, h * 0.32f)
            lineTo(w * cola, h * 0.46f)
            lineTo(w * cola, h * 0.54f)
            lineTo(w * 0.2f, h * ventral(0.2f))
            quadraticTo(w * 0.06f, h * 0.7f, w * hocico, h * 0.5f)
            close()
        }
        drawPath(cuerpo, color, style = Stroke(width = grosor, join = StrokeJoin.Round))
        drawCircle(color, radius = size.minDimension * 0.045f, center = Offset(w * 0.11f, h * 0.45f))

        val ano = hocico + (cola - hocico) * fraccionAno
        drawLine(
            color,
            Offset(w * 0.17f, h * (ventral(0.17f) - 0.06f)),
            Offset(w * ano, h * (ventral(ano) - 0.04f)),
            strokeWidth = grosor * 2.2f,
            cap = StrokeCap.Round,
        )
        drawCircle(color, radius = grosor * 1.8f, center = Offset(w * ano, h * ventral(ano)))

        drawLine(
            color.copy(alpha = 0.55f),
            Offset(w * 0.5f, h * 0.18f),
            Offset(w * 0.5f, h * 0.82f),
            strokeWidth = grosor,
            pathEffect = PathEffect.dashPathEffect(floatArrayOf(grosor * 2f, grosor * 2f)),
        )
    }
}

@Composable
private fun SelectorOpciones(clave: String, valores: List<String>, onElegir: (String) -> Unit) {
    val ancho = LocalAncho.current
    val dimensiones = LocalDimensiones.current
    val etiquetas = OPCIONES_CATEGORICAS[clave].orEmpty().associate { it.valor to it.texto }
    val porFila = if (ancho == Ancho.COMPACTO) 2 else 3

    Column(verticalArrangement = Arrangement.spacedBy(dimensiones.espaciado)) {
        for (fila in valores.chunked(porFila)) {
            Row(horizontalArrangement = Arrangement.spacedBy(dimensiones.espaciado)) {
                for (valor in fila) {
                    TarjetaIlustrada(
                        texto = etiquetas[valor] ?: valor,
                        seleccionada = false,
                        onClick = { onElegir(valor) },
                        dibujo = DIBUJOS_OPCION[clave to valor] ?: { color, mod -> DibujoPendiente(color, mod) },
                        modifier = Modifier.weight(1f),
                    )
                }
                // Relleno para que la ultima fila no estire sus tarjetas.
                repeat(porFila - fila.size) {
                    Column(Modifier.weight(1f)) {}
                }
            }
        }
    }
}

/** Marco punteado: el lugar donde va el dibujo de una opcion que todavia no lo tiene. */
@Composable
private fun DibujoPendiente(color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        // Con la pantalla oculta (Box de 0dp en FlujoAnalisis) el lienzo mide
        // 0: el punteado quedaria con intervalos de 0, que Skia rechaza y en
        // escritorio revienta con "Can't wrap nullptr".
        if (size.minDimension <= 0f) return@Canvas
        val grosor = size.minDimension * 0.03f
        drawRoundRect(
            color = color.copy(alpha = 0.4f),
            cornerRadius = CornerRadius(size.minDimension * 0.1f),
            style = Stroke(width = grosor, pathEffect = PathEffect.dashPathEffect(floatArrayOf(grosor * 3, grosor * 3))),
        )
    }
}

// ------------------------------------------------------------- candidatos

/** Con el atlas completo pueden quedar cientos: se listan los primeros y se dice cuantos faltan. */
private const val CANDIDATOS_VISIBLES = 15

@Composable
private fun PanelCandidatos(plausibles: List<Candidate>, dimensiones: Dimensiones) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(dimensiones.espaciado / 2),
    ) {
        Text("Candidates", fontSize = dimensiones.tamanoTextoTitulo, fontWeight = FontWeight.Bold)
        // plausibles ya viene ordenado por score descendente (IdentificationEngine.rank).
        for (c in plausibles.take(CANDIDATOS_VISIBLES)) {
            Text(
                "${c.species.species} — ${(c.score * 100).toInt()}%",
                fontSize = dimensiones.tamanoTextoBase,
            )
        }
        if (plausibles.size > CANDIDATOS_VISIBLES) {
            Text(
                "and ${plausibles.size - CANDIDATOS_VISIBLES} more",
                fontSize = dimensiones.tamanoTextoBase,
                fontStyle = FontStyle.Italic,
            )
        }
    }
}
