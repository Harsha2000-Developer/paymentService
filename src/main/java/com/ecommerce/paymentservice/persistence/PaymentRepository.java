package com.ecommerce.paymentservice.persistence;

import com.ecommerce.paymentservice.domain.Payment;
import jakarta.persistence.LockModeType;
import jakarta.persistence.QueryHint;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.jpa.repository.QueryHints;
import org.springframework.data.repository.query.Param;

/** Payments by order. */
public interface PaymentRepository extends JpaRepository<Payment, UUID> {

    /**
     * Locks an order's payment so commands for the same order run one at a time.
     *
     * @param orderId the order
     * @return the payment, if any
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @QueryHints(@QueryHint(name = "jakarta.persistence.lock.timeout", value = "3000"))
    @Query("select payment from Payment payment where payment.orderId = :id")
    Optional<Payment> lock(@Param("id") UUID orderId);
}
