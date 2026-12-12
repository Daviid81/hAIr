package es.hair.backend.auth;

import es.hair.backend.auth.UsuarioEliminacionDao.TrabajoEliminacion;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class UsuarioEliminacionWorkerTest {

    private static final Clock CLOCK = Clock.fixed(
            Instant.parse("2030-06-10T08:00:00Z"), ZoneId.of("Europe/Madrid"));
    private static final TrabajoEliminacion TRABAJO =
            new TrabajoEliminacion(31L, 8L, "firebase-uid", 1, "lease-token");

    private final UsuarioEliminacionDao dao = mock(UsuarioEliminacionDao.class);
    private final FirebaseTokenVerifier firebase = mock(FirebaseTokenVerifier.class);
    private final UsuarioEliminacionWorker worker =
            new UsuarioEliminacionWorker(dao, firebase, CLOCK);

    @Test
    void eliminaFirebaseAntesDeAnonimizarYCompletarLaSolicitud() throws Exception {
        LocalDateTime ahora = LocalDateTime.now(CLOCK);
        when(dao.reclamarPendientes(ahora, ahora.plusMinutes(5), 10))
                .thenReturn(List.of(TRABAJO));
        when(dao.marcarCompletada(any(), any())).thenReturn(true);

        worker.procesarPendientes();

        verify(firebase).eliminarUsuario("firebase-uid");
        verify(dao).marcarCompletada(eq(TRABAJO), eq(ahora));
        verify(dao, never()).programarReintento(any(), any(), any());
    }

    @Test
    void persisteUnReintentoSiFirebaseNoEstaConfigurado() throws Exception {
        LocalDateTime ahora = LocalDateTime.now(CLOCK);
        when(dao.reclamarPendientes(ahora, ahora.plusMinutes(5), 10))
                .thenReturn(List.of(TRABAJO));
        when(dao.programarReintento(any(), any(), any())).thenReturn(true);
        org.mockito.Mockito.doThrow(new FirebaseTokenVerifier.FirebaseAuthNoConfiguradoException())
                .when(firebase).eliminarUsuario("firebase-uid");

        worker.procesarPendientes();

        verify(dao).programarReintento(
                TRABAJO, ahora.plusMinutes(1), "FIREBASE_NO_CONFIGURADO");
        verify(dao, never()).marcarCompletada(any(), any());
    }
}
