package com.parquecafe.accesoapi.service;

import com.parquecafe.accesoapi.dto.CalendarioMensualDTO;
import com.parquecafe.accesoapi.dto.DiaCalendarioDTO;
import com.parquecafe.accesoapi.dto.MovimientoCalendarioDTO;
import com.parquecafe.accesoapi.model.ResultadoIngreso;
import com.parquecafe.accesoapi.model.TipoMovimiento;
import org.apache.poi.ss.usermodel.BorderStyle;
import org.apache.poi.ss.usermodel.FillPatternType;
import org.apache.poi.ss.usermodel.HorizontalAlignment;
import org.apache.poi.ss.usermodel.PrintSetup;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.VerticalAlignment;
import org.apache.poi.ss.util.CellRangeAddress;
import org.apache.poi.xssf.usermodel.XSSFCell;
import org.apache.poi.xssf.usermodel.XSSFCellStyle;
import org.apache.poi.xssf.usermodel.XSSFColor;
import org.apache.poi.xssf.usermodel.XSSFFont;
import org.apache.poi.xssf.usermodel.XSSFSheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.springframework.stereotype.Service;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.time.ZoneId;

/**
 * Convierte el calendario mensual de UN concesionario en un reporte .xlsx
 * con tres hojas:
 *
 *   1) Resumen      -> indicadores del mes + calendario visual (por semanas).
 *   2) Detalle      -> una fila por movimiento, con filtros y encabezado fijo.
 *   3) Por empleado -> cuántos días ingresó cada persona en el mes.
 *
 * El reporte es una "foto" del mes: los valores se calculan aquí en Java
 * y se escriben como datos (no como fórmulas).
 *
 * Todo el aspecto visual (colores, fuentes, anchos) está concentrado en las
 * constantes de abajo, para poder ajustarlo sin tocar la lógica.
 */
@Service
public class CalendarioExcelService {

    // ------------------------------------------------------------------
    // Textos
    // ------------------------------------------------------------------
    private static final String[] NOMBRES_MES = {
            "Enero", "Febrero", "Marzo", "Abril", "Mayo", "Junio",
            "Julio", "Agosto", "Septiembre", "Octubre", "Noviembre", "Diciembre"
    };
    private static final String[] DIAS_CORTOS = {"Lun", "Mar", "Mié", "Jue", "Vie", "Sáb", "Dom"};

    /**
     * Cuando alguien ya ingresó hoy y vuelve a escanear su cédula, IngresoService
     * guarda un NO_AUTORIZADO con un motivo que empieza así (ver IngresoService).
     * Eso NO es un rechazo real: en el reporte se muestra aparte como "Reescaneo"
     * para que no infle la cifra de rechazos. Si algún día cambias ese texto en
     * IngresoService, cámbialo también aquí.
     */
    private static final String PREFIJO_REESCANEO = "Ya registró su ingreso";

    // ------------------------------------------------------------------
    // Paleta (hex sin #)
    // ------------------------------------------------------------------
    private static final String FUENTE = "Arial";
    private static final String ROJO_MARCA = "A8131A";   // tomado del rojo del Parque, más oscuro para que sea serio
    private static final String GRIS_OSCURO = "333333";
    private static final String GRIS_TEXTO = "595959";
    private static final String GRIS_FONDO = "F4F4F4";
    private static final String GRIS_LINEA = "D9D9D9";
    private static final String BLANCO = "FFFFFF";

    private static final String VERDE_FONDO = "E3F2E6";
    private static final String VERDE_TEXTO = "1B6B2F";
    private static final String ROJO_FONDO = "FBE5E4";
    private static final String ROJO_TEXTO = "A3201A";
    private static final String AMBAR_FONDO = "FFF1D6";
    private static final String AMBAR_TEXTO = "8A5300";

    /** Intensidad del calendario: índice 0 = sin ingresos, 5 = el día con más ingresos del mes. */
    private static final String[] NIVELES_FONDO = {"F4F4F4", "DCE6F2", "B9CFE6", "86AACF", "4F7DB0", "2B5A8E"};

    private static final DateTimeFormatter FORMATO_GENERADO = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm");

    // ==================================================================
    // Punto de entrada (misma firma que antes: el controller no cambia)
    // ==================================================================
    public ByteArrayOutputStream generarExcel(CalendarioMensualDTO calendario) throws IOException {
        try (XSSFWorkbook wb = new XSSFWorkbook()) {
            Estilos est = new Estilos(wb);
            Datos datos = new Datos(calendario);

            crearHojaResumen(wb, est, calendario, datos);
            crearHojaDetalle(wb, est, calendario, datos);
            crearHojaPorEmpleado(wb, est, calendario, datos);

            wb.setActiveSheet(0);

            ByteArrayOutputStream out = new ByteArrayOutputStream();
            wb.write(out);
            return out;
        }
    }

