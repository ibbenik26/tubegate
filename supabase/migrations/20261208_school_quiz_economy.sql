create table if not exists public.schools (
  id uuid primary key default gen_random_uuid(),
  name text not null,
  admin_user_id uuid not null,
  created_at timestamptz default now()
);

create table if not exists public.classrooms (
  id uuid primary key default gen_random_uuid(),
  school_id uuid references public.schools(id) on delete cascade,
  teacher_id uuid not null,
  name text not null,
  class_code text unique not null,
  during_school_hours_lock boolean not null default false,
  created_at timestamptz default now()
);

create table if not exists public.students (
  id uuid primary key default gen_random_uuid(),
  classroom_id uuid not null references public.classrooms(id) on delete cascade,
  student_name text not null,
  device_token text unique not null default encode(gen_random_bytes(24), 'hex'),
  earned_seconds integer not null default 0,
  blur_mode_enabled boolean not null default true,
  last_active_at timestamptz default now()
);

create table if not exists public.school_quizzes (
  id uuid primary key default gen_random_uuid(),
  classroom_id uuid not null references public.classrooms(id) on delete cascade,
  title text not null,
  reward_minutes integer not null default 15,
  passing_score_pct integer not null default 70,
  questions jsonb not null,
  active boolean not null default true,
  created_at timestamptz default now()
);

create table if not exists public.quiz_attempts (
  id uuid primary key default gen_random_uuid(),
  student_id uuid not null references public.students(id) on delete cascade,
  quiz_id uuid not null references public.school_quizzes(id) on delete cascade,
  score_pct integer not null,
  minutes_awarded integer not null default 0,
  completed_at timestamptz default now()
);

create table if not exists public.time_ledger (
  id uuid primary key default gen_random_uuid(),
  student_id uuid not null references public.students(id) on delete cascade,
  delta_seconds integer not null,
  reason text not null,
  created_at timestamptz default now()
);

create or replace function public.adjust_student_seconds(
  p_student_id uuid,
  p_delta_seconds integer,
  p_reason text
)
returns integer
language plpgsql
security definer
as $$
declare
  v_new_balance integer;
begin
  update public.students
  set
    earned_seconds = greatest(0, earned_seconds + p_delta_seconds),
    last_active_at = now()
  where id = p_student_id
  returning earned_seconds into v_new_balance;

  if v_new_balance is not null and p_delta_seconds <> 0 then
    insert into public.time_ledger (student_id, delta_seconds, reason)
    values (p_student_id, p_delta_seconds, p_reason);
  end if;

  return coalesce(v_new_balance, 0);
end;
$$;
