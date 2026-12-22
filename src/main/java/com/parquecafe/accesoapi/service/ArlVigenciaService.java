package com.parquecafe.accesoapi.service;

import org.springframework.stereotype.Service;

import com.parquecafe.accesoapi.util.CalendarioHabilColombia;

import java.time.LocalDate;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;

/**
 * Reglas de vigencia del ARL de un concesionario.
 *
 * - El día límite de pago de cada mes depende de los dos últimos dígitos del NIT:
 *   00-07 -> 2.º día hábil, 08-14 -> 3.º, ... 94-99 -> 16.º (tabla de abajo).
 * - Cuando el admin activa el ARL, se guarda UNA fecha: arl_vigente_hasta = el
 *   próximo día límite posterior a hoy.
 * - El ARL está vigente mientras hoy sea ANTES de esa fecha. Es decir, se
 *   desactiva al empezar el día límite. No hace falta ningún cron: se compara
 *   la fecha en cada validación de ingreso.
 *
 * Si algún día se decide que cubra hasta el final del día límite, el único
 * lugar que cambia es estaVigente() (y proximoDiaLimite(), que pasaría a
 * comparar con "no antes de hoy").
 */
@Service
public class ArlVigenciaService {

    /** Tope de cada rango de dos dígitos; el índice 0 corresponde al 2.º día hábil. */
    private static final int[] TOPE_DE_RANGO = {7, 14, 21, 28, 35, 42, 49, 56, 63, 69, 75, 81, 87, 93, 99};
    private static final int PRIMER_DIA_HABIL_DE_LA_TABLA = 2;

    /** Número de día hábil (2 a 16) que corresponde a este NIT. */
    public int diaHabilLimite(String nit) {
        int ultimosDos = ultimosDosDigitos(nit);
        for (int i = 0; i < TOPE_DE_RANGO.length; i++) {
            if (ultimosDos <= TOPE_DE_RANGO[i]) {
                return PRIMER_DIA_HABIL_DE_LA_TABLA + i;
            }
        }
        throw new IllegalStateException("Dígitos fuera de rango: " + ultimosDos);
    }

    /** Fecha límite de pago del ARL de ese NIT en el mes indicado. */
    public LocalDate diaLimite(String nit, YearMonth mes) {
        return CalendarioHabilColombia.enesimoDiaHabil(mes, diaHabilLimite(nit));
    }

    /** Próximo día límite ESTRICTAMENTE posterior a "hoy" (si hoy es el día límite, devuelve el del mes siguiente). */
    public LocalDate proximoDiaLimite(String nit, LocalDate hoy) {
        YearMonth mes = YearMonth.from(hoy);
        LocalDate limiteDeEsteMes = diaLimite(nit, mes);
        return limiteDeEsteMes.isAfter(hoy) ? limiteDeEsteMes : diaLimite(nit, mes.plusMonths(1));
    }

    /** Fecha con la que se debe guardar arl_vigente_hasta al activar hoy. */
    public LocalDate calcularVigenteHasta(String nit, LocalDate hoy) {
        return proximoDiaLimite(nit, hoy);
    }

    /** true si el ARL sigue vigente hoy. null = nunca se activó (o se desactivó a mano). */
    public boolean estaVigente(LocalDate arlVigenteHasta, LocalDate hoy) {
        return arlVigenteHasta != null && hoy.isBefore(arlVigenteHasta);
    }

    /**
     * Motivo por el que el ARL NO permite el ingreso, o null si el ARL está vigente.
     * Lo usa IngresoService para el mensaje que ve el vigilante.
     *   - nunca activado / desactivado a mano -> "no está activado"
     *   - ya pasó el día límite              -> "venció el dd/MM/yyyy"
     */
    public String motivoArlNoVigente(String nombreConcesionario, LocalDate arlVigenteHasta, LocalDate hoy) {
        if (estaVigente(arlVigenteHasta, hoy)) {
            return null;
        }
        if (arlVigenteHasta == null) {
            return "El ARL del concesionario " + nombreConcesionario + " no está activado";
        }
        return "El ARL del concesionario " + nombreConcesionario + " venció el "
                + arlVigenteHasta.format(DateTimeFormatter.ofPattern("dd/MM/yyyy"));
    }

    /**
     * Últimos dos dígitos del NIT. Acepta "900123400", "900.123.400" y también
     * "900123400-5" (en ese caso ignora el dígito de verificación que va después del guion).
     */
    int ultimosDosDigitos(String nit) {
        if (nit == null || nit.isBlank()) {
            throw new IllegalArgumentException("El concesionario no tiene NIT registrado");
        }
        String base = nit.trim();
        int guion = base.indexOf('-');
        if (guion >= 0) {
            base = base.substring(0, guion);
        }
        String digitos = base.replaceAll("\\D", "");
        if (digitos.length() < 2) {
            throw new IllegalArgumentException("El NIT '" + nit + "' no es válido: necesita al menos 2 dígitos");
        }
        return Integer.parseInt(digitos.substring(digitos.length() - 2));
    }
}