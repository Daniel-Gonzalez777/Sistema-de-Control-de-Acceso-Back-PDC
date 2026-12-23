package com.parquecafe.accesoapi.service;

import com.parquecafe.accesoapi.dto.ErrorFilaDTO;
import com.parquecafe.accesoapi.dto.FilaExcelEmpleado;
import com.parquecafe.accesoapi.dto.ResultadoCargaDTO;
import com.parquecafe.accesoapi.model.Concesionario;
import com.parquecafe.accesoapi.model.Empleado;
import com.parquecafe.accesoapi.repository.ConcesionarioRepository;
import com.parquecafe.accesoapi.repository.EmpleadoRepository;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Optional;

/**
 * Carga masiva de la LISTA DE EMPLEADOS de un concesionario (ya no hay afiliaciones:
 * el ARL se maneja por concesionario, ver ArlVigenciaService).
 *
 * Reglas:
 *  - El NIT de cada fila debe coincidir con el del concesionario elegido al subir el archivo.
 *  - Cédula nueva                 -> se crea el empleado (activo) en el concesionario elegido.
 *  - Cédula del MISMO concesionario -> se actualiza el nombre; NO se cambia su estado
 *                                    activo/inactivo.
 *  - Cédula de OTRO concesionario -> se rechaza la fila: un empleado no puede estar en dos
 *                                    concesionarios. Si cambió de empresa, el admin lo mueve con el botón
 *                                    "Cambiar de concesionario" de la pantalla de Empleados.
 *  - Cédula repetida en el archivo -> se rechaza la segunda aparición.
 *  - Los empleados que NO aparecen en el archivo no se tocan (para desactivar a alguien,
 *    se usa la pantalla de empleados).
 *
 * Un error en una fila NO detiene las demás: se acumula y se reporta al final.
 */
@Service
public class CargaEmpleadosService {

    private static final int MAX_CEDULA = 20;   // empleado.cedula VARCHAR(20)
    private static final int MAX_NOMBRE = 255;

    private final ExcelEmpleadoLector lector;
    private final ConcesionarioRepository concesionarioRepository;
    private final EmpleadoRepository empleadoRepository;

    public CargaEmpleadosService(ExcelEmpleadoLector lector,
                                 ConcesionarioRepository concesionarioRepository,
                                 EmpleadoRepository empleadoRepository) {
        this.lector = lector;
        this.concesionarioRepository = concesionarioRepository;
        this.empleadoRepository = empleadoRepository;
    }

    /** @throws NoSuchElementException si el concesionario no existe; IllegalArgumentException si el archivo no sirve. */
    public ResultadoCargaDTO cargarLista(InputStream archivo, Long concesionarioId) throws IOException {
        Concesionario concesionario = concesionarioRepository.findById(concesionarioId)
                .orElseThrow(() -> new NoSuchElementException("Concesionario no encontrado (id=" + concesionarioId + ")"));

        List<FilaExcelEmpleado> filas = lector.leer(archivo);
        if (filas.isEmpty()) {
            throw new IllegalArgumentException(
                    "El archivo no tiene empleados para cargar. Revisa que los datos estén debajo de los encabezados.");
        }
        return procesarFilas(filas, concesionario);
    }

    // Visible dentro del paquete para poder probarlo sin leer un Excel.
    ResultadoCargaDTO procesarFilas(List<FilaExcelEmpleado> filas, Concesionario concesionario) {
        int exitosas = 0;
        int creados = 0;
        int actualizados = 0;
        List<ErrorFilaDTO> errores = new ArrayList<>();
        Map<String, Integer> cedulasVistas = new HashMap<>();

        for (FilaExcelEmpleado fila : filas) {
            try {
                validarFila(fila, concesionario);

                Integer filaAnterior = cedulasVistas.putIfAbsent(fila.cedula(), fila.numeroFila());
                if (filaAnterior != null) {
                    throw new IllegalArgumentException("La cédula " + fila.cedula()
                            + " está repetida en el archivo (ya aparece en la fila " + filaAnterior + ")");
                }

                Optional<Empleado> existente = empleadoRepository.findByCedula(fila.cedula());
                if (existente.isPresent() && !esDelConcesionario(existente.get(), concesionario)) {
                    throw new IllegalArgumentException("La cédula " + fila.cedula()
                            + " ya está registrada en otro concesionario ("
                            + existente.get().getConcesionario().getNombre() + "). Un empleado no puede estar en "
                            + "dos concesionarios; si cambió de empresa, el administrador debe moverlo con el botón \"Cambiar de concesionario\" de la pantalla de Empleados.");
                }

                boolean esNuevo = existente.isEmpty();
                Empleado empleado = existente.orElseGet(Empleado::new);
                empleado.setCedula(fila.cedula());
                empleado.setNombre(fila.nombre());
                empleado.setConcesionario(concesionario);
                empleadoRepository.save(empleado);

                exitosas++;
                if (esNuevo) {
                    creados++;
                } else {
                    actualizados++;
                }
            } catch (Exception e) {
                errores.add(new ErrorFilaDTO(fila.numeroFila(), fila.cedula(), e.getMessage()));
            }
        }

        return new ResultadoCargaDTO(filas.size(), exitosas, errores.size(), creados, actualizados, errores);
    }

    private void validarFila(FilaExcelEmpleado fila, Concesionario concesionario) {
        if (fila.cedula() == null) {
            throw new IllegalArgumentException("La cédula está vacía");
        }
        if (fila.cedula().length() > MAX_CEDULA) {
            throw new IllegalArgumentException("La cédula " + fila.cedula() + " es demasiado larga (máximo "
                    + MAX_CEDULA + " caracteres)");
        }
        if (fila.nombre() == null) {
            throw new IllegalArgumentException("El nombre está vacío");
        }
        if (fila.nombre().length() > MAX_NOMBRE) {
            throw new IllegalArgumentException("El nombre es demasiado largo (máximo " + MAX_NOMBRE + " caracteres)");
        }

        // El NIT de la fila es OBLIGATORIO y debe coincidir con el concesionario que se
        // seleccionó al subir el archivo. Es el cruce de seguridad que evita subir, por
        // error, la lista de una empresa a nombre de otra.
        if (fila.nit() == null) {
            throw new IllegalArgumentException("El NIT del concesionario está vacío en esta fila");
        }
        if (concesionario.getNit() == null || concesionario.getNit().isBlank()) {
            throw new IllegalArgumentException(
                    "El concesionario seleccionado no tiene NIT registrado, no se puede validar el archivo");
        }
        if (!soloDigitosDelNit(fila.nit()).equals(soloDigitosDelNit(concesionario.getNit()))) {
            throw new IllegalArgumentException("El NIT de la fila (" + fila.nit()
                    + ") no coincide con el del concesionario seleccionado (" + concesionario.getNit() + ")");
        }
    }

    private boolean esDelConcesionario(Empleado empleado, Concesionario concesionario) {
        return empleado.getConcesionario() != null
                && empleado.getConcesionario().getId() != null
                && empleado.getConcesionario().getId().equals(concesionario.getId());
    }

    /** "900.123.400-5" y "900123400" cuentan como el mismo NIT (se ignora el dígito de verificación tras el guion). */
    static String soloDigitosDelNit(String nit) {
        String base = nit.trim();
        int guion = base.indexOf('-');
        if (guion >= 0) {
            base = base.substring(0, guion);
        }
        return base.replaceAll("\\D", "");
    }
}