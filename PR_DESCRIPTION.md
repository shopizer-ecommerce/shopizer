# Inventory Reservations for Concurrent Checkout

## Problem statement

Shopizer did not reserve inventory when checkout began. Physical quantity was decremented later in order processing, leaving a gap while payment was evaluated. Two customers checking out the last unit during that gap could both proceed, creating overselling or an order whose payment and inventory state disagree.

This affects customer trust, fulfillment, refunds, and the merchant's stock records. The risk is higher when a payment provider is slow or returns an uncertain result.

## Existing behaviour and limitations

The original flow checked and decremented product availability as part of order processing. It had no persisted checkout-level claim on stock between checkout initiation and payment completion. Product availability locking in a reservation flow was therefore needed to serialize competing requests around the stock check and reservation write.

The original payment flow also had no durable reservation lifecycle for pending or uncertain payment outcomes. A simple time-based hold could stop counting stock while a payment was still in flight, and a required new request header would break existing checkout clients.

## Proposed solution

Physical inventory is held by persisted reservation records associated with a checkout attempt and a `ProductAvailability` row:

1. Add to cart: no inventory reservation is created.
2. Initiate checkout: physical cart quantities are resolved and aggregated by availability record; reservations are created in one transaction.
3. Validate availability: stock is checked while the availability row is locked. A multi-item reservation failure rolls back the batch.
4. Enter payment processing: the checkout attempt is claimed under a lock after verifying that its active reservations exactly match the physical order quantities and have not expired.
5. Successful payment: active reservations are confirmed and physical stock is deducted once.
6. Definitive payment failure: active reservations are released.
7. Abandoned checkout: scheduled expiry marks elapsed reservations `EXPIRED` only for eligible pre-payment attempts.
8. Unresolved payment: reservations remain active and continue to protect stock beyond their initial TTL until the payment lifecycle is resolved.

## Technical implementation

### Persistence and reservation service

`CheckoutAttempt` stores the idempotency key, cart/customer association, order link, merchant and lifecycle status. `InventoryReservation` stores the checkout attempt, product availability, quantity, status and expiry. A unique constraint prevents more than one reservation row for the same attempt and availability record.

`ReservationServiceImpl` validates ownership and quantity, aggregates reserved stock, and implements reserve, confirm, release and expiry operations. Reservation batches are sorted by availability ID before taking inventory locks. Confirmation is idempotent: a `CONFIRMED` row returns without another stock deduction. Expired active reservations may be confirmed only while their locked checkout attempt is in `PROCESSING`, `PAYMENT_PENDING`, `CAPTURE_PROCESSING` or `REQUIRES_RECONCILIATION`; expired unprotected reservations, `RELEASED` rows and `EXPIRED` rows cannot be confirmed.

### Concurrency and transactions

Reservation, confirmation, release and expiry operations use Spring transactions. A competing reservation locks its `ProductAvailability` row before checking available quantity and writing the hold. Checkout claims and expiry use checkout-attempt-before-reservation lock order. Confirmation reads the association ID without loading the reservation entity, then locks the attempt, reservation and availability in that order. Batch confirmation runs transactionally, so a failure rolls back the stock and reservation updates together.

The checkout claim also compares the complete expected physical inventory map with the active reservation map before payment processing. Virtual-only checkouts are allowed to have an empty map; physical products cannot proceed without matching reservations.

### Checkout attempts, idempotency and payment

`CheckoutAttemptServiceImpl` coordinates keyed attempt creation, processing claims and status transitions. The database uniqueness constraint is scoped to the merchant and key; a concurrent insert loser reloads the winning attempt and validates that its cart/customer match.

The checkout facade reserves physical products before payment and opts into reservation-managed order processing so the legacy order decrement path does not deduct them a second time. Immediate payment success confirms reservations. An authorized or otherwise pending payment leaves the attempt and reservations protected until capture. Capture is claimed once, and successful capture confirms reservations before marking the attempt confirmed. A definitive decline releases reservations; uncertain failures move the attempt to reconciliation and keep stock protected.

### Scheduled expiry

`InventoryReservationExpiryJob` periodically delegates to the transactional expiry service. The job catches and logs failures so a failed pass does not stop later scheduled runs. Expiry rechecks the locked attempt and reservation and skips payment-protected and terminal attempts.

### Backward compatibility

Both checkout endpoints accept an optional `Idempotency-Key`. A missing or blank header receives a per-request UUID so existing clients can still check out. Such requests do not get cross-request retry deduplication; clients must send and persist a stable key for that guarantee. The original four-argument `OrderFacade` method is retained for source compatibility.

## Important edge cases handled

