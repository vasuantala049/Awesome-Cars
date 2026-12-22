package com.CDIS.backend.controller;

import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import com.CDIS.backend.config.SecurityConfig;
import com.CDIS.backend.dto.QuantityRequest;
import com.CDIS.backend.dto.VehicleResponse;
import com.CDIS.backend.exception.OutOfStockException;
import com.CDIS.backend.security.JwtAuthenticationFilter;
import com.CDIS.backend.service.JwtService;
import com.CDIS.backend.service.VehicleService;

@WebMvcTest(VehicleController.class)
@Import({SecurityConfig.class, JwtAuthenticationFilter.class})
class VehicleControllerInventoryTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private JwtService jwtService;

    @MockitoBean
    private VehicleService vehicleService;

    @Test
    void purchase_decrementsQuantity() throws Exception {
        VehicleResponse response = new VehicleResponse(
                1L, "Toyota", "Camry", "Sedan", new BigDecimal("25000"), 4, 1L
        );

        UsernamePasswordAuthenticationToken auth = new UsernamePasswordAuthenticationToken(
                "buyer@example.com", null, List.of(new SimpleGrantedAuthority("ROLE_USER"))
        );

        when(vehicleService.purchase(anyLong(), anyString())).thenReturn(response);

        mockMvc.perform(post("/api/vehicles/1/purchase").with(authentication(auth)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.quantity").value(4));
    }

    @Test
    void purchase_whenOutOfStock_returnsBadRequest() throws Exception {
        UsernamePasswordAuthenticationToken auth = new UsernamePasswordAuthenticationToken(
                "buyer@example.com", null, List.of(new SimpleGrantedAuthority("ROLE_USER"))
        );

        doThrow(new OutOfStockException("Vehicle is out of stock")).when(vehicleService).purchase(anyLong(), anyString());

        mockMvc.perform(post("/api/vehicles/1/purchase").with(authentication(auth)))
                .andExpect(status().isBadRequest());
    }

    @Test
    @WithMockUser(roles = "ADMIN")
    void restock_incrementsQuantity() throws Exception {
        VehicleResponse response = new VehicleResponse(
                1L, "Toyota", "Camry", "Sedan", new BigDecimal("25000"), 10, 2L
        );

        when(vehicleService.restock(1L, 5)).thenReturn(response);

        mockMvc.perform(post("/api/vehicles/1/restock")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "amount": 5
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.quantity").value(10));
    }
}
