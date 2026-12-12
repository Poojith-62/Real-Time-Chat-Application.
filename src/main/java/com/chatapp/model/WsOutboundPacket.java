package com.chatapp.model;

import com.fasterxml.jackson.annotation.JsonInclude;

import java.util.List;

@JsonInclude(JsonInclude.Include.NON_NULL)
public record WsOutboundPacket(
        String type,
        String room,
        String sender,
        String content,
        String timestamp,
        String messageId,
        List<String> users,
        List<ChatMessage> messages,
        List<RoomSummary> rooms) {
    public static WsOutboundPacket error(String content) {
        return new WsOutboundPacket("ERROR", null, null, content, null, null, null, null, null);
    }

    public static WsOutboundPacket chat(ChatMessage msg) {
        return new WsOutboundPacket("CHAT", msg.room(), msg.sender(), msg.content(), msg.timestamp(), msg.id(), null,
                null, null);
    }

    public static WsOutboundPacket system(ChatMessage msg) {
        return new WsOutboundPacket("SYSTEM", msg.room(), msg.sender(), msg.content(), msg.timestamp(), msg.id(), null,
                null, null);
    }

    public static WsOutboundPacket joined(String room, String username, List<ChatMessage> history, List<String> users,
            List<RoomSummary> rooms) {
        return new WsOutboundPacket("JOINED", room, username, null, null, null, users, history, rooms);
    }

    public static WsOutboundPacket userList(String room, List<String> users) {
        return new WsOutboundPacket("USER_LIST", room, null, null, null, null, users, null, null);
    }

    public static WsOutboundPacket roomList(List<RoomSummary> rooms) {
        return new WsOutboundPacket("ROOM_LIST", null, null, null, null, null, null, null, rooms);
    }

    public static WsOutboundPacket typing(String room, String username, boolean isTyping) {
        return new WsOutboundPacket(isTyping ? "TYPING" : "STOP_TYPING", room, username, null, null, null, null, null,
                null);
    }
}
