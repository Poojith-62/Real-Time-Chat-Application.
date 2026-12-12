package com.chatapp;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.WebSocket;
import java.util.Map;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class ChatIntegrationTest {

    @LocalServerPort
    private int port;

    @Autowired
    private TestRestTemplate restTemplate;

    @Autowired
    private ObjectMapper objectMapper;

    @Test
    void servesFrontendAndRestHealthEndpoint() {
        ResponseEntity<String> htmlResponse = restTemplate.getForEntity("/", String.class);
        assertThat(htmlResponse.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(htmlResponse.getBody()).contains("PulseChat");

        ResponseEntity<Map> healthResponse = restTemplate.getForEntity("/api/chat/health", Map.class);
        assertThat(healthResponse.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(healthResponse.getBody()).containsEntry("status", "UP");
        assertThat((Integer) healthResponse.getBody().get("roomCount")).isGreaterThanOrEqualTo(3);
    }

    @Test
    void createsSanitizedRoomViaRest() {
        ResponseEntity<Map> created = restTemplate.postForEntity(
                "/api/chat/rooms",
                Map.of("name", "Design Team!"),
                Map.class
        );
        assertThat(created.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(created.getBody()).containsEntry("name", "design-team");

        ResponseEntity<String> roomsJson = restTemplate.getForEntity("/api/chat/rooms", String.class);
        assertThat(roomsJson.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(roomsJson.getBody()).contains("design-team");
    }

    @Test
    void supportsRealTimeWebSocketChatTypingAndRoomSwitching() throws Exception {
        HttpClient httpClient = HttpClient.newHttpClient();
        URI wsUri = URI.create("ws://localhost:" + port + "/ws/chat");

        TestWsClient alice = TestWsClient.connect(httpClient, wsUri, objectMapper);
        TestWsClient bob = TestWsClient.connect(httpClient, wsUri, objectMapper);

        try {
            alice.send(Map.of("type", "JOIN", "username", "Alice", "room", "general"));
            JsonNode aliceJoined = alice.awaitType("JOINED");
            assertThat(aliceJoined.get("room").asText()).isEqualTo("general");
            assertThat(aliceJoined.get("users").toString()).contains("Alice");

            bob.send(Map.of("type", "JOIN", "username", "Bob", "room", "general"));
            JsonNode bobJoined = bob.awaitType("JOINED");
            assertThat(bobJoined.get("users").toString()).contains("Alice", "Bob");

            JsonNode joinBroadcast = alice.awaitType("SYSTEM");
            assertThat(joinBroadcast.get("content").asText()).isEqualTo("Bob joined #general");

            alice.send(Map.of("type", "TYPING"));
            JsonNode typingPacket = bob.awaitType("TYPING");
            assertThat(typingPacket.get("sender").asText()).isEqualTo("Alice");

            alice.send(Map.of("type", "CHAT", "content", "Hello Bob from Java WebSocket!"));
            JsonNode bobChat = bob.awaitType("CHAT");
            assertThat(bobChat.get("sender").asText()).isEqualTo("Alice");
            assertThat(bobChat.get("content").asText()).isEqualTo("Hello Bob from Java WebSocket!");

            JsonNode aliceChat = alice.awaitType("CHAT");
            assertThat(aliceChat.get("content").asText()).isEqualTo("Hello Bob from Java WebSocket!");

            // Verify message history is also exposed via REST API
            ResponseEntity<String> historyRes = restTemplate.getForEntity("/api/chat/rooms/general/messages", String.class);
            assertThat(historyRes.getStatusCode()).isEqualTo(HttpStatus.OK);
            assertThat(historyRes.getBody()).contains("Hello Bob from Java WebSocket!");

            // Verify switching rooms updates presence in both rooms
            bob.send(Map.of("type", "SWITCH_ROOM", "room", "tech"));
            JsonNode bobTechJoined = bob.awaitType("JOINED");
            assertThat(bobTechJoined.get("room").asText()).isEqualTo("tech");

            JsonNode aliceLeaveNotice = alice.awaitType("SYSTEM");
            assertThat(aliceLeaveNotice.get("content").asText()).isEqualTo("Bob left the room");
        } finally {
            alice.close();
            bob.close();
        }
    }

    private static final class TestWsClient implements WebSocket.Listener {
        private final ObjectMapper objectMapper;
        private final BlockingQueue<JsonNode> inbound = new LinkedBlockingQueue<>();
        private final StringBuilder partial = new StringBuilder();
        private WebSocket webSocket;

        private TestWsClient(ObjectMapper objectMapper) {
            this.objectMapper = objectMapper;
        }

        static TestWsClient connect(HttpClient client, URI uri, ObjectMapper mapper) throws Exception {
            TestWsClient listener = new TestWsClient(mapper);
            listener.webSocket = client.newWebSocketBuilder()
                    .buildAsync(uri, listener)
                    .get(5, TimeUnit.SECONDS);
            return listener;
        }

        void send(Map<String, Object> payload) throws Exception {
            String json = objectMapper.writeValueAsString(payload);
            webSocket.sendText(json, true).get(5, TimeUnit.SECONDS);
        }

        JsonNode awaitType(String expectedType) throws Exception {
            long deadline = System.currentTimeMillis() + 5000;
            while (System.currentTimeMillis() < deadline) {
                long remaining = Math.max(50, deadline - System.currentTimeMillis());
                JsonNode packet = inbound.poll(remaining, TimeUnit.MILLISECONDS);
                if (packet != null && expectedType.equals(packet.path("type").asText())) {
                    return packet;
                }
            }
            throw new AssertionError("Timed out waiting for packet type: " + expectedType);
        }

        void close() {
            if (webSocket != null) {
                try {
                    webSocket.sendClose(WebSocket.NORMAL_CLOSURE, "done").get(2, TimeUnit.SECONDS);
                } catch (Exception ignored) {
                }
            }
        }

        @Override
        public void onOpen(WebSocket webSocket) {
            webSocket.request(1);
        }

        @Override
        public CompletionStage<?> onText(WebSocket webSocket, CharSequence data, boolean last) {
            partial.append(data);
            if (last) {
                String full = partial.toString();
                partial.setLength(0);
                try {
                    inbound.offer(objectMapper.readTree(full));
                } catch (Exception ignored) {
                }
            }
            webSocket.request(1);
            return CompletableFuture.completedFuture(null);
        }
    }
}
