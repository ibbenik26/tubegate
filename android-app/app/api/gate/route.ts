import { NextRequest, NextResponse } from 'next/server';
import { createClient } from '@supabase/supabase-js';

const supabaseAdmin = createClient(
  process.env.NEXT_PUBLIC_SUPABASE_URL!,
  process.env.SUPABASE_SERVICE_ROLE_KEY!
);

// POST /api/gate -> Child device submits 6-digit pairing code
export async function POST(req: NextRequest) {
  try {
    const body = await req.json();
    const code = String(body.code || '').trim().toUpperCase();
    const platform = String(body.platform || 'android');

    if (code.length !== 6) {
      return NextResponse.json({ error: 'Invalid 6-digit code' }, { status: 400 });
    }

    // 1. Look up unexpired, unused pairing code
    const { data: pairing, error: lookupErr } = await supabaseAdmin
      .from('pairing_codes')
      .select('*')
      .eq('code', code)
      .is('used_at', null)
      .gt('expires_at', new Date().toISOString())
      .single();

    if (lookupErr || !pairing) {
      return NextResponse.json({ error: 'Code expired or not found' }, { status: 404 });
    }

    // 2. Mark code as used
    await supabaseAdmin
      .from('pairing_codes')
      .update({ used_at: new Date().toISOString() })
      .eq('code', code);

    // 3. Register child device and issue permanent device_token
    const { data: device, error: deviceErr } = await supabaseAdmin
      .from('child_devices')
      .insert({
        family_id: pairing.family_id,
        device_name: pairing.child_name,
        platform,
      })
      .select('id, family_id, device_token, device_name')
      .single();

    if (deviceErr || !device) {
      return NextResponse.json({ error: 'Failed to register device' }, { status: 500 });
    }

    return NextResponse.json({
      ok: true,
      family_id: device.family_id,
      device_id: device.id,
      device_token: device.device_token,
      device_name: device.device_name,
    });
  } catch {
    return NextResponse.json({ error: 'Bad request' }, { status: 400 });
  }
}

// GET /api/gate?token=... -> Child device polls active rules every 30s
export async function GET(req: NextRequest) {
  const token = req.nextUrl.searchParams.get('token');
  const familyIdParam = req.nextUrl.searchParams.get('family_id');

  let familyId = familyIdParam;

  if (token) {
    const { data: device } = await supabaseAdmin
      .from('child_devices')
      .select('id, family_id')
      .eq('device_token', token)
      .single();

    if (!device) {
      return NextResponse.json({ error: 'Unauthorized device' }, { status: 401 });
    }

    familyId = device.family_id;
    await supabaseAdmin
      .from('child_devices')
      .update({ last_seen_at: new Date().toISOString() })
      .eq('id', device.id);
  }

  if (!familyId) {
    return NextResponse.json({ error: 'Missing token or family_id' }, { status: 400 });
  }

  // Query your existing family rules table
  const { data: rules } = await supabaseAdmin
    .from('gate_rules')
    .select('*')
    .eq('family_id', familyId)
    .single();

  return NextResponse.json({
    ok: true,
    family_id: familyId,
    blocked_apps: rules?.blocked_apps ?? ['youtube', 'tiktok', 'instagram', 'facebook'],
    locked: rules?.locked ?? true,
    updated_at: rules?.updated_at ?? new Date().toISOString(),
  });
}