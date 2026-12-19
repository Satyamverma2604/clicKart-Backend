package com.clicKart.payment.service;

import java.math.BigDecimal;
import java.util.Objects;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.clicKart.common.OrderStatus;
import com.clicKart.common.PaymentStatus;

import com.clicKart.exception.BadRequestException;
import com.clicKart.exception.InvalidOperationException;
import com.clicKart.exception.ResourceNotFoundException;

import com.clicKart.order.entity.Order;
import com.clicKart.order.repository.OrderRepository;

import com.clicKart.payment.dto.PaymentCreateRequest;
import com.clicKart.payment.dto.PaymentCreateResponse;
import com.clicKart.payment.dto.PaymentVerifyRequest;
import com.clicKart.payment.dto.PaymentVerifyResponse;

import com.clicKart.payment.entity.Payment;
import com.clicKart.payment.event.PaymentConfirmedEvent;
import com.clicKart.payment.gateway.PaymentGateway;
import com.clicKart.payment.gateway.PaymentGateway.CaptureStatus;
import com.clicKart.payment.repository.PaymentRepository;

import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import jakarta.persistence.PersistenceContext;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

@Service
@RequiredArgsConstructor
@Slf4j
public class PaymentServiceImpl implements PaymentService {

    private final PaymentRepository paymentRepository;

    private final OrderRepository orderRepository;

    private final PaymentGateway paymentGateway;

    private final ApplicationEventPublisher eventPublisher;

    @PersistenceContext
    private EntityManager entityManager;

    @Value("${razorpay.key.id}")
    private String razorpayKeyId;

    // ==================== CREATE PAYMENT ====================

    @Override
    @Transactional
    public PaymentCreateResponse createPayment(
            PaymentCreateRequest request) {

        Order order = findOwnedOrderForUpdate(
                request.getOrderId()
        );

        if (order.getStatus() == OrderStatus.CANCELLED) {

            throw new InvalidOperationException(
                    "Cannot pay for a cancelled order"
            );
        }

        if (order.getPaymentStatus() == PaymentStatus.PAID) {

            throw new InvalidOperationException(
                    "Order is already paid"
            );
        }

        Payment existingPayment = paymentRepository
                .findByOrderId(order.getId())
                .orElse(null);

        // Reuse an existing unpaid Razorpay order.

        if (existingPayment != null) {

            if (existingPayment.getStatus() != PaymentStatus.PENDING
                    || existingPayment.getRazorpayPaymentId() != null
                    || existingPayment.getAmount()
                            .compareTo(order.getTotalAmount()) != 0) {

                throw new InvalidOperationException(
                        "Payment already recorded. "
                        + "Check your order status."
                );
            }

            PaymentCreateResponse response =
                    new PaymentCreateResponse();

            response.setPaymentId(
                    existingPayment.getId()
            );

            response.setOrderId(order.getId());

            response.setRazorpayOrderId(
                    existingPayment.getRazorpayOrderId()
            );

            response.setRazorpayKeyId(razorpayKeyId);

            response.setAmount(existingPayment.getAmount());

            response.setCurrency(
                    existingPayment.getCurrency()
            );

            return response;
        }

        BigDecimal amount = order.getTotalAmount();

        PaymentCreateResponse gatewayResponse =
                paymentGateway.createOrder(
                        order.getId(),
                        amount
                );

        Payment payment = new Payment();

        payment.setOrder(order);

        payment.setRazorpayOrderId(
                gatewayResponse.getRazorpayOrderId()
        );

        payment.setAmount(amount);

        payment.setCurrency(
                gatewayResponse.getCurrency()
        );

        payment.setStatus(PaymentStatus.PENDING);

        Payment savedPayment =
                paymentRepository.save(payment);

        gatewayResponse.setPaymentId(
                savedPayment.getId()
        );

        log.info(
                "Payment created for order {}",
                order.getId()
        );

        return gatewayResponse;
    }

    // ==================== VERIFY PAYMENT ====================

