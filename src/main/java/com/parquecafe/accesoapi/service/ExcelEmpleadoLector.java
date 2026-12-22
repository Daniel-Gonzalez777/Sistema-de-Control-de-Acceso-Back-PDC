package com.parquecafe.accesoapi.service;

import com.parquecafe.accesoapi.dto.FilaExcelEmpleado;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.DataFormatter;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.InputStream;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Lee la lista de empleados de un Excel (.xlsx). SOLO sabe leer el archivo;
 * guardar en la base de datos es trabajo de CargaEmpleadosService.
 *
 * Columnas (se reconocen por el NOMBRE del encabezado, no por la posición, así que
 * el orden no importa y las columnas que sobren se ignoran):
 *   cedula | nombre | concesionario_nit   (las tres son obligatorias)
 *
 * Cualquier otra columna que traiga el archivo (cargo, área, salud, pensión, ARL...)
 * se ignora, así que los archivos de la plantilla vieja siguen funcionando.
 *
 * Hoja: se usa la llamada "Plantilla" o "Empleados"; si no existe, la primera hoja.
 * El encabezado puede estar en cualquiera de las primeras 10 filas.
 */
@Component
public class ExcelEmpleadoLector {

    private static final int FILAS_A_REVISAR_BUSCANDO_ENCABEZADO = 10;

    private static final Set<String> ALIAS_CEDULA = Set.of("cedula", "cc", "documento", "identificacion");
    private static final Set<String> ALIAS_NOMBRE = Set.of("nombre", "nombres", "nombre_completo", "empleado");
    private static final Set<String> ALIAS_NIT = Set.of("nit", "concesionario_nit");

    // Excel puede guardar el mismo dato como texto o número; DataFormatter lo
    // entrega siempre como se ve en pantalla (evita cédulas como "1002345678.0").
    private final DataFormatter formateador = new DataFormatter(Locale.forLanguageTag("es-CO"));

    private record Encabezados(int fila, int cedula, int nombre, int nit) {
    }

    public List<FilaExcelEmpleado> leer(InputStream entrada) throws IOException {
        Workbook libro;
        try {
            libro = new XSSFWorkbook(entrada);
        } catch (IOException e) {
            throw e;
        } catch (RuntimeException e) {
            throw new IllegalArgumentException(
                    "No se pudo leer el archivo. Verifica que sea un Excel (.xlsx) y que no esté dañado.", e);
        }

        try (libro) {
            Sheet hoja = elegirHoja(libro);
            Encabezados enc = buscarEncabezados(hoja);

            List<FilaExcelEmpleado> filas = new ArrayList<>();
            for (int r = enc.fila() + 1; r <= hoja.getLastRowNum(); r++) {
                Row fila = hoja.getRow(r);
                if (fila == null) {
                    continue;
                }
                String cedula = limpiarCedula(texto(fila, enc.cedula()));
                String nombre = limpiarEspacios(texto(fila, enc.nombre()));
                if (cedula == null && nombre == null) {
                    continue; // fila en blanco
                }
                filas.add(new FilaExcelEmpleado(
                        r + 1,
                        cedula,
                        nombre,
                        texto(fila, enc.nit())));
            }
            return filas;
        }
    }

    private Sheet elegirHoja(Workbook libro) {
        Sheet hoja = libro.getSheet("Plantilla");
        if (hoja == null) {
            hoja = libro.getSheet("Empleados");
        }
        return hoja != null ? hoja : libro.getSheetAt(0);
    }

    private Encabezados buscarEncabezados(Sheet hoja) {
        int ultima = Math.min(hoja.getLastRowNum(), FILAS_A_REVISAR_BUSCANDO_ENCABEZADO - 1);
        for (int r = hoja.getFirstRowNum(); r <= ultima; r++) {
            Row fila = hoja.getRow(r);
            if (fila == null) {
                continue;
            }
            int cedula = -1, nombre = -1, nit = -1;
            for (int c = 0; c < fila.getLastCellNum(); c++) {
                String clave = normalizarEncabezado(texto(fila, c));
                if (clave == null) {
                    continue;
                }
                if (cedula < 0 && ALIAS_CEDULA.contains(clave)) cedula = c;
                else if (nombre < 0 && ALIAS_NOMBRE.contains(clave)) nombre = c;
                else if (nit < 0 && ALIAS_NIT.contains(clave)) nit = c;
            }
            if (cedula >= 0 && nombre >= 0) {
                if (nit < 0) {
                    throw new IllegalArgumentException(
                            "Falta la columna \"concesionario_nit\" en el encabezado. Es obligatoria: sirve para "
                                    + "confirmar que el archivo es del concesionario seleccionado.");
                }
                return new Encabezados(r, cedula, nombre, nit);
            }
        }
        throw new IllegalArgumentException(
                "No se encontraron los encabezados obligatorios. La primera fila debe tener las columnas "
                        + "\"cedula\", \"nombre\" y \"concesionario_nit\".");
    }

    private String texto(Row fila, int columna) {
        if (columna < 0) {
            return null;
        }
        Cell celda = fila.getCell(columna);
        if (celda == null) {
            return null;
        }
        String valor = formateador.formatCellValue(celda);
        return (valor == null || valor.isBlank()) ? null : valor.trim();
    }

    // ---- utilidades de texto (sin POI, por eso se pueden probar solas) ----

    /** "Cédula " -> "cedula"; "Nombre completo" -> "nombre_completo"; vacío -> null. */
    static String normalizarEncabezado(String texto) {
        if (texto == null) {
            return null;
        }
        String s = Normalizer.normalize(texto, Normalizer.Form.NFD).replaceAll("\\p{M}", "")
                .toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", "_").replaceAll("^_+|_+$", "");
        return s.isEmpty() ? null : s;
    }

    /** Quita puntos, comas, espacios y guiones: "1.002.345.678" -> "1002345678". Si trae letras (pasaporte) las deja en mayúscula. */
    static String limpiarCedula(String texto) {
        if (texto == null) {
            return null;
        }
        String s = texto.replaceAll("[^A-Za-z0-9]", "").toUpperCase(Locale.ROOT);
        return s.isEmpty() ? null : s;
    }

    static String limpiarEspacios(String texto) {
        if (texto == null) {
            return null;
        }
        String s = texto.trim().replaceAll("\\s+", " ");
        return s.isEmpty() ? null : s;
    }
}