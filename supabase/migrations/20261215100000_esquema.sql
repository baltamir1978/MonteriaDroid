-- Montería: esquema inicial (0.1).
--
-- Todo lo que hace la app pasa por aquí: las tablas sólo se leen con reglas de acceso (RLS) y
-- se cambian con funciones (RPC) que comprueban el rol de quien llama. Las posiciones en directo
-- no se guardan: van por canales privados de Realtime (`pos:<cacería>:<rol>`) y quién puede
-- escuchar cada uno lo decide la tabla `visibilidad` de la cacería. Ver CLAUDE.md.

-- ---------------------------------------------------------------------------------------------
-- Catálogos: se pueden ampliar sin tocar la app (la app los lee y los enseña tal cual).
-- ---------------------------------------------------------------------------------------------

create table public.roles (
    id             text primary key check (id ~ '^[a-z_]{1,30}$'),
    nombre         text not null,
    orden          int  not null default 0,
    -- Puede tocar puestos, lindes y marcas, y asignar puestos y roles (salvo el de organizador).
    edita_cazadero boolean not null default false
);

insert into public.roles (id, nombre, orden, edita_cazadero) values
    ('organizador', 'Organizador', 1, true),
    ('postor',      'Postor',      2, true),
    ('cazador',     'Cazador',     3, false),
    ('perrero',     'Perrero',     4, false),
    ('ojeador',     'Ojeador',     5, false);

-- Quién ve la posición de quién al crear una cacería (si el organizador no tiene la suya guardada).
create table public.visibilidad_defecto (
    rol_que_ve text not null references public.roles on update cascade on delete cascade,
    rol_visto  text not null references public.roles on update cascade on delete cascade,
    primary key (rol_que_ve, rol_visto)
);

insert into public.visibilidad_defecto (rol_que_ve, rol_visto)
select q, v from (values
    -- organizador y postores: a todos
    ('organizador', 'organizador'), ('organizador', 'postor'), ('organizador', 'cazador'),
    ('organizador', 'perrero'), ('organizador', 'ojeador'),
    ('postor', 'organizador'), ('postor', 'postor'), ('postor', 'cazador'),
    ('postor', 'perrero'), ('postor', 'ojeador'),
    -- los de los puestos: a los de los puestos
    ('cazador', 'cazador'),
    -- perreros y ojeadores: a los puestos, a los perreros y a los ojeadores
    ('perrero', 'cazador'), ('perrero', 'perrero'), ('perrero', 'ojeador'),
    ('ojeador', 'cazador'), ('ojeador', 'perrero'), ('ojeador', 'ojeador')
) as t(q, v);

create table public.tipos_aviso (
    id      text primary key check (id ~ '^[a-z_]{1,30}$'),
    texto   text not null,
    icono   text not null,                    -- nombre de un icono de Material (la app lo traduce)
    orden   int  not null default 0,
    urgente boolean not null default false    -- suena aunque el móvil esté en silencio
);

insert into public.tipos_aviso (id, texto, icono, orden, urgente) values
    ('abatida',      'Pieza abatida',  'check_circle', 1, false),
    ('herida',       'Pieza herida',   'healing',      2, false),
    ('perro_suelto', 'Perro suelto',   'pets',         3, false),
    ('ayuda',        'Necesito ayuda', 'sos',          4, true),
    ('fin',          'Fin de batida',  'flag',         5, true);

-- ---------------------------------------------------------------------------------------------
-- Cacerías
-- ---------------------------------------------------------------------------------------------

create table public.cacerias (
    id           uuid primary key default gen_random_uuid(),
    nombre       text not null check (char_length(nombre) between 1 and 80),
    fecha        date not null default current_date,
    -- Para unirse: 6 caracteres sin los que se confunden (0/O, 1/I).
    codigo       text not null unique check (codigo ~ '^[A-HJ-NP-Z2-9]{6}$'),
    estado       text not null default 'preparada'
                 check (estado in ('preparada', 'en_curso', 'terminada')),
    creada_por   uuid references auth.users on delete set null,
    creada_en    timestamptz not null default now(),
    empezada_en  timestamptz,
    terminada_en timestamptz
);

