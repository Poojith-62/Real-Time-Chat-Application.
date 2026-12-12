package com.chatapp.model;

public record RoomSummary(
                String name,
                int activeUsers,
                int messageCount) {
}
