package com.ecommerce.paymentService;

import com.ecommerce.paymentService.PaymentEntity.Outcome;
import com.ecommerce.paymentService.PaymentModels.Payment;
import com.ecommerce.paymentService.PaymentModels.PaymentInput;
import java.util.UUID;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

@Service
class PaymentService {
    private final PaymentRepository repository;

    PaymentService(PaymentRepository repository) {
        this.repository = repository;
    }

    Payment pay(UUID orderId, PaymentInput input) {
        Outcome outcome = switch (input.mode()) {
            case APPROVE -> Outcome.APPROVED;
            case DECLINE -> Outcome.DECLINED;
        };
        var existing = repository.findById(orderId);
        if (existing.isPresent()) {
            return matchTerms(existing.get(), input, outcome);
        }
        try {
            return view(repository.saveAndFlush(new PaymentEntity(orderId, input.amount(), outcome)));
        } catch (DataIntegrityViolationException exception) {
            PaymentEntity concurrent = repository.findById(orderId).orElseThrow(() -> exception);
            return matchTerms(concurrent, input, outcome);
        }
    }

    Payment get(UUID orderId) {
        return repository.findById(orderId).map(PaymentService::view)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Payment not found"));
    }

    private static Payment matchTerms(PaymentEntity payment, PaymentInput input, Outcome outcome) {
        if (payment.amount().compareTo(input.amount()) != 0 || payment.outcome() != outcome) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Payment already has different terms");
        }
        return view(payment);
    }

    private static Payment view(PaymentEntity entity) {
        return new Payment(entity.getId(), entity.amount(), entity.outcome());
    }
}