create table public.participantes (
    id         uuid primary key default gen_random_uuid(),
    caceria_id uuid not null references public.cacerias on delete cascade,
    usuario_id uuid not null references auth.users on delete cascade,
    nombre     text not null check (char_length(nombre) between 1 and 40),
    rol        text not null default 'cazador' references public.roles on update cascade,
    puesto_id  uuid,
    unido_en   timestamptz not null default now(),
    unique (caceria_id, usuario_id)
);
create index participantes_usuario on public.participantes (usuario_id);

create table public.visibilidad (
    caceria_id uuid not null references public.cacerias on delete cascade,
    rol_que_ve text not null references public.roles on update cascade on delete cascade,
    rol_visto  text not null references public.roles on update cascade on delete cascade,
    primary key (caceria_id, rol_que_ve, rol_visto)
);

-- La tabla de visibilidad que cada organizador guarda como suya para sus próximas cacerías.
create table public.visibilidad_usuario (
    usuario_id uuid not null references auth.users on delete cascade,
    rol_que_ve text not null references public.roles on update cascade on delete cascade,
    rol_visto  text not null references public.roles on update cascade on delete cascade,
    primary key (usuario_id, rol_que_ve, rol_visto)
);

-- Puestos, lindes, punto de reunión y otras marcas. Geometría en GeoJSON (lon, lat).
create table public.marcas (
    id             uuid primary key default gen_random_uuid(),
    caceria_id     uuid not null references public.cacerias on delete cascade,
    tipo           text not null check (tipo in ('puesto', 'linde', 'reunion', 'otro')),
    nombre         text check (char_length(nombre) <= 60),
    numero         int,
    geometria      jsonb not null
                   check (geometria ->> 'type' in ('Point', 'LineString', 'Polygon')
                          and jsonb_typeof(geometria -> 'coordinates') = 'array'),
    creada_por     uuid references public.participantes on delete set null,
    actualizada_en timestamptz not null default now()
);
create index marcas_caceria on public.marcas (caceria_id);

alter table public.participantes
    add constraint participantes_puesto_fk foreign key (puesto_id)
    references public.marcas on delete set null;

create table public.mensajes (
    id              bigint generated always as identity primary key,
    caceria_id      uuid not null references public.cacerias on delete cascade,
    participante_id uuid references public.participantes on delete set null,
    texto           text check (char_length(texto) between 1 and 1000),
    aviso           text references public.tipos_aviso on update cascade,
    lat             double precision check (lat between -90 and 90),
    lon             double precision check (lon between -180 and 180),
    creado_en       timestamptz not null default now(),
    check (texto is not null or aviso is not null)
);
create index mensajes_caceria on public.mensajes (caceria_id, id);

-- Un punto por minuto y participante (el directo va por Realtime y no se guarda): para el rastro
-- y para quien entra a mitad de cacería. Lo escribe `enviar_posicion`, no la app.
create table public.rastro (
    id              bigint generated always as identity primary key,
    caceria_id      uuid not null references public.cacerias on delete cascade,
    participante_id uuid not null references public.participantes on delete cascade,
    lat             double precision not null check (lat between -90 and 90),
    lon             double precision not null check (lon between -180 and 180),
    precision_m     real,
    t               timestamptz not null default now()
);
create index rastro_caceria on public.rastro (caceria_id, t);
create index rastro_participante on public.rastro (participante_id, t);

-- ---------------------------------------------------------------------------------------------
-- Funciones auxiliares de las reglas (esquema `privado`: no sale en la API).
-- Son SECURITY DEFINER para poder mirar `participantes` sin entrar en bucle con sus reglas.
-- ---------------------------------------------------------------------------------------------

create schema privado;

create function privado.mi_participante(c uuid) returns uuid
language sql stable security definer set search_path = '' as $$
    select p.id from public.participantes p
    where p.caceria_id = c and p.usuario_id = (select auth.uid())
$$;

create function privado.mi_rol(c uuid) returns text
language sql stable security definer set search_path = '' as $$
    select p.rol from public.participantes p
    where p.caceria_id = c and p.usuario_id = (select auth.uid())
