'use client';

import { useEffect, useState } from 'react';
import { createClient } from '@supabase/supabase-js';

const supabase = createClient(
  process.env.NEXT_PUBLIC_SUPABASE_URL!,
  process.env.NEXT_PUBLIC_SUPABASE_PUBLISHABLE_KEY || process.env.NEXT_PUBLIC_SUPABASE_ANON_KEY!
);

interface StudentRow {
  id: string;
  student_name: string;
  earned_seconds: number;
  blur_mode_enabled: boolean;
  last_active_at: string;
}

export function StudentTimeBankLedger({
  classroomId,
  classCode,
  initialClassLock,
}: {
  classroomId: string;
  classCode: string;
  initialClassLock: boolean;
}) {
  const [students, setStudents] = useState<StudentRow[]>([]);
  const [classLock, setClassLock] = useState(initialClassLock);

  async function loadStudents() {
    const { data } = await supabase
      .from('students')
      .select('id, student_name, earned_seconds, blur_mode_enabled, last_active_at')
      .eq('classroom_id', classroomId)
      .order('student_name', { ascending: true });

    if (data) setStudents(data);
  }

  useEffect(() => {
    loadStudents();
    const timer = setInterval(loadStudents, 10_000);
    return () => clearInterval(timer);
  }, [classroomId]);

  async function toggleClassLock() {
    const next = !classLock;
    setClassLock(next);
    await supabase
      .from('classrooms')
      .update({ during_school_hours_lock: next })
      .eq('id', classroomId);
  }

  async function adjustMinutes(studentId: string, deltaMinutes: number) {
    await supabase.rpc('adjust_student_seconds', {
      p_student_id: studentId,
      p_delta_seconds: deltaMinutes * 60,
      p_reason: deltaMinutes > 0 ? `Teacher bonus (+${deltaMinutes}m)` : 'Teacher reset',
    });
    loadStudents();
  }

  return (
    <div className="space-y-4 rounded-xl border border-zinc-800 bg-zinc-900 p-6 text-white">
      <div className="flex flex-wrap items-center justify-between gap-4 border-b border-zinc-800 pb-4">
        <div>
          <h2 className="text-lg font-semibold">Student Time-Bank Ledger</h2>
          <p className="text-sm text-zinc-400">
            Student Join Code:{' '}
            <span className="rounded bg-zinc-800 px-2 py-0.5 font-mono font-bold text-indigo-300">
              {classCode}
            </span>
          </p>
        </div>

        <button
          onClick={toggleClassLock}
          className={`rounded-lg px-4 py-2 text-sm font-medium transition ${
            classLock
              ? 'bg-amber-600 text-white hover:bg-amber-500'
              : 'bg-emerald-600 text-white hover:bg-emerald-500'
          }`}
        >
          {classLock ? 'Class Lock: ON (All Social Blurred)' : 'Class Lock: OFF (Earned Time Active)'}
        </button>
      </div>

      <div className="overflow-x-auto">
        <table className="w-full text-left text-sm">
          <thead className="border-b border-zinc-800 text-xs uppercase text-zinc-400">
            <tr>
              <th className="py-2.5">Student</th>
              <th className="py-2.5">Earned Time</th>
              <th className="py-2.5">Screen Status</th>
              <th className="py-2.5 text-right">Teacher Controls</th>
            </tr>
          </thead>
          <tbody className="divide-y divide-zinc-800">
            {students.map((s) => {
              const mins = Math.floor(s.earned_seconds / 60);
              const secs = s.earned_seconds % 60;
              const isBlurred = classLock || s.earned_seconds <= 0;

              return (
                <tr key={s.id}>
                  <td className="py-3 font-medium">{s.student_name}</td>
                  <td className="py-3 font-mono">
                    {mins}m {secs.toString().padStart(2, '0')}s
                  </td>
                  <td className="py-3">
                    <span
                      className={`rounded-full px-2.5 py-0.5 text-xs font-medium ${
                        isBlurred
                          ? 'bg-rose-950 text-rose-300 border border-rose-800'
                          : 'bg-emerald-950 text-emerald-300 border border-emerald-800'
                      }`}
                    >
                      {isBlurred ? 'Blurred / Locked' : 'Unlocked'}
                    </span>
                  </td>
                  <td className="py-3 text-right space-x-2">
                    <button
                      onClick={() => adjustMinutes(s.id, 5)}
                      className="rounded bg-zinc-800 px-2.5 py-1 text-xs hover:bg-zinc-700"
                    >
                      +5m Bonus
                    </button>
                    <button
                      onClick={() => adjustMinutes(s.id, -999)}
                      className="rounded bg-zinc-800 px-2.5 py-1 text-xs text-rose-300 hover:bg-zinc-700"
                    >
                      Zero Out
                    </button>
                  </td>
                </tr>
              );
            })}
            {students.length === 0 && (
              <tr>
                <td colSpan={4} className="py-6 text-center text-zinc-500">
                  No students enrolled yet. Share code <strong>{classCode}</strong> with your class.
                </td>
              </tr>
            )}
          </tbody>
        </table>
      </div>
    </div>
  );
}
