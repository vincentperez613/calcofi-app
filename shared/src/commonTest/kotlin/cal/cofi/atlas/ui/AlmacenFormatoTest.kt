package cal.cofi.atlas.ui

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Almacen reescribe el archivo completo en cada operacion, y si el archivo
 * no decodifica empieza una lista nueva: una sesion vieja que deja de
 * cargar se BORRA en el siguiente guardado. Estos tests usan las funciones
 * puras de Almacen.kt, nunca el archivo real del dispositivo.
 */
class AlmacenFormatoTest {

    /**
     * Tal como lo escribia la version con filtro grueso y morfometria: sin
     * mes ni zona, sin riesgo, con conteos del filtro grueso y una razon
     * BD/BL con sus mm crudos.
     */
    private val sesionVieja = """
        [{"id":"2026-09-01T10:00:00-1234","fechaHoraIso":"2026-09-01T10:00:00","tallaMm":18.4,"etapa":"POF",
          "observaciones":[
            {"character":"vertebrae_total","valor":45.0},
            {"character":"BD/BL","valor":11.0,"numeradorMm":2.024,"denominadorMm":18.4},
            {"character":"hindgut_pigment","categorico":"present"},
            {"character":"myomeres_preanal"}
          ],
          "resultado":{"label":"Engraulis mordax","nivel":"SPECIES",
            "top3":[{"especie":"Engraulis mordax","scorePorcentaje":100}]}}]
    """.trimIndent()

    @Test
    fun unaSesionDelFormatoViejoSigueCargando() {
        val sesion = decodificarSesiones(sesionVieja).single()
        assertNull(sesion.mesColecta)
        assertNull(sesion.zonaColecta)
        val razon = sesion.observaciones.single { it.character == "BD/BL" }
        assertEquals(2.024, razon.numeradorMm)
        assertEquals(18.4, razon.denominadorMm)
        assertNull(sesion.resultado!!.top3.single().riesgo)
    }

    @Test
    fun alReescribirseNoPierdeLasMedidasCrudas() {
        // Lo que pasa en el dispositivo: se lee, se agrega otra sesion y se
        // reescribe todo. Las medidas en mm de la vieja tienen que seguir ahi.
        val nueva = SesionGuardada("nueva", "2026-10-15T09:00:00", 5.0, "PRF", mesColecta = 1, zonaColecta = "Bahía")
        val reescrito = codificarSesiones(decodificarSesiones(sesionVieja) + nueva)
        val releidas = decodificarSesiones(reescrito)

        val razon = releidas.first { it.id.startsWith("2026-09") }.observaciones.single { it.character == "BD/BL" }
        assertEquals(2.024, razon.numeradorMm)
        assertEquals(18.4, razon.denominadorMm)
        assertEquals(1, releidas.single { it.id == "nueva" }.mesColecta)
    }

    @Test
    fun seExportaConSusColumnasDeMedidaCruda() {
        val csv = construirCsv(decodificarSesiones(sesionVieja))
        val lineas = csv.removePrefix("﻿").trimEnd().split("\r\n")
        val encabezados = lineas[0].split(",")
        val fila = lineas[1].split(",")
        fun columna(nombre: String) = fila[encabezados.indexOf(nombre).also { assertTrue(it >= 0, "falta $nombre") }]

        assertEquals("2.024", columna("BD/BL_numerator_mm"))
        assertEquals("18.4", columna("BD/BL_denominator_mm"))
        assertEquals("11.0", columna("BD/BL"))
        assertEquals("45.0", columna("vertebrae_total"))
        assertEquals("unknown", columna("myomeres_preanal"))
        // Las columnas nuevas existen, vacias para una sesion de antes.
        assertEquals("", columna("collection_month"))
        assertEquals("", columna("top1_risk"))
        // Las de siempre no cambiaron de lugar.
        assertEquals(listOf("id", "datetime", "body_length_mm", "stage"), encabezados.take(4))
        assertEquals("top3_score", encabezados[11])
    }