    // ==================================================================
    // Hoja 1: RESUMEN
    // ==================================================================
    private void crearHojaResumen(XSSFWorkbook wb, Estilos est, CalendarioMensualDTO cal, Datos d) {
        XSSFSheet sh = wb.createSheet("Resumen");
        sh.setDisplayGridlines(false);
        sh.setTabColor(color(ROJO_MARCA));

        // Columna A y J son márgenes; B..H = Lun..Dom; I = total de la semana.
        sh.setColumnWidth(0, ancho(2));
        for (int c = 1; c <= 7; c++) sh.setColumnWidth(c, ancho(14.5));
        sh.setColumnWidth(8, ancho(16));
        sh.setColumnWidth(9, ancho(2));

        String periodo = NOMBRES_MES[cal.getMes() - 1] + " " + cal.getAnio();
        int r = 0;

        // ---- Encabezado del reporte ----
        fila(sh, r++, 8);

        fila(sh, r, 36);
        fusionar(sh, r, 1, 8, "REPORTE DE ACCESOS DE PERSONAL",
                est.nuevo().fondo(ROJO_MARCA).fuente(18, true, false, BLANCO).sangria(1).build());
        r++;

        fila(sh, r, 26);
        fusionar(sh, r, 1, 8, cal.getConcesionarioNombre(),
                est.nuevo().fondo(GRIS_OSCURO).fuente(12, true, false, BLANCO).sangria(1).build());
        r++;

        fila(sh, r, 20);
        fusionar(sh, r, 1, 8,
                "Periodo: " + periodo + "      Generado: " + LocalDateTime.now().format(FORMATO_GENERADO)
                        + "      Parque del Café · Sistema de Control de Acceso",
                est.nuevo().fondo(GRIS_FONDO).fuente(9, false, false, GRIS_TEXTO).sangria(1).build());
        r++;

        fila(sh, r++, 12);

        // ---- Indicadores ----
        r = encabezadoSeccion(sh, est, r, "INDICADORES DEL MES");
        fila(sh, r++, 6);

        double promedio = d.diasConIngresos == 0 ? 0 : (double) d.totalAutorizados / d.diasConIngresos;
        String notaPromedio = d.diasConIngresos == 0
                ? "sin ingresos en el mes"
                : "en " + d.diasConIngresos + (d.diasConIngresos == 1 ? " día con ingresos" : " días con ingresos");

        tarjeta(sh, est, r, 0, "INGRESOS AUTORIZADOS", d.totalAutorizados, "#,##0", "entradas permitidas en el mes");
        tarjeta(sh, est, r, 1, "PERSONAS DISTINTAS", d.personasQueIngresaron.size(), "#,##0", "con al menos un ingreso");
        tarjeta(sh, est, r, 2, "INTENTOS RECHAZADOS", d.totalRechazados, "#,##0",
                "reescaneos aparte: " + d.totalReescaneos);
        tarjeta(sh, est, r, 3, "PROMEDIO DIARIO", promedio, "0.0", notaPromedio);
        r += 3;

        fila(sh, r++, 14);

        // ---- Calendario ----
        r = encabezadoSeccion(sh, est, r, "CALENDARIO DE INGRESOS AUTORIZADOS");
        fila(sh, r++, 6);

        // Encabezado de días de la semana
        fila(sh, r, 20);
        XSSFCellStyle estDiaSemana = est.nuevo().fondo(GRIS_OSCURO).fuente(9, true, false, BLANCO)
                .h(HorizontalAlignment.CENTER)
                .top(BorderStyle.MEDIUM, BLANCO).right(BorderStyle.MEDIUM, BLANCO)
                .left(BorderStyle.MEDIUM, BLANCO).build();
        for (int i = 0; i < 7; i++) {
            escribir(sh, r, 1 + i, DIAS_CORTOS[i].toUpperCase(), estDiaSemana);
        }
        escribir(sh, r, 8, "TOTAL SEMANA",
                est.nuevo().fondo(ROJO_MARCA).fuente(9, true, false, BLANCO).h(HorizontalAlignment.CENTER)
                        .top(BorderStyle.MEDIUM, BLANCO).right(BorderStyle.MEDIUM, BLANCO)
                        .left(BorderStyle.MEDIUM, BLANCO).build());
        r++;

        YearMonth ym = YearMonth.of(cal.getAnio(), cal.getMes());
        int desfase = ym.atDay(1).getDayOfWeek().getValue() - 1; // lunes = 0
        int diasMes = ym.lengthOfMonth();
        int semanas = (int) Math.ceil((desfase + diasMes) / 7.0);

        for (int w = 0; w < semanas; w++) {
            int r0 = r, r1 = r + 1, r2 = r + 2;
            fila(sh, r0, 15);   // número del día
            fila(sh, r1, 28);   // cantidad de ingresos
            fila(sh, r2, 14);   // rechazos (solo si hubo)

            int totalSemana = 0;

            for (int dow = 0; dow < 7; dow++) {
                int dia = w * 7 + dow - desfase + 1;
                int col = 1 + dow;

                if (dia < 1 || dia > diasMes) {
                    // Hueco antes del día 1 o después del último día: queda en blanco.
                    continue;
                }

                int[] c = d.porDia.get(dia); // [autorizados, rechazados, reescaneos] o null
                int autorizados = c == null ? 0 : c[0];
                int rechazados = c == null ? 0 : c[1];
                boolean huboMovimiento = c != null;
                totalSemana += autorizados;

                int nivel = d.nivel(autorizados);
                boolean oscuro = nivel >= 4;
                String fondo = NIVELES_FONDO[nivel];
                String colorNumero = oscuro ? BLANCO : GRIS_TEXTO;
                String colorCifra = oscuro ? BLANCO : (nivel == 0 ? "9A9A9A" : GRIS_OSCURO);
                String colorRechazo = oscuro ? "FFD2CF" : ROJO_TEXTO;

                escribir(sh, r0, col, dia,
                        est.nuevo().fondo(fondo).fuente(9, true, false, colorNumero)
                                .h(HorizontalAlignment.LEFT).v(VerticalAlignment.CENTER).sangria(1)
                                .formato("0")
                                .top(BorderStyle.MEDIUM, BLANCO).left(BorderStyle.MEDIUM, BLANCO)
                                .right(BorderStyle.MEDIUM, BLANCO).build());

                XSSFCellStyle estCifra = est.nuevo().fondo(fondo).fuente(16, true, false, colorCifra)
                        .h(HorizontalAlignment.CENTER).formato("0")
                        .left(BorderStyle.MEDIUM, BLANCO).right(BorderStyle.MEDIUM, BLANCO).build();
                if (huboMovimiento) {
                    escribir(sh, r1, col, autorizados, estCifra);
                } else {
                    escribir(sh, r1, col, null, estCifra); // día sin movimientos: casilla vacía
                }

                String textoRechazo = rechazados > 0
                        ? rechazados + (rechazados == 1 ? " rechazo" : " rechazos") : null;
                escribir(sh, r2, col, textoRechazo,
                        est.nuevo().fondo(fondo).fuente(8, true, false, colorRechazo)
                                .h(HorizontalAlignment.CENTER)
                                .left(BorderStyle.MEDIUM, BLANCO).right(BorderStyle.MEDIUM, BLANCO)
                                .bottom(BorderStyle.MEDIUM, BLANCO).build());
            }

            // Total de la semana: una sola celda grande que ocupa las 3 filas.
            XSSFCellStyle estTotal = est.nuevo().fondo("EAEAEA").fuente(16, true, false, GRIS_OSCURO)
                    .h(HorizontalAlignment.CENTER).formato("0")
                    .top(BorderStyle.MEDIUM, BLANCO).left(BorderStyle.MEDIUM, BLANCO)
                    .right(BorderStyle.MEDIUM, BLANCO).bottom(BorderStyle.MEDIUM, BLANCO).build();
            fusionarVertical(sh, 8, r0, r2, totalSemana, estTotal);

            r += 3;
        }

        // ---- Leyenda de intensidad ----
        fila(sh, r++, 8);
        fila(sh, r, 16);
        escribir(sh, r, 1, "Intensidad:", est.nuevo().fuente(8, false, true, GRIS_TEXTO)
                .h(HorizontalAlignment.RIGHT).build());
        for (int n = 1; n <= 5; n++) {
            String txt = n == 1 ? "Menos" : (n == 5 ? "Más" : null);
            boolean oscuro = n >= 4;
            escribir(sh, r, 1 + n, txt,
                    est.nuevo().fondo(NIVELES_FONDO[n]).fuente(8, false, false, oscuro ? BLANCO : GRIS_TEXTO)
                            .h(HorizontalAlignment.CENTER)
                            .left(BorderStyle.MEDIUM, BLANCO).right(BorderStyle.MEDIUM, BLANCO).build());
        }
        escribir(sh, r, 7, "ingresos del día", est.nuevo().fuente(8, false, true, GRIS_TEXTO)
                .h(HorizontalAlignment.LEFT).sangria(1).build());
        r++;

        fila(sh, r++, 12);

        // ---- Notas para quien lee el reporte ----
        r = encabezadoSeccion(sh, est, r, "CÓMO LEER ESTE REPORTE");
        fila(sh, r++, 4);
        XSSFCellStyle estNota = est.nuevo().fuente(9, false, false, GRIS_TEXTO).ajustar(true)
                .v(VerticalAlignment.CENTER).sangria(1).build();
        String[] notas = {
                "Ingreso autorizado: la persona pasó la validación y el ARL de su concesionario estaba vigente ese día.",
                "Rechazo: intento denegado (ARL del concesionario sin activar o vencido, empleado inactivo o concesionario inactivo).",
                "Reescaneo: la persona ya había ingresado ese día y volvió a escanear; se ve en el detalle pero no cuenta como rechazo."
        };
        for (String nota : notas) {
            fila(sh, r, 24);
            fusionar(sh, r, 1, 8, nota, estNota);
            r++;
        }

        configurarImpresion(sh, false, true, "Resumen");
    }