$$;

create function privado.es_miembro(c uuid) returns boolean
language sql stable security definer set search_path = '' as $$
    select privado.mi_rol(c) is not null
$$;

create function privado.edita(c uuid) returns boolean
language sql stable security definer set search_path = '' as $$
    select coalesce((select r.edita_cazadero from public.roles r where r.id = privado.mi_rol(c)), false)
$$;

create function privado.es_organizador(c uuid) returns boolean
language sql stable security definer set search_path = '' as $$
    select coalesce(privado.mi_rol(c) = 'organizador', false)
$$;

-- ¿Puedo ver a los de este rol en esta cacería?
create function privado.ve_rol(c uuid, rol_visto text) returns boolean
language sql stable security definer set search_path = '' as $$
    select exists (
        select 1 from public.visibilidad v
        where v.caceria_id = c and v.rol_que_ve = privado.mi_rol(c) and v.rol_visto = ve_rol.rol_visto
    )
$$;

-- ¿Puedo ver a este participante? (A uno mismo, siempre.)
create function privado.ve_participante(c uuid, participante uuid) returns boolean
language sql stable security definer set search_path = '' as $$
    select participante = privado.mi_participante(c)
        or privado.ve_rol(c, (select p.rol from public.participantes p
                              where p.id = participante and p.caceria_id = c))
$$;

create function privado.en_curso(c uuid) returns boolean
language sql stable security definer set search_path = '' as $$
    select exists (select 1 from public.cacerias k where k.id = c and k.estado = 'en_curso')
$$;

-- Temas de Realtime de las posiciones: `pos:<uuid de la cacería>:<rol de quien emite>`.
create function privado.tema_pos(tema text, out caceria uuid, out rol text)
language plpgsql immutable set search_path = '' as $$
declare
    m text[];
begin
    m := regexp_match(tema,
        '^pos:([0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}):([a-z_]{1,30})$');
    if m is not null then
        caceria := m[1]::uuid;
        rol := m[2];
    end if;
end $$;

-- Escuchar un canal de posiciones: ser de la cacería y poder ver a ese rol.
create function privado.puede_recibir(tema text) returns boolean
language sql stable security definer set search_path = '' as $$
    select coalesce(privado.ve_rol(t.caceria, t.rol), false) from privado.tema_pos(tema) t
$$;

revoke all on schema privado from public;
grant usage on schema privado to authenticated;
revoke execute on all functions in schema privado from public;
grant execute on all functions in schema privado to authenticated;

-- ---------------------------------------------------------------------------------------------
-- Reglas de acceso
-- ---------------------------------------------------------------------------------------------

alter table public.roles               enable row level security;
alter table public.visibilidad_defecto enable row level security;
alter table public.tipos_aviso         enable row level security;
alter table public.cacerias            enable row level security;
alter table public.participantes       enable row level security;
alter table public.visibilidad         enable row level security;
alter table public.visibilidad_usuario enable row level security;
alter table public.marcas              enable row level security;
alter table public.mensajes            enable row level security;
alter table public.rastro              enable row level security;

-- Nada para quien no ha iniciado sesión (ni siquiera de forma anónima).
revoke all on all tables in schema public from anon;
revoke all on all sequences in schema public from anon;

-- Lo que la app puede hacer directamente; lo demás, con las funciones de abajo.
revoke all on all tables in schema public from authenticated;
grant select on public.roles, public.visibilidad_defecto, public.tipos_aviso, public.cacerias,
    public.participantes, public.visibilidad, public.visibilidad_usuario, public.marcas,
    public.mensajes, public.rastro to authenticated;
grant insert, update, delete on public.marcas to authenticated;
grant insert on public.mensajes to authenticated;

create policy "catálogo" on public.roles for select to authenticated using (true);
create policy "catálogo" on public.visibilidad_defecto for select to authenticated using (true);
create policy "catálogo" on public.tipos_aviso for select to authenticated using (true);

create policy "las mías" on public.cacerias for select to authenticated
    using (privado.es_miembro(id));

create policy "los de mi cacería" on public.participantes for select to authenticated
    using (privado.es_miembro(caceria_id));

