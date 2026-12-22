package com.parquecafe.accesoapi.service;

import com.parquecafe.accesoapi.repository.RegistroIngresoEmpleadoRepository;
import com.parquecafe.accesoapi.repository.RegistroVisitaRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;

/**
 * Limpieza automática del historial. Corre sola todos los días a las
 * 3:00 a.m. (hora del servidor) Y TAMBIÉN una vez cada vez que la aplicación
 * arranca (en Render gratis el servicio se duerme, así que el cron de las
 * 3 a.m. puede no ejecutarse; al despertar, se pone al día). Limpia DOS cosas:
 *
 *   1) Ingresos de empleados (14 días) -- se conserva siempre el último
 *      movimiento de cada empleado, aunque tenga más de 14 días
 *      (para no perder el rastro de quién sigue dentro).
 *   2) Visitas (14 días) -- se conservan siempre las visitas que siguen
 *      ABIERTAS (sin hora de salida registrada), por la misma razón.
 *
 * (Ya no se limpian afiliaciones: el ARL ahora es una sola fecha por
 * concesionario, ver ArlVigenciaService.)
 */
@Service
public class LimpiezaHistorialService {

    private static final Logger log = LoggerFactory.getLogger(LimpiezaHistorialService.class);
    private static final int DIAS_DE_RETENCION = 14;

    private final RegistroIngresoEmpleadoRepository registroRepository;
    private final RegistroVisitaRepository registroVisitaRepository;

    public LimpiezaHistorialService(RegistroIngresoEmpleadoRepository registroRepository,
                                    RegistroVisitaRepository registroVisitaRepository) {
        this.registroRepository = registroRepository;
        this.registroVisitaRepository = registroVisitaRepository;
    }

    // cron: segundo minuto hora día-mes mes día-semana -> "0 0 3 * * *" = todos los días a las 3:00:00 a.m.
    @Scheduled(cron = "0 0 3 * * *")
    public void limpiarHistorialAntiguo() {
        LocalDateTime fechaLimite = LocalDateTime.now().minusDays(DIAS_DE_RETENCION);

        // Cada limpieza va en su propio try/catch: si una falla, la otra
        // igual se ejecuta.
        try {
            int ingresosEliminados = registroRepository.eliminarAnterioresAConservandoUltimoPorEmpleado(fechaLimite);
            log.info("Limpieza de historial de ingresos: {} registro(s) con más de {} días eliminado(s) (se conservó el último movimiento de cada empleado)",
                    ingresosEliminados, DIAS_DE_RETENCION);
        } catch (Exception e) {
            log.error("Falló la limpieza del historial de ingresos", e);
        }

        try {
            int visitasEliminadas = registroVisitaRepository.eliminarVisitasCerradasAnterioresA(fechaLimite);
            log.info("Limpieza de historial de visitas: {} visita(s) cerrada(s) con más de {} días eliminada(s) (se conservaron las visitas todavía abiertas)",
                    visitasEliminadas, DIAS_DE_RETENCION);
        } catch (Exception e) {
            log.error("Falló la limpieza del historial de visitas", e);
        }
    }

    // Se ejecuta una vez cuando la aplicación ya terminó de arrancar. Es seguro
    // repetirla: si no hay nada viejo que borrar, simplemente no borra nada.
    @EventListener(ApplicationReadyEvent.class)
    public void limpiarAlArrancar() {
        log.info("Aplicación iniciada: ejecutando limpieza de historial pendiente");
        limpiarHistorialAntiguo();
    }
}