-- =====================================================================
-- Padel Grabber · CLUB
-- Reservas, partidas abiertas, monedero, bonos, cuotas, niveles,
-- mensajes, noticias y promociones.
--
-- Pégalo entero en Supabase > SQL Editor > New query y pulsa "Run".
-- Se puede ejecutar varias veces: no borra datos.
--
-- IMPORTANTE: la PRIMERA persona que se registre (en la app o en el panel)
-- será la administradora del club.
-- =====================================================================

create extension if not exists btree_gist;

-- ---------------------------------------------------------------- Tablas

create table if not exists public.clubs (
  id                      uuid primary key default gen_random_uuid(),
  nombre                  text not null,
  direccion               text,
  telefono                text,
  email                   text,
  zona                    text not null default 'Europe/Madrid',
  abre                    time not null default '08:00',
  cierra                  time not null default '23:30',
  duracion_min            int  not null default 90 check (duracion_min between 30 and 240),
  horas_cancelacion       int  not null default 24 check (horas_cancelacion >= 0),
  permitir_saldo_negativo boolean not null default false,
  creado                  timestamptz not null default now()
);

create table if not exists public.profiles (
  id        uuid primary key references auth.users(id) on delete cascade,
  club_id   uuid references public.clubs(id),
  nombre    text not null default '',
  email     text,
  telefono  text,
  nivel     numeric(3,2) not null default 2.5 check (nivel between 0 and 7),
  lado      text not null default 'indiferente',
  rol       text not null default 'jugador' check (rol in ('jugador', 'recepcion', 'admin')),
  creado    timestamptz not null default now()
);

create table if not exists public.monederos (
  user_id  uuid not null references public.profiles(id) on delete cascade,
  club_id  uuid not null references public.clubs(id) on delete cascade,
  saldo    numeric(10,2) not null default 0,
  primary key (user_id, club_id)
);

create table if not exists public.movimientos (
  id             bigint generated always as identity primary key,
  user_id        uuid not null references public.profiles(id) on delete cascade,
  club_id        uuid not null references public.clubs(id) on delete cascade,
  importe        numeric(10,2) not null,
  saldo_despues  numeric(10,2),
  tipo           text not null,        -- recarga, ajuste, reserva, partida, devolucion, bono, cuota
  concepto       text,
  reserva_id     uuid,
  creado         timestamptz not null default now(),
  creado_por     uuid
);
create index if not exists movimientos_user_idx on public.movimientos (user_id, creado desc);
create index if not exists movimientos_club_idx on public.movimientos (club_id, creado desc);

create table if not exists public.pistas (
  id        uuid primary key default gen_random_uuid(),
  club_id   uuid not null references public.clubs(id) on delete cascade,
  nombre    text not null,
  tipo      text not null default 'cristal',
  cubierta  boolean not null default false,
  activa    boolean not null default true,
  orden     int not null default 0
);

-- Precio de la pista entera por turno. dias: 1 = lunes … 7 = domingo
create table if not exists public.tarifas (
  id            uuid primary key default gen_random_uuid(),
  club_id       uuid not null references public.clubs(id) on delete cascade,
  nombre        text not null,
  dias          int[] not null default '{1,2,3,4,5,6,7}',
  desde         time not null default '00:00',
  hasta         time not null default '23:59:59',
  precio        numeric(10,2) not null default 0,
  precio_socio  numeric(10,2)
);

create table if not exists public.reservas (
  id          uuid primary key default gen_random_uuid(),
  club_id     uuid not null references public.clubs(id) on delete cascade,
  pista_id    uuid not null references public.pistas(id) on delete cascade,
  inicio      timestamptz not null,
  fin         timestamptz not null,
  creada_por  uuid references public.profiles(id) on delete set null,
  tipo        text not null default 'privada' check (tipo in ('privada', 'abierta', 'bloqueo')),
  estado      text not null default 'confirmada' check (estado in ('confirmada', 'cancelada')),
  precio      numeric(10,2) not null default 0,
  plazas      int not null default 4,
  nivel_min   numeric(3,2),
  nivel_max   numeric(3,2),
  notas       text,
  creado      timestamptz not null default now(),
  check (fin > inicio)
);
alter table public.reservas add column if not exists nivel_creador numeric(3,2);
do $$ begin
  alter table public.reservas add constraint reservas_sin_solape
    exclude using gist (pista_id with =, tstzrange(inicio, fin) with &&) where (estado = 'confirmada');
exception when duplicate_object or duplicate_table then null; end $$;
create index if not exists reservas_club_inicio_idx on public.reservas (club_id, inicio);

create table if not exists public.reserva_jugadores (
  id          bigint generated always as identity primary key,
  reserva_id  uuid not null references public.reservas(id) on delete cascade,
  user_id     uuid not null references public.profiles(id) on delete cascade,
  invitado    text,                                -- nombre del acompañante (null = el propio jugador)
  importe     numeric(10,2) not null default 0,
  pagado_con  text not null default 'monedero',   -- monedero, bono, recepcion, incluido
  bono_id     uuid,
  unido       timestamptz not null default now()
);
-- Instalaciones anteriores: una plaza por jugador → ahora varias plazas por jugador
do $$ begin
  if not exists (select 1 from information_schema.columns
                 where table_schema = 'public' and table_name = 'reserva_jugadores' and column_name = 'id') then
    alter table public.reserva_jugadores drop constraint if exists reserva_jugadores_pkey;
    alter table public.reserva_jugadores add column id bigint generated always as identity primary key;
  end if;
end $$;
alter table public.reserva_jugadores add column if not exists invitado text;
create index if not exists reserva_jugadores_reserva_idx on public.reserva_jugadores (reserva_id);
create unique index if not exists reserva_jugadores_titular_idx
  on public.reserva_jugadores (reserva_id, user_id) where invitado is null;

create table if not exists public.bonos (
  id            uuid primary key default gen_random_uuid(),
  club_id       uuid not null references public.clubs(id) on delete cascade,
  nombre        text not null,
  sesiones      int not null check (sesiones > 0),
  precio        numeric(10,2) not null default 0,
  validez_dias  int not null default 90,
  activo        boolean not null default true
);

create table if not exists public.bonos_usuario (
  id         uuid primary key default gen_random_uuid(),
  user_id    uuid not null references public.profiles(id) on delete cascade,
  club_id    uuid not null references public.clubs(id) on delete cascade,
  bono_id    uuid references public.bonos(id) on delete set null,
  nombre     text not null,
  sesiones   int not null,
  restantes  int not null,
  caduca     date not null,
  creado     timestamptz not null default now()
);

create table if not exists public.cuotas (
  id       uuid primary key default gen_random_uuid(),
  club_id  uuid not null references public.clubs(id) on delete cascade,
  nombre   text not null,
  importe  numeric(10,2) not null default 0,
  meses    int not null default 1 check (meses > 0),
  activo   boolean not null default true
);

create table if not exists public.cuotas_usuario (
  id        uuid primary key default gen_random_uuid(),
  user_id   uuid not null references public.profiles(id) on delete cascade,
  club_id   uuid not null references public.clubs(id) on delete cascade,
  cuota_id  uuid references public.cuotas(id) on delete set null,
  nombre    text not null,
  importe   numeric(10,2) not null,
  desde     date not null,
  hasta     date not null,
  creado    timestamptz not null default now()
);

create table if not exists public.noticias (
  id          uuid primary key default gen_random_uuid(),
  club_id     uuid not null references public.clubs(id) on delete cascade,
  titulo      text not null,
  texto       text not null default '',
  imagen_url  text,
  publicada   boolean not null default true,
  creado      timestamptz not null default now()
);

create table if not exists public.promociones (
  id       uuid primary key default gen_random_uuid(),
  club_id  uuid not null references public.clubs(id) on delete cascade,
  titulo   text not null,
  texto    text not null default '',
  codigo   text,
  desde    date,
  hasta    date,
  activa   boolean not null default true,
  creado   timestamptz not null default now()
);

-- para = null y a_todos = true  → mensaje a todos los jugadores (multimensaje)
-- para = null y a_todos = false → mensaje de un jugador al club (lo ve recepción)
create table if not exists public.mensajes (
  id       uuid primary key default gen_random_uuid(),
  club_id  uuid not null references public.clubs(id) on delete cascade,
  de       uuid references public.profiles(id) on delete set null,
  de_nombre text,
  para     uuid references public.profiles(id) on delete cascade,
  a_todos  boolean not null default false,
  asunto   text not null default '',
  texto    text not null default '',
  creado   timestamptz not null default now()
);
create index if not exists mensajes_club_idx on public.mensajes (club_id, creado desc);

create table if not exists public.mensajes_leidos (
  mensaje_id  uuid not null references public.mensajes(id) on delete cascade,
  user_id     uuid not null references public.profiles(id) on delete cascade,
  leido       timestamptz not null default now(),
  primary key (mensaje_id, user_id)
);

create table if not exists public.niveles_historial (
  id       bigint generated always as identity primary key,
  user_id  uuid not null references public.profiles(id) on delete cascade,
  nivel    numeric(3,2) not null,
  motivo   text,
  creado   timestamptz not null default now()
);

-- Datos públicos de los jugadores (sin correo ni teléfono)
create or replace view public.jugadores as
  select id, club_id, nombre, nivel, lado from public.profiles;

-- ---------------------------------------------------------------- Ayudas

create or replace function public.mi_club() returns uuid
language sql stable security definer set search_path = public as $$
  select club_id from public.profiles where id = auth.uid()
$$;

create or replace function public.es_staff(c uuid) returns boolean
language sql stable security definer set search_path = public as $$
  select exists (select 1 from public.profiles
                 where id = auth.uid() and club_id = c and rol in ('admin', 'recepcion'))
$$;

create or replace function public.es_admin(c uuid) returns boolean
language sql stable security definer set search_path = public as $$
  select exists (select 1 from public.profiles where id = auth.uid() and club_id = c and rol = 'admin')
$$;

create or replace function public.es_socio(u uuid, c uuid) returns boolean
language sql stable security definer set search_path = public as $$
  select exists (select 1 from public.cuotas_usuario
                 where user_id = u and club_id = c and hasta >= current_date)
$$;

-- Precio de la pista entera para un turno que empieza a esa hora
create or replace function public.precio_turno(c uuid, ini timestamptz, socio boolean) returns numeric
language sql stable security definer set search_path = public as $$
  select coalesce((
    select case when socio and t.precio_socio is not null then t.precio_socio else t.precio end
    from public.tarifas t join public.clubs cl on cl.id = t.club_id
    where t.club_id = c
      and extract(isodow from ini at time zone cl.zona)::int = any (t.dias)
      and (ini at time zone cl.zona)::time >= t.desde
      and (ini at time zone cl.zona)::time <  t.hasta
    order by t.desde desc
    limit 1), 0)
$$;

-- Precio para el jugador que pregunta (pista entera y su parte en partida abierta)
create or replace function public.precio_para(p_pista uuid, p_inicio timestamptz) returns json
language plpgsql stable security definer set search_path = public as $$
declare c uuid; pr numeric;
begin
  select club_id into c from public.pistas where id = p_pista;
  pr := public.precio_turno(c, p_inicio, public.es_socio(auth.uid(), c));
  return json_build_object('pista', pr, 'por_jugador', round(pr / 4, 2), 'socio', public.es_socio(auth.uid(), c));
end $$;

-- Mueve saldo y apunta el movimiento (uso interno)
create or replace function public._mover_saldo(u uuid, c uuid, imp numeric, t text, conc text, r uuid, permitir_negativo boolean)
returns numeric language plpgsql security definer set search_path = public as $$
declare s numeric;
begin
  insert into public.monederos (user_id, club_id) values (u, c) on conflict do nothing;
  update public.monederos set saldo = saldo + imp where user_id = u and club_id = c returning saldo into s;
  if imp < 0 and s < 0 and not permitir_negativo then
    raise exception 'Saldo insuficiente: te faltan % €', abs(s);
  end if;
  insert into public.movimientos (user_id, club_id, importe, saldo_despues, tipo, concepto, reserva_id, creado_por)
  values (u, c, imp, s, t, conc, r, auth.uid());
  return s;
end $$;

-- Cobra una plaza: monedero, bono o en recepción. Devuelve el bono usado (si lo hay).
create or replace function public._cobrar(u uuid, c uuid, imp numeric, metodo text, r uuid, conc text)
returns uuid language plpgsql security definer set search_path = public as $$
declare cl public.clubs; b public.bonos_usuario;
begin
  select * into cl from public.clubs where id = c;
  if metodo = 'monedero' then
    if imp > 0 then perform public._mover_saldo(u, c, -imp, 'reserva', conc, r, cl.permitir_saldo_negativo); end if;
    return null;
  elsif metodo = 'bono' then
    select * into b from public.bonos_usuario
      where user_id = u and club_id = c and restantes > 0 and caduca >= current_date
      order by caduca limit 1 for update;
    if not found then raise exception 'No tienes ningún bono con sesiones disponibles'; end if;
    update public.bonos_usuario set restantes = restantes - 1 where id = b.id;
    insert into public.movimientos (user_id, club_id, importe, saldo_despues, tipo, concepto, reserva_id, creado_por)
    values (u, c, 0, null, 'bono', conc || ' (' || b.nombre || ')', r, auth.uid());
    return b.id;
  elsif metodo in ('recepcion', 'incluido') then
    return null;
  else
    raise exception 'Forma de pago no válida';
  end if;
end $$;

-- Devuelve lo pagado por una plaza (uso interno)
create or replace function public._devolver(rj public.reserva_jugadores, c uuid, conc text)
returns void language plpgsql security definer set search_path = public as $$
begin
  if rj.pagado_con = 'monedero' and rj.importe > 0 then
    perform public._mover_saldo(rj.user_id, c, rj.importe, 'devolucion', conc, rj.reserva_id, true);
  elsif rj.pagado_con = 'bono' and rj.bono_id is not null then
    update public.bonos_usuario set restantes = restantes + 1 where id = rj.bono_id;
  end if;
end $$;

-- ---------------------------------------------------------------- Reservas y partidas

-- Quita las versiones anteriores (cambian los parámetros)
drop function if exists public.reservar(uuid, timestamptz, text, text, numeric, numeric, text, uuid);
drop function if exists public.unirse_partida(uuid, text);

-- Ocupa n plazas (la primera del jugador, el resto acompañantes) cobrando cada una (uso interno)
create or replace function public._ocupar(r public.reservas, u uuid, n int, metodo text, invitados text[], titular boolean, parte numeric, conc text)
returns void language plpgsql security definer set search_path = public as $$
declare
  i int;
  bono uuid;
  nombre_inv text;
  quien text;
begin
  select nombre into quien from public.profiles where id = u;
  for i in 1..n loop
    if metodo = 'incluido' then
      bono := null;
    else
      bono := public._cobrar(u, r.club_id, parte, metodo, r.id, conc);
    end if;
    if i = 1 and titular then
      nombre_inv := null;
    else
      nombre_inv := coalesce(nullif(trim(invitados[case when titular then i - 1 else i end]), ''), 'Acompañante de ' || coalesce(quien, 'jugador'));
    end if;
    insert into public.reserva_jugadores (reserva_id, user_id, importe, pagado_con, bono_id, invitado)
    values (r.id, u, case when metodo in ('monedero', 'recepcion') then parte else 0 end, metodo, bono, nombre_inv);
  end loop;
end $$;

-- p_plazas: cuántas plazas ocupa quien reserva (1 a 4). p_invitados: nombres de sus acompañantes.
-- Privada: paga la pista entera y solo él puede completar las plazas.
-- Abierta: paga su parte por plaza y el resto se puede apuntar si su nivel está a ±0,25 del suyo.
create or replace function public.reservar(
  p_pista uuid, p_inicio timestamptz,
  p_tipo text default 'privada', p_pago text default 'monedero',
  p_plazas int default 1, p_invitados text[] default null,
  p_notas text default null, p_para uuid default null)
returns uuid language plpgsql security definer set search_path = public as $$
declare
  yo uuid := auth.uid();
  u uuid;
  c uuid;
  cl public.clubs;
  r public.reservas;
  f timestamptz;
  pr numeric;
  parte numeric;
  niv numeric;
  n int := greatest(1, least(4, coalesce(p_plazas, 1)));
  hora_ini time;
  hora_fin time;
  conc text;
begin
  if yo is null then raise exception 'Tienes que iniciar sesión'; end if;
  select club_id into c from public.pistas where id = p_pista and activa;
  if c is null then raise exception 'Esa pista no está disponible'; end if;
  select * into cl from public.clubs where id = c;
  u := coalesce(p_para, yo);
  if u <> yo and not public.es_staff(c) then raise exception 'Solo el club puede reservar para otra persona'; end if;
  if p_tipo = 'bloqueo' and not public.es_staff(c) then raise exception 'Solo el club puede bloquear pistas'; end if;
  if p_tipo not in ('privada', 'abierta', 'bloqueo') then raise exception 'Tipo de reserva no válido'; end if;
  if p_tipo = 'privada' and p_pago = 'bono' then raise exception 'Una reserva privada se paga con el monedero o en recepción'; end if;
  if p_inicio < now() - interval '5 minutes' then raise exception 'Esa hora ya ha pasado'; end if;

  f := p_inicio + make_interval(mins => cl.duracion_min);
  hora_ini := (p_inicio at time zone cl.zona)::time;
  hora_fin := (f at time zone cl.zona)::time;
  if cl.cierra > cl.abre and (hora_ini < cl.abre or hora_fin > cl.cierra or hora_fin < hora_ini) then
    raise exception 'El club está cerrado a esa hora (de % a %)', to_char(cl.abre, 'HH24:MI'), to_char(cl.cierra, 'HH24:MI');
  end if;

  select nivel into niv from public.profiles where id = u;
  pr := case when p_tipo = 'bloqueo' then 0 else public.precio_turno(c, p_inicio, public.es_socio(u, c)) end;
  parte := round(pr / 4, 2);

  begin
    insert into public.reservas (club_id, pista_id, inicio, fin, creada_por, tipo, precio, plazas,
                                 nivel_creador, nivel_min, nivel_max, notas)
    values (c, p_pista, p_inicio, f, u, p_tipo, pr, 4, niv,
            case when p_tipo = 'abierta' then greatest(0, niv - 0.25) end,
            case when p_tipo = 'abierta' then least(7, niv + 0.25) end,
            p_notas)
    returning * into r;
  exception when exclusion_violation then
    raise exception 'Esa pista ya está reservada a esa hora';
  end;

  if p_tipo = 'bloqueo' then return r.id; end if;
  conc := (case when p_tipo = 'abierta' then 'Partida ' else 'Reserva ' end)
          || to_char(p_inicio at time zone cl.zona, 'DD/MM HH24:MI');
  if p_tipo = 'privada' then
    -- La pista entera la paga quien reserva; sus acompañantes van incluidos
    perform public._cobrar(u, c, pr, p_pago, r.id, conc);
    insert into public.reserva_jugadores (reserva_id, user_id, importe, pagado_con)
    values (r.id, u, case when p_pago = 'recepcion' then 0 else pr end, p_pago);
    if n > 1 then
      perform public._ocupar(r, u, n - 1, 'incluido', p_invitados, false, 0, conc);
    end if;
  else
    perform public._ocupar(r, u, n, p_pago, p_invitados, true, parte, conc);
  end if;
  return r.id;
