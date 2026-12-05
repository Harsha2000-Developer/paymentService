package com.ecommerce.paymentService;

import com.ecommerce.paymentService.PaymentModels.Payment;
import com.ecommerce.paymentService.PaymentModels.PaymentInput;
import jakarta.validation.Valid;
import java.util.UUID;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/payments")
class PaymentController {
    private final PaymentService service;

    PaymentController(PaymentService service) {
        this.service = service;
    }

    @PutMapping("/{orderId}")
    Payment pay(@PathVariable UUID orderId, @Valid @RequestBody PaymentInput input) {
        return service.pay(orderId, input);
    }

    @GetMapping("/{orderId}")
    Payment get(@PathVariable UUID orderId) {
        return service.get(orderId);
    }
}
