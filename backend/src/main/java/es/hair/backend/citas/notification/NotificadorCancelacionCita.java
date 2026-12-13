package es.hair.backend.citas.notification;

import es.hair.backend.auth.exception.RepositorioException;
import es.hair.backend.citas.event.CitaCanceladaEvent;
import es.hair.backend.citas.integration.UsuarioConsulta;
import es.hair.backend.citas.integration.UsuarioConsulta.DatosClienteCita;
import jakarta.mail.MessagingException;
import jakarta.mail.internet.MimeMessage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.MailException;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionalEventListener;

import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

@Component
public class NotificadorCancelacionCita {

    private static final Logger log = LoggerFactory.getLogger(NotificadorCancelacionCita.class);
    private static final DateTimeFormatter FECHA =
            DateTimeFormatter.ofPattern("EEEE d 'de' MMMM 'de' yyyy", Locale.forLanguageTag("es-ES"));
    private static final DateTimeFormatter HORA = DateTimeFormatter.ofPattern("HH:mm");

    private final ObjectProvider<JavaMailSender> mailSenders;
    private final UsuarioConsulta usuarios;
    private final String smtpHost;
    private final String remitente;

    public NotificadorCancelacionCita(
            ObjectProvider<JavaMailSender> mailSenders,
            UsuarioConsulta usuarios,
            @Value("${spring.mail.host:}") String smtpHost,
            @Value("${app.mail.from:}") String remitente) {
        this.mailSenders = mailSenders;
        this.usuarios = usuarios;
        this.smtpHost = smtpHost;
        this.remitente = remitente;
    }

    @TransactionalEventListener
    public void enviar(CitaCanceladaEvent evento) {
        Map<Long, DatosClienteCita> clientes;
        try {
            clientes = usuarios.obtenerDatosClientesPorIds(Set.of(evento.usuarioId()));
        } catch (RepositorioException e) {
            log.error("No se pudo consultar el destinatario de la notificación de la cita {}",
                    evento.citaId(), e);
            return;
        }

        DatosClienteCita cliente = clientes.get(evento.usuarioId());
        if (cliente == null || cliente.email() == null || cliente.email().isBlank()) {
            log.warn("No se envió la notificación de la cita {}: el cliente no tiene correo disponible.",
                    evento.citaId());
            return;
        }

        JavaMailSender mailSender = mailSenders.getIfAvailable();
        if (smtpHost.isBlank() || remitente.isBlank() || mailSender == null) {
            log.warn("No se envió la notificación de la cita {}: configura el servidor SMTP y el remitente.",
                    evento.citaId());
            return;
        }

        try {
            MimeMessage mensaje = mailSender.createMimeMessage();
            MimeMessageHelper helper = new MimeMessageHelper(mensaje, false, "UTF-8");
            helper.setFrom(remitente);
            helper.setTo(cliente.email());
            helper.setSubject("Cancelación de tu cita en hAIr");
            helper.setText("""
                    Hola %s:

                    Te informamos de que tu cita del %s a las %s ha sido cancelada %s.

                    Sentimos las molestias. Puedes consultar la disponibilidad en hAIr para reservar otra cita.
                    Tambien puedes ponerte en contacto con el peluquero si necesitas ayuda.

                    Un saludo,
                    El equipo de hAIr
                    """.formatted(
                    cliente.nombre(),
                    evento.inicio().toLocalDate().format(FECHA),
                    evento.inicio().toLocalTime().format(HORA),
                    evento.motivo()), false);
            mailSender.send(mensaje);
            log.info("Notificación de cancelación enviada para la cita {}", evento.citaId());
        } catch (MailException | MessagingException e) {
            log.error("No se pudo enviar la notificación de cancelación de la cita {}",
                    evento.citaId(), e);
        }
    }
}
