"use client";

import { Client } from "@stomp/stompjs";
import Link from "next/link";
import { useEffect, useState } from "react";
import { NoteCard } from "@/components/molecules/note-card";
import { EditPanel } from "@/components/organisms/edit-panel/edit-panel";
import { Note } from "@/types/note";

const GRAPHQL_URL = "http://localhost:8000/graphql";
const WS_URL = "ws://localhost:8000/ws";

async function fetchNotes(): Promise<Note[]> {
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
        }
      `,
    }),
  });

  if (!response.ok) {
    throw new Error("Failed to fetch notes");
  }

  const result = await response.json();
  const notes = result?.data?.notes ?? [];

  return notes.map((note: { id: string | number; content: string; color?: string }) => ({
    id: String(note.id),
    content: note.content,
    color: note.color,
  }));
}

interface NotesListProps {
  selectedNoteId?: string;
}

export function NotesList({ selectedNoteId }: NotesListProps) {
  const [notes, setNotes] = useState<Note[]>([]);
  const [isLoading, setIsLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);

  useEffect(() => {
    const client = new Client({
      brokerURL: WS_URL,
      onConnect: () => {
        client.subscribe("/topic/note-summaries", (message) => {
          console.log(JSON.parse(message.body));
        });
      },
    });

    client.activate();

    return () => {
      client.deactivate();
    };
  }, []);

  useEffect(() => {
    let mounted = true;

    const loadNotes = async () => {
      try {
        const data = await fetchNotes();
        if (mounted) {
          setNotes(data);
          setError(null);
        }
      } catch (e) {
        if (mounted) {
          setError("Failed to fetch notes");
        }
      } finally {
        if (mounted) {
          setIsLoading(false);
        }
      }
    };

    loadNotes();

    return () => {
      mounted = false;
    };
  }, []);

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
          </li>
        ))}
      </ul>

      {selectedNote && <EditPanel initialNote={selectedNote} />}
    </div>
  );
}
