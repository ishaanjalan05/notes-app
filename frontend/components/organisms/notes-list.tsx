import { Suspense } from "react";
import Link from "next/link";
import { NoteCard } from "@/components/molecules/note-card";
import { AsyncEditPanel } from "@/components/organisms/edit-panel/async-edit-panel";
import { EditPanelSkeleton } from "@/components/organisms/edit-panel/edit-panel-skeleton";
import { Note } from "@/types/note";

const GRAPHQL_URL = "http://localhost:8000/graphql";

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

  return notes.map((note: { id: string | number; content: string }) => ({
    id: String(note.id),
    content: note.content,
  }));
}

interface NotesListProps {
  selectedNoteId?: string;
}

export async function NotesList({ selectedNoteId }: NotesListProps) {
  const notes = await fetchNotes();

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
              <NoteCard
                content={note.content}
                color={note.color}
                date={note.date}
              />
            </Link>
          </li>
        ))}
      </ul>

      {selectedNoteId && (
        <Suspense key={selectedNoteId} fallback={<EditPanelSkeleton />}>
          <AsyncEditPanel noteId={selectedNoteId} />
        </Suspense>
      )}
    </div>
  );
}
