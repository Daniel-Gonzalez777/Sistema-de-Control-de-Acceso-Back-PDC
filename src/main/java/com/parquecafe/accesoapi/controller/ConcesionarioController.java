package com.parquecafe.accesoapi.controller;

import com.parquecafe.accesoapi.dto.ConcesionarioDTO;
import com.parquecafe.accesoapi.model.Concesionario;
import com.parquecafe.accesoapi.repository.ConcesionarioRepository;
import com.parquecafe.accesoapi.service.ArlVigenciaService;
import jakarta.validation.Valid;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDate;
import java.util.List;
import java.util.Objects;

@RestController
@RequestMapping("/api/concesionarios")
@CrossOrigin(origins = {
        "http://localhost:4200",
        "https://front-sistema-de-control-de-acceso.vercel.app"
})
public class ConcesionarioController {

    private final ConcesionarioRepository repository;
    private final ArlVigenciaService arlVigenciaService;

    public ConcesionarioController(ConcesionarioRepository repository, ArlVigenciaService arlVigenciaService) {
        this.repository = repository;
        this.arlVigenciaService = arlVigenciaService;
    }

    // Lectura: pública. La usan las pantallas públicas de Visitantes e
    // Historial de visitas para sus selectores (filtro por empresa), y
    // también la pantalla de Concesionarios (solo Admin).
    @GetMapping
    public List<ConcesionarioDTO> listar() {
        LocalDate hoy = LocalDate.now();
        return repository.findAll().stream().map(c -> aDto(c, hoy)).toList();
    }

    @GetMapping("/{id}")
    public ResponseEntity<ConcesionarioDTO> obtener(@PathVariable Long id) {
        return repository.findById(id)
                .map(c -> ResponseEntity.ok(aDto(c, LocalDate.now())))
                .orElse(ResponseEntity.notFound().build());
    }

    // Crear/editar/eliminar: exclusivo de Admin.
    @PreAuthorize("hasRole('ADMIN')")
    @PostMapping
    public ConcesionarioDTO crear(@Valid @RequestBody Concesionario concesionario) {
        // El ARL solo se activa con su botón (más abajo), nunca al crear.
        concesionario.setArlVigenteHasta(null);
        return aDto(repository.save(concesionario), LocalDate.now());
    }

    @PreAuthorize("hasRole('ADMIN')")
    @PutMapping("/{id}")
    public ResponseEntity<ConcesionarioDTO> actualizar(@PathVariable Long id, @Valid @RequestBody Concesionario datos) {
        return repository.findById(id)
                .map(existente -> {
                    boolean cambioElNit = !Objects.equals(existente.getNit(), datos.getNit());
                    existente.setNombre(datos.getNombre());
                    existente.setNit(datos.getNit());
                    existente.setActivo(datos.isActivo());
                    // La fecha de vigencia se calculó con el NIT anterior: ya no sirve.
                    // El admin tiene que volver a activar el ARL.
                    if (cambioElNit) {
                        existente.setArlVigenteHasta(null);
                    }
                    return ResponseEntity.ok(aDto(repository.save(existente), LocalDate.now()));
                })
                .orElse(ResponseEntity.notFound().build());
    }

    // ---- ARL del concesionario (botón de la pestaña Concesionarios) ----

    // Activa el ARL: queda vigente hasta el próximo día límite de pago según el NIT.
    // Si ya estaba activo, no pasa nada raro: se recalcula la misma fecha.
    @PreAuthorize("hasRole('ADMIN')")
    @PostMapping("/{id}/arl/activar")
    public ConcesionarioDTO activarArl(@PathVariable Long id) {
        Concesionario c = buscar(id);
        if (!c.isActivo()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "El concesionario está inactivo. Actívalo primero para poder activar su ARL.");
        }
        LocalDate hoy = LocalDate.now();
        try {
            c.setArlVigenteHasta(arlVigenciaService.calcularVigenteHasta(c.getNit(), hoy));
        } catch (IllegalArgumentException e) {
            // NIT vacío o sin dígitos suficientes
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, e.getMessage());
        }
        return aDto(repository.save(c), hoy);
    }

    // Desactivación manual (por si se activó por error o dejó de estar al día).
    @PreAuthorize("hasRole('ADMIN')")
    @PostMapping("/{id}/arl/desactivar")
    public ConcesionarioDTO desactivarArl(@PathVariable Long id) {
        Concesionario c = buscar(id);
        c.setArlVigenteHasta(null);
        return aDto(repository.save(c), LocalDate.now());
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
                    "No se puede eliminar: este concesionario ya tiene empleados asociados. " +
                            "Márcalo como Inactivo en su lugar.");
        }
        return ResponseEntity.noContent().build();
    }

    private Concesionario buscar(Long id) {
        return repository.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Concesionario no encontrado"));
    }

    // Convierte la entidad al DTO con el estado del ARL calculado para "hoy".
    // Si el NIT no sirve (vacío o sin dígitos), el concesionario sigue listándose
    // normal, solo que sin fechas de ARL y con nitValidoParaArl = false.
    private ConcesionarioDTO aDto(Concesionario c, LocalDate hoy) {
        Integer diaHabil = null;
        LocalDate proximoLimite = null;
        boolean nitValido = true;
        try {
            diaHabil = arlVigenciaService.diaHabilLimite(c.getNit());
            proximoLimite = arlVigenciaService.proximoDiaLimite(c.getNit(), hoy);
        } catch (IllegalArgumentException e) {
            nitValido = false;
        }
        return new ConcesionarioDTO(
                c.getId(), c.getNombre(), c.getNit(), c.isActivo(),
                c.getArlVigenteHasta(),
                arlVigenciaService.estaVigente(c.getArlVigenteHasta(), hoy),
                proximoLimite, diaHabil, nitValido);
    }
}