- Competing customers attempting to reserve the last available unit.
- Multi-item checkout where any one item lacks sufficient stock.
- Duplicate checkout requests and concurrent creation with the same idempotency key.
- Payment processing or reconciliation extending beyond reservation TTL.
- Successful capture after reservation TTL, with exact-once stock deduction.
- Repeated reservation confirmation and release.
- Abandoned checkout expiry and reactivation of an eligible expired row on retry.
- Physical-only, virtual-only and mixed-product checkout.
- Unknown payment outcome, where inventory remains protected pending reconciliation.

## Checkout and payment lifecycle

```mermaid
sequenceDiagram
    actor Customer
    participant API as Order API
    participant Facade as Order facade
    participant Attempt as Checkout attempt service
    participant Reservation as Reservation service
    participant Payment as Payment provider
    participant Expiry as Expiry job

    Customer->>API: Submit checkout (optional Idempotency-Key)
    API->>Facade: Process checkout
    Facade->>Attempt: Create or retrieve attempt
    Facade->>Reservation: Reserve physical inventory
    Reservation-->>Facade: Active reservations
    Facade->>Attempt: Claim processing and validate reservations
    Facade->>Payment: Process payment
    alt Payment succeeds immediately
        Payment-->>Facade: Processed
        Facade->>Reservation: Confirm all reservations
        Note over Reservation: Deduct physical stock once
        Facade->>Attempt: Mark confirmed
    else Payment is pending authorization
        Payment-->>Facade: Pending
        Facade->>Attempt: Mark payment pending
        Customer->>API: Request capture later
        API->>Facade: Capture order
        Facade->>Attempt: Claim capture
        Facade->>Payment: Capture payment
        Payment-->>Facade: Capture succeeds
        Facade->>Reservation: Confirm all reservations
        Facade->>Attempt: Mark confirmed
    else Payment declines definitively
        Payment-->>Facade: Declined
        Facade->>Reservation: Release reservations
        Facade->>Attempt: Mark failed
    else Payment outcome is uncertain
        Payment-->>Facade: Unknown or failed response
        Facade->>Attempt: Mark reconciliation required
        Note over Reservation: Reservations remain protected
    end
    loop Scheduled expiry pass
        Expiry->>Reservation: Expire eligible abandoned holds
        Note over Expiry,Reservation: Protected payment attempts are skipped
    end
```

## Reservation states

```mermaid
stateDiagram-v2
    [*] --> ACTIVE: Reserve physical inventory
    ACTIVE --> CONFIRMED: Successful payment or capture
    ACTIVE --> RELEASED: Definitive payment failure
    ACTIVE --> EXPIRED: TTL elapsed and attempt is pre-payment
    EXPIRED --> ACTIVE: Eligible same-attempt retry after stock check
    CONFIRMED --> [*]
    RELEASED --> [*]
```

## API compatibility

| Request | Result | Retry behavior |
| --- | --- | --- |
| Header omitted or blank | Checkout proceeds with an ephemeral UUID | No cross-request retry deduplication |
| Stable client key supplied | Attempt is persisted and reused for the same merchant, cart and customer | Retry deduplication is available across requests |
| Key reused for another cart/customer | Request is rejected | Existing attempt is not reused |

The `OrderFacade` four-argument overload remains available to existing callers.

## Testing and verification

The latest complete `sm-core` test reports cover **78 tests: 0 failures, 0 errors, 13 skipped**. Focused reservation, checkout-attempt and database-concurrency suites passed **45 tests**. Focused shop API compatibility and expiry-job tests passed **4 tests**. `git diff --check` was clean before this documentation file was added; final staged checks are run as part of PR preparation.

Coverage includes last-unit concurrency, insufficient stock, multi-item rollback, reservation confirmation/release/expiry, duplicate operations, payment-protected stock, capture-state confirmation after TTL, checkout-attempt idempotency, physical inventory matching, and API/facade compatibility.

The complete Shopizer reactor and MySQL-backed end-to-end checkout/payment-provider integration have not been verified. The local MySQL connection was unavailable during the attempted integration run; no configuration workaround was made.

Suggested reviewer commands from the repository root:

```powershell
.\mvnw -pl sm-core test
.\mvnw -pl sm-core '-Dtest=ReservationServiceTest,CheckoutAttemptServiceTest,InventoryDatabaseConcurrencyTest' test
.\mvnw -pl sm-shop -am '-Dtest=OrderApiCompatibilityTest,InventoryReservationExpiryJobTest' '-Dsurefire.failIfNoSpecifiedTests=false' test
```

## Files changed

### Domain models

- `sm-core-model/src/main/java/com/salesmanager/core/model/inventory/checkout/CheckoutAttempt.java`
- `sm-core-model/src/main/java/com/salesmanager/core/model/inventory/checkout/CheckoutAttemptStatus.java`
- `sm-core-model/src/main/java/com/salesmanager/core/model/inventory/reservation/InventoryReservation.java`
- `sm-core-model/src/main/java/com/salesmanager/core/model/inventory/reservation/ReservationStatus.java`

