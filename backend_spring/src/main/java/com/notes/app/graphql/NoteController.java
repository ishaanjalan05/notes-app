package com.notes.app.graphql;

import com.notes.app.data.EventLog;
import com.notes.app.data.Note;
import com.notes.app.service.NoteService;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.graphql.data.method.annotation.Argument;
import org.springframework.graphql.data.method.annotation.MutationMapping;
import org.springframework.graphql.data.method.annotation.QueryMapping;
import org.springframework.stereotype.Controller;

import java.util.List;

@Controller
public class NoteController {

    private final NoteService noteService;
    private final SimpMessagingTemplate socket;

    public NoteController(NoteService noteService, SimpMessagingTemplate socket) {
        this.noteService = noteService;
        this.socket = socket;
    }

    @QueryMapping
    public List<Note> notes() {
        return noteService.getAllNotes();
    }

    @QueryMapping
    public Note note(@Argument Long noteId) {
        return noteService.getNoteById(noteId).orElse(null);
    }

    @QueryMapping
    public List<EventLog> latestEventLogs() {
        return noteService.getLatestEventLogs();
    }

    @MutationMapping
    public Note createNote(@Argument NoteInput input) {
        return noteService.createNote(input.getContent(), input.getColor() != null ? input.getColor() : "#FCA5A5");
    }

    @MutationMapping
    public Note updateNote(@Argument Long noteId, @Argument NoteInput input) {
        return noteService.updateNote(noteId, input.getContent(), input.getColor());
    }

    @MutationMapping
    public boolean deleteNote(@Argument Long noteId) {
        boolean deleted = noteService.deleteNote(noteId);
        if (deleted) {
            long timestamp = System.currentTimeMillis();
            String payload = "{\"noteId\":\"" + noteId + "\",\"status\":\"DELETED\",\"timestamp\":" + timestamp + "}";
            socket.convertAndSend("/topic/note-summaries", payload);
        }
        return deleted;
    }
}
