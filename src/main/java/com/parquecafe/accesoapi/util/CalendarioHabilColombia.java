package com.parquecafe.accesoapi.util;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.temporal.TemporalAdjusters;
import java.util.Collections;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Calendario de días hábiles de Colombia.
 *
 * Día hábil = lunes a SÁBADO que no sea festivo nacional (el domingo nunca cuenta).
 *
 * OJO: en la empresa el sábado se cuenta como día hábil, por eso SABADO_ES_HABIL = true.
 * El calendario legal de la PILA (Decreto 1990 de 2016) cuenta solo lunes a viernes; si algún
 * día los plazos deben coincidir exactamente con el calendario legal, basta poner la constante
 * en false.
 *
 * Los festivos se calculan por reglas (no hay una lista escrita a mano por año):
 *   - Fijos: se quedan en su fecha (1 ene, 1 may, 20 jul, 7 ago, 8 dic, 25 dic).
 *   - Ley Emiliani (Ley 51 de 1983): si no caen lunes, pasan al lunes siguiente
 *     (6 ene, 19 mar, 29 jun, 15 ago, 12 oct, 1 nov, 11 nov).
 *   - Semana Santa: Jueves y Viernes Santo se quedan; Ascensión, Corpus Christi y
 *     Sagrado Corazón se calculan desde el Domingo de Pascua y pasan al lunes.
 *   - Desde 2027: 9 de julio, Nuestra Señora del Rosario de Chiquinquirá
 *     (Ley 2578 de 2026), también movido al lunes.
 *
 * Si el Congreso crea o elimina un festivo, solo hay que tocar el método
 * calcularFestivos(). Las pruebas (PruebaArl) comparan 2026 y 2027 contra el
 * calendario oficial publicado.
 */
public final class CalendarioHabilColombia {

    /** true = el sábado cuenta como día hábil (regla de la empresa). false = solo lunes a viernes. */
    private static final boolean SABADO_ES_HABIL = true;

    private static final Map<Integer, Set<LocalDate>> CACHE = new ConcurrentHashMap<>();

    private CalendarioHabilColombia() {
    }

    public static Set<LocalDate> festivos(int anio) {
        return CACHE.computeIfAbsent(anio, CalendarioHabilColombia::calcularFestivos);
    }

    public static boolean esFestivo(LocalDate fecha) {
        return festivos(fecha.getYear()).contains(fecha);
    }

    public static boolean esDiaHabil(LocalDate fecha) {
        DayOfWeek d = fecha.getDayOfWeek();
        if (d == DayOfWeek.SUNDAY || (d == DayOfWeek.SATURDAY && !SABADO_ES_HABIL)) {
            return false;
        }
        return !esFestivo(fecha);
    }

    /** n-ésimo día hábil del mes (n = 1 es el primero). */
    public static LocalDate enesimoDiaHabil(YearMonth mes, int n) {
        if (n < 1) {
            throw new IllegalArgumentException("El número de día hábil debe ser 1 o mayor");
        }
        int contados = 0;
        for (int dia = 1; dia <= mes.lengthOfMonth(); dia++) {
            LocalDate fecha = mes.atDay(dia);
            if (esDiaHabil(fecha) && ++contados == n) {
                return fecha;
            }
        }
        throw new IllegalArgumentException("El mes " + mes + " no tiene " + n + " días hábiles");
    }

    private static Set<LocalDate> calcularFestivos(int anio) {
        Set<LocalDate> f = new HashSet<>();

        // Fijos
        f.add(LocalDate.of(anio, 1, 1));    // Año Nuevo
        f.add(LocalDate.of(anio, 5, 1));    // Día del Trabajo
        f.add(LocalDate.of(anio, 7, 20));   // Independencia de Colombia
        f.add(LocalDate.of(anio, 8, 7));    // Batalla de Boyacá
        f.add(LocalDate.of(anio, 12, 8));   // Inmaculada Concepción
        f.add(LocalDate.of(anio, 12, 25));  // Navidad

        // Ley Emiliani: pasan al lunes siguiente
        f.add(alLunes(LocalDate.of(anio, 1, 6)));    // Reyes Magos
        f.add(alLunes(LocalDate.of(anio, 3, 19)));   // San José
        f.add(alLunes(LocalDate.of(anio, 6, 29)));   // San Pedro y San Pablo
        f.add(alLunes(LocalDate.of(anio, 8, 15)));   // Asunción de la Virgen
        f.add(alLunes(LocalDate.of(anio, 10, 12)));  // Día de la Raza
        f.add(alLunes(LocalDate.of(anio, 11, 1)));   // Todos los Santos
        f.add(alLunes(LocalDate.of(anio, 11, 11)));  // Independencia de Cartagena
        if (anio >= 2027) {
            f.add(alLunes(LocalDate.of(anio, 7, 9)));  // Chiquinquirá (Ley 2578 de 2026)
        }

        // Semana Santa
        LocalDate pascua = domingoDePascua(anio);
        f.add(pascua.minusDays(3));                   // Jueves Santo
        f.add(pascua.minusDays(2));                   // Viernes Santo
        f.add(alLunes(pascua.plusDays(39)));          // Ascensión del Señor
        f.add(alLunes(pascua.plusDays(60)));          // Corpus Christi
        f.add(alLunes(pascua.plusDays(68)));          // Sagrado Corazón

        return Collections.unmodifiableSet(f);
    }

    /** Si la fecha ya es lunes se queda; si no, pasa al lunes siguiente. */
    private static LocalDate alLunes(LocalDate fecha) {
        return fecha.getDayOfWeek() == DayOfWeek.MONDAY
                ? fecha
                : fecha.with(TemporalAdjusters.next(DayOfWeek.MONDAY));
    }

    /** Domingo de Pascua (algoritmo gregoriano de Meeus/Jones/Butcher). */
    static LocalDate domingoDePascua(int y) {
        int a = y % 19;
        int b = y / 100;
        int c = y % 100;
        int d = b / 4;
        int e = b % 4;
        int g = (8 * b + 13) / 25;
        int h = (19 * a + b - d - g + 15) % 30;
        int i = c / 4;
        int k = c % 4;
        int l = (32 + 2 * e + 2 * i - h - k) % 7;
        int m = (a + 11 * h + 19 * l) / 433;
        int mes = (h + l - 7 * m + 90) / 25;
        int dia = (h + l - 7 * m + 33 * mes + 19) % 32;
        return LocalDate.of(y, mes, dia);
    }
}