### Repositories and product availability

- `sm-core/src/main/java/com/salesmanager/core/business/repositories/catalog/product/ProductRepository.java`
- `sm-core/src/main/java/com/salesmanager/core/business/repositories/catalog/product/availability/ProductAvailabilityRepository.java`
- `sm-core/src/main/java/com/salesmanager/core/business/repositories/inventory/checkout/CheckoutAttemptRepository.java`
- `sm-core/src/main/java/com/salesmanager/core/business/repositories/inventory/reservation/InventoryReservationRepository.java`
- `sm-core/src/main/java/com/salesmanager/core/business/services/catalog/product/availability/ProductAvailabilityService.java`
- `sm-core/src/main/java/com/salesmanager/core/business/services/catalog/product/availability/ProductAvailabilityServiceImpl.java`

### Services and checkout/payment integration

- `sm-core/src/main/java/com/salesmanager/core/business/services/inventory/checkout/CheckoutAttemptService.java`
- `sm-core/src/main/java/com/salesmanager/core/business/services/inventory/checkout/CheckoutAttemptServiceImpl.java`
- `sm-core/src/main/java/com/salesmanager/core/business/services/inventory/reservation/ReservationService.java`
- `sm-core/src/main/java/com/salesmanager/core/business/services/inventory/reservation/ReservationServiceImpl.java`
- `sm-core/src/main/java/com/salesmanager/core/business/services/order/OrderService.java`
- `sm-core/src/main/java/com/salesmanager/core/business/services/order/OrderServiceImpl.java`
- `sm-shop/src/main/java/com/salesmanager/shop/store/api/v1/order/OrderApi.java`
- `sm-shop/src/main/java/com/salesmanager/shop/store/api/v1/order/OrderPaymentApi.java`
- `sm-shop/src/main/java/com/salesmanager/shop/store/controller/order/facade/OrderFacade.java`
- `sm-shop/src/main/java/com/salesmanager/shop/store/controller/order/facade/OrderFacadeImpl.java`

### Scheduler

- `sm-shop/src/main/java/com/salesmanager/shop/store/controller/order/InventoryReservationExpiryJob.java`

### Tests

- `sm-core/src/test/java/com/salesmanager/test/inventory/checkout/CheckoutAttemptServiceTest.java`
- `sm-core/src/test/java/com/salesmanager/test/inventory/reservation/InventoryReservationServiceTest.java`
- `sm-core/src/test/java/com/salesmanager/test/inventory/reservation/ReservationServiceTest.java`
- `sm-core/src/test/java/com/salesmanager/test/order/InventoryDatabaseConcurrencyTest.java`
- `sm-core/src/test/java/com/salesmanager/test/order/OrderServiceInventoryDecrementTest.java`
- `sm-core/src/test/java/com/salesmanager/test/order/ProductAvailabilityRepositoryTest.java`
- `sm-core/src/test/java/com/salesmanager/test/order/RejectReservationConfirmationTrigger.java`
- `sm-shop/src/test/java/com/salesmanager/test/shop/integration/order/CheckoutReservationIntegrationTest.java`
- `sm-shop/src/test/java/com/salesmanager/test/shop/integration/order/InventoryReservationExpiryJobTest.java`
- `sm-shop/src/test/java/com/salesmanager/test/shop/integration/order/OrderApiCompatibilityTest.java`

## Scope and limitations

This contribution changes checkout inventory handling for physical products, adds durable checkout/reservation lifecycle state, and integrates those states with payment and scheduled expiry. Virtual products are not reserved. Existing non-reservation `OrderService` callers retain their prior inventory decrement path.

The implementation adds JPA entities mapped to `CHECKOUT_ATTEMPT` and `INVENTORY_RESERVATION`, including uniqueness constraints. No standalone SQL migration file is included; deployments must provide the mapped tables through their normal schema provisioning or Hibernate schema-update process. The change adds no new external dependency.

No automatic payment-provider reconciliation worker is included. An attempt in `REQUIRES_RECONCILIATION` keeps its inventory protected until an existing operational or provider-specific process resolves the payment outcome. Clients that omit a stable idempotency key retain the pre-feature retry semantics.

## Conclusion

The reservation lifecycle closes the gap between checkout and inventory deduction by holding physical stock while payment is in progress, resolving successful and definitive failure outcomes explicitly, and retaining protection when payment status is uncertain. Attempt and availability locking, transactional batches, persisted idempotency and focused concurrency tests provide a safer basis for concurrent checkout while preserving existing checkout API and facade compatibility.
