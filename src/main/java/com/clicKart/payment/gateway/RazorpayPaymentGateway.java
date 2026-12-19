package com.clicKart.payment.gateway;

import java.math.BigDecimal;

import org.json.JSONObject;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import com.clicKart.exception.BadRequestException;
import com.clicKart.exception.InvalidOperationException;
import com.clicKart.payment.dto.PaymentCreateResponse;

import com.razorpay.Order;
import com.razorpay.Payment;
import com.razorpay.RazorpayClient;
import com.razorpay.Utils;

import lombok.extern.slf4j.Slf4j;

@Component
@Slf4j
public class RazorpayPaymentGateway implements PaymentGateway {

    @Value("${razorpay.key.id}")
    private String keyId;

    @Value("${razorpay.key.secret}")
    private String keySecret;

    // ==================== CREATE ORDER ====================

    @Override
    public PaymentCreateResponse createOrder(
            Long orderId,
            BigDecimal amount) {

        try {

            RazorpayClient client =
                    new RazorpayClient(keyId, keySecret);

            JSONObject request = new JSONObject();

            request.put(
                    "amount",
                    amount.movePointRight(2).longValueExact()
            );

            request.put("currency", "INR");

            request.put("receipt", "order_" + orderId);

            Order gatewayOrder =
                    client.orders.create(request);

            PaymentCreateResponse response =
                    new PaymentCreateResponse();

            response.setOrderId(orderId);

            response.setRazorpayOrderId(
                    gatewayOrder.get("id")
            );

            response.setRazorpayKeyId(keyId);

            response.setAmount(amount);

            response.setCurrency("INR");

            return response;

        } catch (Exception ex) {

            log.error(
                    "Razorpay order creation failed for order {}: {}",
                    orderId,
                    ex.getClass().getSimpleName()
            );

            throw new InvalidOperationException(
                    "Unable to create Razorpay order"
            );
        }
    }

    // ==================== VERIFY SIGNATURE ====================

    @Override
    public boolean verifyPayment(
            String razorpayOrderId,
            String razorpayPaymentId,
            String razorpaySignature) {

        try {

            JSONObject attributes = new JSONObject();

            attributes.put(
                    "razorpay_order_id",
                    razorpayOrderId
            );

            attributes.put(
                    "razorpay_payment_id",
                    razorpayPaymentId
            );

            attributes.put(
                    "razorpay_signature",
                    razorpaySignature
            );

            return Utils.verifyPaymentSignature(
                    attributes,
                    keySecret
            );

        } catch (Exception ex) {

            log.warn(
                    "Razorpay signature verification failed: {}",
                    ex.getClass().getSimpleName()
            );

            throw new BadRequestException(
                    "Unable to verify payment signature"
            );
        }
    }

    // ==================== FETCH PAYMENT STATUS ====================

    @Override
    public CaptureStatus fetchCaptureStatus(
            String razorpayOrderId,
            String razorpayPaymentId,
            BigDecimal expectedAmount,
            String expectedCurrency) {

        Payment gatewayPayment;

        try {

            RazorpayClient client =
                    new RazorpayClient(keyId, keySecret);

            gatewayPayment =
                    client.payments.fetch(razorpayPaymentId);

        } catch (Exception ex) {

            log.error(
                    "Razorpay payment lookup failed: {}",
                    ex.getClass().getSimpleName()
            );

            throw new InvalidOperationException(
                    "Unable to confirm payment with Razorpay. "
                    + "Check your order before paying again."
            );
        }

        String actualPaymentId =
                gatewayPayment.get("id");

        String actualOrderId =
                gatewayPayment.get("order_id");

        String actualCurrency =
                gatewayPayment.get("currency");

        Object actualAmount =
                gatewayPayment.get("amount");

        if (!razorpayPaymentId.equals(actualPaymentId)
                || !razorpayOrderId.equals(actualOrderId)
                || !expectedCurrency.equals(actualCurrency)
                || actualAmount == null
                || new BigDecimal(actualAmount.toString())
                        .compareTo(
                            expectedAmount.movePointRight(2)
                        ) != 0) {

            throw new BadRequestException(
                    "Payment details do not match this order"
            );
        }

        String status = gatewayPayment.get("status");

        Object refundedAmount =
                gatewayPayment.get("amount_refunded");

        if ("refunded".equals(status)
                || (refundedAmount != null
                && new BigDecimal(
                        refundedAmount.toString()
                ).signum() > 0)) {

            return CaptureStatus.REFUNDED;
        }

        if ("captured".equals(status)) {

            return CaptureStatus.CAPTURED;
        }

        if ("failed".equals(status)) {

            return CaptureStatus.FAILED;
        }

        return CaptureStatus.PENDING;
    }
}