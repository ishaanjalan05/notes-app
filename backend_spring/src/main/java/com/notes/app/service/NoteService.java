package com.notes.app.service;

import com.notes.app.data.EventLog;
import com.notes.app.data.EventLogRepository;
import com.notes.app.data.Note;
import com.notes.app.data.NoteRepository;
import com.notes.app.grpc.NoteSummaryEvent;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.stereotype.Service;

import java.util.List;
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

  public Note createNote(String content, String color) {
    // validate content and color
    Note note = noteRepository.save(new Note(content, color));
    long timestamp = System.currentTimeMillis();

    EventLog eventLog = new EventLog();
    eventLog.setNoteId(note.getId().toString());
    eventLog.setStatus("QUEUED");
    eventLog.setCreatedAt(timestamp);
    eventLogRepository.save(eventLog);

    NoteSummaryEvent event = NoteSummaryEvent.newBuilder()
        .setNoteId(note.getId().toString())
        .setSummary(content)
        .setStatus("QUEUED")
        .setTimestamp(timestamp)
        .build();

    redisTemplate.opsForList().leftPush("note_created", event.toByteArray());

    System.out.println("NoteService.java: Queued summary job for note: " + note.getId());

    return note;
  }
}
