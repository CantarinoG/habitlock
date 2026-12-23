-- A habit can use several reminders at once, stored as a list such as 'alarm,block'.
alter table public.habits
  drop constraint habits_reminder_check,
  add constraint habits_reminder_check
    check (char_length(reminder) <= 40 and reminder ~ '^(notify|alarm|repeat|block)(,(notify|alarm|repeat|block))*$');
