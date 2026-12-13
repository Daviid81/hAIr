package es.hair.backend.citas.service;

import es.hair.backend.citas.CitasException;
import es.hair.backend.citas.dao.AgendaAdminDao;
import es.hair.backend.citas.dao.AgendaAdminDao.BloqueoHorario;
import es.hair.backend.citas.dao.AgendaAdminDao.DiaBloqueado;
import es.hair.backend.citas.dao.AgendaDiaLockDao;
import es.hair.backend.citas.dto.AgendaAdminDtos.AgendaBloqueosResponse;
import es.hair.backend.citas.dto.AgendaAdminDtos.BloquearDiaRequest;
import es.hair.backend.citas.dto.AgendaAdminDtos.BloquearHorarioRequest;
import es.hair.backend.citas.dto.AgendaAdminDtos.BloqueoDiaResponse;
import es.hair.backend.citas.dto.AgendaAdminDtos.BloqueoHorarioResponse;
import es.hair.backend.citas.dto.AgendaAdminDtos.CitaCanceladaInfo;
import es.hair.backend.citas.dto.AgendaAdminDtos.PlantillaImportacionResponse;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Set;

@Service
public class AgendaAdminService {

    private final AgendaAdminDao agendaDao;
    private final AgendaDiaLockDao agendaDiaLockDao;
    private final CitaService citaService;

    public AgendaAdminService(
            AgendaAdminDao agendaDao,
            AgendaDiaLockDao agendaDiaLockDao,
            CitaService citaService) {
        this.agendaDao = Objects.requireNonNull(agendaDao);
        this.agendaDiaLockDao = Objects.requireNonNull(agendaDiaLockDao);
        this.citaService = Objects.requireNonNull(citaService);
    }

    @Transactional(readOnly = true)
    public AgendaBloqueosResponse consultarBloqueos(LocalDate desde, LocalDate hasta) {
        validarRango(desde, hasta);
        return new AgendaBloqueosResponse(
                agendaDao.buscarDiasBloqueados(desde, hasta),
                agendaDao.buscarBloqueosHorario(desde, hasta));
    }

    @Transactional
    public BloqueoDiaResponse bloquearDia(BloquearDiaRequest solicitud) {
        Objects.requireNonNull(solicitud, "La solicitud de cierre es obligatoria");
        LocalDate fecha = Objects.requireNonNull(solicitud.fecha(), "La fecha es obligatoria");
        agendaDiaLockDao.bloquearFechas(List.of(fecha));
        try {
            exigirUnaFila(agendaDao.insertarDiaBloqueado(fecha, normalizarMotivo(solicitud.motivo())));
        } catch (DuplicateKeyException e) {
            throw new CitasException(HttpStatus.CONFLICT, "El día ya está bloqueado.");
        }
        List<CitaService.CitaAdminCancelacion> cancelaciones = citaService.cancelarPorBloqueo(
                fecha.atStartOfDay(),
                fecha.plusDays(1).atStartOfDay(),
                "porque la barbería ha bloqueado el día completo");
        return new BloqueoDiaResponse(
                fecha,
                normalizarMotivo(solicitud.motivo()),
                cancelaciones.size(),
                detallesCancelaciones(cancelaciones));
    }

    @Transactional
    public void desbloquearDia(LocalDate fecha) {
        Objects.requireNonNull(fecha, "La fecha es obligatoria");
        agendaDiaLockDao.bloquearFechas(List.of(fecha));
        if (agendaDao.eliminarDiaBloqueado(fecha) != 1) {
            throw new CitasException(HttpStatus.NOT_FOUND, "No se encontró el día bloqueado.");
        }
    }

    @Transactional
    public BloqueoHorarioResponse bloquearHorario(BloquearHorarioRequest solicitud) {
        Objects.requireNonNull(solicitud, "La solicitud de bloqueo horario es obligatoria");
        LocalDate fecha = Objects.requireNonNull(solicitud.fecha(), "La fecha es obligatoria");
        if (solicitud.horaInicio() == null || solicitud.horaFin() == null
                || !solicitud.horaInicio().isBefore(solicitud.horaFin())) {
            throw new CitasException(HttpStatus.BAD_REQUEST,
                    "El intervalo horario debe cumplir horaInicio < horaFin.");
        }

        agendaDiaLockDao.bloquearFechas(List.of(fecha));
        boolean solapado = agendaDao.buscarBloqueosHorario(fecha, fecha).stream()
                .anyMatch(bloqueo -> solicitud.horaInicio().isBefore(bloqueo.horaFin())
                        && solicitud.horaFin().isAfter(bloqueo.horaInicio()));
        if (solapado) {
            throw new CitasException(HttpStatus.CONFLICT,
                    "El intervalo se solapa con otro bloqueo horario.");
        }

        List<CitaService.CitaAdminCancelacion> cancelaciones = citaService.cancelarPorBloqueo(
                fecha.atTime(solicitud.horaInicio()),
                fecha.atTime(solicitud.horaFin()),
                "porque la barbería ha bloqueado ese tramo horario");
        Long id = agendaDao.insertarBloqueoHorario(
                fecha,
                solicitud.horaInicio(),
                solicitud.horaFin(),
                normalizarMotivo(solicitud.motivo()));
        return new BloqueoHorarioResponse(
                id,
                fecha,
                solicitud.horaInicio(),
                solicitud.horaFin(),
                normalizarMotivo(solicitud.motivo()),
                cancelaciones.size(),
                detallesCancelaciones(cancelaciones));
    }

