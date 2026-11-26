package com.legacyvault.repository;

import com.legacyvault.entity.PaymentOrder;
import com.legacyvault.entity.PaymentOrderStatus;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface PaymentOrderRepository extends JpaRepository<PaymentOrder, String> {

    boolean existsByPaymentCode(String paymentCode);

    Optional<PaymentOrder> findByOrderIdAndUserId(String orderId, String userId);

    Optional<PaymentOrder> findByPaymentCodeIgnoreCase(String paymentCode);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT o FROM PaymentOrder o WHERE UPPER(o.paymentCode) = UPPER(:paymentCode)")
    Optional<PaymentOrder> findByPaymentCodeForUpdate(@Param("paymentCode") String paymentCode);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT o FROM PaymentOrder o WHERE o.orderId = :orderId")
    Optional<PaymentOrder> findByIdForUpdate(@Param("orderId") String orderId);

    List<PaymentOrder> findByStatusAndExpiresAtLessThanEqual(PaymentOrderStatus status, LocalDateTime now);

    List<PaymentOrder> findByUserIdAndStatusOrderByCreatedAtDesc(String userId, PaymentOrderStatus status);

    Page<PaymentOrder> findByStatusInOrderByCreatedAtDesc(Collection<PaymentOrderStatus> statuses, Pageable pageable);
}