    /** Barra de título de sección: texto rojo con línea roja debajo. */
    private int encabezadoSeccion(XSSFSheet sh, Estilos est, int r, String texto) {
        fila(sh, r, 20);
        fusionar(sh, r, 1, 8, texto,
                est.nuevo().fuente(10, true, false, ROJO_MARCA).v(VerticalAlignment.BOTTOM)
                        .bottom(BorderStyle.THIN, ROJO_MARCA).build());
        return r + 1;
    }

    /** Una "tarjeta" de indicador: ocupa 2 columnas y 3 filas (etiqueta, cifra grande, nota). */
    private void tarjeta(XSSFSheet sh, Estilos est, int r, int indice, String etiqueta,
                         Object valor, String formato, String nota) {
        int c1 = 1 + indice * 2;
        int c2 = c1 + 1;

        fila(sh, r, 20);
        fila(sh, r + 1, 38);
        fila(sh, r + 2, 20);

        fusionar(sh, r, c1, c2, etiqueta,
                est.nuevo().fondo(GRIS_FONDO).fuente(8, true, false, GRIS_TEXTO).h(HorizontalAlignment.CENTER)
                        .top(BorderStyle.MEDIUM, ROJO_MARCA)
                        .left(BorderStyle.MEDIUM, BLANCO).right(BorderStyle.MEDIUM, BLANCO).build());

        fusionar(sh, r + 1, c1, c2, valor,
                est.nuevo().fondo(GRIS_FONDO).fuente(26, true, false, GRIS_OSCURO).h(HorizontalAlignment.CENTER)
                        .formato(formato)
                        .left(BorderStyle.MEDIUM, BLANCO).right(BorderStyle.MEDIUM, BLANCO).build());

        fusionar(sh, r + 2, c1, c2, nota,
                est.nuevo().fondo(GRIS_FONDO).fuente(8, false, true, GRIS_TEXTO).h(HorizontalAlignment.CENTER)
                        .left(BorderStyle.MEDIUM, BLANCO).right(BorderStyle.MEDIUM, BLANCO).build());
    }

