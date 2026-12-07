package com.Hotel.Module_TaiKhoan;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicReference;

import com.Hotel.Module_TaiKhoan.service.EmailService;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;
import org.springframework.mail.MailSendException;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.test.util.ReflectionTestUtils;

class EmailServiceHttpTest {
    @Test
    void resetLinkUsesHttpsMailApiAndRejectedDeliveryIsReported() throws Exception {
        AtomicReference<String> authorization = new AtomicReference<>();
        AtomicReference<String> requestBody = new AtomicReference<>();
        AtomicReference<Integer> status = new AtomicReference<>(200);
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/emails", exchange -> {
            authorization.set(exchange.getRequestHeaders().getFirst("Authorization"));
            requestBody.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            exchange.sendResponseHeaders(status.get(), -1);
            exchange.close();
        });
        server.start();
        try {
            JavaMailSender smtp = mock(JavaMailSender.class);
            ObjectMapper mapper = new ObjectMapper();
            EmailService email = new EmailService(smtp, mapper);
            ReflectionTestUtils.setField(email, "resendApiKey", "re_test_key");
            ReflectionTestUtils.setField(email, "resendUrl", "http://127.0.0.1:" + server.getAddress().getPort() + "/emails");
            ReflectionTestUtils.setField(email, "fromEmail", "Sứ Hotel <hello@example.test>");
            ReflectionTestUtils.setField(email, "frontendBaseUrl", "https://hotel.example.test");

            email.sendResetPasswordEmail("guest@example.test", "reset-token", 30);
            assertEquals("Bearer re_test_key", authorization.get());
            var payload = mapper.readTree(requestBody.get());
            assertEquals("Sứ Hotel <hello@example.test>", payload.path("from").asText());
            assertEquals("guest@example.test", payload.path("to").get(0).asText());
            assertTrue(payload.path("text").asText().contains("https://hotel.example.test/reset-password?token=reset-token"));
            verifyNoInteractions(smtp);

            status.set(403);
            assertThrows(MailSendException.class, () -> email.sendResetPasswordEmail("guest@example.test", "another", 30));
            verifyNoInteractions(smtp);
        } finally {
            server.stop(0);
        }
    }
}
