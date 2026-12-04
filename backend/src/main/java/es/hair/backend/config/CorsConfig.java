package es.hair.backend.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.CorsRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

// Configuración general de las peticiones HTTP.
@Configuration
public class CorsConfig implements WebMvcConfigurer {

    @Value("${app.cors.origin:http://localhost:5173}")
    private String frontendOrigin;

    // Permitimos que el frontend pueda comunicarse con el backend.
    @Override
    public void addCorsMappings(CorsRegistry registry) {

        registry.addMapping("/api/**")
                .allowedOrigins(frontendOrigin)
                .allowedMethods("GET", "POST", "PUT", "DELETE", "OPTIONS")
                .allowedHeaders("Authorization", "Content-Type");
    }
}
