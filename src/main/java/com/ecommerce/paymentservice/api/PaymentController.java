package com.ecommerce.paymentservice.api;

import com.ecommerce.paymentservice.domain.PaymentService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.UUID;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Read-only payment lookup for admins. Payments are created only by the checkout saga.
 */
@RestController
@RequestMapping(ApiPaths.PAYMENTS)
@Tag(name = "Payments", description = "Payment lookup")
public class PaymentController {

    private final PaymentService payments;

    /**
     * Creates the controller.
     *
     * @param payments payment rules
     */
    public PaymentController(PaymentService payments) {
        this.payments = payments;
    }

    /**
     * Returns an order's payment. Admin only.
     *
     * @param orderId the order
     * @return the payment
     */
    @GetMapping("/{orderId}")
    @PreAuthorize("hasRole('ADMIN')")
    @Operation(summary = "Get an order's payment (admin)")
    public PaymentResponse get(@PathVariable UUID orderId) {
        return PaymentResponse.from(payments.get(orderId));
    }
}
