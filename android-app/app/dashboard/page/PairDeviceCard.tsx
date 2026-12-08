'use client';

import { useState } from 'react';
import { createClient } from '@supabase/supabase-js';

const supabase = createClient(
  process.env.NEXT_PUBLIC_SUPABASE_URL!,
  process.env.NEXT_PUBLIC_SUPABASE_ANON_KEY!
);

function randomSixCharCode(): string {
  // Excludes ambiguous chars (0/O, 1/I) so kids can type it easily
  const chars = 'ABCDEFGHJKLMNPQRSTUVWXYZ23456789';
  let out = '';
  for (let i = 0; i < 6; i++) {
    out += chars[Math.floor(Math.random() * chars.length)];
  }
  return out;
}

export function PairDeviceCard({ familyId }: { familyId: string }) {
  const [childName, setChildName] = useState("Kid's Phone");
  const [code, setCode] = useState<string | null>(null);
  const [loading, setLoading] = useState(false);

  async function handleGenerate() {
    setLoading(true);
    const newCode = randomSixCharCode();

    const { error } = await supabase.from('pairing_codes').insert({
      code: newCode,
      family_id: familyId,
      child_name: childName.trim() || "Kid's Phone",
    });

    setLoading(false);
    if (!error) setCode(newCode);
  }

  return (
    <div className="rounded-xl border border-zinc-800 bg-zinc-900 p-5 text-white">
      <h3 className="text-lg font-semibold">Pair a Child Device</h3>
      <p className="mt-1 text-sm text-zinc-400">
        Generate a one-time 6-digit code to connect an Android or iOS device.
      </p>

      <div className="mt-4 flex flex-col gap-3 sm:flex-row">
        <input
          type="text"
          value={childName}
          onChange={(e) => setChildName(e.target.value)}
          placeholder="Device name (e.g., Maya's Phone)"
          className="rounded-lg border border-zinc-700 bg-zinc-950 px-3 py-2 text-sm text-white"
        />
        <button
          onClick={handleGenerate}
          disabled={loading}
          className="rounded-lg bg-indigo-600 px-4 py-2 text-sm font-medium hover:bg-indigo-500 disabled:opacity-50"
        >
          {loading ? 'Generating...' : 'Generate 6-Digit Code'}
        </button>
      </div>

      {code && (
        <div className="mt-4 rounded-lg border border-indigo-500/40 bg-indigo-950/40 p-4 text-center">
          <div className="text-xs uppercase tracking-wider text-indigo-300">
            Enter this code on the child device (expires in 15 min)
          </div>
          <div className="mt-1 font-mono text-3xl font-bold tracking-[0.35em] text-white">
            {code}
          </div>
        </div>
      )}
    </div>
  );
}