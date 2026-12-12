package com.chatapp.service;

import com.chatapp.model.ChatMessage;
import com.chatapp.model.RoomSummary;
import com.chatapp.model.WsInboundPacket;
import com.chatapp.model.WsOutboundPacket;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.websocket.Session;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

@Service
public class ChatService {

    private static final Logger log = LoggerFactory.getLogger(ChatService.class);
    private static final int MAX_HISTORY_PER_ROOM = 200;
    private static final int MAX_USERNAME_LENGTH = 24;
    private static final int MAX_MESSAGE_LENGTH = 2000;
    private static final List<String> DEFAULT_ROOMS = List.of("general", "tech", "random");

    private final ObjectMapper objectMapper;
    private final Map<String, ClientConnection> connections = new ConcurrentHashMap<>();
    private final Map<String, Deque<ChatMessage>> roomHistory = new ConcurrentHashMap<>();

    public ChatService(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
        for (String defaultRoom : DEFAULT_ROOMS) {
            roomHistory.put(defaultRoom, new ArrayDeque<>());
        }
    }

    public void registerSession(Session session) {
        connections.put(session.getId(), new ClientConnection(session));
        log.info("WebSocket connected: sessionId={}", session.getId());
    }

    public void handleInboundMessage(Session session, String rawPayload) {
        ClientConnection client = connections.get(session.getId());
        if (client == null) {
            return;
        }

        WsInboundPacket packet;
        try {
            packet = objectMapper.readValue(rawPayload, WsInboundPacket.class);
        } catch (JsonProcessingException ex) {
            sendPacket(client, WsOutboundPacket.error("Invalid message payload"));
            return;
        }

        String type = packet.type() == null ? "" : packet.type().trim().toUpperCase(Locale.ROOT);
        switch (type) {
            case "JOIN" -> handleJoin(client, packet.username(), packet.room());
            case "SWITCH_ROOM" -> handleSwitchRoom(client, packet.room());
            case "CHAT" -> handleChat(client, packet.content());
            case "TYPING" -> handleTyping(client, true);
            case "STOP_TYPING" -> handleTyping(client, false);
            default -> sendPacket(client, WsOutboundPacket.error("Unsupported event type: " + type));
        }
    }

    public void removeSession(Session session) {
        ClientConnection removed = connections.remove(session.getId());
        if (removed == null) {
            return;
        }

        String username = removed.username;
        String room = removed.room;
        if (username != null && room != null) {
            broadcastToRoom(room, WsOutboundPacket.typing(room, username, false), null);
            ChatMessage leaveNotice = appendMessage(room, "SYSTEM", "System", username + " left the chat");
            broadcastToRoom(room, WsOutboundPacket.system(leaveNotice), null);
            broadcastRoomUsers(room);
            broadcastRoomList();
        }
        log.info("WebSocket disconnected: sessionId={}, user={}", session.getId(), username);
    }

    public List<RoomSummary> getRoomSummaries() {
        List<RoomSummary> summaries = new ArrayList<>();
        for (Map.Entry<String, Deque<ChatMessage>> entry : roomHistory.entrySet()) {
            String room = entry.getKey();
            Deque<ChatMessage> deque = entry.getValue();
            int messageCount;
            synchronized (deque) {
                messageCount = deque.size();
            }
            int activeUsers = (int) connections.values().stream()
                    .filter(c -> c.username != null && room.equals(c.room))
                    .count();
            summaries.add(new RoomSummary(room, activeUsers, messageCount));
        }
        summaries.sort(Comparator.comparing(RoomSummary::name));
        return summaries;
    }

    public List<ChatMessage> getRoomMessages(String rawRoom) {
        String room = normalizeRoom(rawRoom);
        Deque<ChatMessage> deque = roomHistory.get(room);
        if (deque == null) {
            return List.of();
        }
        synchronized (deque) {
            return new ArrayList<>(deque);
        }
    }

    public List<String> getRoomUsers(String rawRoom) {
        String room = normalizeRoom(rawRoom);
        return connections.values().stream()
                .filter(c -> c.username != null && room.equals(c.room))
                .map(c -> c.username)
                .sorted(String.CASE_INSENSITIVE_ORDER)
                .toList();
    }

    public RoomSummary createOrGetRoom(String rawRoom) {
        String room = normalizeRoom(rawRoom);
        roomHistory.computeIfAbsent(room, key -> new ArrayDeque<>());
        broadcastRoomList();
        return getRoomSummaries().stream()
                .filter(summary -> summary.name().equals(room))
                .findFirst()
                .orElse(new RoomSummary(room, 0, 0));
    }

    public int getActiveConnectionCount() {
        return connections.size();
    }

