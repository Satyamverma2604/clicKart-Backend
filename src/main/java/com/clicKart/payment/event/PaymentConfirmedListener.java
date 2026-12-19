package com.clicKart.payment.event;

import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

import com.clicKart.mail.service.MailService;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

@Component
@RequiredArgsConstructor
@Slf4j
public class PaymentConfirmedListener {

    private final MailService mailService;

    @Async("emailExecutor")
    @TransactionalEventListener(
            phase = TransactionPhase.AFTER_COMMIT
    )
    public void handlePaymentConfirmed(
            PaymentConfirmedEvent event) {

        try {

            log.info(
                    "Sending confirmation email for order {}",
                    event.orderId()
            );

            mailService.sendOrderConfirmationEmail(
                    event.orderId()
            );

            log.info(
                    "Confirmation email accepted for order {}",
                    event.orderId()
            );

        } catch (Exception ex) {

            log.error(
                    "Confirmation email failed for order {}: {}",
                    event.orderId(),
                    ex.getClass().getSimpleName()
            );
        }
    }
}