    @Override
    @Transactional
    public PaymentVerifyResponse verifyPayment(
            PaymentVerifyRequest request) {

        Order order = findOwnedOrderForUpdate(
                request.getOrderId()
        );

        Payment payment = paymentRepository
                .findByRazorpayOrderIdForUpdate(
                        request.getRazorpayOrderId()
                )
                .orElseThrow(() ->
                        new ResourceNotFoundException(
                                "Payment not found"
                        )
                );

        // Validate order association.

        if (!payment.getOrder().getId()
                .equals(order.getId())) {

            throw new BadRequestException(
                    "Payment does not belong to this order"
            );
        }

        // Verify payment signature using stored order ID.

        boolean verified = paymentGateway.verifyPayment(
                payment.getRazorpayOrderId(),
                request.getRazorpayPaymentId(),
                request.getRazorpaySignature()
        );

        if (!verified) {

            throw new BadRequestException(
                    "Payment signature verification failed"
            );
        }

        // Prevent duplicate payment processing.

        if (payment.getStatus() == PaymentStatus.PAID) {

            if (!Objects.equals(
                    payment.getRazorpayPaymentId(),
                    request.getRazorpayPaymentId())) {

                throw new InvalidOperationException(
                        "Another payment is already recorded"
                );
            }

            return buildVerificationResponse(
                    payment,
                    order,
                    "Payment already verified"
            );
        }

        if (payment.getRazorpayPaymentId() != null
                && !Objects.equals(
                    payment.getRazorpayPaymentId(),
                    request.getRazorpayPaymentId())) {

            throw new InvalidOperationException(
                    "Another payment is pending verification"
            );
        }

        if (order.getStatus() == OrderStatus.CANCELLED
                || order.getPaymentStatus() == PaymentStatus.PAID) {

            throw new InvalidOperationException(
                    "Order cannot be updated. Contact support."
            );
        }

        // Prevent payment ID reuse.

        boolean duplicatePayment = paymentRepository
                .findByRazorpayPaymentId(
                        request.getRazorpayPaymentId()
                )
                .filter(existing ->
                        !existing.getId().equals(payment.getId())
                )
                .isPresent();

        if (duplicatePayment) {

            throw new BadRequestException(
                    "Payment belongs to another order"
            );
        }

        // Validate amount.

        if (payment.getAmount()
                .compareTo(order.getTotalAmount()) != 0) {

            throw new InvalidOperationException(
                    "Order amount has changed"
            );
        }

        // Check actual Razorpay capture status.

        CaptureStatus captureStatus =
                paymentGateway.fetchCaptureStatus(
                        payment.getRazorpayOrderId(),
                        request.getRazorpayPaymentId(),
                        payment.getAmount(),
                        payment.getCurrency()
                );

        log.info(
                "Razorpay capture status for order {}: {}",
                order.getId(),
                captureStatus
        );

        if (captureStatus == CaptureStatus.FAILED
                || captureStatus == CaptureStatus.REFUNDED) {

            throw new InvalidOperationException(
                    "Payment is not captured. "
                    + "Please check your order."
            );
        }

        // Handle delayed payment capture.

        if (captureStatus == CaptureStatus.PENDING) {

            payment.setRazorpayPaymentId(
                    request.getRazorpayPaymentId()
            );

            payment.setStatus(PaymentStatus.PENDING);

            paymentRepository.save(payment);

            return buildVerificationResponse(
                    payment,
                    order,
                    "Payment capture is pending"
            );
        }

        if (captureStatus != CaptureStatus.CAPTURED) {

            throw new InvalidOperationException(
                    "Unknown payment status"
            );
        }

        // ==================== SUCCESSFUL PAYMENT ====================

        payment.setRazorpayPaymentId(
                request.getRazorpayPaymentId()
        );

        payment.setStatus(PaymentStatus.PAID);

        order.setPaymentStatus(PaymentStatus.PAID);

        order.setStatus(OrderStatus.CONFIRMED);

        Payment savedPayment =
                paymentRepository.save(payment);

        orderRepository.save(order);

        // Email listener executes after transaction commit.

        eventPublisher.publishEvent(
                new PaymentConfirmedEvent(order.getId())
        );

        log.info(
                "Payment verified for order {}",
                order.getId()
        );

        return buildVerificationResponse(
                savedPayment,
                order,
                "Payment verified successfully"
        );
    }

    // ==================== ORDER OWNERSHIP ====================

    private Order findOwnedOrderForUpdate(Long orderId) {

        Authentication authentication =
                SecurityContextHolder
                        .getContext()
                        .getAuthentication();

        if (authentication == null
                || !authentication.isAuthenticated()
                || authentication instanceof AnonymousAuthenticationToken) {

            throw new ResourceNotFoundException(
                    "Order not found"
            );
        }

        Order order = entityManager.find(
                Order.class,
                orderId,
                LockModeType.PESSIMISTIC_WRITE
        );

        if (order == null
                || order.getUser() == null
                || !authentication.getName()
                    .equalsIgnoreCase(order.getUser().getEmail())) {

            throw new ResourceNotFoundException(
                    "Order not found"
            );
        }

        return order;
    }

    // ==================== BUILD RESPONSE ====================

    private PaymentVerifyResponse buildVerificationResponse(
            Payment payment,
            Order order,
            String message) {

        PaymentVerifyResponse response =
                new PaymentVerifyResponse();

        response.setPaymentId(payment.getId());

        response.setOrderId(order.getId());

        response.setRazorpayPaymentId(
                payment.getRazorpayPaymentId()
        );

        response.setStatus(payment.getStatus());

        response.setMessage(message);

        return response;
    }
}