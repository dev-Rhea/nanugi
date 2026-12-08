package com.payment.orderservice.repository;
import com.payment.common.domain.OrderEventOutbox;
import java.time.LocalDateTime;
import java.util.*;
import org.springframework.data.jpa.repository.*;
import org.springframework.data.repository.query.Param;
import org.springframework.data.domain.Pageable;
import jakarta.persistence.LockModeType;
public interface OrderEventOutboxRepository extends JpaRepository<OrderEventOutbox,Long>{
    Optional<OrderEventOutbox> findByDedupKey(String key);
    List<OrderEventOutbox> findByStatusAndNextAttemptAtLessThanEqualOrderById(OrderEventOutbox.Status status,LocalDateTime now,Pageable page);
    @Lock(LockModeType.PESSIMISTIC_WRITE) @Query("select e from OrderEventOutbox e where e.id=:id")
    Optional<OrderEventOutbox> findByIdForUpdate(@Param("id")Long id);
}
