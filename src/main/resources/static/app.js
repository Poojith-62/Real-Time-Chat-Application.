(() => {
  const joinScreen = document.getElementById("joinScreen");
  const chatShell = document.getElementById("chatShell");
  const joinForm = document.getElementById("joinForm");
  const usernameInput = document.getElementById("usernameInput");
  const initialRoomSelect = document.getElementById("initialRoomSelect");
  const joinError = document.getElementById("joinError");
  const serverStatus = document.getElementById("serverStatus");

  const sidebar = document.getElementById("sidebar");
  const openSidebarBtn = document.getElementById("openSidebarBtn");
  const closeSidebarBtn = document.getElementById("closeSidebarBtn");
  const roomListEl = document.getElementById("roomList");
  const createRoomForm = document.getElementById("createRoomForm");
  const newRoomInput = document.getElementById("newRoomInput");
  const sidebarRoomName = document.getElementById("sidebarRoomName");
  const onlineCountBadge = document.getElementById("onlineCountBadge");
  const userListEl = document.getElementById("userList");
  const selfAvatar = document.getElementById("selfAvatar");
  const selfUsername = document.getElementById("selfUsername");
  const connectionBadge = document.getElementById("connectionBadge");
  const leaveBtn = document.getElementById("leaveBtn");

  const activeRoomTitle = document.getElementById("activeRoomTitle");
  const roomSubtitle = document.getElementById("roomSubtitle");
  const messagesContainer = document.getElementById("messagesContainer");
  const emptyState = document.getElementById("emptyState");
  const messagesList = document.getElementById("messagesList");
  const typingIndicator = document.getElementById("typingIndicator");
  const messageForm = document.getElementById("messageForm");
  const messageInput = document.getElementById("messageInput");

  let socket = null;
  let currentUser = "";
  let currentRoom = "general";
  let rooms = [];
  let manualLeave = false;
  let reconnectAttempts = 0;
  let reconnectTimer = null;
  let typingStopTimer = null;
  let isTyping = false;
  const typingUsers = new Map();

  async function loadBackendOverview() {
    try {
      const [healthRes, roomsRes] = await Promise.all([
        fetch("/api/chat/health"),
        fetch("/api/chat/rooms")
      ]);
      if (healthRes.ok) {
        const health = await healthRes.json();
        serverStatus.textContent = `Backend online • ${health.activeConnections} active connections • ${health.roomCount} rooms`;
        serverStatus.classList.add("online");
      }
      if (roomsRes.ok) {
        rooms = await roomsRes.json();
        populateInitialRooms(rooms);
      }
    } catch {
      serverStatus.textContent = "Backend unreachable — retrying...";
      serverStatus.classList.remove("online");
    }
  }

  function populateInitialRooms(roomSummaries) {
    const selected = initialRoomSelect.value || "general";
    initialRoomSelect.innerHTML = "";
    roomSummaries.forEach((room) => {
      const opt = document.createElement("option");
      opt.value = room.name;
      opt.textContent = `#${room.name} (${room.activeUsers} online)`;
      initialRoomSelect.appendChild(opt);
    });
    if (roomSummaries.some((r) => r.name === selected)) {
      initialRoomSelect.value = selected;
    }
  }

  function wsUrl() {
    const protocol = window.location.protocol === "https:" ? "wss:" : "ws:";
    return `${protocol}//${window.location.host}/ws/chat`;
  }

  function setConnectionState(state, text) {
    connectionBadge.className = `conn-badge ${state}`;
    connectionBadge.textContent = text;
  }

  function connectWebSocket() {
    if (socket && (socket.readyState === WebSocket.OPEN || socket.readyState === WebSocket.CONNECTING)) {
      return;
    }
    setConnectionState("connecting", "Connecting...");
    socket = new WebSocket(wsUrl());

    socket.addEventListener("open", () => {
      reconnectAttempts = 0;
      setConnectionState("connected", "Connected");
      sendPacket({
        type: "JOIN",
        username: currentUser,
        room: currentRoom
      });
    });

    socket.addEventListener("message", (event) => {
      try {
        const packet = JSON.parse(event.data);
        handleServerPacket(packet);
      } catch {
        // Ignore malformed server frame
      }
    });

    socket.addEventListener("close", () => {
      if (manualLeave) {
        setConnectionState("disconnected", "Disconnected");
        return;
      }
      setConnectionState("disconnected", "Reconnecting...");
      scheduleReconnect();
    });

    socket.addEventListener("error", () => {
      setConnectionState("disconnected", "Connection error");
    });
  }

  function scheduleReconnect() {
    if (reconnectTimer || manualLeave || !currentUser) {
      return;
    }
    const delayMs = Math.min(1000 * Math.pow(2, reconnectAttempts), 10000);
    reconnectAttempts += 1;
    reconnectTimer = window.setTimeout(() => {
      reconnectTimer = null;
      connectWebSocket();
    }, delayMs);
  }

  function sendPacket(packet) {
    if (socket && socket.readyState === WebSocket.OPEN) {
      socket.send(JSON.stringify(packet));
    }
  }

  function handleServerPacket(packet) {
    switch (packet.type) {
      case "JOINED":
        currentUser = packet.sender || currentUser;
        currentRoom = packet.room || currentRoom;
        typingUsers.clear();
        renderTypingIndicator();
        updateHeaderAndSelf();
        if (Array.isArray(packet.rooms)) {
          rooms = packet.rooms;
          renderRooms();
        }
        if (Array.isArray(packet.users)) {
          renderUsers(packet.users);
        }
        renderHistory(packet.messages || []);
        joinScreen.hidden = true;
        chatShell.hidden = false;
        messageInput.focus();
        break;

      case "CHAT":
      case "SYSTEM":
        if (packet.room === currentRoom) {
          appendMessage({
            id: packet.messageId,
            type: packet.type,
            room: packet.room,
            sender: packet.sender,
            content: packet.content,
            timestamp: packet.timestamp
          });
          if (packet.sender) {
            clearTypingUser(packet.sender);
          }
        }
        break;

      case "USER_LIST":
        if (packet.room === currentRoom && Array.isArray(packet.users)) {
          renderUsers(packet.users);
        }
        break;

      case "ROOM_LIST":
        if (Array.isArray(packet.rooms)) {
          rooms = packet.rooms;
          renderRooms();
        }
        break;

      case "TYPING":
        if (packet.room === currentRoom && packet.sender && packet.sender !== currentUser) {
          markTypingUser(packet.sender);
        }
        break;

      case "STOP_TYPING":
        if (packet.room === currentRoom && packet.sender) {
          clearTypingUser(packet.sender);
        }
        break;

      case "ERROR":
        if (!chatShell.hidden) {
          appendMessage({
            type: "SYSTEM",
            sender: "System",
            content: packet.content || "Server error",
            timestamp: new Date().toISOString()
          });
        } else {
          joinError.textContent = packet.content || "Unable to join chat";
          joinError.hidden = false;
        }
        break;
    }
  }

  function updateHeaderAndSelf() {
    selfUsername.textContent = currentUser;
    selfAvatar.textContent = currentUser.charAt(0).toUpperCase() || "?";
    sidebarRoomName.textContent = `#${currentRoom}`;
    activeRoomTitle.textContent = `#${currentRoom}`;
    messageInput.placeholder = `Message #${currentRoom}...`;
  }

  function renderRooms() {
    roomListEl.innerHTML = "";
    rooms.forEach((room) => {
      const li = document.createElement("li");
      const btn = document.createElement("button");
      btn.type = "button";
      btn.className = `room-item${room.name === currentRoom ? " active" : ""}`;

      const nameSpan = document.createElement("span");
      nameSpan.textContent = `#${room.name}`;

      const metaSpan = document.createElement("span");
      metaSpan.className = "room-meta";
      metaSpan.textContent = `${room.activeUsers} online`;

      btn.appendChild(nameSpan);
      btn.appendChild(metaSpan);
      btn.addEventListener("click", () => switchRoom(room.name));
      li.appendChild(btn);
      roomListEl.appendChild(li);
    });
  }

  function renderUsers(users) {
    userListEl.innerHTML = "";
    onlineCountBadge.textContent = String(users.length);
    roomSubtitle.textContent = `${users.length} ${users.length === 1 ? "member" : "members"} online`;

    users.forEach((user) => {
      const li = document.createElement("li");
      li.className = "user-row";

      const dot = document.createElement("span");
      dot.className = "status-dot";

      const name = document.createElement("span");
      name.textContent = user === currentUser ? `${user} (you)` : user;

      li.appendChild(dot);
      li.appendChild(name);
      userListEl.appendChild(li);
    });
  }

  function renderHistory(messages) {
    messagesList.innerHTML = "";
    emptyState.hidden = messages.length > 0;
    messages.forEach((msg) => appendMessage(msg, false));
    scrollToBottom();
  }

  function appendMessage(msg, autoScroll = true) {
    emptyState.hidden = true;
    const li = document.createElement("li");

    if (msg.type === "SYSTEM") {
      li.className = "msg-row system";
      const pill = document.createElement("div");
      pill.className = "system-pill";
      pill.textContent = msg.content;
      li.appendChild(pill);
    } else {
      const isOwn = msg.sender === currentUser;
      li.className = `msg-row ${isOwn ? "own" : "other"}`;

      const meta = document.createElement("div");
      meta.className = "msg-meta";

      const senderSpan = document.createElement("span");
      senderSpan.className = "msg-sender";
      senderSpan.textContent = isOwn ? "You" : msg.sender;

      const timeSpan = document.createElement("span");
      timeSpan.className = "msg-time";
      timeSpan.textContent = formatTime(msg.timestamp);

      meta.appendChild(senderSpan);
      meta.appendChild(timeSpan);

      const bubble = document.createElement("div");
      bubble.className = "msg-bubble";
      bubble.textContent = msg.content;

      li.appendChild(meta);
      li.appendChild(bubble);
    }

    messagesList.appendChild(li);
    if (autoScroll) {
      scrollToBottom();
    }
  }

  function formatTime(isoString) {
    if (!isoString) {
      return "";
    }
    const date = new Date(isoString);
    if (Number.isNaN(date.getTime())) {
      return "";
    }
    return date.toLocaleTimeString([], { hour: "2-digit", minute: "2-digit" });
  }

  function scrollToBottom() {
    messagesContainer.scrollTop = messagesContainer.scrollHeight;
  }

  function markTypingUser(username) {
    const existingTimer = typingUsers.get(username);
    if (existingTimer) {
      clearTimeout(existingTimer);
    }
    const timeoutId = window.setTimeout(() => {
      typingUsers.delete(username);
      renderTypingIndicator();
    }, 2500);
    typingUsers.set(username, timeoutId);
    renderTypingIndicator();
  }

  function clearTypingUser(username) {
    const existingTimer = typingUsers.get(username);
    if (existingTimer) {
      clearTimeout(existingTimer);
      typingUsers.delete(username);
      renderTypingIndicator();
    }
  }

  function renderTypingIndicator() {
    const names = Array.from(typingUsers.keys());
    if (names.length === 0) {
      typingIndicator.textContent = "";
    } else if (names.length === 1) {
      typingIndicator.textContent = `${names[0]} is typing...`;
    } else if (names.length === 2) {
      typingIndicator.textContent = `${names[0]} and ${names[1]} are typing...`;
    } else {
      typingIndicator.textContent = `${names.length} people are typing...`;
    }
  }

  function switchRoom(targetRoom) {
    sidebar.classList.remove("open");
    if (!targetRoom || targetRoom === currentRoom) {
      return;
    }
    stopTypingNow();
    sendPacket({
      type: "SWITCH_ROOM",
      room: targetRoom
    });
  }

  function stopTypingNow() {
    if (typingStopTimer) {
      clearTimeout(typingStopTimer);
      typingStopTimer = null;
    }
    if (isTyping) {
      isTyping = false;
      sendPacket({ type: "STOP_TYPING" });
    }
  }

  joinForm.addEventListener("submit", (event) => {
    event.preventDefault();
    const username = usernameInput.value.trim();
    if (!username) {
      joinError.textContent = "Please enter a username.";
      joinError.hidden = false;
      return;
    }
    joinError.hidden = true;
    currentUser = username;
    currentRoom = initialRoomSelect.value || "general";
    manualLeave = false;
    connectWebSocket();
  });

  messageForm.addEventListener("submit", (event) => {
    event.preventDefault();
    const text = messageInput.value.trim();
    if (!text) {
      return;
    }
    sendPacket({
      type: "CHAT",
      content: text
    });
    messageInput.value = "";
    stopTypingNow();
  });

  messageInput.addEventListener("input", () => {
    if (!messageInput.value.trim()) {
      stopTypingNow();
      return;
    }
    if (!isTyping) {
      isTyping = true;
      sendPacket({ type: "TYPING" });
    }
    if (typingStopTimer) {
      clearTimeout(typingStopTimer);
    }
    typingStopTimer = window.setTimeout(() => {
      stopTypingNow();
    }, 1200);
  });

  createRoomForm.addEventListener("submit", async (event) => {
    event.preventDefault();
    const rawName = newRoomInput.value.trim();
    if (!rawName) {
      return;
    }
    try {
      const res = await fetch("/api/chat/rooms", {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify({ name: rawName })
      });
      if (res.ok) {
        const room = await res.json();
        newRoomInput.value = "";
        switchRoom(room.name);
      }
    } catch {
      // Ignore network error when creating room
    }
  });

  leaveBtn.addEventListener("click", () => {
    manualLeave = true;
    stopTypingNow();
    if (reconnectTimer) {
      clearTimeout(reconnectTimer);
      reconnectTimer = null;
    }
    if (socket) {
      socket.close();
      socket = null;
    }
    currentUser = "";
    chatShell.hidden = true;
    joinScreen.hidden = false;
    loadBackendOverview();
  });

  openSidebarBtn.addEventListener("click", () => sidebar.classList.add("open"));
  closeSidebarBtn.addEventListener("click", () => sidebar.classList.remove("open"));

  loadBackendOverview();
})();