    @Transactional
    public void desbloquearHorario(Long bloqueoId) {
        Objects.requireNonNull(bloqueoId, "El ID del bloqueo es obligatorio");
        BloqueoHorario preliminar = agendaDao.buscarBloqueoHorarioPorId(bloqueoId)
                .orElseThrow(() -> new CitasException(HttpStatus.NOT_FOUND,
                        "No se encontró el bloqueo horario."));
        agendaDiaLockDao.bloquearFechas(List.of(preliminar.fecha()));
        BloqueoHorario actual = agendaDao.buscarBloqueoHorarioPorIdParaActualizar(bloqueoId)
                .orElseThrow(() -> new CitasException(HttpStatus.NOT_FOUND,
                        "No se encontró el bloqueo horario."));
        if (!actual.fecha().equals(preliminar.fecha())) {
            throw new CitasException(HttpStatus.CONFLICT,
                    "El bloqueo cambió de fecha durante la operación.");
        }
        if (agendaDao.eliminarBloqueoHorario(bloqueoId) != 1) {
            throw new CitasException(HttpStatus.CONFLICT,
                    "El bloqueo horario ya no se pudo eliminar.");
        }
    }

    @Transactional
    public PlantillaImportacionResponse importarPlantilla(
            Long adminId,
            String nombreOriginal,
            String nombreAlmacenado,
            long tamanoBytes,
            String hashSha256,
            YearMonth mes,
            List<LocalDate> diasBloqueados) {
        Objects.requireNonNull(mes, "El mes de la plantilla es obligatorio");
        Objects.requireNonNull(diasBloqueados, "Los días bloqueados son obligatorios");
        Set<LocalDate> dias = Set.copyOf(diasBloqueados);
        if (dias.size() != diasBloqueados.size()
                || dias.stream().anyMatch(fecha -> !YearMonth.from(fecha).equals(mes))) {
            throw new CitasException(HttpStatus.BAD_REQUEST,
                    "La plantilla contiene fechas duplicadas o de otro mes.");
        }

        List<LocalDate> fechasMes = mes.atDay(1).datesUntil(mes.plusMonths(1).atDay(1)).toList();
        agendaDiaLockDao.bloquearFechas(fechasMes);
        Long archivoId = agendaDao.insertarArchivoBloqueo(
                adminId, nombreOriginal, nombreAlmacenado, tamanoBytes, hashSha256, mes, dias.size());
        agendaDao.eliminarDiasBloqueadosDelMes(mes);
        List<CitaService.CitaAdminCancelacion> cancelaciones = new ArrayList<>();
        for (LocalDate fecha : dias.stream().sorted().toList()) {
            exigirUnaFila(agendaDao.insertarDiaBloqueadoDesdePlantilla(
                    fecha, "Cierre importado desde plantilla mensual", archivoId));
            cancelaciones.addAll(citaService.cancelarPorBloqueo(
                    fecha.atStartOfDay(),
                    fecha.plusDays(1).atStartOfDay(),
                    "porque el día se ha cerrado en la plantilla mensual"));
        }
        return new PlantillaImportacionResponse(
                mes.getMonthValue(),
                mes.getYear(),
                dias.size(),
                cancelaciones.size(),
                detallesCancelaciones(cancelaciones));
    }

    private List<CitaCanceladaInfo> detallesCancelaciones(
            List<CitaService.CitaAdminCancelacion> cancelaciones) {
        return cancelaciones.stream()
                .map(cita -> new CitaCanceladaInfo(
                        cita.nombre(),
                        cita.apellidos(),
                        cita.inicio().toLocalDate(),
                        cita.inicio().toLocalTime()))
                .toList();
    }

    private void validarRango(LocalDate desde, LocalDate hasta) {
        Objects.requireNonNull(desde, "La fecha inicial es obligatoria");
        Objects.requireNonNull(hasta, "La fecha final es obligatoria");
        if (desde.isAfter(hasta)) {
            throw new CitasException(HttpStatus.BAD_REQUEST,
                    "La fecha inicial no puede ser posterior a la fecha final.");
        }
    }

    private String normalizarMotivo(String motivo) {
        return motivo == null || motivo.isBlank() ? null : motivo.trim();
    }

    private void exigirUnaFila(int filas) {
        if (filas != 1) {
            throw new IllegalStateException("La operación administrativa debía modificar una fila");
        }
    }
}