create policy "la de mi cacería" on public.visibilidad for select to authenticated
    using (privado.es_miembro(caceria_id));

create policy "la mía" on public.visibilidad_usuario for select to authenticated
    using (usuario_id = (select auth.uid()));

create policy "ver" on public.marcas for select to authenticated
    using (privado.es_miembro(caceria_id));
create policy "crear" on public.marcas for insert to authenticated
    with check (privado.edita(caceria_id));
create policy "cambiar" on public.marcas for update to authenticated
    using (privado.edita(caceria_id)) with check (privado.edita(caceria_id));
create policy "borrar" on public.marcas for delete to authenticated
    using (privado.edita(caceria_id));

create policy "ver" on public.mensajes for select to authenticated
    using (privado.es_miembro(caceria_id));
create policy "escribir" on public.mensajes for insert to authenticated
    with check (participante_id = privado.mi_participante(caceria_id));

create policy "ver" on public.rastro for select to authenticated
    using (privado.ve_participante(caceria_id, participante_id));

-- Quién creó una marca y cuándo cambió: lo pone la base de datos, no la app.
create function privado.sellar_marca() returns trigger
language plpgsql security definer set search_path = '' as $$
begin
    if tg_op = 'INSERT' then
        new.creada_por := privado.mi_participante(new.caceria_id);
    else
        new.creada_por := old.creada_por;
        new.caceria_id := old.caceria_id;
    end if;
    new.actualizada_en := now();
    return new;
end $$;
create trigger sellar before insert or update on public.marcas
    for each row execute function privado.sellar_marca();

create function privado.sellar_mensaje() returns trigger
language plpgsql set search_path = '' as $$
begin
    new.creado_en := now();
    return new;
end $$;
create trigger sellar before insert on public.mensajes
    for each row execute function privado.sellar_mensaje();

-- ---------------------------------------------------------------------------------------------
-- Funciones de la app
-- ---------------------------------------------------------------------------------------------

create function public.crear_caceria(nombre text, mi_nombre text, fecha date default current_date)
returns public.cacerias
language plpgsql security definer set search_path = '' as $$
declare
    yo uuid := auth.uid();
    k public.cacerias;
    nuevo text;
begin
    if yo is null then raise exception 'sin sesión' using errcode = '28000'; end if;
    loop
        select string_agg(substr('ABCDEFGHJKLMNPQRSTUVWXYZ23456789',
                                 1 + floor(random() * 32)::int, 1), '')
          into nuevo from generate_series(1, 6);
        exit when not exists (select 1 from public.cacerias c where c.codigo = nuevo);
    end loop;

    insert into public.cacerias (nombre, fecha, codigo, creada_por)
    values (trim(crear_caceria.nombre), crear_caceria.fecha, nuevo, yo)
    returning * into k;

    insert into public.participantes (caceria_id, usuario_id, nombre, rol)
    values (k.id, yo, trim(mi_nombre), 'organizador');

    -- La tabla de visibilidad guardada por el organizador o, si no tiene, la de serie.
    if exists (select 1 from public.visibilidad_usuario u where u.usuario_id = yo) then
        insert into public.visibilidad (caceria_id, rol_que_ve, rol_visto)
        select k.id, u.rol_que_ve, u.rol_visto from public.visibilidad_usuario u where u.usuario_id = yo;
    else
        insert into public.visibilidad (caceria_id, rol_que_ve, rol_visto)
        select k.id, d.rol_que_ve, d.rol_visto from public.visibilidad_defecto d;
    end if;
    return k;
end $$;

-- Entrar en una cacería con su código. Si ya estaba, sólo cambia el nombre.
create function public.unirse(codigo text, mi_nombre text)
returns public.cacerias
language plpgsql security definer set search_path = '' as $$
declare
    yo uuid := auth.uid();
    k public.cacerias;
begin
    if yo is null then raise exception 'sin sesión' using errcode = '28000'; end if;
    select * into k from public.cacerias c
    where c.codigo = upper(trim(unirse.codigo)) and c.estado <> 'terminada';
    if not found then raise exception 'código no válido' using errcode = 'P0002'; end if;

    insert into public.participantes (caceria_id, usuario_id, nombre)
    values (k.id, yo, trim(mi_nombre))
    on conflict (caceria_id, usuario_id) do update set nombre = excluded.nombre;
    return k;
