package com.clicKart.mail.service;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;

import org.json.JSONArray;
import org.json.JSONObject;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import lombok.extern.slf4j.Slf4j;

@Component
@Slf4j
public class BrevoEmailClient {

    private final HttpClient client =
            HttpClient.newBuilder()
                    .connectTimeout(Duration.ofSeconds(5))
                    .build();

    @Value("${brevo.api-key}")
    private String apiKey;

    @Value("${brevo.sender-email}")
    private String senderEmail;

    @Value("${brevo.sender-name}")
    private String senderName;

    // ==================== SEND HTML EMAIL ====================

    public void sendHtml(
            String recipient,
            String subject,
            String htmlContent) {

        if (apiKey.isBlank() || senderEmail.isBlank()) {

            log.error("Brevo configuration is missing");

            throw new IllegalStateException(
                    "Email service is not configured"
            );
        }

        JSONObject sender = new JSONObject();

        sender.put("name", senderName);

        sender.put("email", senderEmail);

        JSONObject receiver = new JSONObject();

        receiver.put("email", recipient);

        JSONArray recipients = new JSONArray();

        recipients.put(receiver);

        JSONObject body = new JSONObject();

        body.put("sender", sender);

        body.put("to", recipients);

        body.put("subject", subject);

        body.put("htmlContent", htmlContent);

        HttpRequest request = HttpRequest.newBuilder()

                .uri(URI.create(
                        "https://api.brevo.com/v3/smtp/email"
                ))

                .timeout(Duration.ofSeconds(15))

                .header("accept", "application/json")

                .header("api-key", apiKey)

                .header("content-type", "application/json")

                .POST(
                        HttpRequest.BodyPublishers.ofString(
                                body.toString(),
                                StandardCharsets.UTF_8
                        )
                )

                .build();

        try {

            HttpResponse<String> response =
                    client.send(
                            request,
                            HttpResponse.BodyHandlers.ofString()
                    );

            if (response.statusCode() != 201) {

                log.error(
                        "Brevo email request failed. HTTP status: {}",
                        response.statusCode()
                );

                throw new IllegalStateException(
                        "Email provider rejected the request"
                );
            }

            log.info("Email accepted by Brevo");

        } catch (InterruptedException ex) {

            Thread.currentThread().interrupt();

            throw new IllegalStateException(
                    "Email delivery interrupted",
                    ex
            );

        } catch (IOException ex) {

            throw new IllegalStateException(
                    "Unable to connect to email provider",
                    ex
            );
        }
    }
}