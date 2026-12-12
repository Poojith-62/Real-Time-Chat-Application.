package com.chatapp.model;

public record ChatMessage(
                String id,
                String type,
                String room,
                String sender,
                String content,
                String timestamp) {
}
