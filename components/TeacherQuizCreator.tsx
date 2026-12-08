'use client';

import { useState } from 'react';
import { createClient } from '@supabase/supabase-js';

const supabase = createClient(
  process.env.NEXT_PUBLIC_SUPABASE_URL!,
  process.env.NEXT_PUBLIC_SUPABASE_PUBLISHABLE_KEY || process.env.NEXT_PUBLIC_SUPABASE_ANON_KEY!
);

interface QuestionDraft {
  q: string;
  options: [string, string, string, string];
  answerIndex: number;
}

export function TeacherQuizCreator({
  classroomId,
  onCreated,
}: {
  classroomId: string;
  onCreated?: () => void;
}) {
  const [title, setTitle] = useState('');
  const [rewardMinutes, setRewardMinutes] = useState(15);
  const [passingScore, setPassingScore] = useState(70);
  const [questions, setQuestions] = useState<QuestionDraft[]>([
    { q: '', options: ['', '', '', ''], answerIndex: 0 },
  ]);
  const [saving, setSaving] = useState(false);
  const [message, setMessage] = useState('');

  function addQuestion() {
    setQuestions([...questions, { q: '', options: ['', '', '', ''], answerIndex: 0 }]);
  }

  function updateQuestion(idx: number, patch: Partial<QuestionDraft>) {
    setQuestions((prev) => prev.map((item, i) => (i === idx ? { ...item, ...patch } : item)));
  }

  function updateOption(qIdx: number, optIdx: number, val: string) {
    setQuestions((prev) =>
      prev.map((item, i) => {
        if (i !== qIdx) return item;
        const nextOpts = [...item.options] as [string, string, string, string];
        nextOpts[optIdx] = val;
        return { ...item, options: nextOpts };
      })
    );
  }

  async function handlePublish(e: React.FormEvent) {
    e.preventDefault();
    if (!title.trim()) return;
    setSaving(true);
    setMessage('');

    const { error } = await supabase.from('school_quizzes').insert({
      classroom_id: classroomId,
      title: title.trim(),
      reward_minutes: rewardMinutes,
      passing_score_pct: passingScore,
      questions,
      active: true,
    });

    setSaving(false);
    if (error) {
      setMessage(`Error: ${error.message}`);
      return;
    }

    setTitle('');
    setQuestions([{ q: '', options: ['', '', '', ''], answerIndex: 0 }]);
    setMessage(`Published! Students earn +${rewardMinutes} min on passing.`);
    onCreated?.();
  }

  return (
    <form
      onSubmit={handlePublish}
      className="space-y-5 rounded-xl border border-zinc-800 bg-zinc-900 p-6 text-white"
    >
      <div className="flex flex-wrap items-center justify-between gap-4">
        <div>
          <h2 className="text-lg font-semibold">Create Learn-to-Earn Quiz</h2>
          <p className="text-sm text-zinc-400">
            Students unlock YouTube & social apps by passing this quiz.
          </p>
        </div>

        <div className="flex gap-3">
          <label className="text-xs text-zinc-300">
            Reward (min)
            <input
              type="number"
              min={1}
              max={120}
              value={rewardMinutes}
              onChange={(e) => setRewardMinutes(Number(e.target.value))}
              className="mt-1 block w-20 rounded-lg border border-zinc-700 bg-zinc-950 px-2.5 py-1.5 text-sm"
            />
          </label>
          <label className="text-xs text-zinc-300">
            Pass Score (%)
            <input
              type="number"
              min={10}
              max={100}
              value={passingScore}
              onChange={(e) => setPassingScore(Number(e.target.value))}
              className="mt-1 block w-20 rounded-lg border border-zinc-700 bg-zinc-950 px-2.5 py-1.5 text-sm"
            />
          </label>
        </div>
      </div>

      <input
        type="text"
        required
        placeholder="Quiz Title (e.g., Chapter 4: Photosynthesis)"
        value={title}
        onChange={(e) => setTitle(e.target.value)}
        className="w-full rounded-lg border border-zinc-700 bg-zinc-950 px-3.5 py-2.5 text-sm"
      />

      <div className="space-y-4">
        {questions.map((item, qIdx) => (
          <div key={qIdx} className="rounded-lg border border-zinc-800 bg-zinc-950 p-4 space-y-3">
            <div className="flex items-center justify-between">
              <span className="text-xs font-semibold uppercase text-indigo-400">
                Question {qIdx + 1}
              </span>
              <span className="text-xs text-zinc-500">Select radio button for correct answer</span>
            </div>

            <input
              type="text"
              required
              placeholder="Enter question prompt..."
              value={item.q}
              onChange={(e) => updateQuestion(qIdx, { q: e.target.value })}
              className="w-full rounded-md border border-zinc-800 bg-zinc-900 px-3 py-2 text-sm"
            />

            <div className="grid grid-cols-1 gap-2 sm:grid-cols-2">
              {item.options.map((opt, optIdx) => (
                <label
                  key={optIdx}
                  className="flex items-center gap-2 rounded-md border border-zinc-800 bg-zinc-900 px-3 py-2 text-sm"
                >
                  <input
                    type="radio"
                    name={`correct-${qIdx}`}
                    checked={item.answerIndex === optIdx}
                    onChange={() => updateQuestion(qIdx, { answerIndex: optIdx })}
                  />
                  <input
                    type="text"
                    required
                    placeholder={`Option ${optIdx + 1}`}
                    value={opt}
                    onChange={(e) => updateOption(qIdx, optIdx, e.target.value)}
                    className="w-full bg-transparent outline-none"
                  />
                </label>
              ))}
            </div>
          </div>
        ))}
      </div>

      <div className="flex flex-wrap items-center justify-between gap-3">
        <button
          type="button"
          onClick={addQuestion}
          className="rounded-lg border border-zinc-700 px-4 py-2 text-sm hover:bg-zinc-800"
        >
          + Add Question
        </button>

        <button
          type="submit"
          disabled={saving}
          className="rounded-lg bg-indigo-600 px-5 py-2 text-sm font-medium hover:bg-indigo-500 disabled:opacity-50"
        >
          {saving ? 'Publishing...' : `Publish Quiz (+${rewardMinutes}m)`}
        </button>
      </div>

      {message && <p className="text-sm text-emerald-400">{message}</p>}
    </form>
  );
}