end $$;

-- Apuntarse (o apuntar más plazas) a una reserva.
-- Abierta: cualquiera con nivel a ±0,25 de quien la abrió, pagando su parte por plaza.
-- Privada: solo quien reservó puede completar plazas con acompañantes (ya pagadas).
create or replace function public.unirse_partida(p_reserva uuid, p_pago text default 'monedero',
                                                 p_plazas int default 1, p_invitados text[] default null)
returns void language plpgsql security definer set search_path = public as $$
declare
  yo uuid := auth.uid();
  r public.reservas;
  cl public.clubs;
  ocupadas int;
  n int := greatest(1, least(4, coalesce(p_plazas, 1)));
  mi_nivel numeric;
  ya boolean;
  conc text;
begin
  if yo is null then raise exception 'Tienes que iniciar sesión'; end if;
  select * into r from public.reservas where id = p_reserva for update;
  if not found or r.estado <> 'confirmada' then raise exception 'Esa reserva ya no existe'; end if;
  if r.inicio < now() then raise exception 'La partida ya ha empezado'; end if;
  if r.tipo = 'bloqueo' then raise exception 'Esa pista está bloqueada por el club'; end if;
  if r.tipo = 'entrenamiento' then raise exception 'A los entrenamientos te apunta el club. Pídeselo en recepción o por mensaje'; end if;
  select count(*) into ocupadas from public.reserva_jugadores where reserva_id = r.id;
  if ocupadas + n > r.plazas then
    raise exception 'Solo quedan % plazas libres', r.plazas - ocupadas;
  end if;
  ya := exists (select 1 from public.reserva_jugadores where reserva_id = r.id and user_id = yo and invitado is null);
  select * into cl from public.clubs where id = r.club_id;
  conc := 'Partida ' || to_char(r.inicio at time zone cl.zona, 'DD/MM HH24:MI');

  if r.tipo = 'privada' then
    if r.creada_por is distinct from yo then raise exception 'Es una reserva privada: solo quien reservó puede apuntar jugadores'; end if;
    perform public._ocupar(r, yo, n, 'incluido', p_invitados, false, 0, conc);
    return;
  end if;

  if not ya then
    select nivel into mi_nivel from public.profiles where id = yo;
    if (r.nivel_min is not null and mi_nivel < r.nivel_min) or (r.nivel_max is not null and mi_nivel > r.nivel_max) then
      raise exception 'Tu nivel (%) no está dentro del de la partida (% – %)', mi_nivel, r.nivel_min, r.nivel_max;
    end if;
  end if;
  perform public._ocupar(r, yo, n, p_pago, p_invitados, not ya, round(r.precio / r.plazas, 2), conc);
end $$;

-- Salir de una partida: quita todas tus plazas (la tuya y las de tus acompañantes)
create or replace function public.salir_partida(p_reserva uuid)
returns void language plpgsql security definer set search_path = public as $$
declare
  yo uuid := auth.uid();
  r public.reservas;
  cl public.clubs;
  rj public.reserva_jugadores;
  a_tiempo boolean;
begin
  select * into r from public.reservas where id = p_reserva for update;
  if not found then raise exception 'Esa partida no existe'; end if;
  if r.creada_por = yo then raise exception 'Has creado tú la reserva: cancélala o quita solo a tus acompañantes'; end if;
  if not exists (select 1 from public.reserva_jugadores where reserva_id = r.id and user_id = yo) then
    raise exception 'No estás apuntado a esta partida';
  end if;
  select * into cl from public.clubs where id = r.club_id;
  a_tiempo := r.inicio - make_interval(hours => cl.horas_cancelacion) > now();
  for rj in select * from public.reserva_jugadores where reserva_id = r.id and user_id = yo loop
    if a_tiempo then
      perform public._devolver(rj, r.club_id, 'Devolución partida ' || to_char(r.inicio at time zone cl.zona, 'DD/MM HH24:MI'));
    end if;
  end loop;
  delete from public.reserva_jugadores where reserva_id = r.id and user_id = yo;
end $$;

-- Quitar una plaza de acompañante (la devuelve si hay tiempo)
create or replace function public.quitar_plaza(p_plaza bigint)
returns void language plpgsql security definer set search_path = public as $$
declare
  rj public.reserva_jugadores;
  r public.reservas;
  cl public.clubs;
begin
  select * into rj from public.reserva_jugadores where id = p_plaza;
  if not found then raise exception 'Esa plaza ya no existe'; end if;
  select * into r from public.reservas where id = rj.reserva_id for update;
  if rj.user_id <> auth.uid() and not public.es_staff(r.club_id) then raise exception 'Esa plaza no es tuya'; end if;
  if rj.invitado is null and r.creada_por = rj.user_id then raise exception 'Para quitarte tú, cancela la reserva'; end if;
  select * into cl from public.clubs where id = r.club_id;
  if r.inicio - make_interval(hours => cl.horas_cancelacion) > now() or public.es_staff(r.club_id) then
    perform public._devolver(rj, r.club_id, 'Devolución plaza ' || to_char(r.inicio at time zone cl.zona, 'DD/MM HH24:MI'));
  end if;
  delete from public.reserva_jugadores where id = rj.id;
end $$;

create or replace function public.cancelar_reserva(p_reserva uuid)
returns text language plpgsql security definer set search_path = public as $$
declare
  yo uuid := auth.uid();
  r public.reservas;
  cl public.clubs;
  rj public.reserva_jugadores;
  staff boolean;
  a_tiempo boolean;
begin
  select * into r from public.reservas where id = p_reserva for update;
  if not found or r.estado <> 'confirmada' then raise exception 'Esa reserva ya no existe'; end if;
  staff := public.es_staff(r.club_id);
  if r.creada_por is distinct from yo and not staff then raise exception 'Solo quien reservó o el club pueden cancelarla'; end if;
  select * into cl from public.clubs where id = r.club_id;
  a_tiempo := r.inicio - make_interval(hours => cl.horas_cancelacion) > now();
  if a_tiempo or staff then
    for rj in select * from public.reserva_jugadores where reserva_id = r.id loop
      perform public._devolver(rj, r.club_id, 'Cancelación ' || to_char(r.inicio at time zone cl.zona, 'DD/MM HH24:MI'));
    end loop;
  end if;
  update public.reservas set estado = 'cancelada' where id = r.id;
  return case when a_tiempo or staff then 'Reserva cancelada y dinero devuelto'
              else 'Reserva cancelada sin devolución (menos de ' || cl.horas_cancelacion || ' h)' end;
end $$;

-- ---------------------------------------------------------------- Monedero, bonos y cuotas

create or replace function public.recargar(p_user uuid, p_importe numeric, p_concepto text default null)
returns numeric language plpgsql security definer set search_path = public as $$
declare c uuid;
begin
  select club_id into c from public.profiles where id = p_user;
  if not public.es_staff(c) then raise exception 'Solo el club puede recargar saldo'; end if;
  if p_importe = 0 then raise exception 'Importe no válido'; end if;
  return public._mover_saldo(p_user, c, p_importe, case when p_importe > 0 then 'recarga' else 'ajuste' end,
                             coalesce(nullif(p_concepto, ''), case when p_importe > 0 then 'Recarga en recepción' else 'Ajuste' end),
                             null, true);
end $$;

-- p_pago: monedero (el jugador paga con su saldo) o recepcion (pagado en el club)
create or replace function public.comprar_bono(p_bono uuid, p_user uuid default null, p_pago text default 'monedero')
returns uuid language plpgsql security definer set search_path = public as $$
declare
  yo uuid := auth.uid();
  u uuid := coalesce(p_user, yo);
  b public.bonos;
  cl public.clubs;
  nid uuid;
begin
  select * into b from public.bonos where id = p_bono and activo;
  if not found then raise exception 'Ese bono no está disponible'; end if;
  if u <> yo and not public.es_staff(b.club_id) then raise exception 'Solo el club puede vender bonos a otra persona'; end if;
  select * into cl from public.clubs where id = b.club_id;
  perform public._check_pago(p_pago, cl, public.es_staff(b.club_id));
  if p_pago = 'monedero' and b.precio > 0 then
    perform public._mover_saldo(u, b.club_id, -b.precio, 'bono', 'Compra ' || b.nombre, null, cl.permitir_saldo_negativo);
  end if;
  insert into public.bonos_usuario (user_id, club_id, bono_id, nombre, sesiones, restantes, caduca)
  values (u, b.club_id, b.id, b.nombre, b.sesiones, b.sesiones, current_date + b.validez_dias)
  returning id into nid;
  return nid;
end $$;

create or replace function public.pagar_cuota(p_cuota uuid, p_user uuid default null, p_pago text default 'monedero')
returns date language plpgsql security definer set search_path = public as $$
declare
  yo uuid := auth.uid();
  u uuid := coalesce(p_user, yo);
  q public.cuotas;
  cl public.clubs;
  d date;
  h date;
begin
  select * into q from public.cuotas where id = p_cuota and activo;
  if not found then raise exception 'Esa cuota no está disponible'; end if;
  if u <> yo and not public.es_staff(q.club_id) then raise exception 'Solo el club puede cobrar cuotas a otra persona'; end if;
  select * into cl from public.clubs where id = q.club_id;
  perform public._check_pago(p_pago, cl, public.es_staff(q.club_id));
  select greatest(current_date, coalesce(max(hasta) + 1, current_date)) into d
    from public.cuotas_usuario where user_id = u and club_id = q.club_id;
  h := (d + make_interval(months => q.meses))::date - 1;
  if p_pago = 'monedero' and q.importe > 0 then
    perform public._mover_saldo(u, q.club_id, -q.importe, 'cuota', 'Cuota ' || q.nombre, null, cl.permitir_saldo_negativo);
  end if;
  insert into public.cuotas_usuario (user_id, club_id, cuota_id, nombre, importe, desde, hasta)
  values (u, q.club_id, q.id, q.nombre, q.importe, d, h);
  return h;
end $$;

-- ---------------------------------------------------------------- Niveles y roles

create or replace function public.cambiar_nivel(p_user uuid, p_nivel numeric, p_motivo text default null)
returns void language plpgsql security definer set search_path = public as $$
declare c uuid;
begin
  select club_id into c from public.profiles where id = p_user;
  if not public.es_staff(c) then raise exception 'Solo el club puede cambiar el nivel'; end if;
  update public.profiles set nivel = p_nivel where id = p_user;
  insert into public.niveles_historial (user_id, nivel, motivo) values (p_user, p_nivel, coalesce(p_motivo, 'Revisión del club'));
end $$;

create or replace function public.cambiar_rol(p_user uuid, p_rol text)
returns void language plpgsql security definer set search_path = public as $$
declare c uuid;
begin
  select club_id into c from public.profiles where id = p_user;
  if not public.es_admin(c) then raise exception 'Solo la administración puede cambiar roles'; end if;
  if p_user = auth.uid() and p_rol <> 'admin' then raise exception 'No puedes quitarte a ti el rol de administración'; end if;
  update public.profiles set rol = p_rol where id = p_user;
end $$;

-- ---------------------------------------------------------------- Mensajes

-- Club: p_para = jugador o p_a_todos = true (multimensaje). Jugador: siempre al club.
create or replace function public.enviar_mensaje(p_asunto text, p_texto text, p_para uuid default null, p_a_todos boolean default false)
returns uuid language plpgsql security definer set search_path = public as $$
declare
  yo uuid := auth.uid();
  c uuid := public.mi_club();
  staff boolean := public.es_staff(public.mi_club());
  nid uuid;
begin
  if yo is null or c is null then raise exception 'Tienes que iniciar sesión'; end if;
  if not staff and (p_para is not null or p_a_todos) then raise exception 'Solo puedes escribir al club'; end if;
  if coalesce(trim(p_texto), '') = '' then raise exception 'El mensaje está vacío'; end if;
  insert into public.mensajes (club_id, de, de_nombre, para, a_todos, asunto, texto)
  values (c, yo, (select nombre from public.profiles where id = yo), p_para, p_a_todos, coalesce(p_asunto, ''), p_texto)
  returning id into nid;
  return nid;
end $$;

-- ---------------------------------------------------------------- Alta de usuarios

create or replace function public.nuevo_usuario() returns trigger
language plpgsql security definer set search_path = public as $$
declare c uuid;
begin
  select id into c from public.clubs order by creado limit 1;
  insert into public.profiles (id, club_id, nombre, email)
  values (new.id, c, coalesce(nullif(new.raw_user_meta_data ->> 'nombre', ''), split_part(new.email, '@', 1)), new.email)
  on conflict (id) do nothing;
  if c is not null then
    insert into public.monederos (user_id, club_id) values (new.id, c) on conflict do nothing;
    if not exists (select 1 from public.profiles where club_id = c and rol = 'admin') then
      update public.profiles set rol = 'admin' where id = new.id;
    end if;
  end if;
  return new;
end $$;

drop trigger if exists pg_nuevo_usuario on auth.users;
create trigger pg_nuevo_usuario after insert on auth.users
  for each row execute function public.nuevo_usuario();

-- ---------------------------------------------------------------- Seguridad (RLS)

alter table public.clubs              enable row level security;
alter table public.profiles           enable row level security;
alter table public.monederos          enable row level security;
alter table public.movimientos        enable row level security;
alter table public.pistas             enable row level security;
alter table public.tarifas            enable row level security;
alter table public.reservas           enable row level security;
alter table public.reserva_jugadores  enable row level security;
alter table public.bonos              enable row level security;
alter table public.bonos_usuario      enable row level security;
alter table public.cuotas             enable row level security;
alter table public.cuotas_usuario     enable row level security;
alter table public.noticias           enable row level security;
alter table public.promociones        enable row level security;
alter table public.mensajes           enable row level security;
alter table public.mensajes_leidos    enable row level security;
alter table public.niveles_historial  enable row level security;

do $$
declare t text;
begin
  -- Borramos las políticas anteriores de estas tablas para poder volver a ejecutar el archivo
  for t in select unnest(array['clubs','profiles','monederos','movimientos','pistas','tarifas','reservas',
                               'reserva_jugadores','bonos','bonos_usuario','cuotas','cuotas_usuario','noticias',
                               'promociones','mensajes','mensajes_leidos','niveles_historial']) loop
    execute (select coalesce(string_agg(format('drop policy %I on public.%I;', policyname, t), ' '), '')
             from pg_policies where schemaname = 'public' and tablename = t);
  end loop;
end $$;

-- Club, pistas, tarifas y catálogo: los ve cualquiera; los cambia la administración
create policy "ver" on public.clubs for select to anon, authenticated using (true);
create policy "admin" on public.clubs for update to authenticated using (public.es_admin(id)) with check (public.es_admin(id));

create policy "ver" on public.pistas for select to anon, authenticated using (true);
create policy "admin" on public.pistas for all to authenticated using (public.es_admin(club_id)) with check (public.es_admin(club_id));

create policy "ver" on public.tarifas for select to anon, authenticated using (true);
create policy "admin" on public.tarifas for all to authenticated using (public.es_admin(club_id)) with check (public.es_admin(club_id));

create policy "ver" on public.bonos for select to authenticated using (true);
create policy "admin" on public.bonos for all to authenticated using (public.es_admin(club_id)) with check (public.es_admin(club_id));

create policy "ver" on public.cuotas for select to authenticated using (true);
create policy "admin" on public.cuotas for all to authenticated using (public.es_admin(club_id)) with check (public.es_admin(club_id));

-- Perfil: el tuyo o, si eres del club, todos los del club
create policy "ver" on public.profiles for select to authenticated using (id = auth.uid() or public.es_staff(club_id));
create policy "editar el mío" on public.profiles for update to authenticated using (id = auth.uid()) with check (id = auth.uid());

-- Dinero y bonos: los tuyos o los del club si eres del club
create policy "ver" on public.monederos for select to authenticated using (user_id = auth.uid() or public.es_staff(club_id));
create policy "ver" on public.movimientos for select to authenticated using (user_id = auth.uid() or public.es_staff(club_id));
create policy "ver" on public.bonos_usuario for select to authenticated using (user_id = auth.uid() or public.es_staff(club_id));
create policy "ver" on public.cuotas_usuario for select to authenticated using (user_id = auth.uid() or public.es_staff(club_id));
create policy "ver" on public.niveles_historial for select to authenticated
  using (user_id = auth.uid() or public.es_staff((select club_id from public.profiles p where p.id = user_id)));

-- Reservas: las de tu club (para ver la ocupación y las partidas abiertas)
create policy "ver" on public.reservas for select to authenticated using (club_id = public.mi_club());
create policy "ver" on public.reserva_jugadores for select to authenticated
  using (exists (select 1 from public.reservas r where r.id = reserva_id and r.club_id = public.mi_club()));

-- Noticias y promociones
create policy "ver" on public.noticias for select to anon, authenticated
  using ((publicada and club_id = coalesce(public.mi_club(), club_id)) or public.es_staff(club_id));
