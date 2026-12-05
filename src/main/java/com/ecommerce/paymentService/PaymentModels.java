package com.ecommerce.paymentService;

import com.ecommerce.paymentService.PaymentEntity.Outcome;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;
import java.math.BigDecimal;
import java.util.UUID;

final class PaymentModels {
    private PaymentModels() {}

    enum Mode { APPROVE, DECLINE }
    record PaymentInput(@NotNull @DecimalMin("0.01") @Digits(integer = 18, fraction = 2) BigDecimal amount,
                        @NotNull Mode mode) {}
    record Payment(UUID orderId, BigDecimal amount, Outcome outcome) {}
}
