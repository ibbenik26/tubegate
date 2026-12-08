'use client';

import { useEffect, useState } from 'react';
import { createClient } from '@supabase/supabase-js';
import { TeacherQuizCreator } from '@/components/TeacherQuizCreator';
import { StudentTimeBankLedger } from '@/components/StudentTimeBankLedger';

const supabase = createClient(
  process.env.NEXT_PUBLIC_SUPABASE_URL!,
  process.env.NEXT_PUBLIC_SUPABASE_PUBLISHABLE_KEY || process.env.NEXT_PUBLIC_SUPABASE_ANON_KEY!
);

function generateClassCode(): string {
  const chars = 'ABCDEFGHJKLMNPQRSTUVWXYZ23456789';
  let out = '';
  for (let i = 0; i < 6; i++) {
    out += chars[Math.floor(Math.random() * chars.length)];
  }
  return out;
}

export default function TeacherDashboardPage() {
  const [classroom, setClassroom] = useState<{
    id: string;
    name: string;
    class_code: string;
    during_school_hours_lock: boolean;
  } | null>(null);
  const [classNameInput, setClassNameInput] = useState('Grade 7 - Science');
  const [loading, setLoading] = useState(true);

  useEffect(() => {
    async function loadOrInitClass() {
      const { data } = await supabase
        .from('classrooms')
        .select('id, name, class_code, during_school_hours_lock')
        .limit(1)
        .single();

      if (data) setClassroom(data);
      setLoading(false);
    }
    loadOrInitClass();
  }, []);

  async function handleCreateClass(e: React.FormEvent) {
    e.preventDefault();
    const { data: userData } = await supabase.auth.getUser();
    const teacherId = userData.user?.id ?? '00000000-0000-0000-0000-000000000000';

    const { data } = await supabase
      .from('classrooms')
      .insert({
        teacher_id: teacherId,
        name: classNameInput.trim() || 'Classroom 1',
        class_code: generateClassCode(),
        during_school_hours_lock: false,
      })
      .select('id, name, class_code, during_school_hours_lock')
      .single();

    if (data) setClassroom(data);
  }

  if (loading) {
    return <div className="p-8 text-white">Loading School Control Center...</div>;
  }

  return (
    <main className="mx-auto max-w-5xl space-y-6 p-6 text-white">
      <header className="flex flex-wrap items-center justify-between gap-4">
        <div>
          <h1 className="text-2xl font-bold">TubeGate School Control Center</h1>
          <p className="text-sm text-zinc-400">
            Assign quizzes &amp; tasks — students earn YouTube and social media minutes as they learn.
          </p>
        </div>
      </header>

      {!classroom ? (
        <form
          onSubmit={handleCreateClass}
          className="space-y-4 rounded-xl border border-zinc-800 bg-zinc-900 p-6"
        >
          <h2 className="text-lg font-semibold">Create Your First Classroom</h2>
          <input
            type="text"
            value={classNameInput}
            onChange={(e) => setClassNameInput(e.target.value)}
            placeholder="Classroom Name (e.g. Grade 8 Math)"
            className="w-full rounded-lg border border-zinc-700 bg-zinc-950 px-3.5 py-2.5 text-sm"
          />
          <button
            type="submit"
            className="rounded-lg bg-indigo-600 px-5 py-2.5 text-sm font-medium hover:bg-indigo-500"
          >
            Generate Classroom &amp; 6-Digit Student Code
          </button>
        </form>
      ) : (
        <>
          <StudentTimeBankLedger
            classroomId={classroom.id}
            classCode={classroom.class_code}
            initialClassLock={classroom.during_school_hours_lock}
          />
          <TeacherQuizCreator classroomId={classroom.id} />
        </>
      )}
    </main>
  );
}
