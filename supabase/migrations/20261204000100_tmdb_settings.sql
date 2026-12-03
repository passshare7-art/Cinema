create table if not exists public.tmdb_settings (
  user_id uuid primary key references auth.users(id) on delete cascade,
  api_key text not null check (length(trim(api_key)) >= 20),
  updated_at timestamptz not null default now()
);

alter table public.tmdb_settings enable row level security;

drop policy if exists "Users can read their own TMDB settings" on public.tmdb_settings;
create policy "Users can read their own TMDB settings"
  on public.tmdb_settings for select
  to authenticated
  using (auth.uid() = user_id);

drop policy if exists "Users can insert their own TMDB settings" on public.tmdb_settings;
create policy "Users can insert their own TMDB settings"
  on public.tmdb_settings for insert
  to authenticated
  with check (auth.uid() = user_id);

drop policy if exists "Users can update their own TMDB settings" on public.tmdb_settings;
create policy "Users can update their own TMDB settings"
  on public.tmdb_settings for update
  to authenticated
  using (auth.uid() = user_id)
  with check (auth.uid() = user_id);

drop policy if exists "Users can delete their own TMDB settings" on public.tmdb_settings;
create policy "Users can delete their own TMDB settings"
  on public.tmdb_settings for delete
  to authenticated
  using (auth.uid() = user_id);

grant select, insert, update, delete on public.tmdb_settings to authenticated;