    // ==================================================================
    // Hoja 2: DETALLE
    // ==================================================================
    private void crearHojaDetalle(XSSFWorkbook wb, Estilos est, CalendarioMensualDTO cal, Datos d) {
        XSSFSheet sh = wb.createSheet("Detalle");
        sh.setDisplayGridlines(false);
        sh.setTabColor(color(GRIS_OSCURO));

        int[] anchos = {13, 8, 11, 36, 15, 16, 72};
        for (int i = 0; i < anchos.length; i++) sh.setColumnWidth(i, ancho(anchos[i]));
        int ultimaCol = anchos.length - 1;

        String periodo = NOMBRES_MES[cal.getMes() - 1] + " " + cal.getAnio();
        escribirTitulos(sh, est, ultimaCol, "DETALLE DE MOVIMIENTOS",
                cal.getConcesionarioNombre() + "  ·  " + periodo);

        // Fila 3 (índice 3): encabezados de la tabla
        int filaEnc = 3;
        fila(sh, filaEnc, 24);
        String[] columnas = {"Fecha", "Día", "Hora", "Empleado", "Cédula", "Resultado", "Motivo"};
        XSSFCellStyle estEnc = est.nuevo().fondo(GRIS_OSCURO).fuente(10, true, false, BLANCO)
                .h(HorizontalAlignment.CENTER).build();
        XSSFCellStyle estEncIzq = est.nuevo().fondo(GRIS_OSCURO).fuente(10, true, false, BLANCO)
                .h(HorizontalAlignment.LEFT).sangria(1).build();
        for (int i = 0; i < columnas.length; i++) {
            boolean izquierda = (i == 3 || i == 6);
            escribir(sh, filaEnc, i, columnas[i], izquierda ? estEncIzq : estEnc);
        }

        int r = filaEnc + 1;

        if (d.filas.isEmpty()) {
            fila(sh, r, 28);
            fusionar(sh, r, 0, ultimaCol, "No hay movimientos registrados en este periodo.",
                    est.nuevo().fuente(10, false, true, GRIS_TEXTO).h(HorizontalAlignment.CENTER).build());
            r++;
        }

        int n = 0;
        for (Fila f : d.filas) {
            fila(sh, r, 18);
            String zebra = (n % 2 == 1) ? "F8F8F8" : null;

            XSSFCellStyle base = est.nuevo().fondo(zebra).fuente(10, false, false, GRIS_OSCURO)
                    .h(HorizontalAlignment.CENTER)
                    .bottom(BorderStyle.THIN, GRIS_LINEA).build();
            XSSFCellStyle izq = est.nuevo().fondo(zebra).fuente(10, false, false, GRIS_OSCURO)
                    .h(HorizontalAlignment.LEFT).sangria(1)
                    .bottom(BorderStyle.THIN, GRIS_LINEA).build();
            XSSFCellStyle estCedula = est.nuevo().fondo(zebra).fuente(10, false, false, GRIS_OSCURO)
                    .h(HorizontalAlignment.CENTER).formato("0")
                    .bottom(BorderStyle.THIN, GRIS_LINEA).build();
            XSSFCellStyle estFecha = est.nuevo().fondo(zebra).fuente(10, false, false, GRIS_OSCURO)
                    .h(HorizontalAlignment.CENTER).formato("dd/mm/yyyy")
                    .bottom(BorderStyle.THIN, GRIS_LINEA).build();
            XSSFCellStyle estHora = est.nuevo().fondo(zebra).fuente(10, false, false, GRIS_OSCURO)
                    .h(HorizontalAlignment.CENTER).formato("hh:mm:ss")
                    .bottom(BorderStyle.THIN, GRIS_LINEA).build();

            escribirFecha(sh, r, 0, f.fecha, estFecha);
            escribir(sh, r, 1, DIAS_CORTOS[f.fecha.getDayOfWeek().getValue() - 1], base);
            escribir(sh, r, 2, f.hora.toSecondOfDay() / 86400.0, estHora);
            escribir(sh, r, 3, f.empleado, izq);
            escribirCedula(sh, r, 4, f.cedula, estCedula);
            escribir(sh, r, 5, f.clase.etiqueta, estiloResultado(est, f.clase));
            escribir(sh, r, 6, f.motivo, izq);

            r++;
            n++;
        }

        // Filtros y encabezado fijo (queda visible al bajar por la tabla).
        sh.createFreezePane(0, filaEnc + 1);
        int ultimaFilaDatos = Math.max(filaEnc + 1, r - 1);
        if (!d.filas.isEmpty()) {
            sh.setAutoFilter(new CellRangeAddress(filaEnc, ultimaFilaDatos, 0, ultimaCol));
        }

        configurarImpresion(sh, true, false, "Detalle");
        sh.setRepeatingRows(new CellRangeAddress(filaEnc, filaEnc, -1, -1));
    }