create policy "club" on public.noticias for all to authenticated using (public.es_staff(club_id)) with check (public.es_staff(club_id));
create policy "ver" on public.promociones for select to authenticated
  using ((activa and club_id = public.mi_club()) or public.es_staff(club_id));
create policy "club" on public.promociones for all to authenticated using (public.es_staff(club_id)) with check (public.es_staff(club_id));

-- Mensajes: los tuyos, los de "a todos" de tu club y, si eres del club, todos
create policy "ver" on public.mensajes for select to authenticated
  using (para = auth.uid() or de = auth.uid() or (a_todos and club_id = public.mi_club()) or public.es_staff(club_id));
create policy "borrar club" on public.mensajes for delete to authenticated using (public.es_staff(club_id));
create policy "mios" on public.mensajes_leidos for all to authenticated using (user_id = auth.uid()) with check (user_id = auth.uid());

-- ---------------------------------------------------------------- Permisos

grant usage on schema public to anon, authenticated;
grant select on public.clubs, public.pistas, public.tarifas, public.noticias to anon;
grant select on all tables in schema public to authenticated;
grant update (nombre, telefono, lado) on public.profiles to authenticated;
grant update on public.clubs to authenticated;
grant insert, update, delete on public.pistas, public.tarifas, public.bonos, public.cuotas,
  public.noticias, public.promociones to authenticated;
grant delete on public.mensajes to authenticated;
grant insert, select, delete on public.mensajes_leidos to authenticated;
grant select on public.jugadores to authenticated;

revoke execute on function public._mover_saldo(uuid, uuid, numeric, text, text, uuid, boolean) from public, anon, authenticated;
revoke execute on function public._cobrar(uuid, uuid, numeric, text, uuid, text) from public, anon, authenticated;
revoke execute on function public._devolver(public.reserva_jugadores, uuid, text) from public, anon, authenticated;
revoke execute on function public._ocupar(public.reservas, uuid, int, text, text[], boolean, numeric, text) from public, anon, authenticated;
revoke execute on function public.nuevo_usuario() from public, anon, authenticated;

grant execute on function public.precio_para(uuid, timestamptz) to authenticated;
grant execute on function public.reservar(uuid, timestamptz, text, text, int, text[], text, uuid) to authenticated;
grant execute on function public.unirse_partida(uuid, text, int, text[]) to authenticated;
grant execute on function public.quitar_plaza(bigint) to authenticated;
grant execute on function public.salir_partida(uuid) to authenticated;
grant execute on function public.cancelar_reserva(uuid) to authenticated;
grant execute on function public.recargar(uuid, numeric, text) to authenticated;
grant execute on function public.comprar_bono(uuid, uuid, text) to authenticated;
grant execute on function public.pagar_cuota(uuid, uuid, text) to authenticated;
grant execute on function public.cambiar_nivel(uuid, numeric, text) to authenticated;
grant execute on function public.cambiar_rol(uuid, text) to authenticated;
grant execute on function public.enviar_mensaje(text, text, uuid, boolean) to authenticated;

-- ---------------------------------------------------------------- Datos de ejemplo (solo la primera vez)

do $$
declare c uuid;
begin
  if not exists (select 1 from public.clubs) then
    insert into public.clubs (nombre) values ('Mi club de pádel') returning id into c;
    insert into public.pistas (club_id, nombre, orden) values
      (c, 'Pista 1', 1), (c, 'Pista 2', 2), (c, 'Pista 3', 3), (c, 'Pista 4', 4);
    insert into public.tarifas (club_id, nombre, dias, desde, hasta, precio, precio_socio) values
      (c, 'Valle (mañanas)',   '{1,2,3,4,5}', '08:00', '17:00', 20, 16),
      (c, 'Punta (tardes)',    '{1,2,3,4,5}', '17:00', '23:59:59', 28, 22),
      (c, 'Fin de semana',     '{6,7}',       '08:00', '23:59:59', 28, 22);
    insert into public.bonos (club_id, nombre, sesiones, precio, validez_dias) values
      (c, 'Bono 5 partidas', 5, 30, 90), (c, 'Bono 10 partidas', 10, 55, 180);
    insert into public.cuotas (club_id, nombre, importe, meses) values
      (c, 'Socio mensual', 30, 1), (c, 'Socio trimestral', 80, 3), (c, 'Socio anual', 290, 12);
    insert into public.noticias (club_id, titulo, texto) values
      (c, '¡Bienvenido a la app del club!', 'Desde aquí puedes reservar pista, apuntarte a partidas, recargar tu monedero y estar al día de todo.');
  end if;
end $$;

-- Si ya había usuarios antes de ejecutar este archivo, les creamos su perfil
insert into public.profiles (id, club_id, nombre, email)
select u.id, (select id from public.clubs order by creado limit 1),
       coalesce(nullif(u.raw_user_meta_data ->> 'nombre', ''), split_part(u.email, '@', 1)), u.email
from auth.users u
on conflict (id) do nothing;
update public.profiles set rol = 'admin'
where id = (select id from public.profiles order by creado limit 1)
  and not exists (select 1 from public.profiles where rol = 'admin');

-- =====================================================================
-- MASTER (gestión del club) y SLAVE (jugadores)
-- =====================================================================

-- ---------------------------------------------------------------- Ficha del cliente
alter table public.profiles add column if not exists dni text;
alter table public.profiles add column if not exists direccion text;
alter table public.profiles add column if not exists fecha_nacimiento date;
alter table public.profiles add column if not exists acepta_comunicaciones boolean not null default true;

-- Notas internas del club sobre cada cliente (el jugador no las ve)
create table if not exists public.notas_clientes (
  user_id     uuid primary key references public.profiles(id) on delete cascade,
  notas       text not null default '',
  actualizado timestamptz not null default now()
);
alter table public.notas_clientes enable row level security;
drop policy if exists "club" on public.notas_clientes;
create policy "club" on public.notas_clientes for select to authenticated
  using (public.es_staff((select club_id from public.profiles p where p.id = user_id)));
grant select on public.notas_clientes to authenticated;

grant update (nombre, telefono, lado, dni, direccion, fecha_nacimiento, acepta_comunicaciones) on public.profiles to authenticated;

create or replace function public.mi_rol() returns text
language sql stable security definer set search_path = public as $$
  select coalesce((select rol from public.profiles where id = auth.uid()), 'jugador')
$$;

-- El club edita los datos de un cliente. p_datos: {"nombre","telefono","dni","direccion","fecha_nacimiento","lado","notas"}
create or replace function public.editar_cliente(p_user uuid, p_datos jsonb)
returns void language plpgsql security definer set search_path = public as $$
declare c uuid;
begin
  select club_id into c from public.profiles where id = p_user;
  if not public.es_staff(c) then raise exception 'Solo el club puede editar clientes'; end if;
  update public.profiles set
    nombre           = coalesce(nullif(p_datos ->> 'nombre', ''), nombre),
    telefono         = case when p_datos ? 'telefono' then nullif(p_datos ->> 'telefono', '') else telefono end,
    dni              = case when p_datos ? 'dni' then nullif(p_datos ->> 'dni', '') else dni end,
    direccion        = case when p_datos ? 'direccion' then nullif(p_datos ->> 'direccion', '') else direccion end,
    fecha_nacimiento = case when p_datos ? 'fecha_nacimiento' then nullif(p_datos ->> 'fecha_nacimiento', '')::date else fecha_nacimiento end,
    lado             = coalesce(nullif(p_datos ->> 'lado', ''), lado)
  where id = p_user;
  if p_datos ? 'notas' then
    insert into public.notas_clientes (user_id, notas) values (p_user, coalesce(p_datos ->> 'notas', ''))
    on conflict (user_id) do update set notas = excluded.notas, actualizado = now();
  end if;
end $$;

-- ---------------------------------------------------------------- Cambios en reservas

-- Mover una reserva a otra pista u hora (el club siempre; quien reservó, si hay tiempo)
create or replace function public.mover_reserva(p_reserva uuid, p_pista uuid, p_inicio timestamptz)
returns void language plpgsql security definer set search_path = public as $$
declare
  r public.reservas;
  cl public.clubs;
  staff boolean;
begin
  select * into r from public.reservas where id = p_reserva for update;
  if not found or r.estado <> 'confirmada' then raise exception 'Esa reserva ya no existe'; end if;
  staff := public.es_staff(r.club_id);
  select * into cl from public.clubs where id = r.club_id;
  if not staff then
    if r.creada_por is distinct from auth.uid() then raise exception 'Solo quien reservó o el club pueden cambiarla'; end if;
    if r.inicio - make_interval(hours => cl.horas_cancelacion) < now() then
      raise exception 'Ya no se puede cambiar: faltan menos de % horas', cl.horas_cancelacion;
    end if;
  end if;
  if p_inicio < now() - interval '5 minutes' then raise exception 'Esa hora ya ha pasado'; end if;
  if not exists (select 1 from public.pistas where id = p_pista and club_id = r.club_id and activa) then
    raise exception 'Esa pista no está disponible';
  end if;
  begin
    update public.reservas set pista_id = p_pista, inicio = p_inicio, fin = p_inicio + (r.fin - r.inicio) where id = r.id;
  exception when exclusion_violation then
    raise exception 'Esa pista ya está ocupada a esa hora';
  end;
end $$;

-- El club cambia tipo, niveles o notas de una reserva
create or replace function public.editar_reserva(p_reserva uuid, p_tipo text default null,
  p_nivel_min numeric default null, p_nivel_max numeric default null, p_notas text default null)
returns void language plpgsql security definer set search_path = public as $$
declare r public.reservas;
begin
  select * into r from public.reservas where id = p_reserva for update;
  if not found then raise exception 'Esa reserva no existe'; end if;
  if not public.es_staff(r.club_id) then
    if r.creada_por is distinct from auth.uid() then raise exception 'Solo el club puede editar esta reserva'; end if;
    update public.reservas set notas = coalesce(p_notas, notas) where id = r.id;
    return;
  end if;
  if p_tipo is not null and p_tipo not in ('privada', 'abierta', 'bloqueo', 'entrenamiento') then raise exception 'Tipo no válido'; end if;
  update public.reservas set
    tipo = coalesce(p_tipo, tipo),
    nivel_min = case when coalesce(p_tipo, tipo) = 'abierta' then coalesce(p_nivel_min, nivel_min) else null end,
    nivel_max = case when coalesce(p_tipo, tipo) = 'abierta' then coalesce(p_nivel_max, nivel_max) else null end,
    notas = coalesce(p_notas, notas)
  where id = r.id;
end $$;

-- El club apunta a un cliente (o un acompañante suyo) en una reserva, sin mirar el nivel
create or replace function public.apuntar_jugador(p_reserva uuid, p_user uuid, p_pago text default 'recepcion', p_invitado text default null)
returns void language plpgsql security definer set search_path = public as $$
declare
  r public.reservas;
  cl public.clubs;
  ocupadas int;
  titular boolean;
begin
  select * into r from public.reservas where id = p_reserva for update;
  if not found or r.estado <> 'confirmada' then raise exception 'Esa reserva ya no existe'; end if;
  if not public.es_staff(r.club_id) then raise exception 'Solo el club puede apuntar a otros jugadores'; end if;
  select count(*) into ocupadas from public.reserva_jugadores where reserva_id = r.id;
  if ocupadas >= r.plazas then raise exception 'La reserva está completa'; end if;
  select * into cl from public.clubs where id = r.club_id;
  titular := nullif(trim(coalesce(p_invitado, '')), '') is null
             and not exists (select 1 from public.reserva_jugadores where reserva_id = r.id and user_id = p_user and invitado is null);
  if not titular and nullif(trim(coalesce(p_invitado, '')), '') is null then
    raise exception 'Ese jugador ya está en la reserva: escribe el nombre del acompañante';
  end if;
  perform public._ocupar(r, p_user, 1, case when r.tipo = 'privada' then 'incluido' else p_pago end,
                         array[p_invitado], titular, round(r.precio / r.plazas, 2),
                         'Partida ' || to_char(r.inicio at time zone cl.zona, 'DD/MM HH24:MI'));
end $$;

-- ---------------------------------------------------------------- Mensajes entre jugadores
create or replace function public.enviar_mensaje(p_asunto text, p_texto text, p_para uuid default null, p_a_todos boolean default false)
returns uuid language plpgsql security definer set search_path = public as $$
declare
  yo uuid := auth.uid();
  c uuid := public.mi_club();
  staff boolean := public.es_staff(public.mi_club());
  nid uuid;
begin
  if yo is null or c is null then raise exception 'Tienes que iniciar sesión'; end if;
  if not staff and p_a_todos then raise exception 'Solo el club puede escribir a todos'; end if;
  if p_para is not null and not exists (select 1 from public.profiles where id = p_para and club_id = c) then
    raise exception 'Ese jugador no es de tu club';
  end if;
  if p_para = yo then raise exception 'No puedes escribirte a ti mismo'; end if;
  if coalesce(trim(p_texto), '') = '' then raise exception 'El mensaje está vacío'; end if;
  insert into public.mensajes (club_id, de, de_nombre, para, a_todos, asunto, texto)
  values (c, yo, (select nombre from public.profiles where id = yo), p_para, coalesce(p_a_todos, false), coalesce(p_asunto, ''), p_texto)
  returning id into nid;
  return nid;
end $$;

-- ---------------------------------------------------------------- Economía
create or replace function public.resumen_economico(p_desde date, p_hasta date)
returns json language plpgsql stable security definer set search_path = public as $$
declare c uuid := public.mi_club(); res json;
begin
  if not public.es_staff(c) then raise exception 'Solo el club puede ver la economía'; end if;
  select json_build_object(
    'por_tipo', coalesce((select json_object_agg(tipo, total) from (
        select tipo, sum(importe) as total from public.movimientos
        where club_id = c and creado >= p_desde and creado < p_hasta + 1 group by tipo) t), '{}'::json),
    'cobrado_recepcion', coalesce((select sum(importe) from public.movimientos
        where club_id = c and tipo = 'recarga' and creado >= p_desde and creado < p_hasta + 1), 0),
    'reservas', (select count(*) from public.reservas
        where club_id = c and estado = 'confirmada' and tipo <> 'bloqueo' and inicio >= p_desde and inicio < p_hasta + 1),
    'plazas', (select count(*) from public.reserva_jugadores rj join public.reservas r on r.id = rj.reserva_id
        where r.club_id = c and r.estado = 'confirmada' and r.inicio >= p_desde and r.inicio < p_hasta + 1),
    'saldo_total', coalesce((select sum(saldo) from public.monederos where club_id = c), 0),
    'clientes', (select count(*) from public.profiles where club_id = c),
    'en_negativo', (select count(*) from public.monederos where club_id = c and saldo < 0),
    'deuda', coalesce((select -sum(saldo) from public.monederos where club_id = c and saldo < 0), 0)
  ) into res;
  return res;
end $$;

-- ---------------------------------------------------------------- Multimedia: el club puede borrar vídeos
drop policy if exists "videos borrar club" on public.videos;
do $$ begin
  if exists (select 1 from information_schema.tables where table_schema = 'public' and table_name = 'videos') then
    execute 'create policy "videos borrar club" on public.videos for delete to authenticated using (public.es_staff(public.mi_club()))';
    execute 'grant delete on public.videos to authenticated';
  end if;
end $$;

grant execute on function public.mi_rol() to authenticated;
grant execute on function public.editar_cliente(uuid, jsonb) to authenticated;
grant execute on function public.mover_reserva(uuid, uuid, timestamptz) to authenticated;
grant execute on function public.editar_reserva(uuid, text, numeric, numeric, text) to authenticated;
grant execute on function public.apuntar_jugador(uuid, uuid, text, text) to authenticated;
grant execute on function public.enviar_mensaje(text, text, uuid, boolean) to authenticated;
grant execute on function public.resumen_economico(date, date) to authenticated;


-- =====================================================================
-- RESULTADOS, NIVEL Y CLASIFICACIÓN POR LIGAS
-- Cada partida puede llevar su resultado (qué pareja ganó, a 3 sets).
-- Ganar: +nivel_victoria al nivel y +puntos_victoria en la liga de su nivel.
-- Perder: −nivel_derrota al nivel y puntos_derrota (0) en su liga.
-- =====================================================================

alter table public.clubs add column if not exists nivel_victoria  numeric(4,2) not null default 0.01;
alter table public.clubs add column if not exists nivel_derrota   numeric(4,2) not null default 0.01;
alter table public.clubs add column if not exists puntos_victoria int not null default 1;
alter table public.clubs add column if not exists puntos_derrota  int not null default 0;

create table if not exists public.ligas (
  id         uuid primary key default gen_random_uuid(),
  club_id    uuid not null references public.clubs(id) on delete cascade,
  nombre     text not null,
  nivel_min  numeric(3,2) not null default 0,
  nivel_max  numeric(3,2),                      -- null = sin límite
  orden      int not null default 0,
  activa     boolean not null default true
);

create table if not exists public.resultados (
  reserva_id      uuid primary key references public.reservas(id) on delete cascade,
  club_id         uuid not null references public.clubs(id) on delete cascade,
  pareja_a        uuid[] not null,
  pareja_b        uuid[] not null,
  ganador         text not null check (ganador in ('A', 'B')),
  sets            text,
  registrado_por  uuid references public.profiles(id) on delete set null,
  creado          timestamptz not null default now(),
  editado         timestamptz
);

-- Libro de puntos: una fila por jugador y partido (o ajuste del club)
create table if not exists public.puntos (
  id           bigint generated always as identity primary key,
  club_id      uuid not null references public.clubs(id) on delete cascade,
  user_id      uuid not null references public.profiles(id) on delete cascade,
  liga_id      uuid references public.ligas(id) on delete set null,
  reserva_id   uuid references public.reservas(id) on delete cascade,
  tipo         text not null default 'partido' check (tipo in ('partido', 'ajuste')),
  resultado    text check (resultado in ('G', 'P')),
  puntos       int not null default 0,
  delta_nivel  numeric(4,2) not null default 0,
  motivo       text,
  creado       timestamptz not null default now(),
  creado_por   uuid
);
create index if not exists puntos_liga_idx on public.puntos (liga_id, user_id);
create index if not exists puntos_user_idx on public.puntos (user_id, creado desc);
alter table public.puntos add column if not exists companero uuid references public.profiles(id) on delete set null;
alter table public.puntos add column if not exists esperado  numeric(4,3);
alter table public.puntos add column if not exists detalle   text;

