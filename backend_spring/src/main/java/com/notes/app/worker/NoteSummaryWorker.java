package com.notes.app.worker;

import java.time.Duration;
import java.util.Optional;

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
            String eventId = parsedEvent.getEventId();
            String noteId = parsedEvent.getNoteId();
            long timestamp = parsedEvent.getTimestamp();
            String content = parsedEvent.getContent().isBlank() ? parsedEvent.getSummary() : parsedEvent.getContent();

            Long eventLogId;
            try {
              eventLogId = Long.parseLong(eventId);
            } catch (NumberFormatException e) {
              System.err.println("Invalid eventId in NoteSummaryEvent: " + eventId);
              continue;
            }

            Optional<EventLog> maybeLog = eventLogRepository.findById(eventLogId);
            if (maybeLog.isEmpty()) {
              System.err.println("EventLog not found for eventId: " + eventId);
              continue;
            }

            EventLog log = maybeLog.get();
            log.setStatus("PROCESSING");
            eventLogRepository.save(log);
            System.out.println("NoteSummaryWorker.java: Sent to WebSocket /topic/note-summaries: PROCESSING for note " + noteId);
            socket.convertAndSend("/topic/note-summaries", "{\"noteId\":\"" + noteId + "\", \"status\":\"PROCESSING\", \"timestamp\":" + parsedEvent.getTimestamp() + "}");

            NoteSummaryRequest request = NoteSummaryRequest.newBuilder()
                .setNoteId(noteId)
                .setContent(content)
                .build();

            try {
              NoteSummaryResponse response = mockSummaryService.getNoteSummary(request);
              String summary = response.getSummary();

              log.setStatus("COMPLETED");
              log.setSummary(summary);
              eventLogRepository.save(log);

              String payload = "{\"noteId\":\"" + noteId + "\",\"summary\":\"" + summary
                  + "\",\"status\":\"COMPLETED\",\"timestamp\":" + timestamp + "}";
              socket.convertAndSend("/topic/note-summaries", payload);
              System.out.println("NoteSummaryWorker.java: Sent to WebSocket /topic/note-summaries: " + payload);
            } catch (Exception e) {
              log.setStatus("FAILED");
              eventLogRepository.save(log);

              String payload = "{\"noteId\":\"" + noteId + "\",\"status\":\"FAILED\",\"timestamp\":" + timestamp
                  + "}";
              socket.convertAndSend("/topic/note-summaries", payload);
              System.err.println("Error in mockSummaryService.getNoteSummary: " + e.getMessage());
            }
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
}
