package es.hair.backend;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;

@SpringBootTest(properties = "spring.sql.init.mode=never")
@AutoConfigureMockMvc
class HAIrApplicationTests {

    @Autowired
    private MockMvc mockMvc;

    @Test
    void contextLoads() {
    }

    @Test
    void usuarioAdminPasaAutorizacionAunqueRutaNoExista() throws Exception {
        mockMvc.perform(get("/api/admin/prueba")
                        .with(user("admin").roles("ADMIN")))
                .andExpect(status().isNotFound());
    }

    @Test
    void usuarioClienteNoPuedeAccederAAdministracion() throws Exception {
        mockMvc.perform(get("/api/admin/prueba")
                        .with(user("cliente").roles("CLIENTE")))
                .andExpect(status().isForbidden());
    }

    @Test
    void recursoProtegidoRequiereAutenticacion() throws Exception {
        mockMvc.perform(get("/api/auth/me"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void citasRequierenAutenticacion() throws Exception {
        mockMvc.perform(get("/api/citas/mias"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void chatRequiereAutenticacion() throws Exception {
        mockMvc.perform(post("/api/chat/mensajes"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void corsPermiteElMetodoPatchDeCancelacion() throws Exception {
        mockMvc.perform(options("/api/citas/1/cancelacion")
                        .header("Origin", "http://localhost:5173")
                        .header("Access-Control-Request-Method", "PATCH"))
                .andExpect(status().isOk())
                .andExpect(header().string("Access-Control-Allow-Methods",
                        org.hamcrest.Matchers.containsString("PATCH")));
    }
}