    private XSSFCellStyle estiloResultado(Estilos est, Clase clase) {
        String fondo, texto;
        switch (clase) {
            case AUTORIZADO:
                fondo = VERDE_FONDO; texto = VERDE_TEXTO; break;
            case REESCANEO:
                fondo = AMBAR_FONDO; texto = AMBAR_TEXTO; break;
            default:
                fondo = ROJO_FONDO; texto = ROJO_TEXTO; break;
        }
        return est.nuevo().fondo(fondo).fuente(9, true, false, texto).h(HorizontalAlignment.CENTER)
                .top(BorderStyle.THICK, BLANCO).bottom(BorderStyle.THICK, BLANCO)
                .left(BorderStyle.THICK, BLANCO).right(BorderStyle.THICK, BLANCO).build();
    }

    // ==================================================================
    // Hoja 3: POR EMPLEADO
    // ==================================================================
    private void crearHojaPorEmpleado(XSSFWorkbook wb, Estilos est, CalendarioMensualDTO cal, Datos d) {
        XSSFSheet sh = wb.createSheet("Por empleado");
        sh.setDisplayGridlines(false);
        sh.setTabColor(color("9A9A9A"));

        int[] anchos = {38, 16, 18, 18, 18, 16};
        for (int i = 0; i < anchos.length; i++) sh.setColumnWidth(i, ancho(anchos[i]));
        int ultimaCol = anchos.length - 1;

        String periodo = NOMBRES_MES[cal.getMes() - 1] + " " + cal.getAnio();
        escribirTitulos(sh, est, ultimaCol, "ASISTENCIA POR EMPLEADO",
                cal.getConcesionarioNombre() + "  ·  " + periodo);

        int filaEnc = 3;
        fila(sh, filaEnc, 24);
        String[] columnas = {"Empleado", "Cédula", "Días con ingreso", "Primer ingreso", "Último ingreso", "Rechazos"};
        for (int i = 0; i < columnas.length; i++) {
            escribir(sh, filaEnc, i, columnas[i],
                    est.nuevo().fondo(GRIS_OSCURO).fuente(10, true, false, BLANCO)
                            .h(i == 0 ? HorizontalAlignment.LEFT : HorizontalAlignment.CENTER)
                            .sangria(i == 0 ? 1 : 0).build());
        }

        List<Empleado> lista = new ArrayList<>(d.empleados.values());
        lista.sort(Comparator.<Empleado>comparingInt(e -> -e.dias.size())
                .thenComparing(e -> e.nombre, String.CASE_INSENSITIVE_ORDER));

        int r = filaEnc + 1;

        if (lista.isEmpty()) {
            fila(sh, r, 28);
            fusionar(sh, r, 0, ultimaCol, "No hay movimientos registrados en este periodo.",
                    est.nuevo().fuente(10, false, true, GRIS_TEXTO).h(HorizontalAlignment.CENTER).build());
            r++;
        }

        int n = 0;
        for (Empleado e : lista) {
            fila(sh, r, 18);
            String zebra = (n % 2 == 1) ? "F8F8F8" : null;

            XSSFCellStyle izq = est.nuevo().fondo(zebra).fuente(10, false, false, GRIS_OSCURO)
                    .h(HorizontalAlignment.LEFT).sangria(1).bottom(BorderStyle.THIN, GRIS_LINEA).build();
            XSSFCellStyle centro = est.nuevo().fondo(zebra).fuente(10, false, false, GRIS_OSCURO)
                    .h(HorizontalAlignment.CENTER).bottom(BorderStyle.THIN, GRIS_LINEA).build();
            XSSFCellStyle cedulaNum = est.nuevo().fondo(zebra).fuente(10, false, false, GRIS_OSCURO)
                    .h(HorizontalAlignment.CENTER).formato("0").bottom(BorderStyle.THIN, GRIS_LINEA).build();
            XSSFCellStyle centroNegrita = est.nuevo().fondo(zebra).fuente(10, true, false, GRIS_OSCURO)
                    .h(HorizontalAlignment.CENTER).formato("0").bottom(BorderStyle.THIN, GRIS_LINEA).build();
            XSSFCellStyle fecha = est.nuevo().fondo(zebra).fuente(10, false, false, GRIS_OSCURO)
                    .h(HorizontalAlignment.CENTER).formato("dd/mm/yyyy")
                    .bottom(BorderStyle.THIN, GRIS_LINEA).build();
            XSSFCellStyle rechazos = est.nuevo().fondo(zebra)
                    .fuente(10, e.rechazos > 0, false, e.rechazos > 0 ? ROJO_TEXTO : "9A9A9A")
                    .h(HorizontalAlignment.CENTER).formato("0").bottom(BorderStyle.THIN, GRIS_LINEA).build();

            escribir(sh, r, 0, e.nombre, izq);
            escribirCedula(sh, r, 1, e.cedula, cedulaNum);
            escribir(sh, r, 2, e.dias.size(), centroNegrita);
            if (e.primero != null) escribirFecha(sh, r, 3, e.primero, fecha); else escribir(sh, r, 3, "—", centro);
            if (e.ultimo != null) escribirFecha(sh, r, 4, e.ultimo, fecha); else escribir(sh, r, 4, "—", centro);
            escribir(sh, r, 5, e.rechazos, rechazos);

            r++;
            n++;
        }

        if (!lista.isEmpty()) {
            fila(sh, r, 22);
            XSSFCellStyle pie = est.nuevo().fondo(GRIS_FONDO).fuente(10, true, false, GRIS_OSCURO)
                    .h(HorizontalAlignment.LEFT).sangria(1).top(BorderStyle.THIN, GRIS_OSCURO).build();
            fusionar(sh, r, 0, ultimaCol, "Total de personas: " + lista.size(), pie);
            r++;
        }

        sh.createFreezePane(0, filaEnc + 1);
        configurarImpresion(sh, false, false, "Por empleado");
        sh.setRepeatingRows(new CellRangeAddress(filaEnc, filaEnc, -1, -1));
    }

