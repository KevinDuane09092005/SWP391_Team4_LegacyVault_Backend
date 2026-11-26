package com.legacyvault.repository;

import com.legacyvault.entity.PaymentStatus;
import com.legacyvault.entity.PaymentTransaction;
import com.legacyvault.entity.TransactionMatchStatus;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface PaymentTransactionRepository extends JpaRepository<PaymentTransaction, String> {
    Page<PaymentTransaction> findByUserIdOrderByCreatedAtDesc(String userId, Pageable pageable);

    boolean existsBySepayId(Long sepayId);

    Optional<PaymentTransaction> findBySepayId(Long sepayId);

    Page<PaymentTransaction> findByMatchStatusInOrderByCreatedAtDesc(
            Collection<TransactionMatchStatus> matchStatuses, Pageable pageable);

    long countByMatchStatusIn(Collection<TransactionMatchStatus> matchStatuses);

    List<PaymentTransaction> findByStatusAndCurrencyIgnoreCaseOrderByCreatedAtDesc(
            PaymentStatus status, String currency);
}
