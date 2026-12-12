package com.chatapp.websocket;

import com.chatapp.service.ChatService;
import jakarta.websocket.CloseReason;
import jakarta.websocket.Endpoint;
import jakarta.websocket.EndpointConfig;
import jakarta.websocket.Session;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

@Component
public class ChatWebSocketEndpoint extends Endpoint {

    private static final Logger log = LoggerFactory.getLogger(ChatWebSocketEndpoint.class);

    private final ChatService chatService;

    public ChatWebSocketEndpoint(ChatService chatService) {
        this.chatService = chatService;
    }

    @Override
    public void onOpen(Session session, EndpointConfig config) {
        chatService.registerSession(session);
        session.addMessageHandler(String.class, message -> chatService.handleInboundMessage(session, message));
    }

    @Override
    public void onClose(Session session, CloseReason closeReason) {
        chatService.removeSession(session);
    }

    @Override
    public void onError(Session session, Throwable throwable) {
        log.warn("WebSocket error on session {}: {}", session != null ? session.getId() : "unknown",
                throwable.getMessage());
        if (session != null) {
            chatService.removeSession(session);
        }
    }
}
