import { createClient } from '@supabase/supabase-js';

const supabaseAdmin = createClient(
  process.env.NEXT_PUBLIC_SUPABASE_URL || process.env.SUPABASE_URL,
  process.env.SUPABASE_SERVICE_ROLE_KEY
);

const DEFAULT_BLOCKED_APPS = ['youtube', 'tiktok', 'instagram', 'facebook', 'snapchat'];

export default async function handler(req, res) {
  res.setHeader('Access-Control-Allow-Origin', '*');
  res.setHeader('Access-Control-Allow-Methods', 'GET, POST, OPTIONS');
  res.setHeader('Access-Control-Allow-Headers', 'Content-Type');
  if (req.method === 'OPTIONS') return res.status(200).end();

  // GET /api/gate?token=... -> Polled by Android app
  if (req.method === 'GET') {
    const token = req.query.token;
    if (!token) return res.status(400).json({ error: 'Missing device token' });

    const { data: student, error } = await supabaseAdmin
      .from('students')
      .select('id, student_name, earned_seconds, blur_mode_enabled, classroom_id, classrooms(id, name, during_school_hours_lock)')
      .eq('device_token', token)
      .single();

    if (error || !student) return res.status(401).json({ error: 'Invalid device token' });

    const { data: quizzes } = await supabaseAdmin
      .from('school_quizzes')
      .select('id, title, reward_minutes, passing_score_pct, questions')
      .eq('classroom_id', student.classroom_id)
      .eq('active', true)
      .order('created_at', { ascending: false });

    const sanitizedQuizzes = (quizzes || []).map((q) => ({
      id: q.id,
      title: q.title,
      reward_minutes: q.reward_minutes,
      passing_score_pct: q.passing_score_pct,
      questions: Array.isArray(q.questions)
        ? q.questions.map((item) => ({ q: item.q, options: item.options }))
        : [],
    }));

    const classroom = Array.isArray(student.classrooms) ? student.classrooms[0] : student.classrooms;
    const classLock = classroom?.during_school_hours_lock ?? false;
    const hasCredits = student.earned_seconds > 0;
    const shouldRestrict = classLock || !hasCredits;

    return res.status(200).json({
      ok: true,
      student_id: student.id,
      student_name: student.student_name,
      classroom_name: classroom?.name || 'Classroom',
      earned_seconds: student.earned_seconds,
      locked: shouldRestrict,
      blur_active: shouldRestrict && student.blur_mode_enabled,
      class_lock: classLock,
      blocked_apps: DEFAULT_BLOCKED_APPS,
      quizzes: sanitizedQuizzes,
    });
  }

  // POST /api/gate -> Handles teacher actions & student actions
  if (req.method === 'POST') {
    const body = typeof req.body === 'string' ? JSON.parse(req.body) : (req.body || {});
    const action = String(body.action || 'join_class');

    // --- TEACHER PORTAL ACTIONS (No service key exposed in browser) ---
    if (action === 'teacher_init') {
      const { data } = await supabaseAdmin
        .from('classrooms')
        .select('id, name, class_code, during_school_hours_lock')
        .limit(1)
        .single();
      return res.status(200).json({ ok: true, classroom: data || null });
    }

    if (action === 'teacher_create_class') {
      const chars = 'ABCDEFGHJKLMNPQRSTUVWXYZ23456789';
      let code = '';
      for (let i = 0; i < 6; i++) code += chars[Math.floor(Math.random() * chars.length)];
      const { data, error } = await supabaseAdmin
        .from('classrooms')
        .insert({
          teacher_id: '00000000-0000-0000-0000-000000000000',
          name: String(body.name || 'Grade 7 - Science').trim(),
          class_code: code,
          during_school_hours_lock: false,
        })
        .select('id, name, class_code, during_school_hours_lock')
        .single();
      if (error) return res.status(500).json({ error: error.message });
      return res.status(200).json({ ok: true, classroom: data });
    }

    if (action === 'teacher_list_students') {
      const { data } = await supabaseAdmin
        .from('students')
        .select('id, student_name, earned_seconds, blur_mode_enabled, last_active_at')
        .eq('classroom_id', body.classroom_id)
        .order('student_name', { ascending: true });
      return res.status(200).json({ ok: true, students: data || [] });
    }

    if (action === 'teacher_toggle_lock') {
      await supabaseAdmin
        .from('classrooms')
        .update({ during_school_hours_lock: Boolean(body.locked) })
        .eq('id', body.classroom_id);
      return res.status(200).json({ ok: true });
    }

    if (action === 'teacher_adjust_minutes') {
      const delta = Number(body.delta_minutes || 0) * 60;
      await supabaseAdmin.rpc('adjust_student_seconds', {
        p_student_id: body.student_id,
        p_delta_seconds: delta,
        p_reason: delta > 0 ? `Teacher bonus (+${body.delta_minutes}m)` : 'Teacher reset',
      });
      return res.status(200).json({ ok: true });
    }

    if (action === 'teacher_create_quiz') {
      const { error } = await supabaseAdmin.from('school_quizzes').insert({
        classroom_id: body.classroom_id,
        title: String(body.title || 'Quiz').trim(),
        reward_minutes: Number(body.reward_minutes || 15),
        passing_score_pct: Number(body.passing_score_pct || 70),
        questions: body.questions || [],
        active: true,
      });
      if (error) return res.status(500).json({ error: error.message });
      return res.status(200).json({ ok: true });
    }

    // --- STUDENT DEVICE ACTIONS ---
    if (action === 'join_class') {
      const code = String(body.code || '').trim().toUpperCase();
      const studentName = String(body.student_name || 'Student').trim();
      if (code.length !== 6) return res.status(400).json({ error: 'Enter a 6-character class code' });

      const { data: classroom } = await supabaseAdmin
        .from('classrooms')
        .select('id, name')
        .eq('class_code', code)
        .single();

      if (!classroom) return res.status(404).json({ error: 'Classroom not found' });

      const { data: student, error } = await supabaseAdmin
        .from('students')
        .insert({ classroom_id: classroom.id, student_name: studentName, earned_seconds: 0 })
        .select('id, device_token, student_name, earned_seconds')
        .single();

      if (error || !student) return res.status(500).json({ error: 'Could not enroll student' });

      return res.status(200).json({
        ok: true,
        student_id: student.id,
        device_token: student.device_token,
        student_name: student.student_name,
        classroom_name: classroom.name,
        earned_seconds: student.earned_seconds,
      });
    }

    const token = String(body.token || '');
    const { data: student } = await supabaseAdmin
      .from('students')
      .select('id, earned_seconds, blur_mode_enabled')
      .eq('device_token', token)
      .single();

    if (!student) return res.status(401).json({ error: 'Unauthorized device' });

    if (action === 'submit_quiz') {
      const answers = Array.isArray(body.answers) ? body.answers : [];
      const { data: quiz } = await supabaseAdmin
        .from('school_quizzes')
        .select('id, title, reward_minutes, passing_score_pct, questions')
        .eq('id', body.quiz_id)
        .single();

      if (!quiz || !Array.isArray(quiz.questions) || quiz.questions.length === 0) {
        return res.status(404).json({ error: 'Quiz not found' });
      }

      let correct = 0;
      quiz.questions.forEach((q, idx) => {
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

      return res.status(200).json({
        ok: true,
        passed,
        score_pct: scorePct,
        minutes_awarded: minutesAwarded,
        earned_seconds: newBalance,
        blur_active: newBalance <= 0 && student.blur_mode_enabled,
      });
    }

    if (action === 'consume') {
      const elapsed = Math.max(1, Math.min(120, Number(body.seconds || 15)));
      const appName = String(body.app || 'Social Media');
      const { data: updated } = await supabaseAdmin.rpc('adjust_student_seconds', {
        p_student_id: student.id,
        p_delta_seconds: -elapsed,
        p_reason: `${appName} usage (-${elapsed}s)`,
      });
      const remaining = updated ?? 0;
      return res.status(200).json({
        ok: true,
        earned_seconds: remaining,
        locked: remaining <= 0,
        blur_active: remaining <= 0 && student.blur_mode_enabled,
      });
    }

    return res.status(400).json({ error: 'Unknown action' });
  }

  return res.status(405).json({ error: 'Method not allowed' });
}