alter table public.ligas      enable row level security;
alter table public.resultados enable row level security;
alter table public.puntos     enable row level security;
drop policy if exists "ver" on public.ligas;
drop policy if exists "club" on public.ligas;
drop policy if exists "ver" on public.resultados;
drop policy if exists "ver" on public.puntos;
create policy "ver" on public.ligas for select to authenticated using (club_id = public.mi_club());
create policy "club" on public.ligas for all to authenticated using (public.es_admin(club_id)) with check (public.es_admin(club_id));
create policy "ver" on public.resultados for select to authenticated using (club_id = public.mi_club());
create policy "ver" on public.puntos for select to authenticated using (user_id = auth.uid() or public.es_staff(club_id));
grant select on public.ligas, public.resultados, public.puntos to authenticated;
grant insert, update, delete on public.ligas to authenticated;
grant update (nivel_victoria, nivel_derrota, puntos_victoria, puntos_derrota) on public.clubs to authenticated;

-- Ranking por fuerza del rival (tipo Elo). Con ranking_modo = 'fijo' se usan los puntos fijos de arriba.
--   ΔP = K × (resultado − esperado) × pareja × contexto
--   · esperado: probabilidad de ganar según el nivel de las dos parejas (60 % el fuerte, 40 % el flojo)
--   · resultado: 1 / 0, o 0,8 / 0,2 si se fue a tres sets
--   · pareja: ±30 % como mucho; el flojo de una pareja descompensada gana más y pierde menos
--   · contexto: partido oficial (reto, liga) × elo_oficial; ganar a una pareja de una liga superior × 1,1
--   En la clasificación: solo los últimos elo_meses meses, cada mes de antigüedad pesa un 15 % menos,
--   como mucho elo_tope_semana partidos por semana (los mejores) y activo = ha jugado en elo_dias_activo días.
alter table public.clubs add column if not exists ranking_modo     text not null default 'elo';
alter table public.clubs add column if not exists elo_k            int  not null default 32;
alter table public.clubs add column if not exists elo_k_nivel      numeric(4,2) not null default 0.10;
alter table public.clubs add column if not exists elo_oficial      numeric(3,2) not null default 1.20;
alter table public.clubs add column if not exists elo_meses        int  not null default 6;
alter table public.clubs add column if not exists elo_tope_semana  int  not null default 4;
alter table public.clubs add column if not exists elo_dias_activo  int  not null default 20;
do $$ begin
  alter table public.clubs add constraint clubs_ranking_modo_chk check (ranking_modo in ('fijo', 'elo'));
exception when duplicate_object then null; end $$;
grant update (ranking_modo, elo_k, elo_k_nivel, elo_oficial, elo_meses, elo_tope_semana, elo_dias_activo) on public.clubs to authenticated;
alter table public.reservas add column if not exists oficial boolean not null default false;

-- Ligas de ejemplo (una vez por club)
insert into public.ligas (club_id, nombre, nivel_min, nivel_max, orden)
select c.id, l.nombre, l.mn, l.mx, l.o
from public.clubs c
cross join (values ('Menos de 2,5', 0::numeric, 2.5::numeric, 0), ('De 2,5 a 3', 2.5, 3.0, 1), ('De 3 a 3,5', 3.0, 3.5, 2),
                   ('De 3,5 a 4', 3.5, 4.0, 3), ('De 4 a 4,5', 4.0, 4.5, 4), ('Más de 4,5', 4.5, null, 5)) as l(nombre, mn, mx, o)
where not exists (select 1 from public.ligas x where x.club_id = c.id);

create or replace function public.liga_de(c uuid, n numeric) returns uuid
language sql stable security definer set search_path = public as $$
  select id from public.ligas
  where club_id = c and activa and n >= nivel_min and (nivel_max is null or n < nivel_max)
  order by orden, nivel_min desc limit 1
$$;

-- Deshace los efectos de un resultado (nivel y puntos)
create or replace function public._revertir_resultado(p_reserva uuid)
returns void language plpgsql security definer set search_path = public as $$
declare x record;
begin
  for x in select user_id, delta_nivel from public.puntos where reserva_id = p_reserva and tipo = 'partido' loop
    if x.delta_nivel <> 0 then
      update public.profiles set nivel = greatest(0, least(7, nivel - x.delta_nivel)) where id = x.user_id;
      insert into public.niveles_historial (user_id, nivel, motivo)
        select x.user_id, nivel, 'Resultado corregido' from public.profiles where id = x.user_id;
    end if;
  end loop;
  delete from public.puntos where reserva_id = p_reserva and tipo = 'partido';
end $$;

-- Fuerza de una pareja: 60 % el jugador fuerte y 40 % el flojo (al flojo se le ataca más)
create or replace function public._fuerza_pareja(n1 numeric, n2 numeric) returns numeric
language sql immutable as $$
  select case when n2 is null then n1 when n1 is null then n2 else 0.6 * greatest(n1, n2) + 0.4 * least(n1, n2) end
$$;

-- Probabilidad de que gane la pareja de fuerza fa contra la de fuerza fb (1 punto de nivel ≈ 400 Elo)
create or replace function public._esperado(fa numeric, fb numeric) returns numeric
language sql immutable as $$ select 1 / (1 + power(10::numeric, (fb - fa))) $$;

-- Aplica nivel y puntos de un resultado
create or replace function public._aplicar_resultado(p_reserva uuid)
returns void language plpgsql security definer set search_path = public as $$
declare
  res public.resultados; cl public.clubs; r public.reservas;
  u uuid; gana boolean; n0 numeric; n1 numeric; fecha text;
  mia uuid[]; suya uuid[]; comp uuid; nc numeric; fm numeric; fr numeric;
  esp numeric; rr numeric; fp numeric; ctx numeric; cruce boolean; dp int; dn numeric; tres boolean; det text; niv jsonb;
begin
  select * into res from public.resultados where reserva_id = p_reserva;
  if not found then return; end if;
  select * into r from public.reservas where id = p_reserva;
  select * into cl from public.clubs where id = res.club_id;
  fecha := to_char(r.inicio at time zone cl.zona, 'DD/MM');

  if coalesce(cl.ranking_modo, 'elo') = 'fijo' then
    foreach u in array (res.pareja_a || res.pareja_b) loop
      gana := (u = any(res.pareja_a)) = (res.ganador = 'A');
      select nivel into n0 from public.profiles where id = u;
      n1 := greatest(0, least(7, n0 + case when gana then cl.nivel_victoria else -cl.nivel_derrota end));
      update public.profiles set nivel = n1 where id = u;
      if n1 <> n0 then
        insert into public.niveles_historial (user_id, nivel, motivo)
        values (u, n1, case when gana then 'Victoria ' else 'Derrota ' end || fecha);
      end if;
      insert into public.puntos (club_id, user_id, liga_id, reserva_id, tipo, resultado, puntos, delta_nivel, motivo, creado_por)
      values (res.club_id, u, public.liga_de(res.club_id, n0), p_reserva, 'partido', case when gana then 'G' else 'P' end,
              case when gana then cl.puntos_victoria else cl.puntos_derrota end, n1 - n0,
              case when gana then 'Victoria ' else 'Derrota ' end || fecha, res.registrado_por);
    end loop;
    return;
  end if;

  -- Ranking por fuerza del rival. Todos los cálculos con el nivel de antes del partido.
  select jsonb_object_agg(id::text, nivel) into niv from public.profiles where id = any(res.pareja_a || res.pareja_b);
  tres := coalesce(array_length(regexp_split_to_array(trim(coalesce(res.sets, '')), '[ ,;/]+'), 1), 0) >= 3
          and coalesce(res.sets, '') ~ '\d';
  foreach u in array (res.pareja_a || res.pareja_b) loop
    if u = any(res.pareja_a) then mia := res.pareja_a; suya := res.pareja_b; else mia := res.pareja_b; suya := res.pareja_a; end if;
    gana := (u = any(res.pareja_a)) = (res.ganador = 'A');
    n0 := (niv ->> u::text)::numeric;
    comp := (select x from unnest(mia) x where x <> u limit 1);
    nc := (niv ->> comp::text)::numeric;
    fm := public._fuerza_pareja((niv ->> mia[1]::text)::numeric, (niv ->> mia[2]::text)::numeric);
    fr := public._fuerza_pareja((niv ->> suya[1]::text)::numeric, (niv ->> suya[2]::text)::numeric);
    esp := public._esperado(fm, fr);
    rr := case when gana then (case when tres then 0.8 else 1 end) else (case when tres then 0.2 else 0 end) end;
    fp := 1 + case when nc is null then 0
                   when gana then greatest(-0.3, least(0.3, (nc - n0) / 2))
                   else greatest(-0.3, least(0.3, (n0 - nc) / 2)) end;
    ctx := case when r.oficial then cl.elo_oficial else 1 end;
    -- Ganar a una pareja de una liga superior a la tuya: un 10 % más
    cruce := gana and coalesce((select orden from public.ligas where id = public.liga_de(res.club_id, fr)), 0)
                      > coalesce((select orden from public.ligas where id = public.liga_de(res.club_id, n0)), 0);
    if cruce then ctx := ctx * 1.1; end if;
    dp := round(cl.elo_k * (rr - esp) * fp * ctx);
    dn := round(cl.elo_k_nivel * (rr - esp) * fp * ctx, 2);
    n1 := greatest(0, least(7, n0 + dn));
    update public.profiles set nivel = n1 where id = u;
    if n1 <> n0 then
      insert into public.niveles_historial (user_id, nivel, motivo)
      values (u, n1, case when gana then 'Victoria ' else 'Derrota ' end || fecha);
    end if;
    det := 'Rival ' || to_char(fr, 'FM0.00') || ' · tu pareja ' || to_char(fm, 'FM0.00') ||
           ' · probabilidad de ganar ' || round(esp * 100) || ' %' ||
           case when tres then ' · a tres sets' else '' end ||
           case when fp <> 1 then ' · pareja ' || case when fp > 1 then '+' else '' end || round((fp - 1) * 100) || ' %' else '' end ||
           case when r.oficial then ' · oficial ×' || to_char(cl.elo_oficial, 'FM0.00') else '' end ||
           case when cruce then ' · liga superior ×1,1' else '' end;
    insert into public.puntos (club_id, user_id, liga_id, reserva_id, tipo, resultado, puntos, delta_nivel, motivo, creado_por,
                               companero, esperado, detalle)
    values (res.club_id, u, public.liga_de(res.club_id, n0), p_reserva, 'partido', case when gana then 'G' else 'P' end,
            dp, n1 - n0, case when gana then 'Victoria ' else 'Derrota ' end || fecha, res.registrado_por,
            comp, round(esp, 3), replace(det, '.', ','));
  end loop;
end $$;

alter table public.resultados add column if not exists estado text not null default 'confirmado';
alter table public.resultados add column if not exists confirmado_por uuid references public.profiles(id) on delete set null;
alter table public.resultados add column if not exists confirmado timestamptz;
do $$ begin
  alter table public.resultados add constraint resultados_estado_chk check (estado in ('pendiente', 'confirmado'));
exception when duplicate_object then null; end $$;

-- Mensaje interno de la app (para avisos de resultados)
create or replace function public._avisar(c uuid, de uuid, para uuid, asunto text, texto text)
returns void language sql security definer set search_path = public as $$
  insert into public.mensajes (club_id, de, de_nombre, para, asunto, texto)
  select c, de, coalesce((select nombre from public.profiles where id = de), 'Padel Grabber'), para, asunto, texto
$$;

create or replace function public._texto_resultado(p_reserva uuid) returns text
language sql stable security definer set search_path = public as $$
  select 'Partida del ' || to_char(r.inicio at time zone cl.zona, 'DD/MM "a las" HH24:MI') || ': ganaron ' ||
         (select string_agg(p.nombre, ' y ') from public.profiles p where p.id = any(case when res.ganador = 'A' then res.pareja_a else res.pareja_b end)) ||
         ' a ' ||
         (select string_agg(p.nombre, ' y ') from public.profiles p where p.id = any(case when res.ganador = 'A' then res.pareja_b else res.pareja_a end)) ||
         coalesce(' (' || res.sets || ')', '') || '.'
  from public.resultados res join public.reservas r on r.id = res.reserva_id join public.clubs cl on cl.id = r.club_id
  where res.reserva_id = p_reserva
$$;

-- Apuntar el resultado. Un jugador lo deja pendiente y avisa a los rivales; el club lo deja confirmado (o lo corrige).
create or replace function public.registrar_resultado(p_reserva uuid, p_pareja_a uuid[], p_pareja_b uuid[],
                                                      p_ganador text, p_sets text default null)
returns void language plpgsql security definer set search_path = public as $$
declare
  r public.reservas; staff boolean; titulares uuid[]; u uuid; yo uuid := auth.uid(); rivales uuid[]; old public.resultados;
begin
  select * into r from public.reservas where id = p_reserva;
  if not found then raise exception 'No existe esa partida'; end if;
  staff := public.es_staff(r.club_id);
  select array_agg(distinct user_id) into titulares from public.reserva_jugadores where reserva_id = p_reserva and invitado is null;
  titulares := coalesce(titulares, '{}');
  if not staff and not (yo = any(titulares)) then raise exception 'Solo los jugadores de la partida pueden poner el resultado'; end if;
  if r.estado <> 'confirmada' or r.tipo in ('bloqueo', 'entrenamiento') then raise exception 'Esa reserva no admite resultado'; end if;
  if r.inicio > now() then raise exception 'La partida todavía no ha empezado'; end if;
  if p_ganador not in ('A', 'B') then raise exception 'Indica qué pareja ganó'; end if;
  p_pareja_a := array(select distinct x from unnest(coalesce(p_pareja_a, '{}')) x where x is not null);
  p_pareja_b := array(select distinct x from unnest(coalesce(p_pareja_b, '{}')) x where x is not null);
  if cardinality(p_pareja_a) = 0 or cardinality(p_pareja_b) = 0 or cardinality(p_pareja_a) > 2 or cardinality(p_pareja_b) > 2 then
    raise exception 'Cada pareja debe tener 1 o 2 jugadores con cuenta';
  end if;
  if p_pareja_a && p_pareja_b then raise exception 'Un jugador no puede estar en las dos parejas'; end if;
  foreach u in array (p_pareja_a || p_pareja_b) loop
    if not (u = any(titulares)) then raise exception 'Hay un jugador que no está apuntado a esta partida'; end if;
  end loop;
  if not staff and not (yo = any(p_pareja_a || p_pareja_b)) then raise exception 'Tienes que estar en una de las dos parejas'; end if;

  select * into old from public.resultados where reserva_id = p_reserva;
  if found then
    if not staff then
      raise exception '%', case when old.estado = 'pendiente' then 'Ya hay un resultado esperando a que lo confirme la otra pareja'
                                else 'Esta partida ya tiene resultado. Si está mal, pide al club que lo corrija' end;
    end if;
    perform public._revertir_resultado(p_reserva);
    update public.resultados set pareja_a = p_pareja_a, pareja_b = p_pareja_b, ganador = p_ganador,
      sets = nullif(trim(p_sets), ''), editado = now(), estado = 'confirmado', confirmado_por = yo, confirmado = now()
    where reserva_id = p_reserva;
    perform public._aplicar_resultado(p_reserva);
    return;
  end if;

  insert into public.resultados (reserva_id, club_id, pareja_a, pareja_b, ganador, sets, registrado_por, estado, confirmado_por, confirmado)
  values (p_reserva, r.club_id, p_pareja_a, p_pareja_b, p_ganador, nullif(trim(p_sets), ''), yo,
          case when staff and not (yo = any(p_pareja_a || p_pareja_b)) then 'confirmado' else 'pendiente' end,
          case when staff and not (yo = any(p_pareja_a || p_pareja_b)) then yo end,
          case when staff and not (yo = any(p_pareja_a || p_pareja_b)) then now() end);
  if (select estado from public.resultados where reserva_id = p_reserva) = 'confirmado' then
    perform public._aplicar_resultado(p_reserva);
  else
    rivales := case when yo = any(p_pareja_a) then p_pareja_b else p_pareja_a end;
    foreach u in array rivales loop
      perform public._avisar(r.club_id, yo, u, 'Confirma el resultado',
        public._texto_resultado(p_reserva) || ' Entra en Mis partidas › Partidos anteriores para confirmarlo o decir que no es correcto. Si no respondes en 24 horas, se confirma solo.');
    end loop;
  end if;
end $$;

-- La otra pareja (o el club) confirma el resultado
create or replace function public.confirmar_resultado(p_reserva uuid)
returns void language plpgsql security definer set search_path = public as $$
declare res public.resultados; yo uuid := auth.uid(); rivales uuid[];
begin
  select * into res from public.resultados where reserva_id = p_reserva;
  if not found then raise exception 'Esa partida no tiene resultado'; end if;
  if res.estado = 'confirmado' then raise exception 'Ese resultado ya está confirmado'; end if;
  rivales := case when res.registrado_por = any(res.pareja_a) then res.pareja_b else res.pareja_a end;
  if not public.es_staff(res.club_id) and not (yo = any(rivales)) then
    raise exception 'Lo tiene que confirmar un jugador de la otra pareja';
  end if;
  update public.resultados set estado = 'confirmado', confirmado_por = yo, confirmado = now() where reserva_id = p_reserva;
  perform public._aplicar_resultado(p_reserva);
  if res.registrado_por is not null and res.registrado_por <> yo then
    perform public._avisar(res.club_id, yo, res.registrado_por, 'Resultado confirmado', public._texto_resultado(p_reserva) || ' Ya cuenta para el nivel y la clasificación.');
  end if;