    // ==================================================================
    // Piezas compartidas
    // ==================================================================

    /** Dos bandas de título (rojo + gris oscuro) para las hojas de tabla. */
    private void escribirTitulos(XSSFSheet sh, Estilos est, int ultimaCol, String titulo, String subtitulo) {
        fila(sh, 0, 30);
        fusionar(sh, 0, 0, ultimaCol, titulo,
                est.nuevo().fondo(ROJO_MARCA).fuente(14, true, false, BLANCO).sangria(1).build());
        fila(sh, 1, 22);
        fusionar(sh, 1, 0, ultimaCol, subtitulo,
                est.nuevo().fondo(GRIS_OSCURO).fuente(10, false, false, BLANCO).sangria(1).build());
        fila(sh, 2, 8);
    }

    /**
     * Tamaño carta, todo el ancho en una página y pie de página numerado.
     * Si soloUnaPagina es true, la hoja completa se reduce para caber en una sola hoja
     * (el Resumen); si no, puede ocupar varias páginas hacia abajo (el Detalle).
     */
    private void configurarImpresion(XSSFSheet sh, boolean horizontal, boolean soloUnaPagina, String nombreHoja) {
        PrintSetup ps = sh.getPrintSetup();
        ps.setLandscape(horizontal);
        ps.setPaperSize(PrintSetup.LETTER_PAPERSIZE);
        sh.setFitToPage(true);
        ps.setFitWidth((short) 1);
        ps.setFitHeight((short) (soloUnaPagina ? 1 : 0));   // 0 = tantas páginas de alto como hagan falta
        sh.setHorizontallyCenter(true);
        sh.getFooter().setLeft("Parque del Café · Control de Acceso — " + nombreHoja);
        sh.getFooter().setCenter("Página &P de &N");
        sh.getFooter().setRight("&D");
    }

    private static Row fila(XSSFSheet sh, int idx, float alturaPuntos) {
        Row row = sh.getRow(idx);
        if (row == null) row = sh.createRow(idx);
        row.setHeightInPoints(alturaPuntos);
        return row;
    }

    /** Escribe un valor (texto, número, nulo) con un estilo en la celda indicada. */
    private static void escribir(XSSFSheet sh, int fila, int col, Object valor, XSSFCellStyle estilo) {
        Row row = sh.getRow(fila);
        if (row == null) row = sh.createRow(fila);
        XSSFCell celda = (XSSFCell) row.createCell(col);
        if (valor instanceof Number) {
            celda.setCellValue(((Number) valor).doubleValue());
        } else if (valor != null) {
            celda.setCellValue(valor.toString());
        }
        celda.setCellStyle(estilo);
    }

    /**
     * La cédula se guarda como NÚMERO con formato "0" (sin separadores de miles).
     * Si se guardara como texto, Excel marcaría cada celda con un triángulo verde
     * de "número almacenado como texto". Si por algo no es numérica, se escribe tal cual.
     */
    private static void escribirCedula(XSSFSheet sh, int fila, int col, String cedula, XSSFCellStyle estilo) {
        try {
            escribir(sh, fila, col, Long.parseLong(cedula.trim()), estilo);
        } catch (NumberFormatException | NullPointerException e) {
            escribir(sh, fila, col, cedula, estilo);
        }
    }

    private static void escribirFecha(XSSFSheet sh, int fila, int col, LocalDate fecha, XSSFCellStyle estilo) {
        Row row = sh.getRow(fila);
        if (row == null) row = sh.createRow(fila);
        XSSFCell celda = (XSSFCell) row.createCell(col);
        celda.setCellValue(Date.from(fecha.atStartOfDay(ZoneId.systemDefault()).toInstant()));
        celda.setCellStyle(estilo);
    }

