package cal.cofi.atlas.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import cal.cofi.atlas.Pregunta
import cal.cofi.atlas.Stage
import cal.cofi.atlas.TipoPregunta
import calcofilarvas.shared.generated.resources.Res
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.jetbrains.compose.resources.decodeToImageBitmap

/**
 * Ayuda visual de las preguntas: un diagrama rotulado de la Introduccion del
 * atlas con SOLO los rotulos que importan para la pregunta. Los demas
 * (con sus lineas guia y cotas) se borraron del dibujo, en vez de dejarlos y
 * resaltar los que si: el tecnico no tiene que buscar entre veinte rotulos.
 *
 * Las versiones las genera help_figures.py en el pipeline, a partir de las
 * Figuras Intro 5C, 5D y 6. Ahi esta la geometria de cada rotulo y que
 * conserva cada version; para cambiar que muestra una pregunta se edita
 * VARIANTES alla, se regeneran los webp y se ajusta [AyudaVisual] aca.
 * No hay un mapa de regiones de pigmento en el atlas: la 5C es la base si
 * algun dia se dibuja uno.
 */

/** La figura del atlas de la que sale cada version, con su credito. */
enum class Figura(val credito: String) {
    INTRO_5C("Adapted from CalCOFI Atlas 33, Fig. Intro. 5C (after Fahay 1983)."),
    INTRO_5D("Adapted from CalCOFI Atlas 33, Fig. Intro. 5D (original illustration by W. Watson)."),
    INTRO_6("Adapted from CalCOFI Atlas 33, Fig. Intro. 6 (original illustration by W. Watson)."),
}

/**
 * Una version de una figura con los rotulos de una pregunta. [ancho] y
 * [alto] son los del webp (cada version esta recortada a lo que quedo
 * dibujado): reservan el lugar mientras carga, y AyudaVisualTest los
 * compara con el archivo para que no se desfasen si se regenera.
 */
enum class AyudaVisual(
    val archivo: String,
    val figura: Figura,
    val descripcion: String,
    val ancho: Int,
    val alto: Int,
) {
    INTESTINO("ayuda_5c_intestino.webp", Figura.INTRO_5C, "Preflexion larva: parts of the gut", 1321, 377),
    MIOMEROS("ayuda_5d_miomeros.webp", Figura.INTRO_5D, "Preflexion larva: myomeres", 1477, 437),
    LARGO_PREANAL(
        "ayuda_5d_largo_preanal.webp", Figura.INTRO_5D, "Preflexion larva: preanal length and body length", 1477, 690,
    ),
    TALLA_NOTOCORDIO("ayuda_5d_talla.webp", Figura.INTRO_5D, "Preflexion larva: body length", 1477, 690),
    PECTORAL("ayuda_5d_pectoral.webp", Figura.INTRO_5D, "Preflexion larva: pectoral fin", 1477, 494),
    TALLA_ESTANDAR("ayuda_6_talla.webp", Figura.INTRO_6, "Postflexion larva: standard length", 1272, 864),
    DORSAL("ayuda_6_dorsal.webp", Figura.INTRO_6, "Postflexion larva: dorsal fin", 1272, 776),
    DORSAL_ESPINAS(
        "ayuda_6_dorsal_espinas.webp", Figura.INTRO_6, "Postflexion larva: dorsal fin, spines and soft rays", 1272, 776,
    ),
    ANAL("ayuda_6_anal.webp", Figura.INTRO_6, "Postflexion larva: anal fin", 1272, 735),
    ANAL_ESPINAS(
        "ayuda_6_anal_espinas.webp", Figura.INTRO_6, "Postflexion larva: anal fin, with spines and soft rays", 1272, 735,
    ),
    PELVICA("ayuda_6_pelvica.webp", Figura.INTRO_6, "Postflexion larva: pelvic fin", 1272, 677),
    CAUDAL("ayuda_6_caudal.webp", Figura.INTRO_6, "Postflexion larva: caudal-fin rays", 1407, 702),
    BRANQUIOSTEGOS("ayuda_6_branquiostegos.webp", Figura.INTRO_6, "Postflexion larva: branchiostegal rays", 1329, 677),
    INSERCION_DORSAL(
        "ayuda_6_insercion_dorsal.webp", Figura.INTRO_6, "Postflexion larva: dorsal and anal fins", 1272, 834,
    ),
    ;

    val proporcion: Float get() = ancho.toFloat() / alto
}