end $$;

-- La otra pareja dice que no es correcto: se borra y se avisa a quien lo puso
create or replace function public.rechazar_resultado(p_reserva uuid, p_motivo text default null)
returns void language plpgsql security definer set search_path = public as $$
declare res public.resultados; yo uuid := auth.uid(); rivales uuid[]; txt text;
begin
  select * into res from public.resultados where reserva_id = p_reserva;
  if not found then raise exception 'Esa partida no tiene resultado'; end if;
  if res.estado = 'confirmado' then raise exception 'Ese resultado ya está confirmado. Si está mal, pide al club que lo corrija'; end if;
  rivales := case when res.registrado_por = any(res.pareja_a) then res.pareja_b else res.pareja_a end;
  if not public.es_staff(res.club_id) and not (yo = any(rivales)) then raise exception 'Solo la otra pareja puede rechazarlo'; end if;
  txt := public._texto_resultado(p_reserva);
  delete from public.resultados where reserva_id = p_reserva;
  if res.registrado_por is not null then
    perform public._avisar(res.club_id, yo, res.registrado_por, 'Resultado no aceptado',
      txt || ' La otra pareja dice que no es correcto' || coalesce(': ' || nullif(trim(p_motivo), ''), '') || '. Ponedlo de nuevo bien o hablad con el club.');
  end if;
end $$;

-- Confirma solos los resultados que llevan más de 24 horas pendientes
create or replace function public.autoconfirmar_resultados()
returns int language plpgsql security definer set search_path = public as $$
declare x record; n int := 0;
begin
  for x in select reserva_id from public.resultados where estado = 'pendiente' and creado < now() - interval '24 hours' for update skip locked loop
    update public.resultados set estado = 'confirmado', confirmado = now() where reserva_id = x.reserva_id;
    perform public._aplicar_resultado(x.reserva_id);
    n := n + 1;
  end loop;
  return n;
end $$;

-- Si Supabase tiene pg_cron, lo revisa cada 30 minutos (si no, se hace al consultar la clasificación)
do $$ begin
  create extension if not exists pg_cron;
  perform cron.schedule('padelgrabber-autoconfirmar', '*/30 * * * *', 'select public.autoconfirmar_resultados()');
exception when others then null; end $$;

create or replace function public.anular_resultado(p_reserva uuid)
returns void language plpgsql security definer set search_path = public as $$
declare c uuid;
begin
  select club_id into c from public.reservas where id = p_reserva;
  if not public.es_staff(c) then raise exception 'Solo el club puede anular un resultado'; end if;
  perform public._revertir_resultado(p_reserva);
  delete from public.resultados where reserva_id = p_reserva;
end $$;

-- Ajuste manual de puntos del club (positivo o negativo)
create or replace function public.ajustar_puntos(p_user uuid, p_liga uuid, p_puntos int, p_motivo text default null)
returns void language plpgsql security definer set search_path = public as $$
declare c uuid;
begin
  select club_id into c from public.profiles where id = p_user;
  if not public.es_staff(c) then raise exception 'Solo el club puede ajustar puntos'; end if;
  insert into public.puntos (club_id, user_id, liga_id, tipo, puntos, motivo, creado_por)
  values (c, p_user, coalesce(p_liga, public.liga_de(c, (select nivel from public.profiles where id = p_user))),
          'ajuste', p_puntos, coalesce(nullif(trim(p_motivo), ''), 'Ajuste del club'), auth.uid());
end $$;

-- Editar o borrar cualquier fila de puntos
create or replace function public.editar_puntos(p_id bigint, p_puntos int, p_liga uuid default null, p_motivo text default null)
returns void language plpgsql security definer set search_path = public as $$
declare c uuid;
begin
  select club_id into c from public.puntos where id = p_id;
  if not public.es_staff(c) then raise exception 'Solo el club puede editar puntos'; end if;
  update public.puntos set puntos = p_puntos, liga_id = coalesce(p_liga, liga_id),
    motivo = coalesce(nullif(trim(p_motivo), ''), motivo) where id = p_id;
end $$;

create or replace function public.borrar_puntos(p_id bigint)
returns void language plpgsql security definer set search_path = public as $$
declare c uuid;
begin
  select club_id into c from public.puntos where id = p_id;
  if not public.es_staff(c) then raise exception 'Solo el club puede borrar puntos'; end if;
  delete from public.puntos where id = p_id;
end $$;

-- Clasificación de una liga: puntos, jugados, ganados y perdidos.
-- Con el ranking por fuerza del rival: ventana de elo_meses meses, cada mes de antigüedad pesa un 15 % menos,
-- como mucho elo_tope_semana partidos por semana (los mejores), los inactivos van detrás y, a igualdad,
-- desempata quien ha ganado con más compañeros distintos en el último mes.
drop function if exists public.clasificacion(uuid);
create or replace function public.clasificacion(p_liga uuid)
returns table (posicion bigint, user_id uuid, nombre text, nivel numeric, puntos bigint, jugados bigint, ganados bigint, perdidos bigint,
               activo boolean, companeros bigint, ultimo timestamptz)
language plpgsql security definer set search_path = public as $$
declare cl public.clubs;
begin
  perform public.autoconfirmar_resultados();
  -- Cada jugador solo ve la clasificación de la liga de su nivel actual (el club las ve todas)
  if not public.es_staff(public.mi_club())
     and p_liga is distinct from public.liga_de(public.mi_club(), (select pf.nivel from public.profiles pf where pf.id = auth.uid())) then
    raise exception 'Solo puedes ver la clasificación de tu nivel';
  end if;
  select * into cl from public.clubs where id = public.mi_club();
  if coalesce(cl.ranking_modo, 'elo') = 'fijo' then
    return query
    with t as (
      select p.user_id, sum(p.puntos)::bigint as puntos,
             count(*) filter (where p.tipo = 'partido')::bigint as jugados,
             count(*) filter (where p.resultado = 'G')::bigint as ganados,
             count(*) filter (where p.resultado = 'P')::bigint as perdidos,
             max(p.creado) filter (where p.tipo = 'partido') as ultimo
      from public.puntos p
      where p.liga_id = p_liga and p.club_id = cl.id
      group by p.user_id
    )
    select rank() over (order by t.puntos desc, t.ganados desc, t.perdidos asc), t.user_id, pr.nombre, pr.nivel,
           t.puntos, t.jugados, t.ganados, t.perdidos, true, 0::bigint, t.ultimo
    from t join public.profiles pr on pr.id = t.user_id
    order by 1, pr.nombre;
    return;
  end if;
  return query
  with base as (
    select p.*, greatest(0, 1 - 0.15 * floor(extract(epoch from now() - p.creado) / 86400 / 30)) as peso,
           row_number() over (partition by p.user_id, date_trunc('week', p.creado), p.tipo order by p.puntos desc) as n_sem
    from public.puntos p
    where p.liga_id = p_liga and p.club_id = cl.id
      and (p.tipo = 'ajuste' or p.creado > now() - make_interval(months => cl.elo_meses))
  ),
  t as (
    select b.user_id,
           round(sum(b.puntos * case when b.tipo = 'ajuste' then 1 else b.peso end)
                 filter (where b.tipo = 'ajuste' or b.n_sem <= cl.elo_tope_semana))::bigint as puntos,
           count(*) filter (where b.tipo = 'partido')::bigint as jugados,
           count(*) filter (where b.resultado = 'G')::bigint as ganados,
           count(*) filter (where b.resultado = 'P')::bigint as perdidos,
           count(distinct b.companero) filter (where b.resultado = 'G' and b.creado > now() - interval '30 days')::bigint as companeros,
           max(b.creado) filter (where b.tipo = 'partido') as ultimo
    from base b group by b.user_id
  ),
  u as (
    select t.*, coalesce(t.ultimo > now() - make_interval(days => cl.elo_dias_activo), false) as activo from t
  )
  select rank() over (order by u.activo desc, u.puntos desc, u.companeros desc, u.ganados desc, u.perdidos asc), u.user_id, pr.nombre, pr.nivel,
         coalesce(u.puntos, 0), u.jugados, u.ganados, u.perdidos, u.activo, u.companeros, u.ultimo
  from u join public.profiles pr on pr.id = u.user_id
  order by 1, pr.nombre;
end $$;

-- El club marca una partida como oficial (reto de ranking, liga): sus puntos valen más
create or replace function public.marcar_oficial(p_reserva uuid, p_oficial boolean)
returns void language plpgsql security definer set search_path = public as $$
declare c uuid; hay boolean;
begin
  select club_id into c from public.reservas where id = p_reserva;
  if not public.es_staff(c) then raise exception 'Solo el club puede marcar partidos oficiales'; end if;
  update public.reservas set oficial = p_oficial where id = p_reserva;
  -- Si ya tenía resultado confirmado, se recalcula
  select exists (select 1 from public.resultados where reserva_id = p_reserva and estado = 'confirmado') into hay;
  if hay then perform public._revertir_resultado(p_reserva); perform public._aplicar_resultado(p_reserva); end if;
end $$;
grant execute on function public.marcar_oficial(uuid, boolean) to authenticated;

grant execute on function public.liga_de(uuid, numeric) to authenticated;
grant execute on function public.registrar_resultado(uuid, uuid[], uuid[], text, text) to authenticated;
grant execute on function public.anular_resultado(uuid) to authenticated;
grant execute on function public.ajustar_puntos(uuid, uuid, int, text) to authenticated;
grant execute on function public.editar_puntos(bigint, int, uuid, text) to authenticated;
grant execute on function public.borrar_puntos(bigint) to authenticated;
grant execute on function public.clasificacion(uuid) to authenticated;
grant execute on function public.confirmar_resultado(uuid) to authenticated;
grant execute on function public.rechazar_resultado(uuid, text) to authenticated;
grant execute on function public.autoconfirmar_resultados() to authenticated;
revoke execute on function public._avisar(uuid, uuid, uuid, text, text) from public, anon, authenticated;
revoke execute on function public._aplicar_resultado(uuid) from public, anon, authenticated;
revoke execute on function public._revertir_resultado(uuid) from public, anon, authenticated;


-- =====================================================================
-- DOMÓTICA DE PISTAS (MASTER)
-- Luces, cámaras, puerta con código y monitor de bienvenida en cada pista.
-- En automático sigue el horario de reservas: enciende antes de empezar,
-- activa el código de la puerta y apaga y cierra al terminar.
-- Los aparatos reales se conectan con enlaces (webhooks HTTPS); sin ellos,
-- todo funciona en modo simulado.
-- =====================================================================

alter table public.clubs add column if not exists domotica_auto   boolean not null default true;
alter table public.clubs add column if not exists luces_antes_min int not null default 5;
alter table public.clubs add column if not exists luces_despues_min int not null default 5;
alter table public.clubs add column if not exists puerta_antes_min int not null default 10;
alter table public.clubs add column if not exists mensaje_bienvenida text not null default 'Bienvenidos a {club}, {jugadores}. ¡Buen partido!';
alter table public.clubs add column if not exists mensaje_libre text not null default 'Pista libre · Reserva en la app Padel Grabber';
grant update (domotica_auto, luces_antes_min, luces_despues_min, puerta_antes_min, mensaje_bienvenida, mensaje_libre) on public.clubs to authenticated;

create table if not exists public.domotica_dispositivos (
  id        uuid primary key default gen_random_uuid(),
  club_id   uuid not null references public.clubs(id) on delete cascade,
  pista_id  uuid not null references public.pistas(id) on delete cascade,
  tipo      text not null check (tipo in ('luz', 'camara', 'puerta', 'monitor')),
  nombre    text not null default '',
  url_on    text,           -- enlace que enciende / abre
  url_off   text,           -- enlace que apaga / cierra
  metodo    text not null default 'POST' check (metodo in ('GET', 'POST')),
  activo    boolean not null default true
);

create table if not exists public.domotica_estado (
  pista_id        uuid primary key references public.pistas(id) on delete cascade,
  club_id         uuid not null references public.clubs(id) on delete cascade,
  modo            text not null default 'auto' check (modo in ('auto', 'manual')),
  luces           boolean not null default false,
  camaras         boolean not null default false,
  puerta_abierta  boolean not null default false,
  puerta_hasta    timestamptz,
  mensaje         text,
  reserva_id      uuid references public.reservas(id) on delete set null,
  actualizado     timestamptz not null default now()
);

create table if not exists public.domotica_log (
  id        bigint generated always as identity primary key,
  club_id   uuid not null references public.clubs(id) on delete cascade,
  pista_id  uuid references public.pistas(id) on delete cascade,
  accion    text not null,
  detalle   text,
  origen    text not null default 'manual',
  por       uuid,
  creado    timestamptz not null default now()
);
create index if not exists domotica_log_idx on public.domotica_log (club_id, creado desc);

-- Código de puerta de cada reserva (solo lo ven sus jugadores y el club)
create table if not exists public.reserva_codigos (
  reserva_id uuid primary key references public.reservas(id) on delete cascade,
  codigo     text not null
);

alter table public.domotica_dispositivos enable row level security;
alter table public.domotica_estado enable row level security;
alter table public.domotica_log enable row level security;
alter table public.reserva_codigos enable row level security;
drop policy if exists "club" on public.domotica_dispositivos;
drop policy if exists "club" on public.domotica_estado;
drop policy if exists "club" on public.domotica_log;
drop policy if exists "ver" on public.reserva_codigos;
create policy "club" on public.domotica_dispositivos for all to authenticated using (public.es_staff(club_id)) with check (public.es_admin(club_id));
create policy "club" on public.domotica_estado for select to authenticated using (public.es_staff(club_id));
create policy "club" on public.domotica_log for select to authenticated using (public.es_staff(club_id));
create policy "ver" on public.reserva_codigos for select to authenticated using (
  exists (select 1 from public.reservas r where r.id = reserva_id and public.es_staff(r.club_id))
  or exists (select 1 from public.reserva_jugadores j where j.reserva_id = reserva_codigos.reserva_id and j.user_id = auth.uid()));
grant select, insert, update, delete on public.domotica_dispositivos to authenticated;
grant select on public.domotica_estado, public.domotica_log, public.reserva_codigos to authenticated;

-- Código de 4 cifras para cada reserva nueva
create or replace function public._codigo_reserva() returns trigger
language plpgsql security definer set search_path = public as $$
begin
  insert into public.reserva_codigos (reserva_id, codigo) values (new.id, lpad((floor(random() * 10000))::int::text, 4, '0'))
  on conflict (reserva_id) do nothing;
  return new;
end $$;
drop trigger if exists reservas_codigo on public.reservas;
create trigger reservas_codigo after insert on public.reservas for each row execute function public._codigo_reserva();
insert into public.reserva_codigos (reserva_id, codigo)
select id, lpad((floor(random() * 10000))::int::text, 4, '0') from public.reservas where fin > now()
on conflict (reserva_id) do nothing;

-- Envía la orden a los aparatos de ese tipo (si hay enlace y pg_net); si no, queda simulado
create or replace function public._domotica_enviar(p_pista uuid, p_tipo text, p_on boolean, p_texto text default null)
returns int language plpgsql security definer set search_path = public as $$
declare d record; n int := 0; u text;
begin
  for d in select * from public.domotica_dispositivos where pista_id = p_pista and tipo = p_tipo and activo loop
    u := case when p_on then d.url_on else d.url_off end;
    if u is null or u = '' then continue; end if;
    u := replace(u, '{texto}', coalesce(p_texto, ''));
    begin
      if d.metodo = 'GET' then
        execute 'select net.http_get($1)' using u;
      else
        execute 'select net.http_post($1, $2::jsonb)' using u, jsonb_build_object('pista', p_pista, 'tipo', p_tipo, 'on', p_on, 'texto', p_texto)::text;
      end if;
      n := n + 1;
    exception when others then
      insert into public.domotica_log (club_id, pista_id, accion, detalle, origen)
      values (d.club_id, p_pista, 'error', 'No se pudo avisar a ' || coalesce(nullif(d.nombre, ''), p_tipo) || ': ' || sqlerrm, 'sistema');
    end;
  end loop;
  return n;
end $$;

-- Aplica un cambio de estado: guarda, apunta en el registro y avisa a los aparatos
create or replace function public._domotica_set(p_pista uuid, p_campo text, p_valor text, p_origen text, p_por uuid)
returns void language plpgsql security definer set search_path = public as $$
declare e public.domotica_estado; c uuid; n int := 0; etiqueta text;
begin
  select club_id into c from public.pistas where id = p_pista;
  insert into public.domotica_estado (pista_id, club_id) values (p_pista, c) on conflict (pista_id) do nothing;
  select * into e from public.domotica_estado where pista_id = p_pista;
  if p_campo = 'luces' then
    if e.luces = (p_valor = 'on') then return; end if;
    update public.domotica_estado set luces = (p_valor = 'on'), actualizado = now() where pista_id = p_pista;
    n := public._domotica_enviar(p_pista, 'luz', p_valor = 'on');
    etiqueta := case when p_valor = 'on' then 'Luces encendidas' else 'Luces apagadas' end;
  elsif p_campo = 'camaras' then
    if e.camaras = (p_valor = 'on') then return; end if;
    update public.domotica_estado set camaras = (p_valor = 'on'), actualizado = now() where pista_id = p_pista;
    n := public._domotica_enviar(p_pista, 'camara', p_valor = 'on');
    etiqueta := case when p_valor = 'on' then 'Cámaras activadas' else 'Cámaras desactivadas' end;
  elsif p_campo = 'puerta' then
    if p_valor = 'abrir' then
      update public.domotica_estado set puerta_abierta = true, puerta_hasta = now() + interval '1 minute', actualizado = now() where pista_id = p_pista;
      n := public._domotica_enviar(p_pista, 'puerta', true);
      etiqueta := 'Puerta abierta';
    else
      if not e.puerta_abierta then return; end if;
      update public.domotica_estado set puerta_abierta = false, puerta_hasta = null, actualizado = now() where pista_id = p_pista;
      n := public._domotica_enviar(p_pista, 'puerta', false);
      etiqueta := 'Puerta cerrada';
    end if;
  elsif p_campo = 'mensaje' then
    if e.mensaje is not distinct from p_valor then return; end if;
    update public.domotica_estado set mensaje = p_valor, actualizado = now() where pista_id = p_pista;
    n := public._domotica_enviar(p_pista, 'monitor', true, p_valor);
    etiqueta := 'Mensaje en el monitor';
  else
    raise exception 'Acción desconocida';
  end if;
  insert into public.domotica_log (club_id, pista_id, accion, detalle, origen, por)
  values (c, p_pista, etiqueta,
          nullif(concat_ws(' · ', case when p_campo = 'mensaje' then p_valor end,
                           case when n = 0 then 'simulado (sin aparato conectado)' else n || ' aparato(s) avisado(s)' end), ''),
          p_origen, p_por);
