package com.chatapp.controller;

import com.chatapp.model.ChatMessage;
import com.chatapp.model.RoomSummary;
import com.chatapp.service.ChatService;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/chat")
public class ChatRestController {

    private final ChatService chatService;

    public ChatRestController(ChatService chatService) {
        this.chatService = chatService;
    }

    @GetMapping("/health")
    public Map<String, Object> health() {
        List<RoomSummary> rooms = chatService.getRoomSummaries();
        return Map.of(
                "status", "UP",
                "activeConnections", chatService.getActiveConnectionCount(),
                "roomCount", rooms.size());
    }

    @GetMapping("/rooms")
    public List<RoomSummary> listRooms() {
        return chatService.getRoomSummaries();
    }

    @PostMapping("/rooms")
    @ResponseStatus(HttpStatus.CREATED)
    public RoomSummary createRoom(@RequestBody Map<String, String> body) {
        String name = body == null ? null : body.get("name");
        return chatService.createOrGetRoom(name);
    }

    @GetMapping("/rooms/{room}/messages")
    public List<ChatMessage> roomMessages(@PathVariable String room) {
        return chatService.getRoomMessages(room);
    }

    @GetMapping("/rooms/{room}/users")
    public List<String> roomUsers(@PathVariable String room) {
        return chatService.getRoomUsers(room);
    }
}