/**
 * Por clave canonica (la de [Pregunta.clave]). Las aletas y la talla no van
 * aca: dependen de la aleta, de si se piden espinas y de la etapa, ver
 * [ayudaVisual].
 *
 * Sin diagrama, a proposito: vertebras (son internas, no se ven en el
 * dibujo) y pinulas (la Fig. 6 no tiene). Mejor nada que un dibujo que no
 * muestra lo que se pide.
 */
private val AYUDA_POR_CLAVE: Map<String, AyudaVisual> = mapOf(
    "gut_length" to AyudaVisual.LARGO_PREANAL,
    "myomeres_total" to AyudaVisual.MIOMEROS,
    "myomeres_preanal" to AyudaVisual.MIOMEROS,
    "hindgut_pigment" to AyudaVisual.INTESTINO,
    "D_insertion_over_A_ray" to AyudaVisual.INSERCION_DORSAL,
    "Caudal: Total" to AyudaVisual.CAUDAL,
    "Branchiostegals" to AyudaVisual.BRANQUIOSTEGOS,
)

/**
 * Etapas en que la talla es el largo del notocordio (hasta su punta, Fig. 5D);
 * de postflexion en adelante es el largo estandar (Fig. 6). Es lo mismo que
 * dice AYUDA_TALLA.
 */
private val TALLA_HASTA_NOTOCORDIO: Set<Stage> = setOf(Stage.EGG, Stage.YS, Stage.PRF, Stage.F)

/**
 * El diagrama de [pregunta] en [stage], o null si ninguno la ilustra.
 *
 * "Spines" y "Soft rays" estan rotulados en la dorsal de la Fig. 6; para la
 * anal sirven de ejemplo. Solo aparecen si se piden las espinas, que es
 * cuando la pregunta explica espinas contra radios blandos.
 */
fun ayudaVisual(pregunta: Pregunta, stage: Stage): AyudaVisual? = when (val tipo = pregunta.tipo) {
    TipoPregunta.Talla ->
        if (stage in TALLA_HASTA_NOTOCORDIO) AyudaVisual.TALLA_NOTOCORDIO else AyudaVisual.TALLA_ESTANDAR

    // La Fig. 6 no rotula la pectoral: en toda etapa se usa la de preflexion.
    is TipoPregunta.ConteoAleta -> when (tipo.aleta.id) {
        "pectoral" -> AyudaVisual.PECTORAL
        "dorsal" -> if (tipo.pedirEspinas) AyudaVisual.DORSAL_ESPINAS else AyudaVisual.DORSAL
        "anal" -> if (tipo.pedirEspinas) AyudaVisual.ANAL_ESPINAS else AyudaVisual.ANAL
        "pelvica" -> AyudaVisual.PELVICA
        else -> null
    }

    else -> AYUDA_POR_CLAVE[pregunta.clave]
}

// ----------------------------------------------------------------------- UI

/**
 * La ayuda dentro de una pregunta: el diagrama, que se toca para verlo en
 * grande, con su credito. [visible] es la preferencia del tecnico
 * ([Preferencias.mostrarAyudaVisual]); oculta, queda solo el boton para
 * volver a mostrarla. Sin diagrama para la pregunta no se dibuja nada.
 */
