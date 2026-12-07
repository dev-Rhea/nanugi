package com.payment.paymentservice.ai;

import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.*;

class ClaudeSettlementSummaryClientTest {
    @Test void sendsMessagesApiRequestAndReadsOnlyTextBlocks() throws Exception {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        AtomicReference<String> request = new AtomicReference<>();
        AtomicReference<String> apiKey = new AtomicReference<>();
        server.createContext("/v1/messages", exchange -> {
            apiKey.set(exchange.getRequestHeaders().getFirst("x-api-key"));
            request.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            byte[] response = """
                {"id":"msg-test","role":"assistant","content":[
                  {"type":"thinking","thinking":"private"},
                  {"type":"text","text":"정산 안내문"}],"stop_reason":"end_turn"}
                """.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, response.length);
            exchange.getResponseBody().write(response);
            exchange.close();
        });
        server.start();
        try {
            var client = new ClaudeSettlementSummaryClient("test-key", "configured-model",
                "http://127.0.0.1:" + server.getAddress().getPort());
            assertThat(client.generate("총액: 30000원")).isEqualTo("정산 안내문");
            assertThat(apiKey.get()).isEqualTo("test-key");
            assertThat(request.get()).contains("configured-model", "30000", "messages");
        } finally { server.stop(0); }
    }
}