end $$;

-- Orden manual desde el MASTER
create or replace function public.domotica_accion(p_pista uuid, p_accion text, p_valor text default null)
returns void language plpgsql security definer set search_path = public as $$
declare c uuid;
begin
  select club_id into c from public.pistas where id = p_pista;
  if not public.es_staff(c) then raise exception 'Solo el club puede manejar la domótica'; end if;
  insert into public.domotica_estado (pista_id, club_id) values (p_pista, c) on conflict (pista_id) do nothing;
  case p_accion
    when 'luces_on' then perform public._domotica_set(p_pista, 'luces', 'on', 'manual', auth.uid());
    when 'luces_off' then perform public._domotica_set(p_pista, 'luces', 'off', 'manual', auth.uid());
    when 'camaras_on' then perform public._domotica_set(p_pista, 'camaras', 'on', 'manual', auth.uid());
    when 'camaras_off' then perform public._domotica_set(p_pista, 'camaras', 'off', 'manual', auth.uid());
    when 'puerta_abrir' then perform public._domotica_set(p_pista, 'puerta', 'abrir', 'manual', auth.uid());
    when 'puerta_cerrar' then perform public._domotica_set(p_pista, 'puerta', 'cerrar', 'manual', auth.uid());
    when 'mensaje' then perform public._domotica_set(p_pista, 'mensaje', nullif(trim(p_valor), ''), 'manual', auth.uid());
    when 'modo_auto' then
      update public.domotica_estado set modo = 'auto' where pista_id = p_pista;
      insert into public.domotica_log (club_id, pista_id, accion, origen, por) values (c, p_pista, 'Modo automático', 'manual', auth.uid());
      perform public.domotica_tick();
    when 'modo_manual' then
      update public.domotica_estado set modo = 'manual' where pista_id = p_pista;
      insert into public.domotica_log (club_id, pista_id, accion, origen, por) values (c, p_pista, 'Modo manual', 'manual', auth.uid());
    else raise exception 'Acción desconocida';
  end case;
end $$;

-- Automático por horario: lo que debe estar encendido según las reservas
create or replace function public.domotica_tick()
returns int language plpgsql security definer set search_path = public as $$
declare p record; cl public.clubs; r public.reservas; n int := 0; jug text; msg text; e public.domotica_estado; hay boolean;
begin
  for p in select pi.id, pi.club_id from public.pistas pi join public.clubs c on c.id = pi.club_id where pi.activa and c.domotica_auto loop
    insert into public.domotica_estado (pista_id, club_id) values (p.id, p.club_id) on conflict (pista_id) do nothing;
    select * into e from public.domotica_estado where pista_id = p.id;
    -- la puerta se vuelve a cerrar sola al minuto de abrirla
    if e.puerta_abierta and e.puerta_hasta is not null and e.puerta_hasta < now() then
      perform public._domotica_set(p.id, 'puerta', 'cerrar', 'auto', null);
    end if;
    if e.modo <> 'auto' then continue; end if;
    select * into cl from public.clubs where id = p.club_id;
    select * into r from public.reservas
    where pista_id = p.id and estado = 'confirmada'
      and inicio - make_interval(mins => cl.luces_antes_min) <= now() and fin + make_interval(mins => cl.luces_despues_min) > now()
    order by inicio limit 1;
    hay := found;
    if hay then
      select string_agg(coalesce(j.invitado, pr.nombre), ', ' order by j.id) into jug
      from public.reserva_jugadores j join public.profiles pr on pr.id = j.user_id where j.reserva_id = r.id;
      msg := case when r.tipo = 'bloqueo' then coalesce(nullif(r.notas, ''), cl.nombre)
                  when r.tipo = 'entrenamiento' and r.maquina_id is not null then 'Entrenamiento con ' || coalesce((select q.nombre from public.maquinas q where q.id = r.maquina_id), 'la máquina lanzabolas') ||
                       coalesce(': ' || jug, '') || '. ¡A por todas!'
                  when r.tipo = 'entrenamiento' then 'Entrenamiento con ' || coalesce((select m.nombre from public.monitores m where m.id = r.monitor_id), 'tu monitor') ||
                       coalesce(': ' || jug, '') || '. ¡A darlo todo!'
                  else replace(replace(cl.mensaje_bienvenida, '{club}', cl.nombre), '{jugadores}', coalesce(jug, '')) end;
      perform public._domotica_set(p.id, 'luces', 'on', 'auto', null);
      perform public._domotica_set(p.id, 'camaras', case when r.fin > now() then 'on' else 'off' end, 'auto', null);
      perform public._domotica_set(p.id, 'mensaje', msg, 'auto', null);
    else
      perform public._domotica_set(p.id, 'luces', 'off', 'auto', null);
      perform public._domotica_set(p.id, 'camaras', 'off', 'auto', null);
      perform public._domotica_set(p.id, 'mensaje', cl.mensaje_libre, 'auto', null);
      if e.puerta_abierta then perform public._domotica_set(p.id, 'puerta', 'cerrar', 'auto', null); end if;
    end if;
    update public.domotica_estado set reserva_id = case when hay then r.id end where pista_id = p.id;
    n := n + 1;
  end loop;
  return n;
end $$;

-- Teclado de la puerta: abre si el código es el de la partida de ahora
create or replace function public.abrir_puerta(p_pista uuid, p_codigo text)
returns boolean language plpgsql security definer set search_path = public as $$
declare cl public.clubs; ok boolean;
begin
  select c.* into cl from public.clubs c join public.pistas p on p.club_id = c.id where p.id = p_pista;
  if (select count(*) from public.domotica_log where pista_id = p_pista and accion = 'Código incorrecto' and creado > now() - interval '5 minutes') >= 5 then
    raise exception 'Demasiados intentos. Espera unos minutos o avisa al club';
  end if;
  select exists (
    select 1 from public.reservas r join public.reserva_codigos k on k.reserva_id = r.id
    where r.pista_id = p_pista and r.estado = 'confirmada' and k.codigo = trim(p_codigo)
      and r.inicio - make_interval(mins => cl.puerta_antes_min) <= now() and r.fin > now()) into ok;
  insert into public.domotica_log (club_id, pista_id, accion, detalle, origen)
  values (cl.id, p_pista, case when ok then 'Puerta abierta con código' else 'Código incorrecto' end, null, 'puerta');
  if ok then perform public._domotica_set(p_pista, 'puerta', 'abrir', 'puerta', null); end if;
  return ok;
end $$;

-- Lo que enseña el monitor de una pista (sin datos privados)
create or replace function public.monitor_pista(p_pista uuid)
returns json language plpgsql security definer set search_path = public as $$
declare o json;
begin
  perform public.domotica_tick();
  select json_build_object(
    'pista', p.nombre, 'club', c.nombre, 'mensaje', coalesce(e.mensaje, c.mensaje_libre), 'luces', coalesce(e.luces, false),
    'inicio', r.inicio, 'fin', r.fin, 'tipo', r.tipo,
    'jugadores', (select json_agg(coalesce(j.invitado, split_part(pr.nombre, ' ', 1)) order by j.id)
                  from public.reserva_jugadores j join public.profiles pr on pr.id = j.user_id where j.reserva_id = r.id),
    'siguiente', (select min(x.inicio) from public.reservas x where x.pista_id = p.id and x.estado = 'confirmada' and x.inicio > now()))
  into o
  from public.pistas p join public.clubs c on c.id = p.club_id
  left join public.domotica_estado e on e.pista_id = p.id
  left join public.reservas r on r.id = e.reserva_id
  where p.id = p_pista;
  return o;
end $$;

create or replace function public.monitor_pistas()
returns table (id uuid, nombre text, club text) language sql stable security definer set search_path = public as $$
  select p.id, p.nombre, c.nombre from public.pistas p join public.clubs c on c.id = p.club_id where p.activa order by c.nombre, p.orden, p.nombre
$$;

grant execute on function public.domotica_accion(uuid, text, text) to authenticated;
grant execute on function public.domotica_tick() to anon, authenticated;
grant execute on function public.abrir_puerta(uuid, text) to anon, authenticated;
grant execute on function public.monitor_pista(uuid) to anon, authenticated;
grant execute on function public.monitor_pistas() to anon, authenticated;
revoke execute on function public._domotica_set(uuid, text, text, text, uuid) from public, anon, authenticated;
revoke execute on function public._domotica_enviar(uuid, text, boolean, text) from public, anon, authenticated;

-- Con pg_net los aparatos reciben las órdenes; con pg_cron se revisa el horario cada minuto
do $$ begin create extension if not exists pg_net; exception when others then null; end $$;
do $$ begin
  create extension if not exists pg_cron;
  perform cron.schedule('padelgrabber-domotica', '* * * * *', 'select public.domotica_tick()');
exception when others then null; end $$;


-- =====================================================================
-- ENTRENAMIENTOS CON MONITOR (desde el MASTER)
-- El club reserva horarios de pista como entrenamiento con un monitor,
-- de una vez o repetidos cada semana, y apunta a los alumnos.
-- =====================================================================

create table if not exists public.monitores (
  id        uuid primary key default gen_random_uuid(),
  club_id   uuid not null references public.clubs(id) on delete cascade,
  nombre    text not null,
  telefono  text,
  email     text,
  user_id   uuid references public.profiles(id) on delete set null,
  color     text not null default '#2ecc71',
  activo    boolean not null default true,
  notas     text,
  creado    timestamptz not null default now()
);
alter table public.monitores enable row level security;
drop policy if exists "ver" on public.monitores;
drop policy if exists "club" on public.monitores;
create policy "ver" on public.monitores for select to authenticated using (club_id = public.mi_club());
create policy "club" on public.monitores for all to authenticated using (public.es_staff(club_id)) with check (public.es_staff(club_id));
grant select, insert, update, delete on public.monitores to authenticated;

alter table public.reservas add column if not exists monitor_id uuid references public.monitores(id) on delete set null;
do $$
declare k text;
begin
  for k in select conname from pg_constraint where conrelid = 'public.reservas'::regclass and contype = 'c' and pg_get_constraintdef(oid) like '%tipo%' loop
    execute format('alter table public.reservas drop constraint %I', k);
  end loop;
  alter table public.reservas add constraint reservas_tipo_check check (tipo in ('privada', 'abierta', 'bloqueo', 'entrenamiento'));
end $$;

-- Crea un entrenamiento (o uno por semana durante p_semanas semanas). Devuelve cuántos se crearon y qué fechas estaban ocupadas.
create or replace function public.crear_entrenamiento(p_pista uuid, p_inicio timestamptz, p_monitor uuid,
                                                      p_plazas int default 4, p_precio_alumno numeric default 0,
                                                      p_notas text default null, p_semanas int default 1)
returns json language plpgsql security definer set search_path = public as $$
declare
  c uuid; cl public.clubs; i int; ini timestamptz; ok int := 0; ocupadas text[] := '{}';
  n int := greatest(1, least(8, coalesce(p_plazas, 4)));
begin
  select club_id into c from public.pistas where id = p_pista and activa;
  if c is null then raise exception 'Esa pista no está disponible'; end if;
  if not public.es_staff(c) then raise exception 'Solo el club puede crear entrenamientos'; end if;
  if not exists (select 1 from public.monitores where id = p_monitor and club_id = c and activo) then raise exception 'Elige un monitor del club'; end if;
  select * into cl from public.clubs where id = c;
  for i in 0 .. greatest(0, least(52, coalesce(p_semanas, 1)) - 1) loop
    ini := p_inicio + make_interval(weeks => i);
    begin
      insert into public.reservas (club_id, pista_id, inicio, fin, creada_por, tipo, precio, plazas, notas, monitor_id)
      values (c, p_pista, ini, ini + make_interval(mins => cl.duracion_min), auth.uid(), 'entrenamiento',
              round(coalesce(p_precio_alumno, 0) * n, 2), n, nullif(trim(p_notas), ''), p_monitor);
      ok := ok + 1;
    exception when exclusion_violation then
      ocupadas := ocupadas || to_char(ini at time zone cl.zona, 'DD/MM HH24:MI');
    end;
  end loop;
  return json_build_object('creados', ok, 'ocupadas', ocupadas);
end $$;
grant execute on function public.crear_entrenamiento(uuid, timestamptz, uuid, int, numeric, text, int) to authenticated;


-- =====================================================================
-- SUSCRIPCIONES A MÓDULOS DE LA APP (MULTIMEDIA y ENTRENAMIENTOS)
-- Mensuales. El jugador paga con su monedero (o con tarjeta cuando haya
-- pasarela); el club puede cobrarlas en recepción, regalarlas o cancelarlas.
-- =====================================================================

alter table public.clubs add column if not exists precio_multimedia numeric(8,2) not null default 4.99;
alter table public.clubs add column if not exists precio_entrenamientos numeric(8,2) not null default 4.99;
grant update (precio_multimedia, precio_entrenamientos) on public.clubs to authenticated;

create table if not exists public.suscripciones (
  id          bigint generated always as identity primary key,
  club_id     uuid not null references public.clubs(id) on delete cascade,
  user_id     uuid not null references public.profiles(id) on delete cascade,
  modulo      text not null check (modulo in ('multimedia', 'entrenamientos')),
  desde       date not null,
  hasta       date not null,
  importe     numeric(8,2) not null default 0,
  pagado_con  text not null default 'monedero',
  creado      timestamptz not null default now(),
  creado_por  uuid
);
create index if not exists suscripciones_user_idx on public.suscripciones (user_id, modulo, hasta desc);
alter table public.suscripciones enable row level security;
drop policy if exists "ver" on public.suscripciones;
create policy "ver" on public.suscripciones for select to authenticated using (user_id = auth.uid() or public.es_staff(club_id));
grant select on public.suscripciones to authenticated;

-- Hasta qué día tiene activo un módulo el jugador (null = sin suscripción)
-- El personal del club (gestor, recepción, monitores) tiene todos los módulos sin pagar
create or replace function public.mi_suscripcion(p_modulo text)
returns date language plpgsql stable security definer set search_path = public as $$
declare c uuid; h date;
begin
  select club_id into c from public.profiles where id = auth.uid();
  if c is not null and public.es_staff(c) then return date '2099-12-31'; end if;
  select max(hasta) into h from public.suscripciones
   where user_id = auth.uid() and modulo = p_modulo and hasta >= current_date and hasta >= desde;
  return h;
end $$;

-- Suscribirse (o renovar): se suma a lo que quede. El club puede hacerlo para otro, en recepción o gratis.
create or replace function public.suscribirse(p_modulo text, p_pago text default 'monedero', p_meses int default 1, p_user uuid default null)
returns date language plpgsql security definer set search_path = public as $$
declare
  yo uuid := auth.uid(); u uuid := coalesce(p_user, auth.uid()); c uuid; cl public.clubs;
  ini date; fin date; precio numeric; n int := greatest(1, least(24, coalesce(p_meses, 1))); staff boolean;
begin
  if yo is null then raise exception 'Tienes que iniciar sesión'; end if;
  if p_modulo not in ('multimedia', 'entrenamientos') then raise exception 'Módulo no válido'; end if;
  select club_id into c from public.profiles where id = u;
  select * into cl from public.clubs where id = c;
  staff := public.es_staff(c);
  if u <> yo and not staff then raise exception 'Solo el club puede suscribir a otra persona'; end if;
  perform public._check_pago(p_pago, cl, staff);
  precio := case when p_pago = 'gratis' then 0 else n * case when p_modulo = 'multimedia' then cl.precio_multimedia else cl.precio_entrenamientos end end;
  select greatest(current_date, coalesce(max(hasta) + 1, current_date)) into ini
    from public.suscripciones where user_id = u and modulo = p_modulo and hasta >= current_date and hasta >= desde;
  fin := (ini + make_interval(months => n))::date - 1;
  if p_pago = 'monedero' and precio > 0 then
    perform public._mover_saldo(u, c, -precio, 'suscripcion',
      'Suscripción ' || p_modulo || ' hasta ' || to_char(fin, 'DD/MM/YYYY'), null, cl.permitir_saldo_negativo);
  end if;
  insert into public.suscripciones (club_id, user_id, modulo, desde, hasta, importe, pagado_con, creado_por)
  values (c, u, p_modulo, ini, fin, precio, p_pago, yo);
  return fin;
end $$;

-- El club cambia la fecha final de una suscripción o la cancela (hasta = ayer)
create or replace function public.editar_suscripcion(p_id bigint, p_hasta date)
returns void language plpgsql security definer set search_path = public as $$
declare c uuid;
begin
  select club_id into c from public.suscripciones where id = p_id;
  if not public.es_staff(c) then raise exception 'Solo el club puede cambiar suscripciones'; end if;
  update public.suscripciones set hasta = p_hasta where id = p_id;
end $$;

grant execute on function public.mi_suscripcion(text) to authenticated;
grant execute on function public.suscribirse(text, text, int, uuid) to authenticated;
grant execute on function public.editar_suscripcion(bigint, date) to authenticated;


-- =====================================================================
-- CONTRATAR UN ENTRENAMIENTO (jugador): con monitor o con máquina lanzabolas
-- Precio = turno de pista + precio del monitor o de la máquina.
-- =====================================================================

alter table public.monitores add column if not exists precio numeric(8,2) not null default 20;

