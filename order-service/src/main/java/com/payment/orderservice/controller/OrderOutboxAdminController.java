package com.payment.orderservice.controller;
import com.payment.common.domain.OrderEventOutbox;
import com.payment.orderservice.repository.OrderEventOutboxRepository;
import com.payment.orderservice.event.*;
import java.time.LocalDateTime;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.web.bind.annotation.*;
@RestController @RequestMapping("/api/admin/order-events") @RequiredArgsConstructor
public class OrderOutboxAdminController {
    private final OrderEventOutboxRepository events;
    private final OrderOutboxService service;
    private final OrderOutboxDispatcher dispatcher;
    @GetMapping
    public List<EventStatus> list(@RequestParam(defaultValue="0") int page) {
        if(page<0) throw new com.payment.common.exception.CustomException(com.payment.common.exception.CustomErrorCode.INVALID_REQUEST);
        return events.findAll(PageRequest.of(page,100,org.springframework.data.domain.Sort.by("id").descending())).stream().map(EventStatus::from).toList();
    }
    @PostMapping("/{id}/retry")
    public void retry(@PathVariable Long id) { service.reset(id); dispatcher.dispatch(id); }
    public record EventStatus(Long id,Long groupBuyId,String topic,OrderEventOutbox.Status status,int attempts,LocalDateTime nextAttemptAt) {
        static EventStatus from(OrderEventOutbox row) { return new EventStatus(row.getId(),row.getGroupBuyId(),row.getTopic(),row.getStatus(),row.getAttempts(),row.getNextAttemptAt()); }
    }
}
