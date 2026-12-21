package com.salesmanager.core.model.inventory.checkout;

import javax.persistence.Column;
import javax.persistence.Embedded;
import javax.persistence.Entity;
import javax.persistence.EnumType;
import javax.persistence.Enumerated;
import javax.persistence.FetchType;
import javax.persistence.GeneratedValue;
import javax.persistence.GenerationType;
import javax.persistence.Id;
import javax.persistence.JoinColumn;
import javax.persistence.ManyToOne;
import javax.persistence.Table;
import javax.persistence.TableGenerator;

import com.salesmanager.core.model.common.audit.AuditSection;
import com.salesmanager.core.model.common.audit.Auditable;
import com.salesmanager.core.model.generic.SalesManagerEntity;
import com.salesmanager.core.model.merchant.MerchantStore;
import javax.persistence.UniqueConstraint;
@Entity
@Table(
	    name = "CHECKOUT_ATTEMPT",
	    uniqueConstraints = {
	        @UniqueConstraint(
	            name = "UK_CHECKOUT_ATTEMPT_IDEMPOTENCY",
	            columnNames = {"IDEMPOTENCY_KEY", "MERCHANT_ID"}
	        )
	    }
	)
public class CheckoutAttempt extends SalesManagerEntity<Long, CheckoutAttempt>
        implements Auditable {

    private static final long serialVersionUID = 1L;

    @Id
    @Column(name = "CHECKOUT_ATTEMPT_ID", unique = true, nullable = false)
    @TableGenerator(
        name = "TABLE_GEN",
        table = "SM_SEQUENCER",
        pkColumnName = "SEQ_NAME",
        valueColumnName = "SEQ_COUNT",
        pkColumnValue = "INVENTORY_CHECKOUT_ATTEMPT_SEQ_NEXT_VAL"
    )
    @GeneratedValue(strategy = GenerationType.TABLE, generator = "TABLE_GEN")
    private Long id;

    @Column(name = "IDEMPOTENCY_KEY", nullable = false, length = 100)
    private String idempotencyKey;

    @Column(name = "CART_ID", nullable = false)
    private Long cartId;

    @Column(name = "CUSTOMER_ID")
    private Long customerId;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "MERCHANT_ID", nullable = false)
    private MerchantStore merchantStore;

    @Enumerated(EnumType.STRING)
    @Column(name = "STATUS", nullable = false, length = 30)
    private CheckoutAttemptStatus status = CheckoutAttemptStatus.CREATED;

    @Column(name = "ORDER_ID")
    private Long orderId;

    @Embedded
    private AuditSection auditSection = new AuditSection();

    @Override
    public Long getId() {
        return id;
    }

    @Override
    public void setId(Long id) {
        this.id = id;
    }

    public String getIdempotencyKey() {
        return idempotencyKey;
    }

    public void setIdempotencyKey(String idempotencyKey) {
        this.idempotencyKey = idempotencyKey;
    }

    public Long getCartId() {
        return cartId;
    }

    public void setCartId(Long cartId) {
        this.cartId = cartId;
    }

    public Long getCustomerId() {
        return customerId;
    }

    public void setCustomerId(Long customerId) {
        this.customerId = customerId;
    }

    public MerchantStore getMerchantStore() {
        return merchantStore;
    }

    public void setMerchantStore(MerchantStore merchantStore) {
        this.merchantStore = merchantStore;
    }

    public CheckoutAttemptStatus getStatus() {
        return status;
    }

    public void setStatus(CheckoutAttemptStatus status) {
        this.status = status;
    }

    public Long getOrderId() {
        return orderId;
    }

    public void setOrderId(Long orderId) {
        this.orderId = orderId;
    }

    @Override
    public AuditSection getAuditSection() {
        return auditSection;
    }

    @Override
    public void setAuditSection(AuditSection auditSection) {
        this.auditSection = auditSection;
    }
}