create table if not exists public.maquinas (
  id       uuid primary key default gen_random_uuid(),
  club_id  uuid not null references public.clubs(id) on delete cascade,
  nombre   text not null,
  precio   numeric(8,2) not null default 10,
  activa   boolean not null default true,
  notas    text,
  creado   timestamptz not null default now()
);
alter table public.maquinas enable row level security;
drop policy if exists "ver" on public.maquinas;
drop policy if exists "club" on public.maquinas;
create policy "ver" on public.maquinas for select to authenticated using (club_id = public.mi_club());
create policy "club" on public.maquinas for all to authenticated using (public.es_staff(club_id)) with check (public.es_staff(club_id));
grant select, insert, update, delete on public.maquinas to authenticated;
insert into public.maquinas (club_id, nombre)
select c.id, 'Máquina lanzabolas' from public.clubs c where not exists (select 1 from public.maquinas m where m.club_id = c.id);

alter table public.reservas add column if not exists maquina_id uuid references public.maquinas(id) on delete set null;
alter table public.reservas add column if not exists con_analisis boolean not null default false;
alter table public.clubs add column if not exists precio_analisis numeric(8,2) not null default 5;
grant update (precio_analisis) on public.clubs to authenticated;

-- ¿Está libre ese monitor o esa máquina en ese rato?
create or replace function public._recurso_libre(p_monitor uuid, p_maquina uuid, p_ini timestamptz, p_fin timestamptz, p_excepto uuid default null)
returns boolean language sql stable security definer set search_path = public as $$
  select not exists (
    select 1 from public.reservas r
    where r.estado = 'confirmada' and r.id is distinct from p_excepto and r.inicio < p_fin and r.fin > p_ini
      and ((p_monitor is not null and r.monitor_id = p_monitor) or (p_maquina is not null and r.maquina_id = p_maquina)))
$$;

drop function if exists public.contratar_entrenamiento(uuid, timestamptz, uuid, uuid, int, text[], text);
create or replace function public.contratar_entrenamiento(p_pista uuid, p_inicio timestamptz, p_monitor uuid default null,
       p_maquina uuid default null, p_plazas int default 1, p_invitados text[] default null, p_pago text default 'monedero',
       p_analisis boolean default false)
returns uuid language plpgsql security definer set search_path = public as $$
declare
  yo uuid := auth.uid(); c uuid; cl public.clubs; r public.reservas; f timestamptz; pista numeric; extra numeric; total numeric;
  n int := greatest(1, least(4, coalesce(p_plazas, 1))); conc text; quien text;
begin
  if yo is null then raise exception 'Tienes que iniciar sesión'; end if;
  if (p_monitor is null) = (p_maquina is null) then raise exception 'Elige un monitor o una máquina'; end if;
  if p_pago not in ('monedero', 'recepcion') then raise exception 'Paga con tu monedero o en recepción'; end if;
  select club_id into c from public.pistas where id = p_pista and activa;
  if c is null then raise exception 'Esa pista no está disponible'; end if;
  if c <> public.mi_club() then raise exception 'Esa pista no es de tu club'; end if;
  select * into cl from public.clubs where id = c;
  if p_inicio < now() - interval '5 minutes' then raise exception 'Esa hora ya ha pasado'; end if;
  f := p_inicio + make_interval(mins => cl.duracion_min);
  if p_monitor is not null then
    select precio, nombre into extra, quien from public.monitores where id = p_monitor and club_id = c and activo;
    if not found then raise exception 'Ese monitor no está disponible'; end if;
  else
    select precio, nombre into extra, quien from public.maquinas where id = p_maquina and club_id = c and activa;
    if not found then raise exception 'Esa máquina no está disponible'; end if;
  end if;
  if not public._recurso_libre(p_monitor, p_maquina, p_inicio, f) then
    raise exception '% ya tiene un entrenamiento a esa hora', quien;
  end if;
  pista := public.precio_turno(c, p_inicio, public.es_socio(yo, c));
  total := pista + extra + case when coalesce(p_analisis, false) then cl.precio_analisis else 0 end;
  begin
    insert into public.reservas (club_id, pista_id, inicio, fin, creada_por, tipo, precio, plazas, notas, monitor_id, maquina_id, con_analisis)
    values (c, p_pista, p_inicio, f, yo, 'entrenamiento', total, n,
            'Contratado por el jugador' || case when coalesce(p_analisis, false) then ' · con análisis biomecánico' else '' end,
            p_monitor, p_maquina, coalesce(p_analisis, false))
    returning * into r;
  exception when exclusion_violation then
    raise exception 'Esa pista ya está reservada a esa hora';
  end;
  conc := 'Entrenamiento con ' || quien || case when coalesce(p_analisis, false) then ' + análisis' else '' end || ' ' || to_char(p_inicio at time zone cl.zona, 'DD/MM HH24:MI');
  perform public._cobrar(yo, c, total, p_pago, r.id, conc);
  insert into public.reserva_jugadores (reserva_id, user_id, importe, pagado_con)
  values (r.id, yo, case when p_pago = 'recepcion' then 0 else total end, p_pago);
  if n > 1 then perform public._ocupar(r, yo, n - 1, 'incluido', p_invitados, false, 0, conc); end if;
  return r.id;
end $$;
grant execute on function public.contratar_entrenamiento(uuid, timestamptz, uuid, uuid, int, text[], text, boolean) to authenticated;

-- El club también puede crear entrenamientos con máquina
drop function if exists public.crear_entrenamiento(uuid, timestamptz, uuid, int, numeric, text, int);
create or replace function public.crear_entrenamiento(p_pista uuid, p_inicio timestamptz, p_monitor uuid default null,
                                                      p_plazas int default 4, p_precio_alumno numeric default 0,
                                                      p_notas text default null, p_semanas int default 1, p_maquina uuid default null)
returns json language plpgsql security definer set search_path = public as $$
declare
  c uuid; cl public.clubs; i int; ini timestamptz; ok int := 0; ocupadas text[] := '{}';
  n int := greatest(1, least(8, coalesce(p_plazas, 4)));
begin
  select club_id into c from public.pistas where id = p_pista and activa;
  if c is null then raise exception 'Esa pista no está disponible'; end if;
  if not public.es_staff(c) then raise exception 'Solo el club puede crear entrenamientos'; end if;
  if p_monitor is null and p_maquina is null then raise exception 'Elige un monitor o una máquina'; end if;
  if p_monitor is not null and not exists (select 1 from public.monitores where id = p_monitor and club_id = c and activo) then raise exception 'Elige un monitor del club'; end if;
  if p_maquina is not null and not exists (select 1 from public.maquinas where id = p_maquina and club_id = c and activa) then raise exception 'Elige una máquina del club'; end if;
  select * into cl from public.clubs where id = c;
  for i in 0 .. greatest(0, least(52, coalesce(p_semanas, 1)) - 1) loop
    ini := p_inicio + make_interval(weeks => i);
    if not public._recurso_libre(p_monitor, p_maquina, ini, ini + make_interval(mins => cl.duracion_min)) then
      ocupadas := ocupadas || to_char(ini at time zone cl.zona, 'DD/MM HH24:MI'); continue;
    end if;
    begin
      insert into public.reservas (club_id, pista_id, inicio, fin, creada_por, tipo, precio, plazas, notas, monitor_id, maquina_id)
      values (c, p_pista, ini, ini + make_interval(mins => cl.duracion_min), auth.uid(), 'entrenamiento',
              round(coalesce(p_precio_alumno, 0) * n, 2), n, nullif(trim(p_notas), ''), p_monitor, p_maquina);
      ok := ok + 1;
    exception when exclusion_violation then
      ocupadas := ocupadas || to_char(ini at time zone cl.zona, 'DD/MM HH24:MI');
    end;
  end loop;
  return json_build_object('creados', ok, 'ocupadas', ocupadas);
end $$;
grant execute on function public.crear_entrenamiento(uuid, timestamptz, uuid, int, numeric, text, int, uuid) to authenticated;

-- Que la API vea al momento las funciones nuevas
notify pgrst, 'reload schema';

-- ================================================================ RECARGAS DE SALDO DESDE LA APP
-- El jugador pide recargar desde la app. Según el club:
--   aprobar  → queda pendiente y el club la aprueba (al cobrarla en recepción o comprobar el pago)
--   directa  → se carga al momento (modo pruebas: aún no hay pasarela, no se cobra nada)
--   no       → no se puede recargar desde la app
alter table public.clubs add column if not exists recargas_app text not null default 'aprobar';
do $$ begin
  if not exists (select 1 from pg_constraint where conname = 'clubs_recargas_app_chk') then
    alter table public.clubs add constraint clubs_recargas_app_chk check (recargas_app in ('aprobar', 'directa', 'no'));
  end if;
end $$;

create table if not exists public.recargas_app (
  id           uuid primary key default gen_random_uuid(),
  club_id      uuid not null references public.clubs(id) on delete cascade,
  user_id      uuid not null references public.profiles(id) on delete cascade,
  importe      numeric(10,2) not null check (importe > 0),
  metodo       text not null default 'tarjeta',
  estado       text not null default 'pendiente' check (estado in ('pendiente', 'aprobada', 'rechazada')),
  nota         text,
  creado       timestamptz not null default now(),
  resuelto     timestamptz,
  resuelto_por uuid references public.profiles(id) on delete set null
);
create index if not exists recargas_app_club_idx on public.recargas_app (club_id, estado, creado desc);
alter table public.recargas_app enable row level security;
drop policy if exists recargas_app_ver on public.recargas_app;
create policy recargas_app_ver on public.recargas_app for select
  using (user_id = auth.uid() or public.es_staff(club_id));
grant select on public.recargas_app to authenticated;

create or replace function public._metodo_recarga(m text) returns text
language sql immutable as $$
  select case m when 'tarjeta' then 'tarjeta' when 'bizum' then 'Bizum' when 'google_pay' then 'Google Pay'
                when 'recepcion' then 'en recepción' else m end
$$;

create or replace function public.solicitar_recarga(p_importe numeric, p_metodo text default 'tarjeta')
returns json language plpgsql security definer set search_path = public as $$
declare
  u uuid := auth.uid();
  c uuid;
  cl public.clubs;
  m text := coalesce(nullif(p_metodo, ''), 'tarjeta');
  s numeric;
  nid uuid;
  nombre text;
begin
  if u is null then raise exception 'Entra con tu cuenta para recargar'; end if;
  select club_id, p.nombre into c, nombre from public.profiles p where p.id = u;
  select * into cl from public.clubs where id = c;
  if not found then raise exception 'No perteneces a ningún club'; end if;
  if p_importe is null or p_importe < 5 or p_importe > 500 then raise exception 'La recarga tiene que ser de 5 € a 500 €'; end if;
  if m not in ('tarjeta', 'bizum', 'google_pay', 'recepcion') then m := 'tarjeta'; end if;
  if cl.recargas_app = 'no' then raise exception 'El club no permite recargar desde la app: paga en recepción'; end if;
  if (select count(*) from public.recargas_app where user_id = u and estado = 'pendiente') >= 3 then
    raise exception 'Ya tienes 3 recargas pendientes: espera a que el club las confirme';
  end if;

  if cl.recargas_app = 'directa' and m <> 'recepcion' then
    s := public._mover_saldo(u, c, round(p_importe, 2), 'recarga',
                             'Recarga desde la app (' || public._metodo_recarga(m) || ', pago de prueba)', null, true);
    insert into public.recargas_app (club_id, user_id, importe, metodo, estado, resuelto)
    values (c, u, round(p_importe, 2), m, 'aprobada', now());
    return json_build_object('estado', 'aprobada', 'saldo', s);
  end if;

  insert into public.recargas_app (club_id, user_id, importe, metodo)
  values (c, u, round(p_importe, 2), m) returning id into nid;
  perform public._avisar(c, u, null, 'Recarga de saldo',
    coalesce(nombre, 'Un jugador') || ' quiere recargar ' || to_char(round(p_importe, 2), 'FM999990.00') || ' € (' ||
    public._metodo_recarga(m) || '). Apruébala en el MASTER: Pagos.');
  select saldo into s from public.monederos where user_id = u and club_id = c;
  return json_build_object('estado', 'pendiente', 'saldo', coalesce(s, 0), 'id', nid);
end $$;

create or replace function public.resolver_recarga(p_id uuid, p_aprobar boolean, p_nota text default null)
returns numeric language plpgsql security definer set search_path = public as $$
declare r public.recargas_app; s numeric;
begin
  select * into r from public.recargas_app where id = p_id for update;
  if not found then raise exception 'No existe esa recarga'; end if;
  if not public.es_staff(r.club_id) then raise exception 'Solo el club puede aprobar recargas'; end if;
  if r.estado <> 'pendiente' then raise exception 'Esa recarga ya está resuelta'; end if;
  if p_aprobar then
    s := public._mover_saldo(r.user_id, r.club_id, r.importe, 'recarga',
                             'Recarga desde la app (' || public._metodo_recarga(r.metodo) || ')', null, true);
    update public.recargas_app set estado = 'aprobada', resuelto = now(), resuelto_por = auth.uid(), nota = nullif(p_nota, '') where id = p_id;
    perform public._avisar(r.club_id, auth.uid(), r.user_id, 'Recarga hecha',
      'Te hemos cargado ' || to_char(r.importe, 'FM999990.00') || ' €. Tu saldo ahora es ' || to_char(s, 'FM999990.00') || ' €.');
  else
    update public.recargas_app set estado = 'rechazada', resuelto = now(), resuelto_por = auth.uid(), nota = nullif(p_nota, '') where id = p_id;
    perform public._avisar(r.club_id, auth.uid(), r.user_id, 'Recarga no aprobada',
      'Tu recarga de ' || to_char(r.importe, 'FM999990.00') || ' € no se ha aprobado.' || coalesce(' Motivo: ' || nullif(p_nota, ''), ''));
    select saldo into s from public.monederos where user_id = r.user_id and club_id = r.club_id;
  end if;
  return coalesce(s, 0);
end $$;

revoke execute on function public.solicitar_recarga(numeric, text) from public, anon;
revoke execute on function public.resolver_recarga(uuid, boolean, text) from public, anon;
grant execute on function public.solicitar_recarga(numeric, text) to authenticated;
grant execute on function public.resolver_recarga(uuid, boolean, text) to authenticated;

notify pgrst, 'reload schema';

-- ================================================================ PAGOS CON TARJETA DE PRUEBA
-- Mientras no haya pasarela, el club decide si los pagos con tarjeta, Bizum o Google Pay de la app
-- se dan por buenos (modo pruebas: no se cobra nada) o no se permiten.
alter table public.clubs add column if not exists pagos_prueba boolean not null default true;

create or replace function public._check_pago(p_pago text, cl public.clubs, staff boolean)
returns void language plpgsql stable as $$
begin
  if p_pago = 'monedero' then return; end if;
  if p_pago in ('recepcion', 'gratis') then
    if not staff then raise exception 'Paga con tu saldo o con tarjeta'; end if;
    return;
  end if;
  if p_pago in ('tarjeta', 'bizum', 'google_pay') then
    if not coalesce(cl.pagos_prueba, false) then
      raise exception 'El pago con tarjeta aún no está disponible: paga con tu saldo o en recepción';
    end if;
    return;
  end if;
  raise exception 'Forma de pago no válida';
end $$;

notify pgrst, 'reload schema';

-- ================================================================ TORNEOS
-- Torneos del club por categorías de nivel, con inscripción de parejas desde la app o el MASTER,
-- cuadro de cruces (eliminatoria con cabezas de serie por nivel) y resultados que avanzan solos.
create table if not exists public.torneos (
  id               uuid primary key default gen_random_uuid(),
  club_id          uuid not null references public.clubs(id) on delete cascade,
  nombre           text not null,
  descripcion      text not null default '',
  fecha_inicio     date not null,
  fecha_fin        date not null,
  inscripcion_hasta date,
  precio_pareja    numeric(10,2) not null default 0,
  premios          text not null default '',
  estado           text not null default 'borrador' check (estado in ('borrador', 'inscripcion', 'en_juego', 'terminado')),
  creado           timestamptz not null default now()
);
create table if not exists public.torneo_categorias (
  id          uuid primary key default gen_random_uuid(),
  torneo_id   uuid not null references public.torneos(id) on delete cascade,
  club_id     uuid not null references public.clubs(id) on delete cascade,
  nombre      text not null,
  nivel_min   numeric(4,2) not null default 0,
  nivel_max   numeric(4,2) not null default 9,
  max_parejas int not null default 16 check (max_parejas between 2 and 64),
  orden       int not null default 0
);
create table if not exists public.torneo_parejas (
  id           uuid primary key default gen_random_uuid(),
  torneo_id    uuid not null references public.torneos(id) on delete cascade,
  categoria_id uuid not null references public.torneo_categorias(id) on delete cascade,
  club_id      uuid not null references public.clubs(id) on delete cascade,
  jugador1     uuid not null references public.profiles(id) on delete cascade,
  jugador2     uuid references public.profiles(id) on delete set null,
  invitado     text,
  nombre       text not null,
  nivel        numeric(4,2) not null default 0,
  pagado       boolean not null default false,
  creado       timestamptz not null default now()
);
create table if not exists public.torneo_partidos (
  id           uuid primary key default gen_random_uuid(),
  torneo_id    uuid not null references public.torneos(id) on delete cascade,
  categoria_id uuid not null references public.torneo_categorias(id) on delete cascade,
  club_id      uuid not null references public.clubs(id) on delete cascade,
  ronda        int not null,          -- 1 = primera ronda … la última es la final
  orden        int not null,          -- posición dentro de la ronda (0, 1, 2…)
  pareja_a     uuid references public.torneo_parejas(id) on delete set null,
  pareja_b     uuid references public.torneo_parejas(id) on delete set null,
  ganador      uuid references public.torneo_parejas(id) on delete set null,
  resultado    text,
  pista_id     uuid references public.pistas(id) on delete set null,
  inicio       timestamptz,
  unique (categoria_id, ronda, orden)
);
create index if not exists torneo_parejas_cat_idx on public.torneo_parejas (categoria_id);
create index if not exists torneo_partidos_cat_idx on public.torneo_partidos (categoria_id, ronda, orden);

