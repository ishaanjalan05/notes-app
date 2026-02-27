package com.notes.app.service;

import com.notes.app.data.EventLogRepository;
import com.notes.app.data.Note;
import com.notes.app.data.NoteRepository;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Optional;

@Service
public class NoteService {
  private static final String NOTE_SUMMARY_EVENT_QUEUE = "note_summary_event_queue";

  private final NoteRepository noteRepository;
  private final EventLogRepository eventLogRepository;
  private final RedisTemplate<String, byte[]> redis;

  public NoteService(NoteRepository noteRepository, EventLogRepository eventLogRepository,
      RedisTemplate<String, byte[]> redis) {
    this.noteRepository = noteRepository;
    this.eventLogRepository = eventLogRepository;
    this.redis = redis;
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

    String event = note.getId() + "::" + content;
    redis.opsForList().rightPush(NOTE_SUMMARY_EVENT_QUEUE, event.getBytes(StandardCharsets.UTF_8));

    System.out.println("NoteService.java: Queued summary job for note: " + note.getId());

    return note;
  }
}
