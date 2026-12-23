-- The Android package that a habit's reminder opens, which also completes the habit.
alter table public.habits add column open_app text check (char_length(open_app) <= 255);
