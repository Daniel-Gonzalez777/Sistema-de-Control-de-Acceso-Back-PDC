package com.parquecafe.accesoapi.dto;

/**
 * UNA fila de la lista de empleados del Excel, ya leída pero todavía sin guardar.
 *
 * @param numeroFila fila tal como se ve en Excel (1 = primera), para señalar errores exactos
 * @param cedula     ya limpia (sin puntos ni espacios); null si la celda estaba vacía
 * @param nit        NIT de la fila (obligatorio): se compara con el del concesionario elegido al subir el archivo
 */
public record FilaExcelEmpleado(
        int numeroFila,
        String cedula,
        String nombre,
        String nit
) {
}