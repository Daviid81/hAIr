package es.hair.backend.admin.controller;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:mysql://127.0.0.1:3306/hAIr_test?sslMode=DISABLED",
        "spring.datasource.hikari.initialization-fail-timeout=-1"
})
@AutoConfigureMockMvc
class AdminAuthorizationTest {

    @Autowired
    private MockMvc mockMvc;

    @Test
    void rechazaPeticionesAnonimasAOperacionesAdministrativas() throws Exception {
        mockMvc.perform(get("/api/admin/citas").param("fecha", "2030-06-10"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void unClienteAutenticadoNoPuedeAccederALasOperacionesAdministrativas() throws Exception {
        mockMvc.perform(get("/api/admin/citas")
                        .param("fecha", "2030-06-10")
                        .with(user("cliente").roles("CLIENTE")))
                .andExpect(status().isForbidden());
    }
}
