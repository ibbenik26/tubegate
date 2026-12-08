import { NextRequest, NextResponse } from 'next/server';
import { createClient } from '@supabase/supabase-js';

const supabaseAdmin = createClient(
  process.env.NEXT_PUBLIC_SUPABASE_URL!,
  process.env.SUPABASE_SERVICE_ROLE_KEY!
);

const DEFAULT_BLOCKED_APPS = ['youtube', 'tiktok', 'instagram', 'facebook', 'snapchat'];

// GET /api/gate?token=... -> Polled by Android & Browser Extension
export async function GET(req: NextRequest) {
  const token = req.nextUrl.searchParams.get('token');
  if (!token) {
    return NextResponse.json({ error: 'Missing device token' }, { status: 400 });
  }

  const { data: student, error } = await supabaseAdmin
    .from('students')
    .select(`
      id,
      student_name,
      earned_seconds,
      blur_mode_enabled,
      classroom_id,
      classrooms (
        id,
        name,
        during_school_hours_lock
      )
    `)
    .eq('device_token', token)
    .single();

  if (error || !student) {
    return NextResponse.json({ error: 'Invalid device token' }, { status: 401 });
  }

  // Fetch active quizzes for this student's classroom
  const { data: quizzes } = await supabaseAdmin
    .from('school_quizzes')
    .select('id, title, reward_minutes, passing_score_pct, questions')
    .eq('classroom_id', student.classroom_id)
    .eq('active', true)
    .order('created_at', { ascending: false });

  // Strip answerIndex before sending quizzes to student device
  const sanitizedQuizzes = (quizzes ?? []).map((q) => ({
    id: q.id,
    title: q.title,
    reward_minutes: q.reward_minutes,
    passing_score_pct: q.passing_score_pct,
    questions: Array.isArray(q.questions)
      ? q.questions.map((item: { q: string; options: string[] }) => ({
          q: item.q,
          options: item.options,
        }))
      : [],
  }));

  const classroom = Array.isArray(student.classrooms)
    ? student.classrooms[0]
    : student.classrooms;

  const classLock = classroom?.during_school_hours_lock ?? false;
  const hasCredits = student.earned_seconds > 0;
  const shouldRestrict = classLock || !hasCredits;

  return NextResponse.json({
    ok: true,
    student_id: student.id,
    student_name: student.student_name,
    classroom_name: classroom?.name ?? 'Classroom',
    earned_seconds: student.earned_seconds,
    locked: shouldRestrict,
    blur_active: shouldRestrict && student.blur_mode_enabled,
    class_lock: classLock,
    blocked_apps: DEFAULT_BLOCKED_APPS,
    quizzes: sanitizedQuizzes,
  });
}

// POST /api/gate -> Handles join_class, submit_quiz, and consume
export async function POST(req: NextRequest) {
  try {
    const body = await req.json();
    const action = String(body.action || 'join_class');

    // 1. Pair student device via 6-char Class Code
    if (action === 'join_class') {
      const code = String(body.code || '').trim().toUpperCase();
      const studentName = String(body.student_name || 'Student').trim();

      if (code.length !== 6) {
        return NextResponse.json({ error: 'Enter a valid 6-character class code' }, { status: 400 });
      }

      const { data: classroom, error: classErr } = await supabaseAdmin
        .from('classrooms')
        .select('id, name')
        .eq('class_code', code)
        .single();

      if (classErr || !classroom) {
        return NextResponse.json({ error: 'Classroom not found' }, { status: 404 });
      }

      const { data: student, error: createErr } = await supabaseAdmin
        .from('students')
        .insert({
          classroom_id: classroom.id,
          student_name: studentName,
          earned_seconds: 0,
        })
        .select('id, device_token, student_name, earned_seconds')
        .single();

      if (createErr || !student) {
        return NextResponse.json({ error: 'Could not enroll student' }, { status: 500 });
      }

      return NextResponse.json({
        ok: true,
        student_id: student.id,
        device_token: student.device_token,
        student_name: student.student_name,
        classroom_name: classroom.name,
        earned_seconds: student.earned_seconds,
      });
    }

    // All remaining actions require a valid student device_token
    const token = String(body.token || '');
    const { data: student } = await supabaseAdmin
      .from('students')
      .select('id, earned_seconds, blur_mode_enabled')
      .eq('device_token', token)
      .single();

    if (!student) {
      return NextResponse.json({ error: 'Unauthorized device' }, { status: 401 });
    }

    // 2. Grade quiz and award earned minutes
    if (action === 'submit_quiz') {
      const quizId = String(body.quiz_id || '');
      const answers: number[] = Array.isArray(body.answers) ? body.answers : [];

      const { data: quiz } = await supabaseAdmin
        .from('school_quizzes')
        .select('id, title, reward_minutes, passing_score_pct, questions')
        .eq('id', quizId)
        .single();

      if (!quiz || !Array.isArray(quiz.questions) || quiz.questions.length === 0) {
        return NextResponse.json({ error: 'Quiz not found' }, { status: 404 });
      }

      let correct = 0;
      quiz.questions.forEach((q: { answerIndex: number }, idx: number) => {
        if (answers[idx] === q.answerIndex) correct++;
      });

      const scorePct = Math.round((correct / quiz.questions.length) * 100);
      const passed = scorePct >= quiz.passing_score_pct;
      const minutesAwarded = passed ? quiz.reward_minutes : 0;

      await supabaseAdmin.from('quiz_attempts').insert({
        student_id: student.id,
        quiz_id: quiz.id,
        score_pct: scorePct,
        minutes_awarded: minutesAwarded,
      });

      let newBalance = student.earned_seconds;
      if (passed && minutesAwarded > 0) {
        const { data: updated } = await supabaseAdmin.rpc('adjust_student_seconds', {
          p_student_id: student.id,
          p_delta_seconds: minutesAwarded * 60,
          p_reason: `Passed "${quiz.title}" (${scorePct}%)`,
        });
        newBalance = updated ?? newBalance;
      }

      return NextResponse.json({
        ok: true,
        passed,
        score_pct: scorePct,
        minutes_awarded: minutesAwarded,
        earned_seconds: newBalance,
        blur_active: newBalance <= 0 && student.blur_mode_enabled,
      });
    }

    // 3. Drain earned seconds while student uses YouTube / Social Media
    if (action === 'consume') {
      const elapsed = Math.max(1, Math.min(120, Number(body.seconds || 15)));
      const appName = String(body.app || 'Social Media');

      const { data: updated } = await supabaseAdmin.rpc('adjust_student_seconds', {
        p_student_id: student.id,
        p_delta_seconds: -elapsed,
        p_reason: `${appName} usage (-${elapsed}s)`,
      });

      const remaining = updated ?? 0;

      return NextResponse.json({
        ok: true,
        earned_seconds: remaining,
        locked: remaining <= 0,
        blur_active: remaining <= 0 && student.blur_mode_enabled,
      });
    }

    return NextResponse.json({ error: 'Unknown action' }, { status: 400 });
  } catch {
    return NextResponse.json({ error: 'Invalid request payload' }, { status: 400 });
  }
}