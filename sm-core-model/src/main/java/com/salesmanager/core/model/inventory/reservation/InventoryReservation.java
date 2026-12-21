package com.salesmanager.core.model.inventory.reservation;

import java.util.Date;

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
import javax.persistence.Temporal;
import javax.persistence.TemporalType;
import javax.persistence.UniqueConstraint;

import com.salesmanager.core.model.catalog.product.availability.ProductAvailability;
import com.salesmanager.core.model.common.audit.AuditSection;
import com.salesmanager.core.model.common.audit.Auditable;
import com.salesmanager.core.model.generic.SalesManagerEntity;
import com.salesmanager.core.model.inventory.checkout.CheckoutAttempt;
@Entity
@Table(
    name = "INVENTORY_RESERVATION",
    uniqueConstraints = {
    		@UniqueConstraint(
    			    name = "UK_RESERVATION_CHECKOUT_INVENTORY",
    			    columnNames = {"CHECKOUT_ATTEMPT_ID", "PRODUCT_AVAIL_ID"}
    			)
    }
)
public class InventoryReservation extends SalesManagerEntity<Long, InventoryReservation>
implements Auditable {
	private static final long serialVersionUID = 1L;
	@Id
	@Column(name = "RESERVATION_ID", unique = true, nullable = false)
	@TableGenerator(name = "TABLE_GEN", table = "SM_SEQUENCER", pkColumnName = "SEQ_NAME", valueColumnName = "SEQ_COUNT", pkColumnValue = "INVENTORY_RESERVATION_SEQ_NEXT_VAL")
	@GeneratedValue(strategy = GenerationType.TABLE, generator = "TABLE_GEN")
	private Long id;

	@ManyToOne(fetch = FetchType.LAZY, optional = false)
	@JoinColumn(name = "CHECKOUT_ATTEMPT_ID", nullable = false)
	private CheckoutAttempt checkoutAttempt;
	
	
	@ManyToOne(fetch = FetchType.LAZY, optional = false)
	@JoinColumn(name = "PRODUCT_AVAIL_ID", nullable = false)
	private ProductAvailability productAvailability;

	
	@Column(name = "RESERVED_QUANTITY", nullable = false)
	private Integer quantity;
	
	@Enumerated(EnumType.STRING)
	@Column(name = "STATUS", nullable = false, length = 20)
	private ReservationStatus status = ReservationStatus.ACTIVE;
	
	@Temporal(TemporalType.TIMESTAMP)
	@Column(name = "EXPIRES_AT", nullable = false)
	private Date expiresAt;
	
	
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

	public ProductAvailability getProductAvailability() {
		return productAvailability;
	}

	public void setProductAvailability(ProductAvailability productAvailability) {
		this.productAvailability = productAvailability;
	}
	
	public Integer getQuantity() {
	    return quantity;
	}

	public void setQuantity(Integer quantity) {
	    this.quantity = quantity;
	}

	public ReservationStatus getStatus() {
	    return status;
	}

	public void setStatus(ReservationStatus status) {
	    this.status = status;
	}
	
	public Date getExpiresAt() {
	    return expiresAt == null ? null : new Date(expiresAt.getTime());
	}

	public void setExpiresAt(Date expiresAt) {
	    this.expiresAt = expiresAt == null ? null : new Date(expiresAt.getTime());
	}
	
	
	@Override
	public AuditSection getAuditSection() {
	    return auditSection;
	}

	@Override
	public void setAuditSection(AuditSection auditSection) {
	    this.auditSection = auditSection;
	}
	
	public CheckoutAttempt getCheckoutAttempt() {
	    return checkoutAttempt;
	}

	public void setCheckoutAttempt(CheckoutAttempt checkoutAttempt) {
	    this.checkoutAttempt = checkoutAttempt;
	}
}