@Composable
fun PanelAyudaVisual(ayuda: AyudaVisual?, visible: Boolean, onVisibleCambia: (Boolean) -> Unit) {
    if (ayuda == null) return
    val dimensiones = LocalDimensiones.current
    if (!visible) {
        BotonSecundario(texto = "Show diagram", onClick = { onVisibleCambia(true) })
        return
    }
    var ampliado by remember(ayuda) { mutableStateOf(false) }
    val forma = RoundedCornerShape(dimensiones.espaciado / 2)

    Column(verticalArrangement = Arrangement.spacedBy(dimensiones.espaciado / 2)) {
        Diagrama(
            ayuda = ayuda,
            modifier = Modifier
                .fillMaxWidth()
                .clip(forma)
                .border(1.dp, MaterialTheme.colorScheme.outline, forma)
                .clickable { ampliado = true },
        )
        Text(
            "Tap the diagram to enlarge it. ${ayuda.figura.credito}",
            fontSize = dimensiones.tamanoTextoBase * 0.8f,
            fontStyle = FontStyle.Italic,
        )
        BotonSecundario(texto = "Hide diagrams", onClick = { onVisibleCambia(false) })
    }
    if (ampliado) {
        VisorDiagrama(ayuda, onCerrar = { ampliado = false })
    }
}

private const val ZOOM_MAXIMO = 5f
private const val PASO_ZOOM = 1.5f

/**
 * El diagrama a pantalla completa. Pellizcar o los botones hacen zoom (en
 * escritorio no hay pellizco); arrastrar lo mueve, sin dejar que se salga
 * del todo de la vista.
 */
@Composable
private fun VisorDiagrama(ayuda: AyudaVisual, onCerrar: () -> Unit) {
    val dimensiones = LocalDimensiones.current
    var escala by remember { mutableStateOf(1f) }
    var desplazamiento by remember { mutableStateOf(Offset.Zero) }
    var tamano by remember { mutableStateOf(IntSize.Zero) }

    // Con escala e, el dibujo sobresale (e - 1) / 2 de su tamano por cada
    // lado: hasta ahi se puede mover.
    fun limitar(o: Offset, e: Float): Offset {
        val mx = (e - 1f) * tamano.width / 2f
        val my = (e - 1f) * tamano.height / 2f
        return Offset(o.x.coerceIn(-mx, mx), o.y.coerceIn(-my, my))
    }

    fun cambiarZoom(e: Float) {
        escala = e.coerceIn(1f, ZOOM_MAXIMO)
        desplazamiento = limitar(desplazamiento, escala)
    }

    val gestos = rememberTransformableState { cambio, arrastre, _ ->
        cambiarZoom(escala * cambio)
        desplazamiento = limitar(desplazamiento + arrastre, escala)
    }

    Dialog(onDismissRequest = onCerrar, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Column(
                modifier = Modifier.fillMaxSize().padding(dimensiones.espaciado),
                verticalArrangement = Arrangement.spacedBy(dimensiones.espaciado),
            ) {
                Text(ayuda.descripcion, fontSize = dimensiones.tamanoTextoBase, fontWeight = FontWeight.Bold)
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .clipToBounds()
                        .transformable(gestos),
                    contentAlignment = Alignment.Center,
                ) {
                    // Sin fillMaxWidth: aspectRatio elige el tamano mas grande
                    // que entra, sea el ancho o el alto lo que limita.
                    Diagrama(
                        ayuda = ayuda,
                        modifier = Modifier
                            .onSizeChanged { tamano = it }
                            .graphicsLayer {
                                scaleX = escala
                                scaleY = escala
                                translationX = desplazamiento.x
                                translationY = desplazamiento.y
                            },
                    )
                }
                Text(
                    "Pinch or use the buttons to zoom; drag to move around. ${ayuda.figura.credito}",
                    fontSize = dimensiones.tamanoTextoBase * 0.8f,
                    fontStyle = FontStyle.Italic,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(dimensiones.espaciado)) {
                    BotonSecundario(
                        texto = "Zoom out",
                        onClick = { cambiarZoom(escala / PASO_ZOOM) },
                        habilitado = escala > 1f,
                        modifier = Modifier.weight(1f),
                    )
                    BotonSecundario(
                        texto = "Zoom in",
                        onClick = { cambiarZoom(escala * PASO_ZOOM) },
                        habilitado = escala < ZOOM_MAXIMO,
                        modifier = Modifier.weight(1f),
                    )
                }
                BotonPrincipal(texto = "Close", onClick = onCerrar)
            }
        }
    }
}