    private void handleJoin(ClientConnection client, String rawUsername, String rawRoom) {
        String username = rawUsername == null ? "" : rawUsername.trim();
        if (username.isEmpty()) {
            sendPacket(client, WsOutboundPacket.error("Username cannot be empty"));
            return;
        }
        if (username.length() > MAX_USERNAME_LENGTH) {
            username = username.substring(0, MAX_USERNAME_LENGTH);
        }

        String targetRoom = normalizeRoom(rawRoom);
        roomHistory.computeIfAbsent(targetRoom, key -> new ArrayDeque<>());

        String previousRoom = client.room;
        String previousUser = client.username;
        if (previousRoom != null && previousUser != null && !previousRoom.equals(targetRoom)) {
            client.room = null;
            ChatMessage leaveNotice = appendMessage(previousRoom, "SYSTEM", "System", previousUser + " left the room");
            broadcastToRoom(previousRoom, WsOutboundPacket.system(leaveNotice), null);
            broadcastRoomUsers(previousRoom);
        }

        boolean firstJoin = previousUser == null || !targetRoom.equals(previousRoom);
        client.username = username;
        client.room = targetRoom;

        if (firstJoin) {
            ChatMessage joinNotice = appendMessage(targetRoom, "SYSTEM", "System", username + " joined #" + targetRoom);
            broadcastToRoom(targetRoom, WsOutboundPacket.system(joinNotice), client.session.getId());
        }

        sendPacket(client, WsOutboundPacket.joined(
                targetRoom,
                username,
                getRoomMessages(targetRoom),
                getRoomUsers(targetRoom),
                getRoomSummaries()));
        broadcastRoomUsers(targetRoom);
        broadcastRoomList();
    }

    private void handleSwitchRoom(ClientConnection client, String rawRoom) {
        if (client.username == null) {
            sendPacket(client, WsOutboundPacket.error("Join the chat with a username first"));
            return;
        }
        handleJoin(client, client.username, rawRoom);
    }

    private void handleChat(ClientConnection client, String rawContent) {
        if (client.username == null || client.room == null) {
            sendPacket(client, WsOutboundPacket.error("Join a room before sending messages"));
            return;
        }
        String content = rawContent == null ? "" : rawContent.trim();
        if (content.isEmpty()) {
            return;
        }
        if (content.length() > MAX_MESSAGE_LENGTH) {
            content = content.substring(0, MAX_MESSAGE_LENGTH);
        }

        ChatMessage message = appendMessage(client.room, "CHAT", client.username, content);
        broadcastToRoom(client.room, WsOutboundPacket.typing(client.room, client.username, false),
                client.session.getId());
        broadcastToRoom(client.room, WsOutboundPacket.chat(message), null);
        broadcastRoomList();
    }

    private void handleTyping(ClientConnection client, boolean typing) {
        if (client.username == null || client.room == null) {
            return;
        }
        broadcastToRoom(client.room, WsOutboundPacket.typing(client.room, client.username, typing),
                client.session.getId());
    }

    private ChatMessage appendMessage(String room, String type, String sender, String content) {
        Deque<ChatMessage> deque = roomHistory.computeIfAbsent(room, key -> new ArrayDeque<>());
        ChatMessage message = new ChatMessage(
                UUID.randomUUID().toString(),
                type,
                room,
                sender,
                content,
                Instant.now().toString());
        synchronized (deque) {
            deque.addLast(message);
            while (deque.size() > MAX_HISTORY_PER_ROOM) {
                deque.removeFirst();
            }
        }
        return message;
    }

    private void broadcastRoomUsers(String room) {
        broadcastToRoom(room, WsOutboundPacket.userList(room, getRoomUsers(room)), null);
    }

    private void broadcastRoomList() {
        WsOutboundPacket packet = WsOutboundPacket.roomList(getRoomSummaries());
        String json = serialize(packet);
        if (json == null) {
            return;
        }
        for (ClientConnection client : connections.values()) {
            if (client.username != null) {
                sendRaw(client, json);
            }
        }
    }

    private void broadcastToRoom(String room, WsOutboundPacket packet, String excludeSessionId) {
        String json = serialize(packet);
        if (json == null) {
            return;
        }
        for (ClientConnection client : connections.values()) {
            if (room.equals(client.room)
                    && (excludeSessionId == null || !excludeSessionId.equals(client.session.getId()))) {
                sendRaw(client, json);
            }
        }
    }

    private void sendPacket(ClientConnection client, WsOutboundPacket packet) {
        String json = serialize(packet);
        if (json != null) {
            sendRaw(client, json);
        }
    }

    private String serialize(WsOutboundPacket packet) {
        try {
            return objectMapper.writeValueAsString(packet);
        } catch (JsonProcessingException ex) {
            log.error("Failed to serialize outbound packet", ex);
            return null;
        }
    }

    private void sendRaw(ClientConnection client, String json) {
        synchronized (client.sendLock) {
            if (!client.session.isOpen()) {
                return;
            }
            try {
                client.session.getBasicRemote().sendText(json);
            } catch (IOException ex) {
                log.warn("Failed to send WebSocket message to sessionId={}: {}", client.session.getId(),
                        ex.getMessage());
            }
        }
    }

    static String normalizeRoom(String rawRoom) {
        if (rawRoom == null) {
            return "general";
        }
        String sanitized = rawRoom.trim()
                .toLowerCase(Locale.ROOT)
                .replaceAll("[^a-z0-9_-]", "-")
                .replaceAll("-{2,}", "-")
                .replaceAll("^-|-$", "");
        if (sanitized.isEmpty()) {
            return "general";
        }
        return sanitized.length() > 30 ? sanitized.substring(0, 30) : sanitized;
    }

    private static final class ClientConnection {
        private final Session session;
        private final Object sendLock = new Object();
        private volatile String username;
        private volatile String room;

        private ClientConnection(Session session) {
            this.session = session;
        }
    }
}
