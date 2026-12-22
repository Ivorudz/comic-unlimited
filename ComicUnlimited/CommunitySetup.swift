import Foundation

// El texto que arma la base de datos de la comunidad en Supabase (se pega una sola vez en el "SQL Editor").
// Crea tres tablas (perfiles, amigos y comentarios) y las reglas de privacidad:
// - cada uno solo puede crear, cambiar o borrar lo suyo;
// - los comentarios y puntajes los ven solo vos y tus amigos (los que se agregaron mutuamente);
// - los nombres de usuario los ve cualquiera que haya entrado (para poder agregarse).

enum CommunitySetup {
    static let sql = """
    -- Cómic Unlimited: comunidad (pegar todo en Supabase → SQL Editor → Run)

    create table if not exists public.profiles (
      id uuid primary key references auth.users(id) on delete cascade,
      username text unique not null check (username ~ '^[a-z0-9_]{3,24}$'),
      created_at timestamptz not null default now()
    );

    create table if not exists public.follows (
      follower uuid not null references public.profiles(id) on delete cascade,
      followee uuid not null references public.profiles(id) on delete cascade,
      created_at timestamptz not null default now(),
      primary key (follower, followee),
      check (follower <> followee)
    );

    create table if not exists public.reviews (
      user_id uuid not null references public.profiles(id) on delete cascade,
      comic_key text not null,
      cv_id integer,
      metron_id integer,
      kind text,
      title text not null,
      cover_url text,
      rating integer check (rating between 1 and 5),
      thumbs integer check (thumbs in (-1, 1, 2)),
      comment text check (char_length(comment) <= 4000),
      updated_at timestamptz not null default now(),
      primary key (user_id, comic_key)
    );

    create index if not exists reviews_comic_key on public.reviews (comic_key);
    create index if not exists reviews_updated on public.reviews (updated_at desc);

    alter table public.profiles enable row level security;
    alter table public.follows enable row level security;
    alter table public.reviews enable row level security;

    -- ¿Son amigos? (se agregaron los dos)
    create or replace function public.are_friends(a uuid, b uuid) returns boolean
    language sql stable security definer set search_path = public as $$
      select exists (select 1 from follows where follower = a and followee = b)
         and exists (select 1 from follows where follower = b and followee = a);
    $$;

    drop policy if exists "perfiles: ver" on public.profiles;
    drop policy if exists "perfiles: crear el mío" on public.profiles;
    drop policy if exists "perfiles: cambiar el mío" on public.profiles;
    create policy "perfiles: ver" on public.profiles for select to authenticated using (true);
    create policy "perfiles: crear el mío" on public.profiles for insert to authenticated with check (id = auth.uid());
    create policy "perfiles: cambiar el mío" on public.profiles for update to authenticated using (id = auth.uid());

    drop policy if exists "amigos: ver los míos" on public.follows;
    drop policy if exists "amigos: agregar" on public.follows;
    drop policy if exists "amigos: sacar" on public.follows;
    create policy "amigos: ver los míos" on public.follows for select to authenticated
      using (follower = auth.uid() or followee = auth.uid());
    create policy "amigos: agregar" on public.follows for insert to authenticated with check (follower = auth.uid());
    create policy "amigos: sacar" on public.follows for delete to authenticated using (follower = auth.uid());

    drop policy if exists "comentarios: ver los míos y de amigos" on public.reviews;
    drop policy if exists "comentarios: escribir los míos" on public.reviews;
    drop policy if exists "comentarios: cambiar los míos" on public.reviews;
    drop policy if exists "comentarios: borrar los míos" on public.reviews;
    create policy "comentarios: ver los míos y de amigos" on public.reviews for select to authenticated
      using (user_id = auth.uid() or public.are_friends(auth.uid(), user_id));
    create policy "comentarios: escribir los míos" on public.reviews for insert to authenticated with check (user_id = auth.uid());
    create policy "comentarios: cambiar los míos" on public.reviews for update to authenticated using (user_id = auth.uid());
    create policy "comentarios: borrar los míos" on public.reviews for delete to authenticated using (user_id = auth.uid());

    -- 0.30: perfiles (nombre, bio, emoji, compartir listas, cuántos leíste) y listas compartidas
    alter table public.profiles add column if not exists display_name text check (char_length(display_name) <= 40);
    alter table public.profiles add column if not exists bio text check (char_length(bio) <= 200);
    alter table public.profiles add column if not exists avatar text check (char_length(avatar) <= 8);
    alter table public.profiles add column if not exists share_lists boolean not null default true;
    alter table public.profiles add column if not exists read_count integer not null default 0;
    alter table public.reviews add column if not exists status text check (status in ('quiero', 'leyendo', 'leido'));

    """ + v3 + v4 + v5

