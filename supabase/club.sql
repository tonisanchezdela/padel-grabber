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
  if p_pago = 'recepcion' and not public.es_staff(b.club_id) then raise exception 'Paga con tu monedero o en recepción'; end if;
  select * into cl from public.clubs where id = b.club_id;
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
  if p_pago = 'recepcion' and not public.es_staff(q.club_id) then raise exception 'Paga con tu monedero o en recepción'; end if;
  select * into cl from public.clubs where id = q.club_id;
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
  if p_tipo is not null and p_tipo not in ('privada', 'abierta', 'bloqueo') then raise exception 'Tipo no válido'; end if;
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

-- Que la API vea al momento las funciones nuevas
notify pgrst, 'reload schema';
