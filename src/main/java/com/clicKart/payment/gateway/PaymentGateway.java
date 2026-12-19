package com.clicKart.payment.gateway;

import java.math.BigDecimal;

import com.clicKart.payment.dto.PaymentCreateResponse;

public interface PaymentGateway {

    enum CaptureStatus {

        CAPTURED,
        PENDING,
        FAILED,
        REFUNDED

    }

    PaymentCreateResponse createOrder(
            Long orderId,
            BigDecimal amount
    );

    boolean verifyPayment(
            String razorpayOrderId,
            String razorpayPaymentId,
            String razorpaySignature
    );

    CaptureStatus fetchCaptureStatus(
            String razorpayOrderId,
            String razorpayPaymentId,
            BigDecimal expectedAmount,
            String expectedCurrency
    );
}