end $$;

create function public.asignar_rol(participante uuid, rol text)
returns void
language plpgsql security definer set search_path = '' as $$
declare
    p public.participantes;
begin
    select * into p from public.participantes x where x.id = participante;
    if not found or not privado.edita(p.caceria_id) then
        raise exception 'no permitido' using errcode = '42501';
    end if;
    -- Hacer o deshacer organizadores, sólo un organizador.
    if (rol = 'organizador' or p.rol = 'organizador') and not privado.es_organizador(p.caceria_id) then
        raise exception 'sólo el organizador' using errcode = '42501';
    end if;
    -- Siempre tiene que quedar uno.
    if p.rol = 'organizador' and rol <> 'organizador' and (
        select count(*) from public.participantes x
        where x.caceria_id = p.caceria_id and x.rol = 'organizador') = 1 then
        raise exception 'tiene que quedar un organizador' using errcode = '23514';
    end if;
    update public.participantes x set rol = asignar_rol.rol where x.id = participante;
end $$;

create function public.asignar_puesto(participante uuid, puesto uuid)
returns void
language plpgsql security definer set search_path = '' as $$
declare
    p public.participantes;
begin
    select * into p from public.participantes x where x.id = participante;
    if not found or not privado.edita(p.caceria_id) then
        raise exception 'no permitido' using errcode = '42501';
    end if;
    if puesto is not null and not exists (
        select 1 from public.marcas m
        where m.id = puesto and m.caceria_id = p.caceria_id and m.tipo = 'puesto') then
        raise exception 'no es un puesto de esta cacería' using errcode = '23503';
    end if;
    update public.participantes x set puesto_id = puesto where x.id = participante;
end $$;

-- Echar a alguien (el organizador) o salirse uno mismo.
create function public.quitar_participante(participante uuid)
returns void
language plpgsql security definer set search_path = '' as $$
declare
    p public.participantes;
begin
    select * into p from public.participantes x where x.id = participante;
    if not found or not (p.usuario_id = auth.uid() or privado.es_organizador(p.caceria_id)) then
        raise exception 'no permitido' using errcode = '42501';
    end if;
    if p.rol = 'organizador' and (
        select count(*) from public.participantes x
        where x.caceria_id = p.caceria_id and x.rol = 'organizador') = 1 then
        raise exception 'tiene que quedar un organizador' using errcode = '23514';
    end if;
    delete from public.participantes x where x.id = participante;
end $$;

create function public.cambiar_visibilidad(caceria uuid, rol_que_ve text, rol_visto text, visible boolean)
returns void
language plpgsql security definer set search_path = '' as $$
begin
    if not privado.es_organizador(caceria) then
        raise exception 'sólo el organizador' using errcode = '42501';
    end if;
    if visible then
        insert into public.visibilidad (caceria_id, rol_que_ve, rol_visto)
        values (caceria, rol_que_ve, rol_visto) on conflict do nothing;
    else
        delete from public.visibilidad v
        where v.caceria_id = caceria and v.rol_que_ve = cambiar_visibilidad.rol_que_ve
          and v.rol_visto = cambiar_visibilidad.rol_visto;
    end if;
end $$;

-- Guardar la tabla de visibilidad de esta cacería como la mía para las siguientes.
create function public.guardar_visibilidad_como_mia(caceria uuid)
returns void
language plpgsql security definer set search_path = '' as $$
begin
    if not privado.es_organizador(caceria) then
        raise exception 'sólo el organizador' using errcode = '42501';
    end if;
    delete from public.visibilidad_usuario u where u.usuario_id = auth.uid();
    insert into public.visibilidad_usuario (usuario_id, rol_que_ve, rol_visto)
    select auth.uid(), v.rol_que_ve, v.rol_visto from public.visibilidad v where v.caceria_id = caceria;
end $$;

create function public.cambiar_estado(caceria uuid, estado text)
returns public.cacerias
language plpgsql security definer set search_path = '' as $$
declare
    k public.cacerias;