    /// Actualización de la 0.30, para quien ya armó la base de datos antes (no borra nada).
    static let updateV2 = """
    -- Cómic Unlimited 0.30: pegar en Supabase → SQL Editor → Run (no borra nada)

    -- 0.30: perfiles (nombre, bio, emoji, compartir listas, cuántos leíste) y listas compartidas
    alter table public.profiles add column if not exists display_name text check (char_length(display_name) <= 40);
    alter table public.profiles add column if not exists bio text check (char_length(bio) <= 200);
    alter table public.profiles add column if not exists avatar text check (char_length(avatar) <= 8);
    alter table public.profiles add column if not exists share_lists boolean not null default true;
    alter table public.profiles add column if not exists read_count integer not null default 0;
    alter table public.reviews add column if not exists status text check (status in ('quiero', 'leyendo', 'leido'));
    notify pgrst, 'reload schema';
    """

    /// Actualización de la 0.54 para quien ya armó la base de datos antes (no borra nada).
    /// Trae también la de la 0.30, por si faltaba.
    static let updateV3 = """
    -- Cómic Unlimited 0.60: pegar en Supabase → SQL Editor → Run (no borra nada)

    -- 0.30: perfiles (nombre, bio, emoji, compartir listas, cuántos leíste) y listas compartidas
    alter table public.profiles add column if not exists display_name text check (char_length(display_name) <= 40);
    alter table public.profiles add column if not exists bio text check (char_length(bio) <= 200);
    alter table public.profiles add column if not exists avatar text check (char_length(avatar) <= 8);
    alter table public.profiles add column if not exists share_lists boolean not null default true;
    alter table public.profiles add column if not exists read_count integer not null default 0;
    alter table public.reviews add column if not exists status text check (status in ('quiero', 'leyendo', 'leido'));

    """ + v3 + v4 + v5

