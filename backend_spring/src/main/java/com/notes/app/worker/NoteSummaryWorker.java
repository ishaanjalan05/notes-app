package com.notes.app.worker;

import java.time.Duration;
import java.util.List;

import com.notes.app.data.EventLog;
import com.notes.app.data.EventLogRepository;
import com.notes.app.grpc.NoteSummaryEvent;
import org.springframework.context.event.EventListener;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.stereotype.Component;

import net.devh.boot.grpc.client.inject.GrpcClient;

import com.notes.app.grpc.NoteSummaryRequest;
import com.notes.app.grpc.NoteSummaryResponse;
import com.notes.app.grpc.NoteSummaryServiceGrpc;

import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.boot.context.event.ApplicationReadyEvent;

@Component
public class NoteSummaryWorker {
  private final RedisTemplate<String, byte[]> redisTemplate;
  private final EventLogRepository eventLogRepository;
  private final SimpMessagingTemplate socket;

  @GrpcClient("note-summary-service")
  private NoteSummaryServiceGrpc.NoteSummaryServiceBlockingStub mockSummaryService;

  public NoteSummaryWorker(RedisTemplate<String, byte[]> redisTemplate, EventLogRepository eventLogRepository,
      SimpMessagingTemplate socket) {
    this.redisTemplate = redisTemplate;
    this.eventLogRepository = eventLogRepository;
    this.socket = socket;
  }

  @EventListener(ApplicationReadyEvent.class)
  public void startWorker() {
    new Thread(() -> {
      System.out
          .println("NoteSummaryWorker.java: Summary Worker started. Listening for note_created events");
      while (true) {
        try {
          byte[] bytes = redisTemplate.opsForList().leftPop("note_created", Duration.ofSeconds(30));

          if (bytes != null) {
            NoteSummaryEvent parsedEvent = NoteSummaryEvent.parseFrom(bytes);
            String noteId = parsedEvent.getNoteId();

            List<EventLog> logs = eventLogRepository.findByNoteIdOrderByCreatedAtAsc(noteId);
            if (!logs.isEmpty()) {
              EventLog log = logs.get(logs.size() - 1);
              log.setStatus("PROCESSING");
              eventLogRepository.save(log);
            }

            String content = parsedEvent.getContent().isBlank() ? parsedEvent.getSummary() : parsedEvent.getContent();
            String event = noteId + "::" + content;
            System.out.println("NoteSummaryWorker.java: Received event: " + event);
            generateSummary(event);
          }
          // if null, just loop and wait again
        } catch (Exception e) {
          if (e.getMessage() != null && e.getMessage().contains("timed out")) {
            // ignore timeout, just loop again
            continue;
          }
          System.err.println("Error processing event: " + e.getMessage());
          e.printStackTrace();
        }
      }
    }).start();
  }

  private void generateSummary(String event) {
    String[] parts = event.split("::", 2);
    String noteId = parts[0];
    String content = parts[1];

    // generate summary (for demo just take first 20 chars)
    String summary = content.length() > 20 ? content.substring(0, 20) + "..." : content;

    // get the summary from the mock gRPC AI service
    NoteSummaryResponse response = mockSummaryService.getNoteSummary(
        NoteSummaryRequest.newBuilder().setContent(content).setNoteId(noteId).build());

    // send summary to frontend via websocket
    String destination = "/topic/note-summaries";
    String payload = noteId + "::" + response.getSummary();
    socket.convertAndSend(destination, payload);
    System.out.println("NoteSummaryWorker.java: Sent to WebSocket " + destination + ": " + payload);

    /**
     * Paste into localhost:8000 dev console to test WebSocket connection:
     * const script = document.createElement('script');
     * script.src =
     * 'https://cdn.jsdelivr.net/npm/@stomp/stompjs@7.0.0/bundles/stomp.umd.min.js';
     * script.onload = () => {
     * const client = new StompJs.Client({
     * brokerURL: 'ws://localhost:8000/ws',
     * debug: (str) => console.log(str),
     * onConnect: () => {
     * console.log('Connected!');
     * client.subscribe('/topic/note-summaries',
     * (msg) => {
     * console.log('Received:', msg.body);
     * });
     * }
     * });
     * client.activate();
     * window.stompClient = client;
     * };
     * document.head.appendChild(script)
     */
  }
}
