package com.notes.app.service;

import com.notes.app.data.EventLog;
import com.notes.app.data.EventLogRepository;
import com.notes.app.data.Note;
import com.notes.app.data.NoteRepository;
import com.notes.app.grpc.NoteSummaryEvent;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

@Service
public class NoteService {
  private final NoteRepository noteRepository;
  private final EventLogRepository eventLogRepository;
  private final RedisTemplate<String, byte[]> redisTemplate;

  public NoteService(NoteRepository noteRepository, EventLogRepository eventLogRepository,
      RedisTemplate<String, byte[]> redisTemplate) {
    this.noteRepository = noteRepository;
    this.eventLogRepository = eventLogRepository;
    this.redisTemplate = redisTemplate;
  }

  public List<Note> getAllNotes() {
    return noteRepository.findAllByOrderByCreatedAtDesc();
  }

  public Optional<Note> getNoteById(Long noteId) {
    return noteRepository.findById(noteId);
  }

  public List<EventLog> getLatestEventLogs() {
    List<EventLog> logs = eventLogRepository.findAllByOrderByCreatedAtAsc();
    Map<String, EventLog> latestByNoteId = new LinkedHashMap<>();

    for (EventLog log : logs) {
      latestByNoteId.put(log.getNoteId(), log);
    }

    return new ArrayList<>(latestByNoteId.values());
  }

  public Note createNote(String content, String color) {
    // validate content and color
    Note note = noteRepository.save(new Note(content, color));
    queueSummaryEvent(note);

    return note;
  }

  public Note updateNote(Long noteId, String content, String color) {
    Optional<Note> existing = noteRepository.findById(noteId);
    if (existing.isEmpty()) {
      return null;
    }

    Note note = existing.get();
    note.setContent(content);
    if (color != null) {
      note.setColor(color);
    }

    Note saved = noteRepository.save(note);
    queueSummaryEvent(saved);
    return saved;
  }

  public boolean deleteNote(Long noteId) {
    if (!noteRepository.existsById(noteId)) {
      return false;
    }

    noteRepository.deleteById(noteId);
    return true;
  }

  private void queueSummaryEvent(Note note) {
    long timestamp = System.currentTimeMillis();

    EventLog eventLog = new EventLog();
    eventLog.setNoteId(note.getId().toString());
    eventLog.setStatus("QUEUED");
    eventLog.setCreatedAt(timestamp);
    EventLog savedEventLog = eventLogRepository.save(eventLog);

    NoteSummaryEvent event = NoteSummaryEvent.newBuilder()
        .setEventId(savedEventLog.getId().toString())
        .setNoteId(note.getId().toString())
        .setContent(note.getContent())
        .setStatus("QUEUED")
        .setTimestamp(timestamp)
        .build();

    redisTemplate.opsForList().leftPush("note_created", event.toByteArray());

    System.out.println("NoteService.java: Queued summary job for note: " + note.getId());
  }
}