/**
 * El diagrama en su proporcion. Pasa por [filtroLamina] como las laminas:
 * en modo oscuro sale invertido, del color de la pantalla.
 */
@Composable
private fun Diagrama(ayuda: AyudaVisual, modifier: Modifier = Modifier) {
    var estado by remember(ayuda) {
        mutableStateOf(CacheDiagramas.obtener(ayuda.archivo)?.let { EstadoDiagrama.Listo(it) } ?: EstadoDiagrama.Cargando)
    }
    val papel = MaterialTheme.colorScheme.background
    val tinta = MaterialTheme.colorScheme.onBackground
    val filtro = remember(papel, tinta) { filtroLamina(papel, tinta) }

    LaunchedEffect(ayuda) {
        if (estado is EstadoDiagrama.Listo) return@LaunchedEffect
        estado = try {
            EstadoDiagrama.Listo(cargarImagenAyuda(ayuda.archivo))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            EstadoDiagrama.Error(e.message ?: "unknown error")
        }
    }

    Box(modifier = modifier.aspectRatio(ayuda.proporcion).background(papel)) {
        when (val actual = estado) {
            EstadoDiagrama.Cargando -> Unit
            is EstadoDiagrama.Error -> Text(
                "Could not load the diagram: ${actual.mensaje}",
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.align(Alignment.Center).padding(8.dp),
            )
            is EstadoDiagrama.Listo -> Image(
                bitmap = actual.bitmap,
                contentDescription = ayuda.descripcion,
                contentScale = ContentScale.Fit,
                colorFilter = filtro,
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}

private sealed interface EstadoDiagrama {
    data object Cargando : EstadoDiagrama
    data class Listo(val bitmap: ImageBitmap) : EstadoDiagrama
    data class Error(val mensaje: String) : EstadoDiagrama
}

/**
 * Las ultimas imagenes de files/figures/ayuda decodificadas, por archivo.
 * Son ~16 de ~1400x700 (unos 4 MB cada una ya en memoria), asi que no se
 * guardan todas: con unas pocas alcanza para ir y volver entre preguntas
 * sin recargar. Solo se toca desde el hilo principal (LaunchedEffect).
 */
internal object CacheDiagramas {
    private const val CAPACIDAD = 4
    private val orden = ArrayDeque<String>()
    private val mapa = mutableMapOf<String, ImageBitmap>()

    fun obtener(archivo: String): ImageBitmap? = mapa[archivo]?.also {
        orden.remove(archivo)
        orden.addLast(archivo)
    }

    fun guardar(archivo: String, imagen: ImageBitmap) {
        if (archivo !in mapa && mapa.size >= CAPACIDAD) {
            orden.removeFirstOrNull()?.let { mapa.remove(it) }
        }
        orden.remove(archivo)
        orden.addLast(archivo)
        mapa[archivo] = imagen
    }
}

/** Una imagen de files/figures/ayuda, decodificada fuera del hilo principal y cacheada. */
internal suspend fun cargarImagenAyuda(archivo: String): ImageBitmap =
    CacheDiagramas.obtener(archivo) ?: withContext(Dispatchers.Default) {
        Res.readBytes("files/figures/ayuda/$archivo").decodeToImageBitmap()
    }.also { CacheDiagramas.guardar(archivo, it) }