    @Test
    fun unaSesionSinTallaYConConteoParcialSeGuardaYSeExporta() {
        // La talla se pide al final: una sesion abandonada antes (o un
        // ejemplar sin medir) no la trae. Y un conteo de aleta en formacion
        // queda marcado sin ensuciar la columna numerica.
        val sesion = SesionGuardada(
            id = "f", fechaHoraIso = "2026-11-13T09:00:00", etapa = "F",
            observaciones = listOf(
                ObservacionGuardada("Anal rays", 12.0, minimo = true),
                ObservacionGuardada("Dorsal rays", 15.0),
            ),
        )
        val releida = decodificarSesiones(codificarSesiones(listOf(sesion))).single()
        assertNull(releida.tallaMm)
        assertTrue(releida.observaciones.first { it.character == "Anal rays" }.minimo)

        val lineas = construirCsv(listOf(releida)).removePrefix("﻿").trimEnd().split("\r\n")
        val encabezados = lineas[0].split(",")
        val fila = lineas[1].split(",")
        fun columna(nombre: String) = fila[encabezados.indexOf(nombre).also { assertTrue(it >= 0, "falta $nombre") }]
        assertEquals("", columna("body_length_mm"))
        assertEquals("12.0", columna("Anal rays"))
        assertEquals("yes", columna("Anal rays_partial"))
        assertTrue("Dorsal rays_partial" !in encabezados, "solo los que alguna vez fueron parciales")
        // Una sesion vieja (sin el campo) carga como conteo completo.
        assertTrue(decodificarSesiones(sesionVieja).single().observaciones.none { it.minimo })
    }

    @Test
    fun unaSesionViejaCargaSinCuantasCoincidencias() {
        assertNull(decodificarSesiones(sesionVieja).single().resultado!!.coincidencias)
    }

    @Test
    fun elHistorialDiceCuantasCoincidenciasNuncaElNivelCrudo() {
        fun resumen(label: String, nivel: String, n: Int? = null) =
            resumenResultado(ResultadoGuardado(label, nivel, emptyList(), coincidencias = n))

        assertEquals("1 match: Engraulis mordax", resumen("Engraulis mordax", "SPECIES", 1))
        assertEquals("5 matches, all in genus Anchoa", resumen("Anchoa sp.", "GENUS", 5))
        assertEquals("3 matches, all in family Engraulidae", resumen("Engraulidae", "FAMILY", 3))
        assertEquals("12 matches", resumen("A a / B b / ...", "UNRESOLVED", 12))
        assertEquals("No matches", resumen("no data", "UNRESOLVED", 0))

        // Sesiones de antes de guardar cuantas: lo que se pueda sacar del label.
        assertEquals("1 match: Engraulis mordax", resumen("Engraulis mordax", "SPECIES"))
        assertEquals("3 matches", resumen("Alfa a / Beta b / Gamma c", "UNRESOLVED"))
        assertEquals("Several matches, all in genus Anchoa", resumen("Anchoa sp.", "GENUS"))
        assertEquals("No matches", resumen("no data", "UNRESOLVED"))
    }

    @Test
    fun elRiesgoSeExporta() {
        val sesion = SesionGuardada(
            id = "r", fechaHoraIso = "2026-10-15T09:00:00", tallaMm = 18.4, etapa = "POF",
            mesColecta = 1, zonaColecta = "Ensenada, B.C.",
            resultado = ResultadoGuardado(
                "Anchoa compressa", "SPECIES",
                listOf(
                    CandidatoGuardado(
                        "Anchoa compressa", 100, riesgo = "ALTO", temporada = "FUERA", distribucion = "NO_SE",
                        razonesRiesgo = listOf("Collected in January: outside the spawning season (June, July, August)."),
                    ),
                ),
            ),
        )
        val csv = construirCsv(listOf(codificarSesiones(listOf(sesion)).let(::decodificarSesiones).single()))
        // Los enums guardados ("ALTO", "FUERA", "NO_SE") salen en ingles.
        assertTrue("high,out_of_season,unknown" in csv, csv)
        // La zona lleva coma: tiene que ir entre comillas para no correr columnas.
        assertTrue("\"Ensenada, B.C.\"" in csv, csv)
    }
}
