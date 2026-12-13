package es.hair.backend.citas.controller;

import es.hair.backend.auth.security.UsuarioAutenticado;
import es.hair.backend.citas.CitasDtos.CitaResponse;
import es.hair.backend.citas.CitasDtos.MisCitasResponse;
import es.hair.backend.citas.CitasDtos.ReservaRequest;
import es.hair.backend.citas.CitasException;
import es.hair.backend.citas.CitasService;
import jakarta.validation.Valid;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.time.LocalTime;
import java.time.YearMonth;
import java.time.format.DateTimeParseException;
import java.util.List;

@RestController
@RequestMapping("/api/citas")
public class CitasController {

    private final CitasService citas;

    public CitasController(CitasService citas) {
        this.citas = citas;
    }

    @GetMapping("/disponibilidad")
    public List<LocalDate> fechasDisponibles(@RequestParam String mes) {
        try {
            return citas.fechasDisponibles(YearMonth.parse(mes));
        } catch (DateTimeParseException e) {
            throw new CitasException(HttpStatus.BAD_REQUEST,
                    "El mes debe tener el formato AAAA-MM.");
        }
    }

    @GetMapping("/disponibilidad/{fecha}")
    public List<LocalTime> huecosDisponibles(
            @PathVariable("fecha") @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate fecha) {
        return citas.huecosDisponibles(fecha);
    }

    @GetMapping("/mias")
    public MisCitasResponse misCitas(@AuthenticationPrincipal UsuarioAutenticado autenticado) {
        return citas.misCitas(autenticado.id());
    }

    @PostMapping
    public ResponseEntity<CitaResponse> reservar(
            @AuthenticationPrincipal UsuarioAutenticado autenticado,
            @Valid @RequestBody ReservaRequest request) {
        return ResponseEntity.status(201).body(citas.reservar(autenticado.id(), request));
    }

    @PatchMapping("/{id}/cancelacion")
    public CitaResponse cancelar(@AuthenticationPrincipal UsuarioAutenticado autenticado,
                                 @PathVariable long id) {
        return citas.cancelar(autenticado.id(), id);
    }
}
