package com.nexus.rinde.iam.interfaces.rest;

import static org.hamcrest.Matchers.hasKey;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.nexus.rinde.iam.domain.model.events.UserInvited;
import com.nexus.rinde.support.AbstractIntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;

class Sprint4FoundationsIntegrationTest extends AbstractIntegrationTest {

  @Test
  void profileAndCompanyEndpointsEnforceRolesPersistChangesAndAppearInOpenApi() throws Exception {
    api.registerAndVerifyTenant("20123456789", "admin@andes.pe", "ClaveAdmin2026");
    String adminToken = api.signInForToken("admin@andes.pe", "ClaveAdmin2026");
    api.inviteUser(adminToken, "Luis Quispe", "driver@andes.pe", "DRIVER");
    String inviteToken = capturedEvents.last(UserInvited.class).orElseThrow().invitationToken();
    api.definePassword(inviteToken, "ClaveDriver2026");
    String driverToken = api.signInForToken("driver@andes.pe", "ClaveDriver2026");

    mockMvc.perform(get("/api/v1/tenants/current")).andExpect(status().isUnauthorized());

    mockMvc
        .perform(get("/api/v1/tenants/current").header("Authorization", "Bearer " + driverToken))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.ruc").value("20123456789"))
        .andExpect(jsonPath("$.status").value("ACTIVE"))
        .andExpect(jsonPath("$.phone").value(nullValue()))
        .andExpect(jsonPath("$.address").value(nullValue()));

    mockMvc
        .perform(
            patch("/api/v1/tenants/current")
                .header("Authorization", "Bearer " + driverToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"tradeName\":\"Andes SAC\"}"))
        .andExpect(status().isForbidden());

    mockMvc
        .perform(
            patch("/api/v1/tenants/current")
                .header("Authorization", "Bearer " + adminToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"tradeName\":\"   \"}"))
        .andExpect(status().isBadRequest())
        .andExpect(
            jsonPath("$.detail")
                .value("El nombre comercial es obligatorio y admite hasta 120 caracteres."));

    mockMvc
        .perform(
            patch("/api/v1/tenants/current")
                .header("Authorization", "Bearer " + adminToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    "{\"tradeName\":\"Transportes Andes del Perú SAC\","
                        + "\"ruc\":\"20999999999\","
                        + "\"phone\":\"+51 999 888 777\","
                        + "\"address\":\"Av. Nicolás Arriola 1200, La Victoria, Lima\"}"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.tradeName").value("Transportes Andes del Perú SAC"))
        .andExpect(jsonPath("$.ruc").value("20123456789"))
        .andExpect(jsonPath("$.phone").value("+51 999 888 777"))
        .andExpect(jsonPath("$.address").value("Av. Nicolás Arriola 1200, La Victoria, Lima"));

    mockMvc
        .perform(
            patch("/api/v1/users/me")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"fullName\":\"Luis Quispe Mamani\"}"))
        .andExpect(status().isUnauthorized());

    mockMvc
        .perform(
            patch("/api/v1/users/me")
                .header("Authorization", "Bearer " + driverToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"fullName\":\"Luis Quispe Mamani\"}"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.fullName").value("Luis Quispe Mamani"))
        .andExpect(jsonPath("$.tenant.tradeName").value("Transportes Andes del Perú SAC"))
        .andExpect(jsonPath("$.tenant.phone").doesNotExist())
        .andExpect(jsonPath("$.tenant.address").doesNotExist());

    mockMvc
        .perform(
            post("/api/v1/users/me/password")
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    "{\"currentPassword\":\"ClaveDriver2026\",\"newPassword\":\"ClaveNueva2026\"}"))
        .andExpect(status().isUnauthorized());

    mockMvc
        .perform(
            post("/api/v1/users/me/password")
                .header("Authorization", "Bearer " + driverToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    "{\"currentPassword\":\"ClaveErrada2026\",\"newPassword\":\"ClaveNueva2026\"}"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.detail").value("La contraseña actual no es correcta."));

    mockMvc
        .perform(
            post("/api/v1/users/me/password")
                .header("Authorization", "Bearer " + driverToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    "{\"currentPassword\":\"ClaveDriver2026\",\"newPassword\":\"ClaveDriver2026\"}"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.detail").value("La nueva contraseña debe ser distinta de la actual."));

    mockMvc
        .perform(
            post("/api/v1/users/me/password")
                .header("Authorization", "Bearer " + driverToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    "{\"currentPassword\":\"ClaveDriver2026\",\"newPassword\":\"ClaveNueva2026\"}"))
        .andExpect(status().isNoContent());

    api.signIn("driver@andes.pe", "ClaveDriver2026").andExpect(status().isUnauthorized());
    api.signIn("driver@andes.pe", "ClaveNueva2026").andExpect(status().isOk());

    mockMvc
        .perform(get("/v3/api-docs"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.paths", hasKey("/api/v1/tenants/current")))
        .andExpect(jsonPath("$.paths", hasKey("/api/v1/users/me")))
        .andExpect(jsonPath("$.paths", hasKey("/api/v1/users/me/password")));
  }
}
