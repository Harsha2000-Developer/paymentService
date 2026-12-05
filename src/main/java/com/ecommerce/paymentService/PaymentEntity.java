package com.ecommerce.paymentService;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.PostLoad;
import jakarta.persistence.PostPersist;
import jakarta.persistence.Table;
import jakarta.persistence.Transient;
import java.math.BigDecimal;
import java.util.UUID;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import org.springframework.data.domain.Persistable;

@Entity
@Table(name = "payments")
class PaymentEntity implements Persistable<UUID> {
    @Id
    @Column(name = "order_id")
    private UUID orderId;
    @Column(nullable = false, precision = 20, scale = 2)
    private BigDecimal amount;
    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(nullable = false, length = 12)
    private Outcome outcome;

    @Transient
    private boolean newEntity = true;

    protected PaymentEntity() {}

    PaymentEntity(UUID orderId, BigDecimal amount, Outcome outcome) {
        this.orderId = orderId;
        this.amount = amount;
        this.outcome = outcome;
    }

    BigDecimal amount() {
        return amount;
    }

    Outcome outcome() {
        return outcome;
    }

    enum Outcome { APPROVED, DECLINED }

    @Override
    public UUID getId() {
        return orderId;
    }

    @Override
    public boolean isNew() {
        return newEntity;
    }

    @PostLoad
    @PostPersist
    void markPersisted() {
        newEntity = false;
    }
}