    /// Lo nuevo de la 0.54: respuestas, reacciones, spoilers, recomendaciones, actividad, clubes de lectura y rutas.
    /// Privacidad: todo se ve solo entre amigos mutuos; los clubes, solo sus miembros; las recomendaciones, quien
    /// la manda y quien la recibe. Cada uno escribe solo lo suyo.
    static let v3 = """
    -- 0.54: respuestas, reacciones, spoilers, recomendaciones, actividad, clubes de lectura y rutas entre amigos
    alter table public.reviews add column if not exists spoiler boolean not null default false;

    -- ¿Puede "a" ver lo de "b"? (es lo suyo o son amigos)
    create or replace function public.can_see(a uuid, b uuid) returns boolean
    language sql stable security definer set search_path = public as $$
      select a = b or public.are_friends(a, b);
    $$;

    create table if not exists public.replies (
      id uuid primary key default gen_random_uuid(),
      review_user uuid not null references public.profiles(id) on delete cascade,
      comic_key text not null,
      author uuid not null default auth.uid() references public.profiles(id) on delete cascade,
      body text not null check (char_length(body) between 1 and 1000),
      spoiler boolean not null default false,
      created_at timestamptz not null default now()
    );
    create index if not exists replies_review on public.replies (review_user, comic_key);
    alter table public.replies enable row level security;
    drop policy if exists "respuestas: ver" on public.replies;
    drop policy if exists "respuestas: escribir" on public.replies;
    drop policy if exists "respuestas: borrar" on public.replies;
    create policy "respuestas: ver" on public.replies for select to authenticated
      using (public.can_see(auth.uid(), review_user) and public.can_see(auth.uid(), author));
    create policy "respuestas: escribir" on public.replies for insert to authenticated
      with check (author = auth.uid() and public.can_see(auth.uid(), review_user));
    create policy "respuestas: borrar" on public.replies for delete to authenticated
      using (author = auth.uid() or review_user = auth.uid());

    create table if not exists public.reactions (
      review_user uuid not null references public.profiles(id) on delete cascade,
      comic_key text not null,
      user_id uuid not null default auth.uid() references public.profiles(id) on delete cascade,
      emoji text not null check (emoji in ('🔥', '😂', '😢', '😮', '❤️')),
      created_at timestamptz not null default now(),
      primary key (review_user, comic_key, user_id)
    );
    alter table public.reactions enable row level security;
    drop policy if exists "reacciones: ver" on public.reactions;
    drop policy if exists "reacciones: poner" on public.reactions;
    drop policy if exists "reacciones: cambiar" on public.reactions;
    drop policy if exists "reacciones: sacar" on public.reactions;
    create policy "reacciones: ver" on public.reactions for select to authenticated
      using (public.can_see(auth.uid(), review_user) and public.can_see(auth.uid(), user_id));
    create policy "reacciones: poner" on public.reactions for insert to authenticated
      with check (user_id = auth.uid() and public.can_see(auth.uid(), review_user));
    create policy "reacciones: cambiar" on public.reactions for update to authenticated
      using (user_id = auth.uid()) with check (user_id = auth.uid() and public.can_see(auth.uid(), review_user));
    create policy "reacciones: sacar" on public.reactions for delete to authenticated using (user_id = auth.uid());

    create table if not exists public.recommendations (
      id uuid primary key default gen_random_uuid(),
      from_user uuid not null default auth.uid() references public.profiles(id) on delete cascade,
      to_user uuid not null references public.profiles(id) on delete cascade,
      comic_key text not null,
      cv_id integer,
      metron_id integer,
      kind text,
      title text not null check (char_length(title) <= 300),
      cover_url text,
      note text check (char_length(note) <= 300),
      seen boolean not null default false,
      created_at timestamptz not null default now()
    );
    create index if not exists recommendations_to on public.recommendations (to_user, created_at desc);
    alter table public.recommendations enable row level security;
    drop policy if exists "recomendaciones: ver" on public.recommendations;
    drop policy if exists "recomendaciones: mandar" on public.recommendations;
    drop policy if exists "recomendaciones: marcar vista" on public.recommendations;
    drop policy if exists "recomendaciones: borrar" on public.recommendations;
    create policy "recomendaciones: ver" on public.recommendations for select to authenticated
      using (from_user = auth.uid() or to_user = auth.uid());
    create policy "recomendaciones: mandar" on public.recommendations for insert to authenticated
      with check (from_user = auth.uid() and public.are_friends(auth.uid(), to_user));
    create policy "recomendaciones: marcar vista" on public.recommendations for update to authenticated
      using (to_user = auth.uid()) with check (to_user = auth.uid());
    create policy "recomendaciones: borrar" on public.recommendations for delete to authenticated
      using (from_user = auth.uid() or to_user = auth.uid());

    create table if not exists public.activity (
      id uuid primary key default gen_random_uuid(),
      user_id uuid not null default auth.uid() references public.profiles(id) on delete cascade,
      verb text not null check (verb in ('empezo', 'termino', 'medalla', 'ruta')),
      comic_key text,
      cv_id integer,
      kind text,
      title text not null check (char_length(title) <= 300),
      cover_url text,
      detail text check (char_length(detail) <= 200),
      created_at timestamptz not null default now()
    );
    create index if not exists activity_created on public.activity (created_at desc);
    alter table public.activity enable row level security;
    drop policy if exists "actividad: ver" on public.activity;
    drop policy if exists "actividad: escribir" on public.activity;
    drop policy if exists "actividad: borrar" on public.activity;
    create policy "actividad: ver" on public.activity for select to authenticated
      using (public.can_see(auth.uid(), user_id));
    create policy "actividad: escribir" on public.activity for insert to authenticated with check (user_id = auth.uid());
    create policy "actividad: borrar" on public.activity for delete to authenticated using (user_id = auth.uid());

    create table if not exists public.clubs (
      id uuid primary key default gen_random_uuid(),
      owner uuid not null default auth.uid() references public.profiles(id) on delete cascade,
      name text not null check (char_length(name) between 1 and 80),
      kind text not null check (kind in ('arc', 'list', 'route')),
      target text not null check (char_length(target) <= 80),
      cover_url text,
      items jsonb not null default '[]' check (jsonb_typeof(items) = 'array' and jsonb_array_length(items) <= 1000),
      created_at timestamptz not null default now()
    );
    create table if not exists public.club_members (
      club_id uuid not null references public.clubs(id) on delete cascade,
      user_id uuid not null references public.profiles(id) on delete cascade,
      read_ids integer[] not null default '{}' check (cardinality(read_ids) <= 1000),
      updated_at timestamptz not null default now(),
      primary key (club_id, user_id)
    );
    alter table public.clubs enable row level security;
    alter table public.club_members enable row level security;

    create or replace function public.in_club(c uuid, u uuid) returns boolean
    language sql stable security definer set search_path = public as $$
      select exists (select 1 from club_members where club_id = c and user_id = u);
    $$;
    create or replace function public.club_owner(c uuid) returns uuid
    language sql stable security definer set search_path = public as $$
      select owner from clubs where id = c;
    $$;

    drop policy if exists "clubes: ver" on public.clubs;
    drop policy if exists "clubes: crear" on public.clubs;
    drop policy if exists "clubes: cambiar" on public.clubs;
    drop policy if exists "clubes: borrar" on public.clubs;
    create policy "clubes: ver" on public.clubs for select to authenticated
      using (owner = auth.uid() or public.in_club(id, auth.uid()));
    create policy "clubes: crear" on public.clubs for insert to authenticated with check (owner = auth.uid());
    create policy "clubes: cambiar" on public.clubs for update to authenticated
      using (owner = auth.uid()) with check (owner = auth.uid());
    create policy "clubes: borrar" on public.clubs for delete to authenticated using (owner = auth.uid());

    drop policy if exists "miembros: ver" on public.club_members;
    drop policy if exists "miembros: sumar" on public.club_members;
    drop policy if exists "miembros: avance" on public.club_members;
    drop policy if exists "miembros: salir" on public.club_members;
    create policy "miembros: ver" on public.club_members for select to authenticated
      using (public.in_club(club_id, auth.uid()));
    create policy "miembros: sumar" on public.club_members for insert to authenticated
      with check (public.club_owner(club_id) = auth.uid()
                  and (user_id = auth.uid() or public.are_friends(auth.uid(), user_id)));
    create policy "miembros: avance" on public.club_members for update to authenticated
      using (user_id = auth.uid()) with check (user_id = auth.uid());
    create policy "miembros: salir" on public.club_members for delete to authenticated
      using (user_id = auth.uid() or public.club_owner(club_id) = auth.uid());

    create table if not exists public.route_progress (
      user_id uuid not null default auth.uid() references public.profiles(id) on delete cascade,
      route text not null check (char_length(route) <= 40),
      points integer not null default 0,
      medals integer not null default 0,
      eras integer not null default 0,
      issues integer not null default 0,
      updated_at timestamptz not null default now(),
      primary key (user_id, route)
    );
    alter table public.route_progress enable row level security;
    drop policy if exists "rutas: ver" on public.route_progress;
    drop policy if exists "rutas: escribir" on public.route_progress;
    drop policy if exists "rutas: cambiar" on public.route_progress;
    create policy "rutas: ver" on public.route_progress for select to authenticated
      using (public.can_see(auth.uid(), user_id));
    create policy "rutas: escribir" on public.route_progress for insert to authenticated with check (user_id = auth.uid());
    create policy "rutas: cambiar" on public.route_progress for update to authenticated
      using (user_id = auth.uid()) with check (user_id = auth.uid());
    notify pgrst, 'reload schema';
    """