-- Las noticias pueden ser un cartel destacado (por ejemplo, el anuncio de un torneo)
alter table public.noticias add column if not exists destacada boolean not null default false;
alter table public.noticias add column if not exists torneo_id uuid references public.torneos(id) on delete set null;
alter table public.noticias add column if not exists estilo text;

alter table public.torneos enable row level security;
alter table public.torneo_categorias enable row level security;
alter table public.torneo_parejas enable row level security;
alter table public.torneo_partidos enable row level security;
do $$ declare t text; begin
  foreach t in array array['torneos', 'torneo_categorias', 'torneo_parejas', 'torneo_partidos'] loop
    execute format('drop policy if exists "ver" on public.%I', t);
    execute format('drop policy if exists "club" on public.%I', t);
    execute format('create policy "club" on public.%I for all to authenticated using (public.es_staff(club_id)) with check (public.es_staff(club_id))', t);
  end loop;
end $$;
create policy "ver" on public.torneos for select to authenticated using (club_id = public.mi_club() and estado <> 'borrador');
create policy "ver" on public.torneo_categorias for select to authenticated using (club_id = public.mi_club());
create policy "ver" on public.torneo_parejas for select to authenticated using (club_id = public.mi_club());
create policy "ver" on public.torneo_partidos for select to authenticated using (club_id = public.mi_club());
grant select, insert, update, delete on public.torneos, public.torneo_categorias, public.torneo_parejas, public.torneo_partidos to authenticated;

-- Inscribir una pareja. Un jugador se apunta él (con un compañero del club o un invitado);
-- el club puede apuntar a cualquiera. El nivel de la pareja es la media y tiene que caber en la categoría.
create or replace function public.inscribir_torneo(p_categoria uuid, p_companero uuid default null, p_invitado text default null,
                                                   p_pago text default 'recepcion', p_jugador uuid default null)
returns uuid language plpgsql security definer set search_path = public as $$
declare
  yo uuid := auth.uid();
  cat public.torneo_categorias;
  tor public.torneos;
  cl public.clubs;
  staff boolean;
  j1 uuid; n1 numeric; nom1 text; n2 numeric; nom2 text;
  niv numeric; nid uuid; pagado boolean := false;
begin
  select * into cat from public.torneo_categorias where id = p_categoria;
  if not found then raise exception 'No existe esa categoría'; end if;
  select * into tor from public.torneos where id = cat.torneo_id;
  select * into cl from public.clubs where id = tor.club_id;
  staff := public.es_staff(tor.club_id);
  j1 := case when staff and p_jugador is not null then p_jugador else yo end;
  if j1 is null then raise exception 'Entra con tu cuenta para inscribirte'; end if;
  if not staff then
    if tor.estado <> 'inscripcion' then raise exception 'La inscripción de este torneo no está abierta'; end if;
    if tor.inscripcion_hasta is not null and current_date > tor.inscripcion_hasta then raise exception 'La inscripción ya está cerrada'; end if;
    if (select club_id from public.profiles where id = yo) <> tor.club_id then raise exception 'Este torneo es de otro club'; end if;
  end if;
  if p_companero is null and coalesce(trim(p_invitado), '') = '' then raise exception 'Elige a tu compañero o escribe su nombre'; end if;
  if p_companero = j1 then raise exception 'Tu compañero tiene que ser otra persona'; end if;
  if exists (select 1 from public.torneo_parejas where torneo_id = tor.id and (jugador1 in (j1, p_companero) or jugador2 in (j1, p_companero))) then
    raise exception 'Uno de los dos ya está inscrito en este torneo';
  end if;
  if (select count(*) from public.torneo_parejas where categoria_id = cat.id) >= cat.max_parejas then
    raise exception 'La categoría % ya está completa', cat.nombre;
  end if;
  select nivel, nombre into n1, nom1 from public.profiles where id = j1;
  if p_companero is not null then
    select nivel, nombre into n2, nom2 from public.profiles where id = p_companero;
    if not found then raise exception 'No encuentro a tu compañero'; end if;
  else
    n2 := n1; nom2 := trim(p_invitado);
  end if;
  niv := round((coalesce(n1, 0) + coalesce(n2, 0)) / 2, 2);
  if not staff and (niv < cat.nivel_min or niv > cat.nivel_max) then
    raise exception 'El nivel de la pareja (%) no entra en la categoría % (de % a %)', niv, cat.nombre, cat.nivel_min, cat.nivel_max;
  end if;
  if p_pago = 'monedero' and tor.precio_pareja > 0 then
    perform public._mover_saldo(j1, tor.club_id, -tor.precio_pareja, 'torneo', 'Inscripción ' || tor.nombre, null, cl.permitir_saldo_negativo);
    pagado := true;
  elsif p_pago in ('tarjeta', 'bizum', 'google_pay') then
    perform public._check_pago(p_pago, cl, staff);
    pagado := true;
  elsif p_pago = 'gratis' and staff then
    pagado := true;
  elsif p_pago not in ('recepcion', 'monedero', 'gratis') then
    raise exception 'Forma de pago no válida';
  end if;
  insert into public.torneo_parejas (torneo_id, categoria_id, club_id, jugador1, jugador2, invitado, nombre, nivel, pagado)
  values (tor.id, cat.id, tor.club_id, j1, p_companero, nullif(trim(coalesce(p_invitado, '')), ''),
          split_part(nom1, ' ', 1) || ' / ' || split_part(coalesce(nom2, '?'), ' ', 1), niv, pagado)
  returning id into nid;
  return nid;
end $$;

-- Borrarse (el jugador, antes de que haya cuadro) o quitar una pareja (el club)
create or replace function public.borrar_inscripcion(p_pareja uuid)
returns void language plpgsql security definer set search_path = public as $$
declare pr public.torneo_parejas; tor public.torneos;
begin
  select * into pr from public.torneo_parejas where id = p_pareja;
  if not found then return; end if;
  select * into tor from public.torneos where id = pr.torneo_id;
  if not public.es_staff(pr.club_id) then
    if auth.uid() not in (pr.jugador1, coalesce(pr.jugador2, pr.jugador1)) then raise exception 'No es tu inscripción'; end if;
    if exists (select 1 from public.torneo_partidos where categoria_id = pr.categoria_id) then raise exception 'El cuadro ya está hecho: habla con el club'; end if;
    if pr.pagado and tor.precio_pareja > 0 then
      perform public._mover_saldo(pr.jugador1, pr.club_id, tor.precio_pareja, 'torneo', 'Devolución inscripción ' || tor.nombre, null, true);
    end if;
  end if;
  delete from public.torneo_parejas where id = p_pareja;
end $$;

-- Pasa el ganador de un partido al siguiente cruce (y así hasta donde haga falta con los "byes")
create or replace function public._torneo_avanzar(p_partido uuid)
returns void language plpgsql security definer set search_path = public as $$
declare m public.torneo_partidos; nxt uuid;
begin
  select * into m from public.torneo_partidos where id = p_partido;
  select id into nxt from public.torneo_partidos where categoria_id = m.categoria_id and ronda = m.ronda + 1 and orden = m.orden / 2;
  if nxt is null then return; end if;
  if m.orden % 2 = 0 then update public.torneo_partidos set pareja_a = m.ganador where id = nxt;
  else update public.torneo_partidos set pareja_b = m.ganador where id = nxt; end if;
end $$;

-- Genera el cuadro de una categoría: cabezas de serie por nivel, huecos ("byes") para los mejores
create or replace function public.generar_cuadro(p_categoria uuid)
returns int language plpgsql security definer set search_path = public as $$
declare
  cat public.torneo_categorias;
  ids uuid[]; n int; size int := 2; rondas int := 1; ord int[] := array[1]; nuevo int[]; s int; i int; r int;
  a uuid; b uuid; mid uuid;
begin
  select * into cat from public.torneo_categorias where id = p_categoria;
  if not found then raise exception 'No existe esa categoría'; end if;
  if not public.es_staff(cat.club_id) then raise exception 'Solo el club puede hacer el cuadro'; end if;
  if exists (select 1 from public.torneo_partidos where categoria_id = cat.id and ganador is not null and resultado is not null and resultado <> 'pasa directo') then
    raise exception 'Ya hay resultados en esta categoría: no se puede rehacer el cuadro';
  end if;
  select array_agg(id order by nivel desc, creado) into ids from public.torneo_parejas where categoria_id = cat.id;
  n := coalesce(array_length(ids, 1), 0);
  if n < 2 then raise exception 'Hacen falta al menos 2 parejas en %', cat.nombre; end if;
  while size < n loop size := size * 2; rondas := rondas + 1; end loop;
  -- Orden clásico de cabezas de serie: 1-8, 4-5, 2-7, 3-6…
  while array_length(ord, 1) < size loop
    nuevo := array[]::int[];
    foreach s in array ord loop nuevo := nuevo || s || (2 * array_length(ord, 1) + 1 - s); end loop;
    ord := nuevo;
  end loop;
  delete from public.torneo_partidos where categoria_id = cat.id;
  for r in 1..rondas loop
    for i in 0..(size / (2 ^ r))::int - 1 loop
      if r = 1 then
        a := case when ord[2 * i + 1] <= n then ids[ord[2 * i + 1]] end;
        b := case when ord[2 * i + 2] <= n then ids[ord[2 * i + 2]] end;
      else a := null; b := null; end if;
      insert into public.torneo_partidos (torneo_id, categoria_id, club_id, ronda, orden, pareja_a, pareja_b)
      values (cat.torneo_id, cat.id, cat.club_id, r, i, a, b);
    end loop;
  end loop;
  -- Pases directos en primera ronda
  for mid in select id from public.torneo_partidos where categoria_id = cat.id and ronda = 1 and (pareja_a is null or pareja_b is null) loop
    update public.torneo_partidos set ganador = coalesce(pareja_a, pareja_b), resultado = 'pasa directo' where id = mid;
    perform public._torneo_avanzar(mid);
  end loop;
  return n;
end $$;

-- Resultado de un cruce: el ganador pasa a la siguiente ronda
create or replace function public.resultado_torneo(p_partido uuid, p_ganador text, p_resultado text default null)
returns void language plpgsql security definer set search_path = public as $$
declare m public.torneo_partidos; g uuid; nxt public.torneo_partidos;
begin
  select * into m from public.torneo_partidos where id = p_partido for update;
  if not found then raise exception 'No existe ese partido'; end if;
  if not public.es_staff(m.club_id) then raise exception 'Solo el club apunta los resultados del torneo'; end if;
  if m.pareja_a is null or m.pareja_b is null then raise exception 'Todavía no están las dos parejas de este cruce'; end if;
  g := case upper(p_ganador) when 'A' then m.pareja_a when 'B' then m.pareja_b end;
  if g is null then raise exception 'Indica quién ha ganado'; end if;
  select * into nxt from public.torneo_partidos where categoria_id = m.categoria_id and ronda = m.ronda + 1 and orden = m.orden / 2;
  if found and nxt.ganador is not null and nxt.resultado is not null and m.ganador is distinct from g then
    raise exception 'La siguiente ronda ya se ha jugado: corrige primero ese resultado';
  end if;
  update public.torneo_partidos set ganador = g, resultado = nullif(trim(coalesce(p_resultado, '')), '') where id = p_partido;
  perform public._torneo_avanzar(p_partido);
end $$;

revoke execute on function public.inscribir_torneo(uuid, uuid, text, text, uuid) from public, anon;
revoke execute on function public.borrar_inscripcion(uuid) from public, anon;
revoke execute on function public.generar_cuadro(uuid) from public, anon;
revoke execute on function public.resultado_torneo(uuid, text, text) from public, anon;
revoke execute on function public._torneo_avanzar(uuid) from public, anon, authenticated;
grant execute on function public.inscribir_torneo(uuid, uuid, text, text, uuid) to authenticated;
grant execute on function public.borrar_inscripcion(uuid) to authenticated;
grant execute on function public.generar_cuadro(uuid) to authenticated;
grant execute on function public.resultado_torneo(uuid, text, text) to authenticated;

notify pgrst, 'reload schema';

-- ---------------------------------------------------------------- USUARIOS DEL MASTER
-- Como mucho max_gestores cuentas con acceso al MASTER (administración + recepción), 3 por defecto.

alter table public.clubs add column if not exists max_gestores int not null default 3;

create or replace function public._gestores(c uuid) returns int
language sql stable security definer set search_path = public as $$
  select count(*)::int from public.profiles where club_id = c and rol in ('admin', 'recepcion')
$$;

-- Plazas: usadas, máximo y las que quedan
create or replace function public.plazas_gestion()
returns table (usados int, maximo int, quedan int)
language plpgsql security definer set search_path = public as $$
declare c uuid := public.mi_club(); m int;
begin
  if not public.es_staff(c) then raise exception 'Solo el club'; end if;
  select max_gestores into m from public.clubs where id = c;
  return query select public._gestores(c), m, greatest(0, m - public._gestores(c));
end $$;

-- Lista de usuarios del MASTER
create or replace function public.usuarios_gestion()
returns table (id uuid, nombre text, email text, rol text, creado timestamptz)
language plpgsql security definer set search_path = public as $$
declare c uuid := public.mi_club();
begin
  if not public.es_staff(c) then raise exception 'Solo el club'; end if;
  return query select p.id, p.nombre, coalesce(p.email, u.email::text), p.rol, p.creado
    from public.profiles p left join auth.users u on u.id = p.id
    where p.club_id = c and p.rol in ('admin', 'recepcion') order by p.creado;
end $$;

-- Cambiar rol (con el tope de usuarios del MASTER)
create or replace function public.cambiar_rol(p_user uuid, p_rol text)
returns void language plpgsql security definer set search_path = public as $$
declare c uuid; antes text; m int;
begin
  select club_id, rol into c, antes from public.profiles where id = p_user;
  if not public.es_admin(c) then raise exception 'Solo la administración puede cambiar roles'; end if;
  if p_rol not in ('jugador', 'recepcion', 'admin') then raise exception 'Rol no válido'; end if;
  if p_user = auth.uid() and p_rol <> 'admin' then raise exception 'No puedes quitarte a ti el rol de administración'; end if;
  if antes = 'jugador' and p_rol in ('admin', 'recepcion') then
    select max_gestores into m from public.clubs where id = c;
    if public._gestores(c) >= m then
      raise exception 'Ya hay % usuarios del MASTER (el máximo): quita uno para añadir otro', m;
    end if;
  end if;
  update public.profiles set rol = p_rol where id = p_user;
end $$;

-- Dar acceso al MASTER a una cuenta por su correo. Devuelve las plazas que quedan.
create or replace function public.dar_rol_gestion(p_email text, p_rol text)
returns int language plpgsql security definer set search_path = public as $$
declare c uuid := public.mi_club(); u uuid; m int;
begin
  if not public.es_admin(c) then raise exception 'Solo la administración puede añadir usuarios'; end if;
  if p_rol not in ('recepcion', 'admin') then raise exception 'Rol no válido'; end if;
  select p.id into u from public.profiles p left join auth.users au on au.id = p.id
   where p.club_id = c and lower(coalesce(au.email, p.email)) = lower(trim(p_email)) limit 1;
  if u is null then raise exception 'Ese correo todavía no tiene cuenta en el club'; end if;
  perform public.cambiar_rol(u, p_rol);
  select max_gestores into m from public.clubs where id = c;
  return greatest(0, m - public._gestores(c));
end $$;

revoke execute on function public._gestores(uuid) from public, anon, authenticated;
grant execute on function public.plazas_gestion() to authenticated;
grant execute on function public.usuarios_gestion() to authenticated;
grant execute on function public.dar_rol_gestion(text, text) to authenticated;

-- ---------------------------------------------------------------- BIOMECÁNICA EN EL CLUB
-- Las sesiones de biomecánica que se hacen con la app se suben al club: las ve quien la grabó y todo el MASTER.
-- Las fotos de cada golpe van a un almacén privado (biomecanica/<usuario>/<sesión>/<n>.jpg).

create table if not exists public.biomecanica (
  id         uuid primary key default gen_random_uuid(),
  club_id    uuid not null references public.clubs(id) on delete cascade,
  user_id    uuid not null default auth.uid() references public.profiles(id) on delete cascade,
  local_id   bigint not null,
  alumno     text not null default '',
  alumno_id  text,
  fecha      timestamptz not null,
  origen     text not null default 'directo',
  nota       numeric(3,1),
  golpes     int not null default 0,
  informe    jsonb not null default '{}'::jsonb,
  datos      jsonb not null default '[]'::jsonb,
  creado     timestamptz not null default now(),
  unique (user_id, local_id)
);
create index if not exists biomecanica_club_idx on public.biomecanica (club_id, fecha desc);
alter table public.biomecanica enable row level security;
drop policy if exists "mias" on public.biomecanica;
drop policy if exists "club" on public.biomecanica;
create policy "mias" on public.biomecanica for all to authenticated
  using (user_id = auth.uid()) with check (user_id = auth.uid() and club_id = public.mi_club());
create policy "club" on public.biomecanica for all to authenticated
  using (public.es_staff(club_id)) with check (public.es_staff(club_id));
grant select, insert, update, delete on public.biomecanica to authenticated;

insert into storage.buckets (id, name, public) values ('biomecanica', 'biomecanica', false)
on conflict (id) do update set public = false;
drop policy if exists "bio subir"      on storage.objects;
drop policy if exists "bio actualizar" on storage.objects;
drop policy if exists "bio leer"       on storage.objects;
create policy "bio subir" on storage.objects for insert to authenticated
  with check (bucket_id = 'biomecanica' and (storage.foldername(name))[1] = auth.uid()::text);
create policy "bio actualizar" on storage.objects for update to authenticated
  using (bucket_id = 'biomecanica' and (storage.foldername(name))[1] = auth.uid()::text)
  with check (bucket_id = 'biomecanica' and (storage.foldername(name))[1] = auth.uid()::text);
create policy "bio leer" on storage.objects for select to authenticated
  using (bucket_id = 'biomecanica' and ((storage.foldername(name))[1] = auth.uid()::text or public.es_staff(public.mi_club())));
