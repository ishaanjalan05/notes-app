"use client";

import { Client } from "@stomp/stompjs";
import Link from "next/link";
import { useCallback, useEffect, useRef, useState } from "react";
import { NoteCard } from "@/components/molecules/note-card";
import { EditPanel } from "@/components/organisms/edit-panel/edit-panel";
import { Note } from "@/types/note";

const GRAPHQL_URL = "http://localhost:8000/graphql";
const WS_URL = "ws://localhost:8000/ws";

async function fetchNotesAndSummaries(): Promise<{
  notes: Note[];
  liveSummaries: Record<string, any>;
}> {
  const response = await fetch(GRAPHQL_URL, {
    method: "POST",
    headers: {
      "Content-Type": "application/json",
    },
    cache: "no-store",
    body: JSON.stringify({
      query: `
        query {
          notes {
            id
            content
            color
          }
          latestEventLogs {
            noteId
            status
            summary
            createdAt
          }
        }
      `,
    }),
  });

  if (!response.ok) {
    throw new Error("Failed to fetch notes");
  }

  const result = await response.json();
  const notes = result?.data?.notes ?? [];
  const latestEventLogs = result?.data?.latestEventLogs ?? [];

  const liveSummaries: Record<string, any> = {};
  latestEventLogs.forEach((log: { noteId: string | number; status: string; summary?: string; createdAt?: number }) => {
    liveSummaries[String(log.noteId)] = {
      noteId: String(log.noteId),
      status: log.status,
      summary: log.summary,
      timestamp: log.createdAt,
    };
  });

  return {
    notes: notes.map((note: { id: string | number; content: string; color?: string }) => ({
      id: String(note.id),
      content: note.content,
      color: note.color,
    })),
    liveSummaries,
  };
}

interface NotesListProps {
  selectedNoteId?: string;
}

export function NotesList({ selectedNoteId }: NotesListProps) {
  const [liveSummaries, setLiveSummaries] = useState<Record<string, any>>({});
  const [notes, setNotes] = useState<Note[]>([]);
  const [isLoading, setIsLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);
  const isFirstLoadRef = useRef(true);

  const refreshData = useCallback(async (showLoading: boolean) => {
    if (showLoading) {
      setIsLoading(true);
    }

    try {
      const data = await fetchNotesAndSummaries();
      setNotes(data.notes);
      setLiveSummaries((prev) => ({ ...data.liveSummaries, ...prev }));
      setError(null);
    } catch (e) {
      setError("Failed to fetch notes");
    } finally {
      if (showLoading) {
        setIsLoading(false);
      }
    }
  }, []);

  useEffect(() => {
    const client = new Client({
      brokerURL: WS_URL,
      onConnect: () => {
        client.subscribe("/topic/note-summaries", (message) => {
          const parsedData = JSON.parse(message.body);
          setLiveSummaries((prev) => {
            const existing = prev[parsedData.noteId];
            if (existing) {
              const incomingTimestamp = Number(parsedData.timestamp ?? 0);
              const existingTimestamp = Number(existing.timestamp ?? 0);

              if (incomingTimestamp < existingTimestamp) {
                console.log("Ignored stale message for note", parsedData.noteId);
                return prev;
              }
            }

            return { ...prev, [parsedData.noteId]: parsedData };
          });
          void refreshData(false);
        });
      },
      reconnectDelay: 3000,
    });

    client.activate();

    return () => {
      client.deactivate();
    };
  }, [refreshData]);

  useEffect(() => {
    const showLoading = isFirstLoadRef.current;
    isFirstLoadRef.current = false;
    void refreshData(showLoading);
  }, [selectedNoteId, refreshData]);

  const selectedNote = notes.find((note) => String(note.id) === selectedNoteId);

  if (isLoading) {
    return <p className="text-center py-12 text-gray-600">Loading notes...</p>;
  }

  if (error) {
    return <p className="text-center py-12 text-red-600">{error}</p>;
  }

  if (notes.length === 0) {
    return (
      <p className="text-center py-12 text-gray-600">
        No notes yet. Add your first note!
      </p>
    );
  }

  return (
    <div className="flex gap-6">
      <ul className="grid gap-4 grid-cols-1 md:grid-cols-2 lg:grid-cols-3 auto-rows-max list-none flex-1">
        {notes.map((note) => (
          <li key={note.id}>
            <Link href={`/?noteId=${note.id}`} scroll={false}>
              <NoteCard content={note.content} color={note.color} date={note.date} />
            </Link>
            {liveSummaries[note.id]?.status === "PROCESSING" && (
              <div className="mt-2 text-sm text-gray-600">Processing...</div>
            )}
            {liveSummaries[note.id]?.status === "COMPLETED" && (
              <div className="mt-2 text-sm text-gray-700">
                {liveSummaries[note.id].summary}
              </div>
            )}
            {liveSummaries[note.id]?.status === "FAILED" && (
              <div className="mt-2 text-sm text-red-600">
                Summary could not be generated
              </div>
            )}
          </li>
        ))}
      </ul>

      {selectedNote && <EditPanel initialNote={selectedNote} />}
    </div>
  );
}
