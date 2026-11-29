package dev.eventpass.users;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import tools.jackson.databind.ObjectMapper;

@SpringBootTest(properties = {
    "spring.datasource.url=jdbc:h2:mem:users_test;DB_CLOSE_DELAY=-1;MODE=PostgreSQL",
    "spring.datasource.driver-class-name=org.h2.Driver",
    "spring.datasource.username=sa",
    "spring.datasource.password=",
    "spring.jpa.hibernate.ddl-auto=create-drop",
    "app.jwt.secret-base64=MDEyMzQ1Njc4OWFiY2RlZjAxMjM0NTY3ODlhYmNkZWY=",
    "app.staff.provision-key=0123456789abcdef0123456789abcdef"
})
@AutoConfigureMockMvc
class UsersApplicationTests {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Test
    void registraAutenticaYConsultaPerfilSinOtrosServicios() throws Exception {
        String registro = """
            {"nombre":"Comprador de prueba","email":"comprador.test@example.com","contrasena":"claveSegura123"}
            """;

        String respuestaRegistro = mockMvc.perform(post("/api/v1/usuarios")
                .contentType(MediaType.APPLICATION_JSON)
                .content(registro))
            .andExpect(status().isCreated())
            .andReturn().getResponse().getContentAsString();
        long usuarioId = objectMapper.readTree(respuestaRegistro).path("id").asLong();

        String respuestaLogin = mockMvc.perform(post("/api/v1/auth/login")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"email":"comprador.test@example.com","contrasena":"claveSegura123"}
                    """))
            .andExpect(status().isOk())
            .andReturn().getResponse().getContentAsString();
        String token = objectMapper.readTree(respuestaLogin).path("token").asString();
        assertFalse(token.isBlank());

        String respuestaPerfil = mockMvc.perform(get("/api/v1/usuarios/me")
                .header("Authorization", "Bearer " + token))
            .andExpect(status().isOk())
            .andReturn().getResponse().getContentAsString();
        assertEquals(usuarioId, objectMapper.readTree(respuestaPerfil).path("id").asLong());

        mockMvc.perform(get("/api/v1/usuarios/me"))
            .andExpect(status().isUnauthorized());
    }
}
