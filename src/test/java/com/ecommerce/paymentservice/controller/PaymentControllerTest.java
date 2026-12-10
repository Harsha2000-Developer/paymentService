package com.ecommerce.paymentservice.controller;

import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.ecommerce.paymentservice.exception.NotFoundException;
import com.ecommerce.paymentservice.model.Payment;
import com.ecommerce.paymentservice.security.SecurityConfig;
import com.ecommerce.paymentservice.security.SecurityErrorHandler;
import com.ecommerce.paymentservice.service.PaymentService;
import java.math.BigDecimal;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(PaymentController.class)
@Import({SecurityConfig.class, SecurityErrorHandler.class})
class PaymentControllerTest {

    private static final UUID ORDER = UUID.randomUUID();

    @Autowired
    private MockMvc mvc;
    @MockitoBean
    private PaymentService paymentService;
    @MockitoBean
    private JwtDecoder jwtDecoder;

    @Test
    void adminsCanLookUpPaymentsWithoutSeeingGatewayReference() throws Exception {
        when(paymentService.getPayment(ORDER)).thenReturn(Payment.authorized(ORDER, UUID.randomUUID(), new BigDecimal("9.99"), "secret-ref"));

        mvc.perform(get("/api/v1/payments/" + ORDER).with(jwt().authorities(new SimpleGrantedAuthority("ROLE_ADMIN"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("AUTHORIZED"))
                .andExpect(jsonPath("$.amount").value(9.99))
                .andExpect(jsonPath("$.gatewayReference").doesNotExist());
    }

    @Test
    void customersAndAnonymousCallersAreRejected() throws Exception {
        mvc.perform(get("/api/v1/payments/" + ORDER).with(jwt().authorities(new SimpleGrantedAuthority("ROLE_CUSTOMER"))))
                .andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/payments/" + ORDER)).andExpect(status().isUnauthorized());
    }

    @Test
    void missingPaymentIs404() throws Exception {
        when(paymentService.getPayment(ORDER)).thenThrow(new NotFoundException("PAYMENT_NOT_FOUND", "Payment not found"));

        mvc.perform(get("/api/v1/payments/" + ORDER).with(jwt().authorities(new SimpleGrantedAuthority("ROLE_ADMIN"))))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("PAYMENT_NOT_FOUND"));
    }
}
