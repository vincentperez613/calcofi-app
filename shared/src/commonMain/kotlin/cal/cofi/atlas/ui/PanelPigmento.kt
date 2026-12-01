package cal.cofi.atlas.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cal.cofi.atlas.Observation
import cal.cofi.atlas.PIGMENTO_PRESENTE
import cal.cofi.atlas.RegionPigmento
import cal.cofi.atlas.Stage
import calcofilarvas.shared.generated.resources.Res
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * La pregunta de pigmento por regiones (TipoPregunta.Pigmento): un mapa de
 * la larva con las regiones dibujadas encima, y la misma lista como botones.
 * Las dos cosas marcan lo mismo; el mapa sirve para ver DONDE cae cada
 * region y la lista para tocarla con guantes (en un telefono el mapa de
 * preflexion es angosto y las bandas del intestino quedan finas).
 *
 * Los poligonos vienen de regiones_mapa.json, que genera help_figures.py
 * (REGIONES_MAPA) junto con las figuras limpias.
 */

// ------------------------------------------------------------------- datos

@Serializable
private data class MapaDto(val ancho: Int, val alto: Int, val regiones: List<RegionMapaDto>)

@Serializable
private data class RegionMapaDto(val id: String, val poligonos: List<List<List<Float>>>)

/** Una figura sin rotulos y sus regiones, en fracciones (0..1) de la imagen. */
internal class MapaRegiones(
    val archivo: String,
    val figura: Figura,
    val proporcion: Float,
    /** En el orden en que se prueba un toque: lo chico antes que lo que lo rodea. */
    val regiones: List<Pair<RegionPigmento, List<List<Offset>>>>,
) {
    fun regionEn(x: Float, y: Float, ofrecidas: Collection<RegionPigmento>): RegionPigmento? =
        regiones.firstOrNull { (r, pols) -> r in ofrecidas && pols.any { contiene(it, x, y) } }?.first
}

/** Punto en poligono, por cruce de rayos. */
internal fun contiene(pol: List<Offset>, x: Float, y: Float): Boolean {
    var dentro = false
    var j = pol.lastIndex
    for (i in pol.indices) {
        val a = pol[i]
        val b = pol[j]
        if ((a.y > y) != (b.y > y) && x < (b.x - a.x) * (y - a.y) / (b.y - a.y) + a.x) dentro = !dentro
        j = i
    }
    return dentro
}

/**
 * Hasta flexion la larva de la Fig. 5D (con membrana embrionaria y los
 * esbozos de aletas); de postflexion en adelante la de la Fig. 6.
 */
internal fun archivoMapa(stage: Stage): Pair<String, Figura> =
    if (stage in setOf(Stage.EGG, Stage.YS, Stage.PRF, Stage.F)) "ayuda_5d_regiones.webp" to Figura.INTRO_5D
    else "ayuda_6_regiones.webp" to Figura.INTRO_6

private val jsonMapa = Json { ignoreUnknownKeys = true }

/** El contenido de regiones_mapa.json, leido una sola vez (son 5 KB). Solo desde el hilo principal. */
private var mapaLeido: String? = null

private suspend fun cargarMapa(stage: Stage): MapaRegiones {
    val texto = mapaLeido ?: withContext(Dispatchers.Default) {
        Res.readBytes("files/figures/ayuda/regiones_mapa.json").decodeToString()
    }.also { mapaLeido = it }
    return mapaDesdeJson(texto, stage)
}

/** El mapa de [stage] a partir del contenido de regiones_mapa.json. */
internal fun mapaDesdeJson(texto: String, stage: Stage): MapaRegiones {
    val (archivo, figura) = archivoMapa(stage)
    val dto = jsonMapa.decodeFromString<Map<String, MapaDto>>(texto)[archivo]
        ?: error("regiones_mapa.json no trae $archivo")
    return MapaRegiones(
        archivo = archivo,
        figura = figura,
        proporcion = dto.ancho.toFloat() / dto.alto,
        regiones = dto.regiones.mapNotNull { r ->
            RegionPigmento.deId(r.id)?.let { region ->
                region to r.poligonos.map { pol -> pol.map { Offset(it[0], it[1]) } }
            }
        },
    )
}

// ---------------------------------------------------------------------- UI

/**
 * [onResponder] recibe una Observation "present" por region marcada; las
 * demas no se mandan (quedan como "no se"). [onNoSe] es no haber revisado
 * el pigmento.
 */
@Composable
internal fun PanelPigmento(
    stage: Stage,
    regiones: List<RegionPigmento>,
    dimensiones: Dimensiones,
    onResponder: (List<Observation>) -> Unit,
    onNoSe: () -> Unit,
) {
    val ancho = LocalAncho.current
    var marcadas by remember { mutableStateOf(emptySet<RegionPigmento>()) }
    fun alternar(r: RegionPigmento) {
        marcadas = if (r in marcadas) marcadas - r else marcadas + r
    }

    Text(PROMPT_PIGMENTO, fontSize = dimensiones.tamanoTextoBase)
    Text(AYUDA_PIGMENTO, fontSize = dimensiones.tamanoTextoBase, fontStyle = FontStyle.Italic)

    MapaPigmento(stage, regiones, marcadas, onTocar = ::alternar)

    val porFila = if (ancho == Ancho.COMPACTO) 2 else 3
    Column(verticalArrangement = Arrangement.spacedBy(dimensiones.espaciado / 2)) {
        for (fila in regiones.chunked(porFila)) {
            Row(horizontalArrangement = Arrangement.spacedBy(dimensiones.espaciado / 2)) {
                for (r in fila) {
                    BotonSeleccionable(
                        texto = nombreRegion(r),
                        seleccionado = r in marcadas,
                        onClick = { alternar(r) },
                        modifier = Modifier.weight(1f),
                    )
                }
                repeat(porFila - fila.size) { Box(Modifier.weight(1f)) }
            }
        }
    }
    BotonPrincipal(
        texto = if (marcadas.isEmpty()) "Submit" else "Submit (${conteo(marcadas.size, "region", "regions")})",
        habilitado = marcadas.isNotEmpty(),
        onClick = {
            onResponder(
                regiones.filter { it in marcadas }.map { Observation(it.clave, categorical = PIGMENTO_PRESENTE) },
            )
        },
    )
    BotonSecundario(texto = "Not checked / skip", onClick = onNoSe)
}

