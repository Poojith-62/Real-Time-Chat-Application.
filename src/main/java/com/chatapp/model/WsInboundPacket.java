package com.chatapp.model;

public record WsInboundPacket(
                String type,
                String username,
                String room,
                String content) {
}
