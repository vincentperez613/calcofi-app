package cal.cofi.atlas

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * Carga de los JSON de composeResources.
 *
 * Vive aparte de Models.kt a proposito: el dominio y el motor no dependen de
 * kotlinx.serialization, asi que se pueden probar con tests de JVM puros sin
 * arrastrar el plugin ni los recursos.
 */

// ---- DTOs: espejo exacto del JSON, nada mas -----------------------------
@Serializable
private data class SpeciesDto(
    val id: String,
    val species: String,
    val family: String,
    val pdf_page: Int,
    val meristics: Map<String, List<Double>> = emptyMap(),
    val diagnostic: Map<String, DiagnosticDto> = emptyMap(),
    val sample_sizes: Map<String, SampleDto> = emptyMap(),
    val life_history: LifeHistoryDto? = null,
    /** {"PrF": [min, max]}, con null en el extremo que la ficha no fija. */
    val stage_sizes: Map<String, List<Double?>> = emptyMap(),
    val errata: List<String> = emptyList(),
)

/**
 * Todo opcional: hay fichas sin temporada, y bundles viejos sin el bloque
 * completo. Un "morphometrics" de un bundle viejo se ignora solo
 * (ignoreUnknownKeys) — la app ya no usa morfometria.
 */
@Serializable
private data class LifeHistoryDto(
    val range: String? = null,
    val habitat: String? = null,
    val spawning_season: String? = null,
    val spawning_months: List<Int> = emptyList(),
    val spawning_peak: List<Int> = emptyList(),
)

@Serializable
private data class DiagnosticDto(
    val range: List<Double>? = null,
    val value: String? = null,
    val conditional: String? = null,
)

@Serializable
private data class SampleDto(val kind: String = "unknown", val n: Int = 0)

/** pigmento.json (extract_pigment.py): por id de especie. */
@Serializable
private data class PigmentoDto(val especies: Map<String, PigmentoEspecieDto> = emptyMap())

@Serializable
private data class PigmentoEspecieDto(
    val texto: String? = null,
    val etapas: Map<String, PigmentoEtapaDto> = emptyMap(),
)

@Serializable
private data class PigmentoEtapaDto(
    val presentes: List<String> = emptyList(),
    val ausentes: List<String> = emptyList(),
    val completo: Boolean = true,
)

/**
 * Una region que la app no conoce (un pigmento.json mas nuevo) se ignora en
 * vez de romper la carga. Una etapa que queda sin nada no se emite: sin
 * entrada, el motor la trata como "sin dato".
 */
private fun PigmentoEtapaDto.toDomain(): PigmentoEtapa? {
    val p = presentes.mapNotNull(RegionPigmento::deId).toSet()
    val a = ausentes.mapNotNull(RegionPigmento::deId).toSet() - p
    return if (p.isEmpty() && a.isEmpty()) null else PigmentoEtapa(p, a, completo)
}

@Serializable
private data class FigureDto(
    val plate: String,
    val box: List<Int>,
    val size_mm: Double? = null,
    val size_label: String? = null,
    val stage: String? = null,
    val stage_source: String? = null,
    val caption_taxon: String? = null,
    val species: String? = null,
    val uncertain: Boolean = false,
    val needs_review: Boolean = false,
)

private val json = Json { ignoreUnknownKeys = true }

private fun List<Double>.toRange() = Range(this[0], this[1])

/**
 * Los meses salen de leer texto con OCR: un 13 o un 0 no significa nada y
 * se descarta en vez de llegar a la comparacion de temporada. Si no queda
 * nada de nada, la especie simplemente no trae historia de vida.
 */
private fun LifeHistoryDto.toDomain(): LifeHistory? {
    val lh = LifeHistory(
        range = range?.takeIf { it.isNotBlank() },
        habitat = habitat?.takeIf { it.isNotBlank() },
        spawningSeason = spawning_season?.takeIf { it.isNotBlank() },
        spawningMonths = spawning_months.filter { it in 1..12 }.distinct().sorted(),
        spawningPeak = spawning_peak.filter { it in 1..12 }.distinct().sorted(),
    )
    return lh.takeUnless { it == LifeHistory() }
}

/**
 * [readFile] debe devolver el contenido de una ruta relativa a
 * composeResources/files/. Con Compose Multiplatform:
 *
 *   AtlasLoader.parse { path -> Res.readBytes("files/$path").decodeToString() }
 *
 * Se recibe como lambda para que el dominio no dependa de Compose y se pueda
 * probar leyendo de disco en un test de JVM.
 */
object AtlasLoader {
    /**
     * pigmento.json es opcional: un bundle sin el (o un [readFile] que no lo
     * tiene, como algunos tests) da especies sin pigmento por region, y la
     * pregunta de pigmento simplemente no aparece.
     */
    fun parse(readFile: (String) -> String): AtlasData {
        val pigmento = runCatching { readFile("data/pigmento.json") }.getOrNull()
            ?.let { json.decodeFromString<PigmentoDto>(it).especies }
            .orEmpty()
        val species = json.decodeFromString<List<SpeciesDto>>(readFile("data/species.json"))
            .map { d ->
                Species(
                    id = d.id,
                    species = d.species,
                    family = d.family,
                    pdfPage = d.pdf_page,
                    meristics = d.meristics.mapValues { it.value.toRange() },
                    diagnostic = d.diagnostic.mapValues {
                        DiagnosticChar(
                            range = it.value.range?.toRange(),
                            value = it.value.value,
                            conditional = it.value.conditional,
                        )
                    },
                    sampleSizes = d.sample_sizes.mapValues { SampleSize(it.value.kind, it.value.n) },
                    lifeHistory = d.life_history?.toDomain(),
                    // Una ventana mal formada se ignora: sin ventana, la
                    // talla no dice nada de la especie, que es lo seguro.
                    stageSizes = d.stage_sizes
                        .filterValues { it.size == 2 && (it[0] != null || it[1] != null) }
                        .mapValues { VentanaTalla(it.value[0], it.value[1]) },
                    errata = d.errata.filter { it.isNotBlank() },
                    pigmento = pigmento[d.id]?.etapas.orEmpty()
                        .mapNotNull { (etapa, p) -> p.toDomain()?.let { etapa to it } }
                        .toMap(),
                    textoPigmento = pigmento[d.id]?.texto?.takeIf { it.isNotBlank() },
                )
            }

        val coarse = json
            .decodeFromString<Map<String, Map<String, List<Double>>>>(
                readFile("data/coarse_filter.json"))
            .mapValues { t -> t.value.mapValues { it.value.toRange() } }

        val figures = json.decodeFromString<List<FigureDto>>(readFile("data/figures.json"))
            .map {
                FigureRef(
                    plate = it.plate,
                    box = it.box,
                    sizeMm = it.size_mm,
                    sizeLabel = it.size_label,
                    stage = Stage.fromCode(it.stage),
                    stageSource = it.stage_source,
                    captionTaxon = it.caption_taxon,
                    species = it.species,
                    uncertain = it.uncertain,
                    needsReview = it.needs_review,
                )
            }

        return AtlasData(species, CoarseFilter(coarse), figures)
    }
}
