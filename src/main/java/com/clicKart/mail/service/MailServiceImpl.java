package com.clicKart.mail.service;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.clicKart.common.PaymentStatus;
import com.clicKart.exception.ResourceNotFoundException;
import com.clicKart.order.entity.Order;
import com.clicKart.order.entity.OrderItem;
import com.clicKart.order.repository.OrderRepository;

import lombok.RequiredArgsConstructor;

@Service
@RequiredArgsConstructor
public class MailServiceImpl implements MailService {

    private final BrevoEmailClient emailClient;

    private final OrderRepository orderRepository;

    // ==================== ORDER CONFIRMATION ====================

    @Override
    @Transactional(readOnly = true)
    public void sendOrderConfirmationEmail(Long orderId) {

        Order order = orderRepository.findById(orderId)
                .orElseThrow(() ->
                        new ResourceNotFoundException(
                                "Order not found with id: " + orderId
                        )
                );

        if (order.getPaymentStatus() != PaymentStatus.PAID) {

            throw new IllegalStateException(
                    "Cannot send confirmation for unpaid order"
            );
        }

        String customerName =
                escapeHtml(order.getUser().getName());

        String orderReference =
                escapeHtml(order.getOrderReference());

        String orderStatus =
                escapeHtml(order.getStatus().toString());

        String paymentStatus =
                escapeHtml(order.getPaymentStatus().toString());

        String totalAmount =
                order.getTotalAmount().toPlainString();

        String orderItemsHtml =
                generateOrderItemsHtml(order);

        String htmlContent = """
                <!DOCTYPE html>
                <html>
                <body style="
                    margin:0;
                    padding:0;
                    background:#f4f7fc;
                    font-family:Arial,Helvetica,sans-serif;
                ">

                <table width="100%" cellpadding="0"
                    cellspacing="0"
                    style="padding:30px 12px;">

                <tr>
                <td align="center">

                <table width="100%" cellpadding="0"
                    cellspacing="0"
                    style="
                        max-width:650px;
                        background:#ffffff;
                        border-radius:16px;
                        overflow:hidden;
                        border:1px solid #e5eaf2;
                    ">

                <tr>
                <td align="center"
                    style="
                        background:#678CD1;
                        padding:30px;
                    ">

                    <h1 style="
                        margin:0;
                        font-size:32px;
                        color:#ffffff;
                    ">
                        clicKart
                    </h1>

                    <p style="
                        color:#edf3ff;
                        font-size:13px;
                        letter-spacing:2px;
                    ">
                        SHOP SMART. LIVE BETTER.
                    </p>

                </td>
                </tr>

                <tr>
                <td style="padding:30px 24px;">

                    <h2 style="color:#263653;">
                        Order Confirmed!
                    </h2>

                    <p style="color:#475569;">
                        Hello <strong>{{CUSTOMER}}</strong>,
                    </p>

                    <p style="
                        color:#475569;
                        line-height:1.8;
                    ">
                        Thank you for shopping with clicKart.
                        Your payment has been received and
                        your order has been confirmed.
                    </p>

                    <div style="
                        background:#f4f7fc;
                        border-radius:12px;
                        padding:18px;
                        margin:24px 0;
                    ">

                        <p>
                            <strong>Order ID:</strong>
                            {{ORDER_REFERENCE}}
                        </p>

                        <p>
                            <strong>Order Status:</strong>
                            {{ORDER_STATUS}}
                        </p>

                        <p>
                            <strong>Payment Status:</strong>

                            <span style="
                                color:#16a34a;
                                font-weight:bold;
                            ">
                                {{PAYMENT_STATUS}}
                            </span>
                        </p>

                    </div>

                    <h3 style="color:#263653;">
                        Order Summary
                    </h3>

                    <table width="100%"
                        cellpadding="0"
                        cellspacing="0"
                        style="
                            border:1px solid #e5eaf2;
                            border-collapse:collapse;
                        ">

                    <tr style="background:#eef3fc;">

                        <th align="left"
                            style="padding:12px;">
                            Product
                        </th>

                        <th style="padding:12px;">
                            Qty
                        </th>

                        <th align="right"
                            style="padding:12px;">
                            Price
                        </th>

                        <th align="right"
                            style="padding:12px;">
                            Total
                        </th>

                    </tr>

                    {{ORDER_ITEMS}}

                    </table>

                    <div style="
                        margin-top:20px;
                        padding:18px;
                        background:#eef3fc;
                        text-align:right;
                        border-radius:10px;
                    ">

                        <strong style="
                            color:#263653;
                            font-size:20px;
                        ">
                            Total: ₹{{TOTAL_AMOUNT}}
                        </strong>

                    </div>

                    <p style="
                        color:#475569;
                        line-height:1.8;
                        margin-top:25px;
                    ">
                        We will keep you updated about
                        your order.
                    </p>

                    <p style="color:#263653;">
                        Best regards,<br>
                        <strong>Team clicKart</strong>
                    </p>

                </td>
                </tr>

                <tr>
                <td align="center"
                    style="
                        background:#f4f7fc;
                        padding:20px;
                        color:#64748b;
                        font-size:12px;
                    ">

                    This is an automated order confirmation email.

                    <p>
                        &copy; clicKart. All rights reserved.
                    </p>

                </td>
                </tr>

                </table>

                </td>
                </tr>

                </table>

                </body>
                </html>
                """;

        htmlContent = htmlContent
                .replace("{{ORDER_REFERENCE}}", orderReference)
                .replace("{{ORDER_STATUS}}", orderStatus)
                .replace("{{PAYMENT_STATUS}}", paymentStatus)
                .replace("{{TOTAL_AMOUNT}}", totalAmount)
                .replace("{{CUSTOMER}}", customerName)
                .replace("{{ORDER_ITEMS}}", orderItemsHtml);

        emailClient.sendHtml(
                order.getUser().getEmail(),
                "Order Confirmed! - "
                        + order.getOrderReference()
                        + " | clicKart",
                htmlContent
        );
    }

    // ==================== PRODUCT ROWS ====================

    private String generateOrderItemsHtml(Order order) {

        StringBuilder itemsHtml = new StringBuilder();

        for (OrderItem item : order.getItems()) {

            String productName =
                    escapeHtml(item.getProduct().getName());

            String quantity =
                    String.valueOf(item.getQuantity());

            String price =
                    item.getPrice().toPlainString();

            String subtotal =
                    item.getSubtotal().toPlainString();

            itemsHtml.append("""
                    <tr>

                    <td style="
                        padding:12px;
                        color:#263653;
                        border-top:1px solid #e5eaf2;
                        font-size:13px;
                    ">
                        %s
                    </td>

                    <td align="center" style="
                        padding:12px;
                        border-top:1px solid #e5eaf2;
                    ">
                        %s
                    </td>

                    <td align="right" style="
                        padding:12px;
                        border-top:1px solid #e5eaf2;
                    ">
                        ₹%s
                    </td>

                    <td align="right" style="
                        padding:12px;
                        font-weight:bold;
                        border-top:1px solid #e5eaf2;
                    ">
                        ₹%s
                    </td>

                    </tr>
                    """.formatted(
                            productName,
                            quantity,
                            price,
                            subtotal
                    ));
        }

        return itemsHtml.toString();
    }

    // ==================== HTML ESCAPING ====================

    private String escapeHtml(String value) {

        if (value == null) {
            return "";
        }

        return value.replace("&", "&amp;")
                .replace("<", "&lt;")
                .replace(">", "&gt;")
                .replace("\"", "&quot;")
                .replace("'", "&#39;");
    }
}