begin
    if not privado.es_organizador(caceria) then
        raise exception 'sólo el organizador' using errcode = '42501';
    end if;
    update public.cacerias c set
        estado = cambiar_estado.estado,
        empezada_en  = case when cambiar_estado.estado = 'en_curso' then coalesce(c.empezada_en, now()) else c.empezada_en end,
        terminada_en = case when cambiar_estado.estado = 'terminada' then now() else null end
    where c.id = caceria
    returning * into k;
    return k;
end $$;

-- La posición de este móvil, cada 10-15 s mientras la cacería está en curso. La base de datos
-- la reparte por Realtime en el canal del rol de quien la manda (la app no elige el canal, así que
-- no puede hacerse pasar por otro rol, y no hace falta poder escuchar el propio canal para enviar),
-- y guarda un punto en el rastro si el último tiene más de un minuto. `t` es la hora del GPS: lo
-- que se manda con retraso (sin cobertura) va al rastro pero no al directo.
create function public.enviar_posicion(caceria uuid, lat double precision, lon double precision,
                                       precision_m real default null, t timestamptz default now())
returns void
language plpgsql security definer set search_path = '' as $$
declare
    p public.participantes;
    cuando timestamptz := least(coalesce(t, now()), now());
begin
    select * into p from public.participantes x
    where x.caceria_id = caceria and x.usuario_id = auth.uid();
    if not found then raise exception 'no permitido' using errcode = '42501'; end if;
    if not privado.en_curso(caceria) then
        raise exception 'la cacería no está en curso' using errcode = '55000';
    end if;

    if cuando > now() - interval '2 minutes' then
        perform realtime.send(
            jsonb_build_object('p', p.id, 'lat', lat, 'lon', lon, 'pr', precision_m, 't', cuando),
            'pos', 'pos:' || caceria || ':' || p.rol, true);
    end if;

    if not exists (select 1 from public.rastro r
                   where r.participante_id = p.id
                     and r.t > cuando - interval '55 seconds' and r.t < cuando + interval '55 seconds') then
        insert into public.rastro (caceria_id, participante_id, lat, lon, precision_m, t)
        values (caceria, p.id, lat, lon, precision_m, cuando);
    end if;
end $$;

revoke execute on function public.crear_caceria, public.unirse, public.asignar_rol,
    public.asignar_puesto, public.quitar_participante, public.cambiar_visibilidad,
    public.guardar_visibilidad_como_mia, public.cambiar_estado, public.enviar_posicion from public, anon;
grant execute on function public.crear_caceria, public.unirse, public.asignar_rol,
    public.asignar_puesto, public.quitar_participante, public.cambiar_visibilidad,
    public.guardar_visibilidad_como_mia, public.cambiar_estado, public.enviar_posicion to authenticated;

-- ---------------------------------------------------------------------------------------------
-- Tiempo real
-- ---------------------------------------------------------------------------------------------

-- Cambios de tablas (Realtime respeta las reglas de arriba para cada suscriptor).
alter publication supabase_realtime add table
    public.cacerias, public.participantes, public.visibilidad, public.marcas, public.mensajes;

-- Posiciones en directo por canales privados: escucharlos según la tabla de visibilidad. Nadie
-- emite en ellos desde la app (no hay regla de insert): lo hace `enviar_posicion`.
create policy "recibir posiciones" on realtime.messages for select to authenticated
    using (realtime.messages.extension = 'broadcast' and privado.puede_recibir(realtime.topic()));

-- ---------------------------------------------------------------------------------------------
-- Limpieza: cada noche se borran las cacerías de hace más de 30 días (con todo lo suyo).
-- ---------------------------------------------------------------------------------------------

create extension if not exists pg_cron with schema pg_catalog;

create function privado.limpiar() returns void
language sql security definer set search_path = '' as $$
    delete from public.cacerias c where coalesce(c.terminada_en, c.creada_en) < now() - interval '30 days';
$$;
revoke execute on function privado.limpiar from public, authenticated;

select cron.schedule('monteria-limpiar', '17 3 * * *', 'select privado.limpiar()');
