package com.parquecafe.accesoapi.dto;

import java.time.LocalDate;

/**
 * Lo que el front recibe de un concesionario. Incluye los mismos campos de siempre
 * (id, nombre, nit, activo) y el estado del ARL ya calculado por el backend, para que
 * la pantalla no tenga que saber de días hábiles ni de festivos.
 *
 * @param arlVigenteHasta  fecha guardada al activar el ARL (null = nunca activado / desactivado a mano)
 * @param arlActiva        true si el ARL está vigente HOY (hoy es anterior a arlVigenteHasta)
 * @param proximoDiaLimite próximo día límite de pago según el NIT (null si el NIT no sirve para calcularlo)
 * @param diaHabilLimite   2 a 16: qué día hábil del mes vence el pago de este NIT (null si el NIT no sirve)
 * @param nitValidoParaArl false si el NIT está vacío o no tiene al menos 2 dígitos; en ese caso no se puede activar el ARL
 */
public record ConcesionarioDTO(
        Long id,
        String nombre,
        String nit,
        boolean activo,
        LocalDate arlVigenteHasta,
        boolean arlActiva,
        LocalDate proximoDiaLimite,
        Integer diaHabilLimite,
        boolean nitValidoParaArl
) {
}