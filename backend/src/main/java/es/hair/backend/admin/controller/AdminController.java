package es.hair.backend.admin.controller;

import es.hair.backend.admin.service.EstadisticasService;
import es.hair.backend.admin.dto.EstadisticasAdminResponse;
import es.hair.backend.auth.EstadoUsuario;
import es.hair.backend.auth.UsuarioAdministracionService;
import es.hair.backend.auth.UsuarioEliminacionService;
import es.hair.backend.auth.dto.PaginaUsuariosAdminResponse;
import es.hair.backend.auth.dto.SolicitudEliminacionResponse;
import es.hair.backend.auth.dto.UsuarioAdminResponse;
import es.hair.backend.auth.security.UsuarioAutenticado;
import es.hair.backend.citas.CitasException;
import es.hair.backend.citas.CitasService;
import es.hair.backend.citas.CitasDtos.MisCitasResponse;
import es.hair.backend.citas.dto.AgendaAdminDtos.AgendaBloqueosResponse;
import es.hair.backend.citas.dto.AgendaAdminDtos.BloquearDiaRequest;
import es.hair.backend.citas.dto.AgendaAdminDtos.BloquearHorarioRequest;
import es.hair.backend.citas.dto.AgendaAdminDtos.BloqueoDiaResponse;
import es.hair.backend.citas.dto.AgendaAdminDtos.BloqueoHorarioResponse;
import es.hair.backend.citas.dto.AgendaAdminDtos.PlantillaImportacionResponse;
import es.hair.backend.citas.dto.CitaAdminResponse;
import es.hair.backend.citas.dto.CrearCitaAdminRequest;
import es.hair.backend.citas.model.EstadoCita;
import es.hair.backend.citas.service.AgendaAdminService;
import es.hair.backend.citas.service.CitaService;
import es.hair.backend.citas.service.PlantillaCalendarioService;
import jakarta.validation.Valid;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.time.LocalDate;
import java.util.List;

@RestController
@RequestMapping("/api/admin")
public class AdminController {

    private final CitaService citas;
    private final CitasService citasCliente;
    private final AgendaAdminService agenda;
    private final UsuarioAdministracionService usuarios;
    private final UsuarioEliminacionService eliminaciones;
    private final PlantillaCalendarioService plantillas;
    private final EstadisticasService estadisticas;

    public AdminController(
            CitaService citas,
            CitasService citasCliente,
            AgendaAdminService agenda,
            UsuarioAdministracionService usuarios,
            UsuarioEliminacionService eliminaciones,
            PlantillaCalendarioService plantillas,
            EstadisticasService estadisticas) {
        this.citas = citas;
        this.citasCliente = citasCliente;
        this.agenda = agenda;
        this.usuarios = usuarios;
        this.eliminaciones = eliminaciones;
        this.plantillas = plantillas;
        this.estadisticas = estadisticas;
    }

    @GetMapping("/citas")
    public List<CitaAdminResponse> consultarCitas(
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate fecha,
            @RequestParam(required = false) EstadoCita estado) {
        return citas.consultarPorFecha(fecha, estado);
    }

    @PostMapping("/citas")
    public ResponseEntity<CitaAdminResponse> crearCita(
            @Valid @RequestBody CrearCitaAdminRequest solicitud) {
        return ResponseEntity.status(201).body(citas.crearParaAdministrador(solicitud));
    }

    @PatchMapping("/citas/{id}/cancelacion")
    public CitaAdminResponse cancelarCita(@PathVariable Long id) {
        return citas.cancelarPorAdministrador(id);
    }

    @GetMapping("/agenda/bloqueos")
    public AgendaBloqueosResponse consultarBloqueos(
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate desde,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate hasta) {
        return agenda.consultarBloqueos(desde, hasta);
    }

    @PostMapping("/agenda/dias-bloqueados")
    public ResponseEntity<BloqueoDiaResponse> bloquearDia(
            @Valid @RequestBody BloquearDiaRequest solicitud) {
        return ResponseEntity.status(201).body(agenda.bloquearDia(solicitud));
    }

    @DeleteMapping("/agenda/dias-bloqueados/{fecha}")
    public ResponseEntity<Void> desbloquearDia(
            @PathVariable @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate fecha) {
        agenda.desbloquearDia(fecha);
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/agenda/bloqueos-horarios")
    public ResponseEntity<BloqueoHorarioResponse> bloquearHorario(
            @Valid @RequestBody BloquearHorarioRequest solicitud) {
        return ResponseEntity.status(201).body(agenda.bloquearHorario(solicitud));
    }

    @DeleteMapping("/agenda/bloqueos-horarios/{id}")
    public ResponseEntity<Void> desbloquearHorario(@PathVariable Long id) {
        agenda.desbloquearHorario(id);
        return ResponseEntity.noContent().build();
    }

    @PostMapping(value = "/agenda/plantillas-mensuales", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public PlantillaImportacionResponse importarPlantillaMensual(
            @AuthenticationPrincipal UsuarioAutenticado administrador,
            @RequestParam("archivo") MultipartFile archivo) {
        return plantillas.importar(archivo, administrador.id());
    }

    @GetMapping("/usuarios")
    public PaginaUsuariosAdminResponse listarUsuarios(
            @RequestParam(name = "page", defaultValue = "0") int page,
            @RequestParam(name = "size", defaultValue = "10") int size,
            @RequestParam(name = "search", defaultValue = "") String search,
            @RequestParam(name = "estado", required = false) EstadoUsuario estado) {
        return usuarios.listarClientes(page, size, search, estado);
    }

    @GetMapping("/estadisticas")
    public EstadisticasAdminResponse consultarEstadisticas(
            @RequestParam(defaultValue = "mes") String periodo) {
        return estadisticas.consultar(periodo);
    }

    @GetMapping("/usuarios/{id}/citas")
    public MisCitasResponse consultarCitasCliente(@PathVariable Long id) {
        usuarios.consultarCliente(id);
        return citasCliente.misCitas(id);
    }

    @PatchMapping("/usuarios/{id}/desactivacion")
    public UsuarioAdminResponse desactivarUsuario(
            @PathVariable Long id,
            @AuthenticationPrincipal UsuarioAutenticado administrador) {
        return usuarios.desactivar(id, administrador.id());
    }

    @PatchMapping("/usuarios/{id}/reactivacion")
    public UsuarioAdminResponse reactivarUsuario(@PathVariable Long id) {
        return usuarios.reactivar(id);
    }

    @DeleteMapping("/usuarios/{id}")
    public ResponseEntity<SolicitudEliminacionResponse> eliminarUsuario(
            @PathVariable Long id,
            @AuthenticationPrincipal UsuarioAutenticado administrador) {
        if (id.equals(administrador.id())) {
            throw new CitasException(HttpStatus.BAD_REQUEST,
                    "Un administrador no puede eliminar su propia cuenta.");
        }
        usuarios.consultarCliente(id);
        return ResponseEntity.accepted().body(eliminaciones.solicitar(id));
    }
}
