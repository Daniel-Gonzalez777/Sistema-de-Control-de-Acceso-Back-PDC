package com.parquecafe.accesoapi.controller;

import com.parquecafe.accesoapi.dto.CambiarConcesionarioRequest;
import com.parquecafe.accesoapi.dto.ResultadoCargaDTO;
import com.parquecafe.accesoapi.model.Concesionario;
import com.parquecafe.accesoapi.model.Empleado;
import com.parquecafe.accesoapi.repository.ConcesionarioRepository;
import com.parquecafe.accesoapi.repository.EmpleadoRepository;
import com.parquecafe.accesoapi.service.CargaEmpleadosService;
import jakarta.validation.Valid;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

import java.io.IOException;
import java.util.List;
import java.util.NoSuchElementException;

@RestController
@RequestMapping("/api/empleados")
@CrossOrigin(origins = {
        "http://localhost:4200",
        "https://front-sistema-de-control-de-acceso.vercel.app"
})
public class EmpleadoController {

    private final EmpleadoRepository repository;
    private final ConcesionarioRepository concesionarioRepository;
    private final CargaEmpleadosService cargaEmpleadosService;

    public EmpleadoController(EmpleadoRepository repository,
                              ConcesionarioRepository concesionarioRepository,
                              CargaEmpleadosService cargaEmpleadosService) {
        this.repository = repository;
        this.concesionarioRepository = concesionarioRepository;
        this.cargaEmpleadosService = cargaEmpleadosService;
    }

    // Lectura: pública. La usan las pantallas públicas de Visitantes e
    // Historial de visitas para sus selectores (a quién visita, filtro
    // por empresa), y también la pantalla de Empleados (solo Admin).
    @GetMapping
    public List<Empleado> listar(@RequestParam(required = false) Long concesionarioId) {
        if (concesionarioId != null) {
            return repository.findByConcesionarioId(concesionarioId);
        }
        return repository.findAll();
    }

    @GetMapping("/{id}")
    public ResponseEntity<Empleado> obtener(@PathVariable Long id) {
        return repository.findById(id)
                .map(ResponseEntity::ok)
                .orElse(ResponseEntity.notFound().build());
    }

    // Crear/eliminar: exclusivo de Admin (ya no existe el rol Concesionario).
    @PreAuthorize("hasRole('ADMIN')")
    @PostMapping
    public Empleado crear(@Valid @RequestBody Empleado empleado) {
        return repository.save(empleado);
    }

    // Carga masiva: sube un Excel con la lista de empleados de UN concesionario.
    // Columnas del Excel: cedula, nombre y concesionario_nit (las tres obligatorias).
    // Responde con el resumen fila por fila (creados, actualizados, errores).
    @PreAuthorize("hasRole('ADMIN')")
    @PostMapping(value = "/cargar-lista", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResultadoCargaDTO cargarLista(
            @RequestParam("archivo") MultipartFile archivo,
            @RequestParam("concesionarioId") Long concesionarioId) throws IOException {
        try {
            return cargaEmpleadosService.cargarLista(archivo.getInputStream(), concesionarioId);
        } catch (NoSuchElementException e) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, e.getMessage());
        } catch (IllegalArgumentException e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, e.getMessage());
        }
    }

    @PreAuthorize("hasRole('ADMIN')")
    @PutMapping("/{id}")
    public ResponseEntity<Empleado> actualizar(@PathVariable Long id, @Valid @RequestBody Empleado datos) {
        return repository.findById(id)
                .map(existente -> {
                    existente.setCedula(datos.getCedula());
                    existente.setNombre(datos.getNombre());
                    // El concesionario NO se cambia aquí: para mover a un empleado de empresa
                    // se usa POST /{id}/cambiar-concesionario (botón "Cambiar de concesionario").
                    existente.setActivo(datos.isActivo());
                    return ResponseEntity.ok(repository.save(existente));
                })
                .orElse(ResponseEntity.notFound().build());
    }

    // Mueve a un empleado a otro concesionario. Sus ingresos registrados quedan con él: a partir
    // de ahora cuentan (y se reportan) en el concesionario nuevo, y su ingreso depende del ARL de ese.
    @PreAuthorize("hasRole('ADMIN')")
    @PostMapping("/{id}/cambiar-concesionario")
    public Empleado cambiarConcesionario(@PathVariable Long id, @RequestBody CambiarConcesionarioRequest solicitud) {
        Empleado empleado = repository.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Empleado no encontrado"));

        if (solicitud == null || solicitud.concesionarioId() == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Falta indicar el concesionario de destino");
        }
        Concesionario destino = concesionarioRepository.findById(solicitud.concesionarioId())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.BAD_REQUEST,
                        "El concesionario de destino no existe"));

        if (empleado.getConcesionario() != null && destino.getId().equals(empleado.getConcesionario().getId())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "El empleado ya pertenece a " + destino.getNombre());
        }

        empleado.setConcesionario(destino);
        return repository.save(empleado);
    }

    @PreAuthorize("hasRole('ADMIN')")
    @DeleteMapping("/{id}")
    public ResponseEntity<Void> eliminar(@PathVariable Long id) {
        if (!repository.existsById(id)) {
            return ResponseEntity.notFound().build();
        }
        try {
            repository.deleteById(id);
        } catch (DataIntegrityViolationException e) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "No se puede eliminar: este empleado ya tiene información asociada " +
                            "(visitas o historial de ingresos). Márcalo como Inactivo en su lugar.");
        }
        return ResponseEntity.noContent().build();
    }
}