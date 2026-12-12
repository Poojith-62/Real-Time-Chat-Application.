# PulseChat — Java Full-Stack Real-Time Chat Application

A full-stack real-time chat application built with **Java 21**, **Spring Boot**, **Jakarta WebSocket**, **REST APIs**, and an integrated **HTML/CSS/JavaScript** frontend.

## Features

- **Real-Time Messaging**: Low-latency bidirectional communication over WebSocket (`/ws/chat`).
- **Multi-Room Channels**: Default rooms (`#general`, `#tech`, `#random`) plus dynamic room creation and instant room switching.
- **Live Presence & User List**: Real-time online user lists per room and join/leave system notifications.
- **Typing Indicators**: Live typing state broadcast to other users in the same room.
- **Message History & REST Integration**: In-memory per-room history served on room join and via REST endpoints (`/api/chat/*`).
- **Resilient Frontend**: XSS-safe rendering, responsive sidebar layout, and automatic WebSocket reconnection.

## Project Structure

```text
chat-app/
├── pom.xml
├── src/
│   ├── main/
│   │   ├── java/com/chatapp/
│   │   │   ├── ChatApplication.java
│   │   │   ├── controller/ChatRestController.java
│   │   │   ├── model/
│   │   │   │   ├── ChatMessage.java
│   │   │   │   ├── RoomSummary.java
│   │   │   │   ├── WsInboundPacket.java
│   │   │   │   └── WsOutboundPacket.java
│   │   │   ├── service/ChatService.java
│   │   │   └── websocket/
│   │   │       ├── ChatWebSocketEndpoint.java
│   │   │       └── WebSocketConfig.java
│   │   └── resources/
│   │       ├── application.properties
│   │       └── static/
│   │           ├── index.html
│   │           ├── style.css
│   │           └── app.js
│   └── test/
│       └── java/com/chatapp/ChatIntegrationTest.java
```

## Endpoints

- **Frontend UI**: `GET /` (served at `http://localhost:8080`)
- **WebSocket**: `ws://localhost:8080/ws/chat`
- **REST API**:
  - `GET /api/chat/health` — backend status and active connection count
  - `GET /api/chat/rooms` — list rooms with active user and message counts
  - `POST /api/chat/rooms` — create a room (`{"name": "room-name"}`)
  - `GET /api/chat/rooms/{room}/messages` — recent messages in a room
  - `GET /api/chat/rooms/{room}/users` — online users in a room

## Running the Application

From `chat-app/`:

```bash
mvn spring-boot:run
```

Then open `http://localhost:8080` in two or more browser tabs to chat in real time.

## Running Tests

```bash
mvn test
```