    /// Lo nuevo de la 0.56: cada persona puede borrar su propia cuenta (y todo lo suyo, en cascada).
    /// `cu_schema` solo sirve para que la app sepa que este texto ya se pegó.
    static let v4 = """

    -- 0.56: borrar tu cuenta desde la app (solo la tuya: usa auth.uid())
    create or replace function public.delete_me() returns void
    language sql security definer set search_path = public, auth as $$
      delete from auth.users where id = auth.uid();
    $$;
    revoke all on function public.delete_me() from public, anon;
    grant execute on function public.delete_me() to authenticated;
    -- 0.56: páginas marcadas en un comentario (número de página, tu nota y, si la compartís, el nombre de su imagen)
    alter table public.reviews add column if not exists pages jsonb
      check (pages is null or (jsonb_typeof(pages) = 'array' and jsonb_array_length(pages) <= 20
                               and octet_length(pages::text) <= 12000));
    -- 0.56: imagen de cada página comentada (achicada, en Storage). La ven solo vos y tus amigos mutuos;
    -- cada uno sube y borra solo lo suyo (carpeta = tu id).
    insert into storage.buckets (id, name, public, file_size_limit, allowed_mime_types)
    values ('paginas', 'paginas', false, 716800, array['image/jpeg'])
    on conflict (id) do update set public = false, file_size_limit = 716800, allowed_mime_types = array['image/jpeg'];
    drop policy if exists "paginas: ver" on storage.objects;
    create policy "paginas: ver" on storage.objects for select to authenticated
      using (bucket_id = 'paginas' and ((storage.foldername(name))[1] = auth.uid()::text
             or public.can_see(auth.uid(), ((storage.foldername(name))[1])::uuid)));
    drop policy if exists "paginas: subir las mías" on storage.objects;
    create policy "paginas: subir las mías" on storage.objects for insert to authenticated
      with check (bucket_id = 'paginas' and (storage.foldername(name))[1] = auth.uid()::text);
    drop policy if exists "paginas: cambiar las mías" on storage.objects;
    create policy "paginas: cambiar las mías" on storage.objects for update to authenticated
      using (bucket_id = 'paginas' and (storage.foldername(name))[1] = auth.uid()::text)
      with check (bucket_id = 'paginas' and (storage.foldername(name))[1] = auth.uid()::text);
    drop policy if exists "paginas: borrar las mías" on storage.objects;
    create policy "paginas: borrar las mías" on storage.objects for delete to authenticated
      using (bucket_id = 'paginas' and (storage.foldername(name))[1] = auth.uid()::text);
    create or replace function public.cu_schema() returns integer
    language sql stable as $$ select 4 $$;
    grant execute on function public.cu_schema() to authenticated;
    notify pgrst, 'reload schema';
    """

