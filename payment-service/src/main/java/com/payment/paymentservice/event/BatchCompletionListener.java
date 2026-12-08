package com.payment.paymentservice.event;
import com.payment.paymentservice.service.PaymentOutboxRetryService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionalEventListener;
@Component @RequiredArgsConstructor
public class BatchCompletionListener{
    private final PaymentOutboxRetryService retry;
    @TransactionalEventListener public void queued(BatchCompletionPublisher.Queued event){
        try{retry.dispatchById(event.id());}catch(RuntimeException ignored){/* durable row is polled */}
    }
}
