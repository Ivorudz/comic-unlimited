import Foundation

// El texto que arma la base de datos de la comunidad en Supabase (se pega una sola vez en el "SQL Editor").
// Crea tres tablas (perfiles, amigos y comentarios) y las reglas de privacidad:
// - cada uno solo puede crear, cambiar o borrar lo suyo;
// - los comentarios y puntajes los ven solo vos y tus amigos (los que se agregaron mutuamente);
// - desde la 0.67, los comentarios también los ven los miembros de las comunidades donde los mostrás, y tu perfil
//   solo quien se agregó con vos o comparte una comunidad (para agregarse hay que saber el nombre exacto).
// Las reglas se prueban con tools/comunidad/probar.sh.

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

    """ + v3 + v4 + v5 + v6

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
    -- Cómic Unlimited 0.67: pegar en Supabase → SQL Editor → Run (no borra nada)

    -- 0.30: perfiles (nombre, bio, emoji, compartir listas, cuántos leíste) y listas compartidas
    alter table public.profiles add column if not exists display_name text check (char_length(display_name) <= 40);
    alter table public.profiles add column if not exists bio text check (char_length(bio) <= 200);
    alter table public.profiles add column if not exists avatar text check (char_length(avatar) <= 8);
    alter table public.profiles add column if not exists share_lists boolean not null default true;
    alter table public.profiles add column if not exists read_count integer not null default 0;
    alter table public.reviews add column if not exists status text check (status in ('quiero', 'leyendo', 'leido'));

    """ + v3 + v4 + v5 + v6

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

    /// Lo nuevo de la 0.67: comunidades adentro del mismo servidor (con invitación), permisos explícitos para las
    /// tablas (Supabase ya no los da solo) y tope de imágenes, y tu progreso
    /// guardado en la cuenta (solo lo lee cada persona). Los comentarios que mostrás en una comunidad los ven
    /// sus miembros; tus listas y estadísticas siguen siendo solo para amigos mutuos.
    static let v6 = """

    -- 0.67: comunidades adentro del mismo servidor (se entra solo con invitación) y permisos explícitos
    create table if not exists public.communities (
      id uuid primary key default gen_random_uuid(),
      name text not null check (char_length(btrim(name)) between 1 and 40),
      emoji text check (char_length(emoji) <= 8),
      code text unique not null,
      created_at timestamptz not null default now()
    );
    create table if not exists public.community_members (
      community_id uuid not null references public.communities(id) on delete cascade,
      user_id uuid not null references public.profiles(id) on delete cascade,
      owner boolean not null default false,
      shares boolean not null default true,
      joined_at timestamptz not null default now(),
      primary key (community_id, user_id)
    );
    create index if not exists community_members_user on public.community_members (user_id);
    -- Comentarios que quien creó la comunidad sacó de ahí, personas que echó y denuncias
    create table if not exists public.community_hidden (
      community_id uuid not null references public.communities(id) on delete cascade,
      review_user uuid not null references public.profiles(id) on delete cascade,
      comic_key text not null,
      primary key (community_id, review_user, comic_key)
    );
    create table if not exists public.community_bans (
      community_id uuid not null references public.communities(id) on delete cascade,
      user_id uuid not null references public.profiles(id) on delete cascade,
      primary key (community_id, user_id)
    );
    create table if not exists public.community_reports (
      community_id uuid not null references public.communities(id) on delete cascade,
      review_user uuid not null references public.profiles(id) on delete cascade,
      comic_key text not null,
      reporter uuid not null references public.profiles(id) on delete cascade,
      reason text check (char_length(reason) <= 300),
      created_at timestamptz not null default now(),
      primary key (community_id, review_user, comic_key, reporter)
    );
    alter table public.communities enable row level security;
    alter table public.community_members enable row level security;
    alter table public.community_hidden enable row level security;
    alter table public.community_bans enable row level security;
    alter table public.community_reports enable row level security;

    create or replace function public.in_community(c uuid) returns boolean
    language sql stable security definer set search_path = public as $$
      select exists (select 1 from community_members where community_id = c and user_id = auth.uid());
    $$;
    create or replace function public.owns_community(c uuid) returns boolean
    language sql stable security definer set search_path = public as $$
      select exists (select 1 from community_members where community_id = c and user_id = auth.uid() and owner);
    $$;
    -- ¿Estoy en alguna comunidad con esta persona?
    create or replace function public.shares_community(u uuid) returns boolean
    language sql stable security definer set search_path = public as $$
      select exists (select 1 from community_members a join community_members b using (community_id)
                     where a.user_id = auth.uid() and b.user_id = u);
    $$;
    -- ¿Puedo ver este comentario? (es mío, de un amigo, o de alguien que lo muestra en una comunidad donde estoy)
    create or replace function public.can_see_review(u uuid, k text) returns boolean
    language sql stable security definer set search_path = public as $$
      select public.can_see(auth.uid(), u) or exists (
        select 1 from community_members a join community_members b using (community_id)
          join reviews r on r.user_id = b.user_id and r.comic_key = k
        where a.user_id = auth.uid() and b.user_id = u and b.shares
          and (r.rating is not null or r.thumbs is not null or r.comment is not null)
          and not exists (select 1 from community_hidden h where h.community_id = a.community_id
                          and h.review_user = u and h.comic_key = k));
    $$;

    -- Los miembros ven la comunidad y quiénes están; todo lo demás se hace con las funciones de abajo
    drop policy if exists "comunidades: ver" on public.communities;
    create policy "comunidades: ver" on public.communities for select to authenticated using (public.in_community(id));
    drop policy if exists "comunidades: ver miembros" on public.community_members;
    create policy "comunidades: ver miembros" on public.community_members for select to authenticated
      using (public.in_community(community_id));
    drop policy if exists "comunidades: ver sacados" on public.community_hidden;
    create policy "comunidades: ver sacados" on public.community_hidden for select to authenticated
      using (public.owns_community(community_id));
    drop policy if exists "comunidades: ver denuncias" on public.community_reports;
    create policy "comunidades: ver denuncias" on public.community_reports for select to authenticated
      using (public.owns_community(community_id));

    -- Los perfiles ya no los ve cualquiera: solo quien se agregó con vos o comparte una comunidad
    drop policy if exists "perfiles: ver" on public.profiles;
    create policy "perfiles: ver" on public.profiles for select to authenticated
      using (id = auth.uid() or public.shares_community(id)
             or exists (select 1 from public.follows f where (f.follower = auth.uid() and f.followee = profiles.id)
                                                          or (f.followee = auth.uid() and f.follower = profiles.id)));
    -- Para agregar a alguien hay que saber su nombre de usuario exacto
    create or replace function public.find_profile(name text) returns table (id uuid, username text)
    language sql stable security definer set search_path = public as $$
      select p.id, p.username from profiles p where p.username = lower(btrim(name)) and auth.uid() is not null;
    $$;

    -- Respuestas y reacciones: también en los comentarios de tus comunidades
    drop policy if exists "respuestas: ver" on public.replies;
    create policy "respuestas: ver" on public.replies for select to authenticated
      using (public.can_see_review(review_user, comic_key)
             and (public.can_see(auth.uid(), author) or public.shares_community(author)));
    drop policy if exists "respuestas: escribir" on public.replies;
    create policy "respuestas: escribir" on public.replies for insert to authenticated
      with check (author = auth.uid() and public.can_see_review(review_user, comic_key));
    drop policy if exists "reacciones: ver" on public.reactions;
    create policy "reacciones: ver" on public.reactions for select to authenticated
      using (public.can_see_review(review_user, comic_key)
             and (public.can_see(auth.uid(), user_id) or public.shares_community(user_id)));
    drop policy if exists "reacciones: poner" on public.reactions;
    create policy "reacciones: poner" on public.reactions for insert to authenticated
      with check (user_id = auth.uid() and public.can_see_review(review_user, comic_key));
    drop policy if exists "reacciones: cambiar" on public.reactions;
    create policy "reacciones: cambiar" on public.reactions for update to authenticated
      using (user_id = auth.uid()) with check (user_id = auth.uid() and public.can_see_review(review_user, comic_key));

    -- Si se va quien la creó, queda a cargo quien entró primero; si no queda nadie, se borra
    create or replace function public.community_member_left() returns trigger
    language plpgsql security definer set search_path = public as $$
    begin
      if not exists (select 1 from community_members where community_id = old.community_id) then
        delete from communities where id = old.community_id;
      elsif not exists (select 1 from community_members where community_id = old.community_id and owner) then
        update community_members set owner = true
        where community_id = old.community_id and user_id = (
          select user_id from community_members where community_id = old.community_id order by joined_at, user_id limit 1);
      end if;
      return null;
    end;
    $$;
    drop trigger if exists community_member_left on public.community_members;
    create trigger community_member_left after delete on public.community_members
      for each row execute function public.community_member_left();

    -- Código de invitación al azar: 10 letras y números, sin los que se confunden (0/O, 1/I/L)
    create or replace function public.new_community_code() returns text
    language sql volatile set search_path = public as $$
      select string_agg(substr('ABCDEFGHJKMNPQRSTUVWXYZ23456789', 1 + get_byte(b, i) % 31, 1), '')
      from (select decode(replace(gen_random_uuid()::text || gen_random_uuid()::text, '-', ''), 'hex') as b) x,
           unnest(array[0, 1, 2, 3, 4, 5, 9, 10, 11, 12]) as i;
    $$;
    create or replace function public.create_community(name text, emoji text default null) returns uuid
    language plpgsql security definer set search_path = public as $$
    declare c uuid;
    begin
      if not exists (select 1 from profiles p where p.id = auth.uid()) then raise exception 'cu_sin_perfil'; end if;
      if (select count(*) from community_members m where m.user_id = auth.uid() and m.owner) >= 10 then
        raise exception 'cu_muchas_comunidades';
      end if;
      insert into communities (name, emoji, code)
        values (btrim(create_community.name), create_community.emoji, new_community_code()) returning id into c;
      insert into community_members (community_id, user_id, owner) values (c, auth.uid(), true);
      return c;
    end;
    $$;
    -- Ver a qué comunidad invita un código antes de entrar
    create or replace function public.peek_community(invite text) returns table (id uuid, name text, emoji text, members bigint)
    language sql stable security definer set search_path = public as $$
      select c.id, c.name, c.emoji, (select count(*) from community_members m where m.community_id = c.id)
      from communities c where c.code = upper(btrim(invite)) and auth.uid() is not null;
    $$;
    create or replace function public.join_community(invite text, show_mine boolean default true) returns uuid
    language plpgsql security definer set search_path = public as $$
    declare c uuid;
    begin
      if not exists (select 1 from profiles p where p.id = auth.uid()) then raise exception 'cu_sin_perfil'; end if;
      select id into c from communities where code = upper(btrim(invite)) for update;
      if c is null then raise exception 'cu_codigo_invalido'; end if;
      if exists (select 1 from community_bans where community_id = c and user_id = auth.uid()) then
        raise exception 'cu_no_podes_entrar';
      end if;
      if in_community(c) then return c; end if;
      if (select count(*) from community_members where community_id = c) >= 200 then raise exception 'cu_llena'; end if;
      insert into community_members (community_id, user_id, shares) values (c, auth.uid(), show_mine);
      return c;
    end;
    $$;
    create or replace function public.leave_community(c uuid) returns void
    language sql security definer set search_path = public as $$
      delete from community_members where community_id = c and user_id = auth.uid();
    $$;
    -- Mostrar (o no) mis comentarios en esta comunidad
    create or replace function public.share_in_community(c uuid, show_mine boolean) returns void
    language sql security definer set search_path = public as $$
      update community_members set shares = show_mine where community_id = c and user_id = auth.uid();
    $$;

    -- Solo quien la administra
    create or replace function public.edit_community(c uuid, new_name text, new_emoji text) returns void
    language sql security definer set search_path = public as $$
      update communities set name = btrim(new_name), emoji = new_emoji where id = c and owns_community(c);
    $$;
    create or replace function public.renew_community_code(c uuid) returns text
    language sql security definer set search_path = public as $$
      update communities set code = new_community_code() where id = c and owns_community(c) returning code;
    $$;
    create or replace function public.delete_community(c uuid) returns void
    language sql security definer set search_path = public as $$
      delete from communities where id = c and owns_community(c);
    $$;
    create or replace function public.kick_from_community(c uuid, u uuid) returns void
    language plpgsql security definer set search_path = public as $$
    begin
      if not owns_community(c) or u = auth.uid() then raise exception 'cu_sin_permiso'; end if;
      insert into community_bans values (c, u) on conflict do nothing;
      delete from community_members where community_id = c and user_id = u;
      delete from community_reports where community_id = c and review_user = u;
    end;
    $$;
    create or replace function public.hide_in_community(c uuid, u uuid, k text) returns void
    language plpgsql security definer set search_path = public as $$
    begin
      if not owns_community(c) then raise exception 'cu_sin_permiso'; end if;
      insert into community_hidden values (c, u, k) on conflict do nothing;
      delete from community_reports where community_id = c and review_user = u and comic_key = k;
    end;
    $$;
    create or replace function public.dismiss_report(c uuid, u uuid, k text) returns void
    language sql security definer set search_path = public as $$
      delete from community_reports where community_id = c and review_user = u and comic_key = k and owns_community(c);
    $$;
    -- Cualquier miembro puede denunciar un comentario que ve: le llega a quien administra
    create or replace function public.report_in_community(c uuid, u uuid, k text, why text default null) returns void
    language plpgsql security definer set search_path = public as $$
    begin
      if not in_community(c) or not can_see_review(u, k)
         or not exists (select 1 from community_members where community_id = c and user_id = u) then
        raise exception 'cu_sin_permiso';
      end if;
      insert into community_reports (community_id, review_user, comic_key, reporter, reason)
        values (c, u, k, auth.uid(), left(why, 300)) on conflict do nothing;
    end;
    $$;

    -- En una comunidad se ven como mucho 3 imágenes por comentario: es para comentar un momento, no para leer el cómic ahí
    create or replace function public.community_pages(p jsonb) returns jsonb
    language sql immutable as $$
      select jsonb_agg(case when n > 3 then item - 'image' else item end order by pos)
      from (select item, pos, count(*) filter (where item ? 'image') over (order by pos) as n
            from jsonb_array_elements(case when jsonb_typeof(p) = 'array' then p else '[]'::jsonb end)
                 with ordinality as t(item, pos)) x;
    $$;
    -- Los comentarios de una comunidad (sin el estado de tus listas: eso lo ven solo tus amigos)
    create or replace function public.community_feed(c uuid, before timestamptz default null)
    returns table (user_id uuid, comic_key text, cv_id integer, metron_id integer, kind text, title text, cover_url text,
                   rating integer, thumbs integer, comment text, spoiler boolean, pages jsonb, updated_at timestamptz,
                   username text, avatar text)
    language sql stable security definer set search_path = public as $$
      select r.user_id, r.comic_key, r.cv_id, r.metron_id, r.kind, r.title, r.cover_url, r.rating, r.thumbs, r.comment,
             r.spoiler, community_pages(r.pages), r.updated_at, p.username, p.avatar
      from community_members m join reviews r on r.user_id = m.user_id join profiles p on p.id = r.user_id
      where m.community_id = c and m.shares and in_community(c)
        and (r.rating is not null or r.thumbs is not null or r.comment is not null)
        and (before is null or r.updated_at < before)
        and not exists (select 1 from community_hidden h where h.community_id = c
                        and h.review_user = r.user_id and h.comic_key = r.comic_key)
      order by r.updated_at desc limit 60;
    $$;
    -- Lo que dicen de un cómic en todas tus comunidades (una sola vez por persona)
    create or replace function public.community_reviews(k text)
    returns table (user_id uuid, comic_key text, cv_id integer, metron_id integer, kind text, title text, cover_url text,
                   rating integer, thumbs integer, comment text, spoiler boolean, pages jsonb, updated_at timestamptz,
                   username text, avatar text)
    language sql stable security definer set search_path = public as $$
      select r.user_id, r.comic_key, r.cv_id, r.metron_id, r.kind, r.title, r.cover_url, r.rating, r.thumbs, r.comment,
             r.spoiler, community_pages(r.pages), r.updated_at, p.username, p.avatar
      from reviews r join profiles p on p.id = r.user_id
      where r.comic_key = k and r.user_id <> auth.uid()
        and (r.rating is not null or r.thumbs is not null or r.comment is not null)
        and can_see_review(r.user_id, k)
      order by r.updated_at desc limit 100;
    $$;

    -- Imágenes: las ven vos, tus amigos y, si están en un comentario que mostrás ahí, tu comunidad (hasta 3 por comentario).
    -- La foto de perfil la ven tus amigos y tus comunidades.
    create or replace function public.can_see_file(path text) returns boolean
    language sql stable security definer set search_path = public as $$
      select case when split_part(path, '/', 1) !~ '^[0-9a-f-]{36}$' then false
        else public.can_see(auth.uid(), split_part(path, '/', 1)::uuid)
          or (split_part(path, '/', 2) like 'perfil-%' and public.shares_community(split_part(path, '/', 1)::uuid))
          or exists (select 1 from reviews r, jsonb_array_elements(community_pages(r.pages)) item
                     where r.user_id = split_part(path, '/', 1)::uuid and r.pages is not null
                       and item ->> 'image' = path and can_see_review(r.user_id, r.comic_key)) end;
    $$;
    -- Tope: 100 imágenes por persona, para que el servidor no se llene (cambiar una que ya está no cuenta)
    create or replace function public.room_for_file(path text) returns boolean
    language sql stable security definer set search_path = public, storage as $$
      select exists (select 1 from storage.objects o where o.bucket_id = 'paginas' and o.name = path)
          or (select count(*) from storage.objects o where o.bucket_id = 'paginas'
              and o.name like auth.uid()::text || '/%') < 100;
    $$;
    drop policy if exists "paginas: ver" on storage.objects;
    create policy "paginas: ver" on storage.objects for select to authenticated
      using (bucket_id = 'paginas' and public.can_see_file(name));
    drop policy if exists "paginas: subir las mías" on storage.objects;
    create policy "paginas: subir las mías" on storage.objects for insert to authenticated
      with check (bucket_id = 'paginas' and (storage.foldername(name))[1] = auth.uid()::text and public.room_for_file(name));

    -- Tu progreso guardado en la cuenta (leídos, listas, rutas, historial, por dónde ibas…): lo lee y lo cambia solo
    -- cada persona, con estas funciones. `rev` cuenta los cambios: cada teléfono baja solo lo nuevo desde la última vez.
    create table if not exists public.progress (
      user_id uuid not null references auth.users(id) on delete cascade,
      part text not null check (char_length(part) <= 20),
      item text not null check (char_length(item) <= 160),
      data jsonb,
      rev bigint not null,
      updated_at timestamptz not null default now(),
      primary key (user_id, part, item)
    );
    create index if not exists progress_rev on public.progress (user_id, rev);
    create table if not exists public.progress_state (
      user_id uuid primary key references auth.users(id) on delete cascade,
      rev bigint not null default 0,
      epoch uuid not null default gen_random_uuid()
    );
    alter table public.progress enable row level security;
    alter table public.progress_state enable row level security;
    revoke all on public.progress, public.progress_state from anon, authenticated;

    -- Lo que cambió desde `since` (de a 1000). `epoch` cambia si borraste lo guardado: el teléfono empieza de nuevo
    create or replace function public.pull_progress(since bigint default 0) returns jsonb
    language plpgsql security definer set search_path = public as $$
    declare s progress_state; rows jsonb; last bigint; n integer;
    begin
      if auth.uid() is null then raise exception 'cu_sin_permiso'; end if;
      insert into progress_state (user_id) values (auth.uid()) on conflict do nothing;
      select * into s from progress_state where user_id = auth.uid() for share;
      select coalesce(jsonb_agg(jsonb_build_array(x.part, x.item, x.data) order by x.rev), '[]'::jsonb), max(x.rev), count(*)
        into rows, last, n
        from (select * from progress where user_id = auth.uid() and rev > since order by rev limit 1000) x;
      return jsonb_build_object('rev', case when n = 1000 then last else s.rev end, 'epoch', s.epoch,
                                'rows', rows, 'more', n = 1000);
    end;
    $$;
    -- Guardar cambios: [[parte, clave, datos o null], …]. Devuelve la cuenta nueva, o -1 si otro teléfono guardó algo
    -- en el medio (hay que bajar eso primero, para no pisarlo)
    create or replace function public.push_progress(since bigint, changes jsonb) returns bigint
    language plpgsql security definer set search_path = public as $$
    declare s progress_state; n integer;
    begin
      if auth.uid() is null or jsonb_typeof(changes) <> 'array' then raise exception 'cu_sin_permiso'; end if;
      n := jsonb_array_length(changes);
      if n > 1000 or exists (select 1 from jsonb_array_elements(changes) c where octet_length(c::text) > 600000) then
        raise exception 'cu_mucho_progreso';
      end if;
      insert into progress_state (user_id) values (auth.uid()) on conflict do nothing;
      select * into s from progress_state where user_id = auth.uid() for update;
      if s.rev <> since then return -1; end if;
      if n = 0 then return s.rev; end if;
      insert into progress (user_id, part, item, data, rev)
        select distinct on (c ->> 0, c ->> 1) auth.uid(), c ->> 0, c ->> 1, nullif(c -> 2, 'null'::jsonb), s.rev + i
        from jsonb_array_elements(changes) with ordinality as t(c, i) order by c ->> 0, c ->> 1, i desc
        on conflict (user_id, part, item) do update set data = excluded.data, rev = excluded.rev, updated_at = now();
      -- Lo borrado hace más de un año ya no hace falta recordarlo
      delete from progress where user_id = auth.uid() and data is null and updated_at < now() - interval '1 year';
      if (select count(*) > 40000 or coalesce(sum(pg_column_size(data)), 0) > 20000000
          from progress where user_id = auth.uid()) then
        raise exception 'cu_mucho_progreso';
      end if;
      update progress_state set rev = s.rev + n where user_id = auth.uid();
      return s.rev + n;
    end;
    $$;
    create or replace function public.forget_progress() returns void
    language sql security definer set search_path = public as $$
      delete from progress where user_id = auth.uid();
      delete from progress_state where user_id = auth.uid();
    $$;

    -- Permisos explícitos: desde 2026 Supabase no se los da solo a las tablas nuevas. Las reglas de arriba siguen mandando.
    grant usage on schema public to authenticated;
    grant select, insert, update, delete on public.profiles, public.follows, public.reviews, public.replies,
      public.reactions, public.recommendations, public.activity, public.clubs, public.club_members,
      public.route_progress, public.profile_stats to authenticated;
    revoke all on public.communities, public.community_members, public.community_hidden, public.community_bans,
      public.community_reports from anon, authenticated;
    grant select on public.communities, public.community_members, public.community_hidden,
      public.community_reports to authenticated;
    do $$
    declare f record;
    begin
      for f in select p.oid::regprocedure as sig from pg_proc p join pg_namespace n on n.oid = p.pronamespace
        where n.nspname = 'public' and p.proname in ('are_friends', 'can_see', 'in_club', 'club_owner', 'in_community',
          'owns_community', 'shares_community', 'can_see_review', 'find_profile', 'create_community', 'peek_community',
          'join_community', 'leave_community', 'share_in_community', 'edit_community', 'renew_community_code',
          'delete_community', 'kick_from_community', 'hide_in_community', 'dismiss_report', 'report_in_community',
          'community_pages', 'community_feed', 'community_reviews', 'can_see_file', 'room_for_file',
          'pull_progress', 'push_progress', 'forget_progress')
      loop
        execute 'revoke all on function ' || f.sig || ' from public, anon';
        execute 'grant execute on function ' || f.sig || ' to authenticated';
      end loop;
    end;
    $$;
    create or replace function public.cu_schema() returns integer
    language sql stable as $$ select 6 $$;
    grant execute on function public.cu_schema() to authenticated;
    notify pgrst, 'reload schema';
    """
}