    /** Une celdas de una misma fila y aplica el estilo a todas (para que el borde/relleno se vea completo). */
    private static void fusionar(XSSFSheet sh, int fila, int desde, int hasta, Object valor, XSSFCellStyle estilo) {
        escribir(sh, fila, desde, valor, estilo);
        for (int c = desde + 1; c <= hasta; c++) escribir(sh, fila, c, null, estilo);
        if (hasta > desde) sh.addMergedRegion(new CellRangeAddress(fila, fila, desde, hasta));
    }

    /** Une celdas de una misma columna (varias filas) y aplica el estilo a todas. */
    private static void fusionarVertical(XSSFSheet sh, int col, int filaDesde, int filaHasta,
                                         Object valor, XSSFCellStyle estilo) {
        escribir(sh, filaDesde, col, valor, estilo);
        for (int f = filaDesde + 1; f <= filaHasta; f++) escribir(sh, f, col, null, estilo);
        if (filaHasta > filaDesde) sh.addMergedRegion(new CellRangeAddress(filaDesde, filaHasta, col, col));
    }

    /** Ancho de columna en "caracteres" -> unidades internas de POI (1/256 de carácter). */
    private static int ancho(double caracteres) {
        return (int) Math.round(caracteres * 256);
    }

    private static XSSFColor color(String hex) {
        byte[] rgb = {
                (byte) Integer.parseInt(hex.substring(0, 2), 16),
                (byte) Integer.parseInt(hex.substring(2, 4), 16),
                (byte) Integer.parseInt(hex.substring(4, 6), 16)
        };
        return new XSSFColor(rgb, null);
    }

    // ==================================================================
    // Clasificación y cálculo de datos (todo lo "numérico" vive aquí)
    // ==================================================================

    private enum Clase {
        AUTORIZADO("Autorizado"),
        RECHAZADO("Rechazado"),
        REESCANEO("Reescaneo");

        final String etiqueta;

        Clase(String etiqueta) {
            this.etiqueta = etiqueta;
        }
    }

    private static final class Fila {
        LocalDate fecha;
        LocalTime hora;
        String empleado;
        String cedula;
        Clase clase;
        String motivo;
    }

    private static final class Empleado {
        String nombre;
        String cedula;
        final Set<LocalDate> dias = new HashSet<>();
        LocalDate primero;
        LocalDate ultimo;
        int rechazos;
    }

    /** Recorre el calendario una sola vez y deja listos los totales que usan las tres hojas. */
    private static final class Datos {
        final List<Fila> filas = new ArrayList<>();
        /** día del mes -> [autorizados, rechazados, reescaneos] */
        final Map<Integer, int[]> porDia = new HashMap<>();
        final Map<String, Empleado> empleados = new LinkedHashMap<>();
        final Set<String> personasQueIngresaron = new HashSet<>();
        int totalAutorizados;
        int totalRechazados;
        int totalReescaneos;
        int diasConIngresos;
        int maxAutorizadosEnUnDia;

        Datos(CalendarioMensualDTO cal) {
            for (DiaCalendarioDTO dia : cal.getDias()) {
                LocalDate fecha = LocalDate.of(cal.getAnio(), cal.getMes(), dia.getDia());

                for (MovimientoCalendarioDTO m : dia.getMovimientos()) {
                    // Hoy el sistema solo registra ENTRADAS (no hay salida). Si en la base
                    // quedara algún registro viejo de SALIDA, no se incluye en este reporte.
                    if (m.getTipoMovimiento() == TipoMovimiento.SALIDA) continue;

                    Clase clase = clasificar(m);

                    Fila f = new Fila();
                    f.fecha = fecha;
                    f.hora = m.getHora();
                    f.empleado = m.getNombreEmpleado() != null ? m.getNombreEmpleado() : "(no registrado)";
                    f.cedula = m.getCedula();
                    f.clase = clase;
                    f.motivo = textoMotivo(m, clase);
                    filas.add(f);

                    int[] c = porDia.computeIfAbsent(dia.getDia(), k -> new int[3]);
                    Empleado e = empleados.computeIfAbsent(
                            m.getCedula() != null ? m.getCedula() : "?", k -> new Empleado());
                    e.nombre = f.empleado;
                    e.cedula = m.getCedula();

                    switch (clase) {
                        case AUTORIZADO:
                            c[0]++;
                            totalAutorizados++;
                            personasQueIngresaron.add(e.cedula);
                            e.dias.add(fecha);
                            if (e.primero == null || fecha.isBefore(e.primero)) e.primero = fecha;
                            if (e.ultimo == null || fecha.isAfter(e.ultimo)) e.ultimo = fecha;
                            break;
                        case RECHAZADO:
                            c[1]++;
                            totalRechazados++;
                            e.rechazos++;
                            break;
                        default:
                            c[2]++;
                            totalReescaneos++;
                    }
                }
            }

            for (int[] c : porDia.values()) {
                if (c[0] > 0) diasConIngresos++;
                maxAutorizadosEnUnDia = Math.max(maxAutorizadosEnUnDia, c[0]);
            }
        }