    /// Lo nuevo de la 0.60: tus números del año, medallas y favoritos, para que los vean tus amigos mutuos
    /// (solo si dejás prendido "Compartir mis estadísticas, medallas y favoritos"). Cada uno escribe solo lo suyo.
    static let v5 = """

    -- 0.60: estadísticas, medallas y favoritos que compartís con tus amigos (los ven solo vos y tus amigos mutuos)
    create table if not exists public.profile_stats (
      user_id uuid primary key default auth.uid() references public.profiles(id) on delete cascade,
      data jsonb not null check (jsonb_typeof(data) = 'object' and octet_length(data::text) <= 8000),
      updated_at timestamptz not null default now()
    );
    alter table public.profile_stats enable row level security;
    drop policy if exists "estadisticas: ver" on public.profile_stats;
    drop policy if exists "estadisticas: escribir" on public.profile_stats;
    drop policy if exists "estadisticas: cambiar" on public.profile_stats;
    drop policy if exists "estadisticas: borrar" on public.profile_stats;
    create policy "estadisticas: ver" on public.profile_stats for select to authenticated
      using (public.can_see(auth.uid(), user_id));
    create policy "estadisticas: escribir" on public.profile_stats for insert to authenticated with check (user_id = auth.uid());
    create policy "estadisticas: cambiar" on public.profile_stats for update to authenticated
      using (user_id = auth.uid()) with check (user_id = auth.uid());
    create policy "estadisticas: borrar" on public.profile_stats for delete to authenticated using (user_id = auth.uid());
    create or replace function public.cu_schema() returns integer
    language sql stable as $$ select 5 $$;
    grant execute on function public.cu_schema() to authenticated;
    notify pgrst, 'reload schema';
    """
}