private sealed interface EstadoMapa {
    data object Cargando : EstadoMapa
    data class Listo(val mapa: MapaRegiones, val imagen: ImageBitmap) : EstadoMapa
    data class Error(val mensaje: String) : EstadoMapa
}

/**
 * La larva con las regiones de la etapa: todas con un borde tenue, las
 * marcadas rellenas y con su nombre. Tocar una region la marca o desmarca.
 */
@Composable
private fun MapaPigmento(
    stage: Stage,
    ofrecidas: List<RegionPigmento>,
    marcadas: Set<RegionPigmento>,
    onTocar: (RegionPigmento) -> Unit,
) {
    val dimensiones = LocalDimensiones.current
    var estado by remember(stage) { mutableStateOf<EstadoMapa>(EstadoMapa.Cargando) }
    LaunchedEffect(stage) {
        estado = try {
            val mapa = cargarMapa(stage)
            EstadoMapa.Listo(mapa, cargarImagenAyuda(mapa.archivo))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            EstadoMapa.Error(e.message ?: "unknown error")
        }
    }

    val papel = MaterialTheme.colorScheme.background
    val tinta = MaterialTheme.colorScheme.onBackground
    val resalte = MaterialTheme.colorScheme.primary
    val filtro = remember(papel, tinta) { filtroLamina(papel, tinta) }
    val medidor = rememberTextMeasurer()
    val forma = RoundedCornerShape(dimensiones.espaciado / 2)

    when (val actual = estado) {
        EstadoMapa.Cargando -> Box(
            Modifier.fillMaxWidth().aspectRatio(3f).clip(forma).background(MaterialTheme.colorScheme.surfaceVariant),
        )
        is EstadoMapa.Error -> Text(
            "Could not load the region map: ${actual.mensaje}",
            color = MaterialTheme.colorScheme.error,
            fontSize = dimensiones.tamanoTextoBase,
        )
        is EstadoMapa.Listo -> {
            val mapa = actual.mapa
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(mapa.proporcion)
                    .clip(forma)
                    .border(1.dp, MaterialTheme.colorScheme.outline, forma)
                    .background(papel)
                    .pointerInput(mapa, ofrecidas) {
                        detectTapGestures { p ->
                            mapa.regionEn(p.x / size.width, p.y / size.height, ofrecidas)?.let(onTocar)
                        }
                    },
            ) {
                Image(
                    bitmap = actual.imagen,
                    contentDescription = "Larva with pigment regions",
                    contentScale = ContentScale.FillBounds,
                    colorFilter = filtro,
                    modifier = Modifier.fillMaxSize(),
                )
                Canvas(Modifier.fillMaxSize()) {
                    if (size.minDimension <= 0f) return@Canvas
                    fun camino(pol: List<Offset>) = Path().apply {
                        pol.forEachIndexed { i, o ->
                            val x = o.x * size.width
                            val y = o.y * size.height
                            if (i == 0) moveTo(x, y) else lineTo(x, y)
                        }
                        close()
                    }
                    // Al reves del orden de toque: lo chico queda dibujado encima.
                    for ((r, pols) in mapa.regiones.asReversed()) {
                        if (r !in ofrecidas) continue
                        val marcada = r in marcadas
                        for (pol in pols) {
                            val p = camino(pol)
                            if (marcada) drawPath(p, resalte.copy(alpha = 0.35f))
                            drawPath(
                                p,
                                resalte.copy(alpha = if (marcada) 0.9f else 0.3f),
                                style = Stroke(width = (if (marcada) 2 else 1).dp.toPx()),
                            )
                        }
                    }
                    // El nombre de cada marcada, sobre el centro de su primer poligono.
                    val estilo = TextStyle(fontSize = 11.sp, fontWeight = FontWeight.Bold, color = tinta)
                    for ((r, pols) in mapa.regiones) {
                        if (r !in marcadas) continue
                        val pol = pols.first()
                        val cx = pol.sumOf { it.x.toDouble() }.toFloat() / pol.size * size.width
                        val cy = pol.sumOf { it.y.toDouble() }.toFloat() / pol.size * size.height
                        val texto = medidor.measure(nombreRegion(r), estilo)
                        val origen = Offset(cx - texto.size.width / 2f, cy - texto.size.height / 2f)
                        drawRect(papel.copy(alpha = 0.8f), origen, Size(texto.size.width.toFloat(), texto.size.height.toFloat()))
                        drawText(texto, topLeft = origen)
                    }
                }
            }
            Text(
                mapa.figura.credito,
                fontSize = dimensiones.tamanoTextoBase * 0.8f,
                fontStyle = FontStyle.Italic,
            )
        }
    }
}
