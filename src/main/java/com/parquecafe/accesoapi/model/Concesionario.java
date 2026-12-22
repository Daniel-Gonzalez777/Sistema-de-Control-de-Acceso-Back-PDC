package com.parquecafe.accesoapi.model;

import jakarta.persistence.*;
import jakarta.validation.constraints.NotBlank;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.LocalDate;

@Entity
@Table(name = "concesionario")
@Getter
@Setter
@NoArgsConstructor
public class Concesionario {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @NotBlank
    @Column(nullable = false)
    private String nombre;

    @Column(unique = true)
    private String nit;

    // RN-04: si un concesionario está inactivo, ninguno de sus empleados
    // puede quedar autorizado, sin importar si su ARL está vigente.
    @Column(nullable = false)
    private boolean activo = true;

    // ARL del concesionario. NULL = nunca se ha activado (o se desactivó a mano).
    // Si tiene fecha, el ARL está vigente mientras HOY sea anterior a esa fecha
    // (que es el próximo día límite de pago según el NIT). Ver ArlVigenciaService.
    @Column(name = "arl_vigente_hasta")
    private LocalDate arlVigenteHasta;
}