        /** 0 = sin ingresos; 1..5 = intensidad relativa al día más ocupado del mes. */
        int nivel(int autorizados) {
            if (autorizados <= 0 || maxAutorizadosEnUnDia == 0) return 0;
            double proporcion = (double) autorizados / maxAutorizadosEnUnDia;
            if (proporcion <= 0.2) return 1;
            if (proporcion <= 0.4) return 2;
            if (proporcion <= 0.6) return 3;
            if (proporcion <= 0.8) return 4;
            return 5;
        }

        private static Clase clasificar(MovimientoCalendarioDTO m) {
            if (m.getResultado() == ResultadoIngreso.AUTORIZADO) return Clase.AUTORIZADO;
            String motivo = m.getMotivo();
            if (motivo != null && motivo.startsWith(PREFIJO_REESCANEO)) return Clase.REESCANEO;
            return Clase.RECHAZADO;
        }

        /** "OK" es un texto técnico; en el reporte se muestra algo que entienda cualquier lector. */
        private static String textoMotivo(MovimientoCalendarioDTO m, Clase clase) {
            if (clase == Clase.AUTORIZADO) return "ARL del concesionario vigente";
            return m.getMotivo() != null ? m.getMotivo() : "";
        }
    }

    // ==================================================================
    // Fábrica de estilos: crea cada combinación una sola vez y la reutiliza
    // (Excel tiene un límite de estilos; sin esto se crearía uno por celda).
    // ==================================================================
    private static final class Estilos {
        private final XSSFWorkbook wb;
        private final Map<String, XSSFFont> fuentes = new HashMap<>();
        private final Map<String, XSSFCellStyle> estilos = new HashMap<>();

        Estilos(XSSFWorkbook wb) {
            this.wb = wb;
        }

        Builder nuevo() {
            return new Builder();
        }

        final class Builder {
            private String fondo;
            private String claveFuente = "";
            private XSSFFont fuente;
            private HorizontalAlignment h = HorizontalAlignment.LEFT;
            private VerticalAlignment v = VerticalAlignment.CENTER;
            private String formato;
            private boolean ajustar;
            private int sangria;
            private BorderStyle bTop = BorderStyle.NONE, bRight = BorderStyle.NONE,
                    bBottom = BorderStyle.NONE, bLeft = BorderStyle.NONE;
            private String cTop, cRight, cBottom, cLeft;

            Builder() {
                fuente(10, false, false, GRIS_OSCURO);
            }

            Builder fondo(String hex) { this.fondo = hex; return this; }
            Builder h(HorizontalAlignment x) { this.h = x; return this; }
            Builder v(VerticalAlignment x) { this.v = x; return this; }
            Builder formato(String f) { this.formato = f; return this; }
            Builder ajustar(boolean a) { this.ajustar = a; return this; }
            Builder sangria(int s) { this.sangria = s; return this; }
            Builder top(BorderStyle b, String c) { bTop = b; cTop = c; return this; }
            Builder right(BorderStyle b, String c) { bRight = b; cRight = c; return this; }
            Builder bottom(BorderStyle b, String c) { bBottom = b; cBottom = c; return this; }
            Builder left(BorderStyle b, String c) { bLeft = b; cLeft = c; return this; }

            Builder fuente(int pt, boolean negrita, boolean cursiva, String colorHex) {
                this.claveFuente = pt + "|" + negrita + "|" + cursiva + "|" + colorHex;
                this.fuente = fuentes.computeIfAbsent(claveFuente, k -> {
                    XSSFFont f = wb.createFont();
                    f.setFontName(FUENTE);
                    f.setFontHeightInPoints((short) pt);
                    f.setBold(negrita);
                    f.setItalic(cursiva);
                    f.setColor(color(colorHex));
                    return f;
                });
                return this;
            }

            XSSFCellStyle build() {
                String clave = String.join("#", String.valueOf(fondo), claveFuente, h.name(), v.name(),
                        String.valueOf(formato), String.valueOf(ajustar), String.valueOf(sangria),
                        bTop + ":" + cTop, bRight + ":" + cRight, bBottom + ":" + cBottom, bLeft + ":" + cLeft);
                return estilos.computeIfAbsent(clave, k -> crear());
            }

            private XSSFCellStyle crear() {
                XSSFCellStyle s = wb.createCellStyle();
                if (fondo != null) {
                    s.setFillForegroundColor(color(fondo));
                    s.setFillPattern(FillPatternType.SOLID_FOREGROUND);
                }
                s.setFont(fuente);
                s.setAlignment(h);
                s.setVerticalAlignment(v);
                s.setWrapText(ajustar);
                if (sangria > 0) s.setIndention((short) sangria);
                if (formato != null) s.setDataFormat(wb.createDataFormat().getFormat(formato));

                if (bTop != BorderStyle.NONE) { s.setBorderTop(bTop); s.setTopBorderColor(color(cTop)); }
                if (bRight != BorderStyle.NONE) { s.setBorderRight(bRight); s.setRightBorderColor(color(cRight)); }
                if (bBottom != BorderStyle.NONE) { s.setBorderBottom(bBottom); s.setBottomBorderColor(color(cBottom)); }
                if (bLeft != BorderStyle.NONE) { s.setBorderLeft(bLeft); s.setLeftBorderColor(color(cLeft)); }
                return s;
            }
        }
    }
}