-- Montería: esquema completo (rehecho desde cero el 15-dic-2026 con «montería», armadas, sorteo
-- y lo de 2G; sustituye a las tres migraciones anteriores, que nunca tuvieron datos reales).
--
-- Reglas generales (ver CLAUDE.md):
-- - La app sólo lee tablas (RLS) y escribe directamente `marcas`, `armadas` y `mensajes`; lo
--   demás, con funciones que comprueban el rol de quien llama.
-- - Nada viaja por `postgres_changes`: la base de datos emite eventos compactos por canales
--   privados de Realtime cuyo nombre lleva el código de la montería (6 letras):
--     c:<código>            todo lo de la montería (miembros)
--     p:<código>:<rol>      posiciones de ese rol (según la tabla `visibilidad`)
--     a:<código>:<n>        chat de la armada n y posición de su postor (los de la armada)
-- - Cada participante y cada armada tienen un número corto `n` en su montería.

-- =============================================================================================
-- Catálogos (ampliables sin tocar la app: la app los lee y los enseña tal cual)
-- =============================================================================================

create table public.roles (
    id             text primary key check (id ~ '^[a-z_]{1,30}$'),
    nombre         text not null,
    orden          int  not null default 0,
    -- Puede tocar la mancha (puestos, lindes, armadas) y asignar roles (salvo el de organizador).
    edita_mancha   boolean not null default false
);

insert into public.roles (id, nombre, orden, edita_mancha) values
    ('organizador', 'Organizador', 1, true),
    ('postor',      'Postor',      2, true),
    ('cazador',     'Cazador',     3, false),
    ('perrero',     'Perrero',     4, false),
    ('ojeador',     'Ojeador',     5, false);

-- Quién ve la posición de quién al crear una montería (si el organizador no tiene la suya).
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
    -- los de los puestos: a los de los puestos (y, por su armada, a su postor)
    ('cazador', 'cazador'),
    -- perreros y ojeadores: a los puestos, a los perreros y a los ojeadores
    ('perrero', 'cazador'), ('perrero', 'perrero'), ('perrero', 'ojeador'),
    ('ojeador', 'cazador'), ('ojeador', 'perrero'), ('ojeador', 'ojeador')
) as t(q, v);

create table public.tipos_aviso (
    id            text primary key check (id ~ '^[a-z_]{1,30}$'),
    texto         text not null,
    icono         text not null,                  -- icono de Material (la app lo traduce)
    orden         int  not null default 0,
    urgente       boolean not null default false, -- suena aunque el móvil esté en silencio
    siempre_todos boolean not null default false, -- aunque se mande en una armada, va a todos
    de_armada     boolean not null default false, -- botón del chat de armada, no del general
    interno       boolean not null default false  -- sólo lo escribe la base de datos
);

insert into public.tipos_aviso (id, texto, icono, orden, urgente, siempre_todos, de_armada, interno) values
    ('abatida',   'Pieza abatida',        'check_circle', 1,  false, false, false, false),
    ('herida',    'Pieza herida',         'healing',      2,  false, false, false, false),
    ('perro_suelto', 'Perro suelto',      'pets',         3,  false, false, false, false),
    ('ayuda',     'Necesito ayuda',       'sos',          4,  true,  true,  false, false),
    ('fin',       'Fin de montería',      'flag',         5,  true,  true,  false, false),
    ('colocada',  'Armada colocada',      'where_to_vote',10, false, false, true,  false),
    ('silencio',  'Silencio',             'volume_off',   11, false, false, true,  false),
    ('tirar',     'Se puede tirar',       'gps_fixed',    12, true,  false, true,  false),
    ('descargar', 'Descargad las armas',  'block',        13, true,  false, true,  false),
    ('puesto',    'Cambio de puesto',     'swap_horiz',   20, false, false, false, true),
    ('sorteo',    'Sorteo de puestos',    'casino',       21, false, false, false, true);

-- =============================================================================================
-- Monterías
-- =============================================================================================

create table public.monterias (
    id             uuid primary key default gen_random_uuid(),
    nombre         text not null check (char_length(nombre) between 1 and 80),
    fecha          date not null default current_date,
    -- Para unirse y en los temas de Realtime: 6 caracteres sin los que se confunden (0/O, 1/I).
    codigo         text not null unique check (codigo ~ '^[A-HJ-NP-Z2-9]{6}$'),
    estado         text not null default 'preparada'
                   check (estado in ('preparada', 'en_curso', 'terminada')),
    -- Para «necesito ayuda» por SMS cuando no hay datos.
    telefono_sos   text check (telefono_sos ~ '^\+?[0-9]{6,15}$'),
    -- Sorteo: 'boton' (el organizador sortea todo de una vez) o 'papeleta' (cada cazador saca
    -- su puesto mientras el organizador tiene el sorteo abierto).
    sorteo_modo    text not null default 'boton' check (sorteo_modo in ('boton', 'papeleta')),
    sorteo_abierto boolean not null default false,
    creada_por     uuid references auth.users on delete set null,
    creada_en      timestamptz not null default now(),
    empezada_en    timestamptz,
    terminada_en   timestamptz
);

create table public.participantes (
    id          uuid primary key default gen_random_uuid(),
    monteria_id uuid not null references public.monterias on delete cascade,
    usuario_id  uuid not null references auth.users on delete cascade,
    n           smallint not null,
    nombre      text not null check (char_length(nombre) between 1 and 40),
    rol         text not null default 'cazador' references public.roles on update cascade,
    puesto_id   uuid,
    -- Puesto puesto a mano que el sorteo respeta.
    puesto_fijo boolean not null default false,
    unido_en    timestamptz not null default now(),
    unique (monteria_id, usuario_id),
    unique (monteria_id, n)
);
create index participantes_usuario on public.participantes (usuario_id);

create table public.armadas (
    id          uuid primary key default gen_random_uuid(),
    monteria_id uuid not null references public.monterias on delete cascade,
    n           smallint not null,
    nombre      text not null check (char_length(nombre) between 1 and 60),
    color       text not null default '#E65100' check (color ~ '^#[0-9A-Fa-f]{6}$'),
    orden       int not null default 0,
    unique (monteria_id, n)
);

-- Postores de cada armada: una armada puede tener varios y un postor llevar varias.
create table public.armada_postores (
    armada_id       uuid not null references public.armadas on delete cascade,
    participante_id uuid not null references public.participantes on delete cascade,
    primary key (armada_id, participante_id)
);
create index armada_postores_participante on public.armada_postores (participante_id);

create table public.visibilidad (
    monteria_id uuid not null references public.monterias on delete cascade,
    rol_que_ve  text not null references public.roles on update cascade on delete cascade,
    rol_visto   text not null references public.roles on update cascade on delete cascade,
    primary key (monteria_id, rol_que_ve, rol_visto)
);

-- La tabla de visibilidad que cada organizador guarda como suya para sus próximas monterías.
create table public.visibilidad_usuario (
    usuario_id uuid not null references auth.users on delete cascade,
    rol_que_ve text not null references public.roles on update cascade on delete cascade,
    rol_visto  text not null references public.roles on update cascade on delete cascade,
    primary key (usuario_id, rol_que_ve, rol_visto)
);

-- Puestos, lindes, punto de reunión y otras marcas. Geometría en GeoJSON (lon, lat).
create table public.marcas (
    id             uuid primary key default gen_random_uuid(),
    monteria_id    uuid not null references public.monterias on delete cascade,
    tipo           text not null check (tipo in ('puesto', 'linde', 'reunion', 'otro')),
    nombre         text check (char_length(nombre) <= 60),
    numero         int,
    armada_id      uuid references public.armadas on delete set null,
    -- Cazadores que caben en el puesto: 2 = doblado.
    plazas         smallint not null default 1 check (plazas between 1 and 4),
    geometria      jsonb not null
                   check (geometria ->> 'type' in ('Point', 'LineString', 'Polygon')
                          and jsonb_typeof(geometria -> 'coordinates') = 'array'),
    creada_por     uuid references public.participantes on delete set null,
    actualizada_en timestamptz not null default now(),
    check (armada_id is null or tipo = 'puesto')
);
create index marcas_monteria on public.marcas (monteria_id);
create index marcas_armada on public.marcas (armada_id);

alter table public.participantes
    add constraint participantes_puesto_fk foreign key (puesto_id)
    references public.marcas on delete set null;
create index participantes_puesto on public.participantes (puesto_id);

create table public.mensajes (
    id              bigint generated always as identity primary key,
    monteria_id     uuid not null references public.monterias on delete cascade,
    -- null = chat general; si no, sólo los de esa armada.
    armada_id       uuid references public.armadas on delete cascade,
    participante_id uuid references public.participantes on delete set null,
    texto           text check (char_length(texto) between 1 and 1000),
    aviso           text references public.tipos_aviso on update cascade,
    lat             double precision check (lat between -90 and 90),
    lon             double precision check (lon between -180 and 180),
    creado_en       timestamptz not null default now(),
    check (texto is not null or aviso is not null)
);
create index mensajes_monteria on public.mensajes (monteria_id, id);

-- Un punto por minuto y participante (el directo va por Realtime y no se guarda): para el rastro,
-- para quien entra a mitad de montería y para repasarla. Lo escriben `enviar_posicion(es)`.
create table public.rastro (
    id              bigint generated always as identity primary key,
    monteria_id     uuid not null references public.monterias on delete cascade,
    participante_id uuid not null references public.participantes on delete cascade,
    lat             double precision not null check (lat between -90 and 90),
    lon             double precision not null check (lon between -180 and 180),
    precision_m     real,
    t               timestamptz not null default now()
);
create index rastro_monteria on public.rastro (monteria_id, t);
create index rastro_participante on public.rastro (participante_id, t);

-- =============================================================================================
-- Funciones auxiliares de las reglas (esquema `privado`: no sale en la API). SECURITY DEFINER
-- para poder mirar `participantes` sin entrar en bucle con sus propias reglas.
-- =============================================================================================

create schema privado;
revoke all on schema privado from public;
grant usage on schema privado to authenticated;
alter default privileges in schema privado revoke execute on functions from public;

create function privado.yo(m uuid) returns public.participantes
language sql stable security definer set search_path = '' as $$
    select p from public.participantes p where p.monteria_id = m and p.usuario_id = (select auth.uid())
$$;

create function privado.mi_participante(m uuid) returns uuid
language sql stable security definer set search_path = '' as $$
    select (privado.yo(m)).id
$$;

create function privado.mi_rol(m uuid) returns text
language sql stable security definer set search_path = '' as $$
    select (privado.yo(m)).rol
$$;

create function privado.es_miembro(m uuid) returns boolean
language sql stable security definer set search_path = '' as $$
    select privado.mi_participante(m) is not null
$$;

create function privado.edita(m uuid) returns boolean
language sql stable security definer set search_path = '' as $$
    select coalesce((select r.edita_mancha from public.roles r where r.id = privado.mi_rol(m)), false)
$$;

create function privado.es_organizador(m uuid) returns boolean
language sql stable security definer set search_path = '' as $$
    select coalesce(privado.mi_rol(m) = 'organizador', false)
$$;

-- Armadas de un participante: la que lleva como postor y la de su puesto.
create function privado.armadas_de(participante uuid) returns setof uuid
language sql stable security definer set search_path = '' as $$
    select x.armada_id from public.armada_postores x where x.participante_id = participante
    union
    select k.armada_id from public.participantes p join public.marcas k on k.id = p.puesto_id
    where p.id = participante and k.armada_id is not null
$$;

-- ¿Soy de esta armada? (El organizador está en todas.)
create function privado.en_armada(armada uuid) returns boolean
language sql stable security definer set search_path = '' as $$
    select exists (
        select 1 from public.armadas a
        where a.id = armada
          and (privado.es_organizador(a.monteria_id)
               or armada in (select privado.armadas_de(privado.mi_participante(a.monteria_id))))
    )
$$;

-- ¿Puedo ver a los de este rol en esta montería?
create function privado.ve_rol(m uuid, rol_visto text) returns boolean
language sql stable security definer set search_path = '' as $$
    select exists (
        select 1 from public.visibilidad v
        where v.monteria_id = m and v.rol_que_ve = privado.mi_rol(m) and v.rol_visto = ve_rol.rol_visto
    )
$$;

-- ¿Puedo ver a este participante? A uno mismo, siempre; al postor de mi armada, también.
create function privado.ve_participante(m uuid, participante uuid) returns boolean
language sql stable security definer set search_path = '' as $$
    select participante = privado.mi_participante(m)
        or privado.ve_rol(m, (select p.rol from public.participantes p
                              where p.id = participante and p.monteria_id = m))
        or exists (select 1 from public.armada_postores x
                   where x.participante_id = participante and privado.en_armada(x.armada_id))
$$;

create function privado.monteria_de_codigo(codigo text) returns uuid
language sql stable security definer set search_path = '' as $$
    select k.id from public.monterias k where k.codigo = monteria_de_codigo.codigo
$$;

-- Escuchar un canal de Realtime: `c:<código>`, `p:<código>:<rol>` o `a:<código>:<n>`.
create function privado.puede_escuchar(tema text) returns boolean
language plpgsql stable security definer set search_path = '' as $$
declare
    t text[];
    m uuid;
begin
    t := regexp_match(tema, '^([cpa]):([A-HJ-NP-Z2-9]{6})(?::([a-z_]{1,30}|[0-9]{1,4}))?$');
    if t is null then return false; end if;
    m := privado.monteria_de_codigo(t[2]);
    if m is null then return false; end if;
    if t[1] = 'c' then
        return t[3] is null and privado.es_miembro(m);
    elsif t[1] = 'p' then
        return t[3] ~ '^[a-z_]+$' and privado.ve_rol(m, t[3]);
    else
        return t[3] ~ '^[0-9]+$' and privado.en_armada(
            (select a.id from public.armadas a where a.monteria_id = m and a.n = t[3]::smallint));
    end if;
end $$;

grant execute on function privado.yo, privado.mi_participante, privado.mi_rol, privado.es_miembro,
    privado.edita, privado.es_organizador, privado.armadas_de, privado.en_armada, privado.ve_rol,
    privado.ve_participante, privado.monteria_de_codigo, privado.puede_escuchar to authenticated;

-- =============================================================================================
-- Reglas de acceso
-- =============================================================================================

alter table public.roles               enable row level security;
alter table public.visibilidad_defecto enable row level security;
alter table public.tipos_aviso         enable row level security;
alter table public.monterias           enable row level security;
alter table public.participantes       enable row level security;
alter table public.armadas             enable row level security;
alter table public.armada_postores     enable row level security;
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
grant select on public.roles, public.visibilidad_defecto, public.tipos_aviso, public.monterias,
    public.participantes, public.armadas, public.armada_postores, public.visibilidad, public.visibilidad_usuario,
    public.marcas, public.mensajes, public.rastro to authenticated;
grant insert, update, delete on public.marcas, public.armadas to authenticated;
grant insert on public.mensajes to authenticated;

create policy "catálogo" on public.roles for select to authenticated using (true);
create policy "catálogo" on public.visibilidad_defecto for select to authenticated using (true);
create policy "catálogo" on public.tipos_aviso for select to authenticated using (true);

create policy "las mías" on public.monterias for select to authenticated
    using (privado.es_miembro(id));
create policy "los de mi montería" on public.participantes for select to authenticated
    using (privado.es_miembro(monteria_id));
create policy "la de mi montería" on public.visibilidad for select to authenticated
    using (privado.es_miembro(monteria_id));
create policy "la mía" on public.visibilidad_usuario for select to authenticated
    using (usuario_id = (select auth.uid()));

-- La mancha (puestos, lindes, armadas): la ven todos; la tocan organizador y postores, y no
-- con la montería terminada.
create function privado.edita_abierta(m uuid) returns boolean
language sql stable security definer set search_path = '' as $$
    select privado.edita(m)
       and exists (select 1 from public.monterias k where k.id = m and k.estado <> 'terminada')
$$;
grant execute on function privado.edita_abierta to authenticated;

create policy "ver" on public.marcas for select to authenticated
    using (privado.es_miembro(monteria_id));
create policy "crear" on public.marcas for insert to authenticated
    with check (privado.edita_abierta(monteria_id));
create policy "cambiar" on public.marcas for update to authenticated
    using (privado.edita_abierta(monteria_id)) with check (privado.edita_abierta(monteria_id));
create policy "borrar" on public.marcas for delete to authenticated
    using (privado.edita_abierta(monteria_id));

create policy "ver" on public.armadas for select to authenticated
    using (privado.es_miembro(monteria_id));
create policy "crear" on public.armadas for insert to authenticated
    with check (privado.edita_abierta(monteria_id));
create policy "cambiar" on public.armadas for update to authenticated
    using (privado.edita_abierta(monteria_id)) with check (privado.edita_abierta(monteria_id));
create policy "borrar" on public.armadas for delete to authenticated
    using (privado.edita_abierta(monteria_id));

-- Postores de las armadas: los ven todos; los nombra el organizador (por `nombrar_postor`).
create policy "ver" on public.armada_postores for select to authenticated
    using (exists (select 1 from public.armadas a where a.id = armada_id and privado.es_miembro(a.monteria_id)));

-- Mensajes: los generales, todos; los de una armada, los de esa armada.
create policy "ver" on public.mensajes for select to authenticated
    using (privado.es_miembro(monteria_id) and (armada_id is null or privado.en_armada(armada_id)));
create policy "escribir" on public.mensajes for insert to authenticated
    with check (participante_id = privado.mi_participante(monteria_id)
                and (armada_id is null or privado.en_armada(armada_id))
                and (aviso is null or not (select t.interno from public.tipos_aviso t where t.id = aviso)));

create policy "ver" on public.rastro for select to authenticated
    using (privado.ve_participante(monteria_id, participante_id));

-- =============================================================================================
-- Disparadores de coherencia
-- =============================================================================================

-- Número corto de participantes y armadas (bloquea la montería para no repetir número).
create function privado.numerar() returns trigger
language plpgsql security definer set search_path = '' as $$
begin
    perform 1 from public.monterias k where k.id = new.monteria_id for update;
    if tg_table_name = 'participantes' then
        select coalesce(max(p.n), 0) + 1 into new.n from public.participantes p
        where p.monteria_id = new.monteria_id;
    else
        select coalesce(max(a.n), 0) + 1 into new.n from public.armadas a
        where a.monteria_id = new.monteria_id;
    end if;
    return new;
end $$;
create trigger numerar before insert on public.participantes
    for each row execute function privado.numerar();
create trigger numerar before insert on public.armadas
    for each row execute function privado.numerar();

-- Marcas: quién la creó y cuándo cambió lo pone la base de datos; la armada, de la misma montería.
create function privado.sellar_marca() returns trigger
language plpgsql security definer set search_path = '' as $$
begin
    if tg_op = 'INSERT' then
        new.creada_por := privado.mi_participante(new.monteria_id);
    else
        new.creada_por := old.creada_por;
        new.monteria_id := old.monteria_id;
    end if;
    if new.armada_id is not null and not exists (
        select 1 from public.armadas a where a.id = new.armada_id and a.monteria_id = new.monteria_id) then
        raise exception 'esa armada no es de esta montería' using errcode = '23503';
    end if;
    new.actualizada_en := now();
    return new;
end $$;
create trigger sellar before insert or update on public.marcas
    for each row execute function privado.sellar_marca();

-- Armadas: no cambian de montería ni de número.
create function privado.sellar_armada() returns trigger
language plpgsql security definer set search_path = '' as $$
begin
    new.monteria_id := old.monteria_id;
    new.n := old.n;
    return new;
end $$;
create trigger sellar before update on public.armadas
    for each row execute function privado.sellar_armada();

-- Mensajes: la hora la pone la base de datos; los avisos de «siempre a todos» salen al general.
create function privado.sellar_mensaje() returns trigger
language plpgsql security definer set search_path = '' as $$
begin
    new.creado_en := now();
    if new.aviso is not null
       and (select t.siempre_todos from public.tipos_aviso t where t.id = new.aviso) then
        new.armada_id := null;
    end if;
    if new.armada_id is not null and not exists (
        select 1 from public.armadas a where a.id = new.armada_id and a.monteria_id = new.monteria_id) then
        raise exception 'esa armada no es de esta montería' using errcode = '23503';
    end if;
    return new;
end $$;
create trigger sellar before insert on public.mensajes
    for each row execute function privado.sellar_mensaje();

-- =============================================================================================
-- Eventos por Realtime (compactos). Por `c:<código>`:
--   k  montería     {"e","nombre","fecha","sos","sm" (modo de sorteo),"sa" (sorteo abierto)}
--   p  participante {"id","n","nombre","rol","puesto","fijo"}      (borrado: {"id","x":1})
--   v  visibilidad  {"v":[["cazador","cazador"],...]}              (la tabla entera)
--   m  marca        {"id","tipo","nombre","num","ar" (n de armada),"pl" (plazas),"g"}
--   r  armada       {"id","n","nombre","color","postores" ([n, ...]),"orden"}
--   s  mensaje general {"id","n","txt","av","a","o","t"}
-- Por `a:<código>:<n>`: `s` (mensajes de esa armada) y `pos` (posición de sus postores).
-- Borrados de marcas y armadas: {"id","x":1}.
-- =============================================================================================

create function privado.emitir(tema text, evento text, datos jsonb) returns void
language plpgsql security definer set search_path = '' as $$
begin
    perform realtime.send(jsonb_strip_nulls(datos), evento, tema, true);
end $$;

create function privado.tema(m uuid) returns text
language sql stable security definer set search_path = '' as $$
    select 'c:' || k.codigo from public.monterias k where k.id = m
$$;

create function privado.json_monteria(k public.monterias) returns jsonb
language sql stable set search_path = '' as $$
    select jsonb_build_object('e', k.estado, 'nombre', k.nombre, 'fecha', k.fecha, 'sos', k.telefono_sos,
                              'sm', k.sorteo_modo, 'sa', k.sorteo_abierto)
$$;

create function privado.json_participante(p public.participantes) returns jsonb
language sql stable set search_path = '' as $$
    select jsonb_build_object('id', p.id, 'n', p.n, 'nombre', p.nombre, 'rol', p.rol,
                              'puesto', p.puesto_id, 'fijo', case when p.puesto_fijo then 1 end)
$$;

create function privado.json_marca(k public.marcas) returns jsonb
language sql stable security definer set search_path = '' as $$
    select jsonb_build_object('id', k.id, 'tipo', k.tipo, 'nombre', k.nombre, 'num', k.numero,
                              'ar', (select a.n from public.armadas a where a.id = k.armada_id),
                              'pl', case when k.plazas > 1 then k.plazas end, 'g', k.geometria)
$$;

create function privado.json_armada(a public.armadas) returns jsonb
language sql stable security definer set search_path = '' as $$
    select jsonb_build_object('id', a.id, 'n', a.n, 'nombre', a.nombre, 'color', a.color,
                              'postores', (select jsonb_agg(p.n order by p.n) from public.armada_postores x
                                           join public.participantes p on p.id = x.participante_id
                                           where x.armada_id = a.id),
                              'orden', a.orden)
$$;

create function privado.json_mensaje(s public.mensajes) returns jsonb
language sql stable security definer set search_path = '' as $$
    select jsonb_strip_nulls(jsonb_build_object(
        'id', s.id, 'n', (select p.n from public.participantes p where p.id = s.participante_id),
        'ar', (select a.n from public.armadas a where a.id = s.armada_id),
        'txt', s.texto, 'av', s.aviso,
        'a', round(s.lat::numeric, 5), 'o', round(s.lon::numeric, 5),
        't', extract(epoch from s.creado_en)::bigint))
$$;

create function privado.emitir_monteria() returns trigger
language plpgsql security definer set search_path = '' as $$
begin
    if privado.json_monteria(new) is distinct from privado.json_monteria(old) then
        perform privado.emitir('c:' || new.codigo, 'k', privado.json_monteria(new));
    end if;
    return null;
end $$;
create trigger emitir after update on public.monterias
    for each row execute function privado.emitir_monteria();

create function privado.emitir_participante() returns trigger
language plpgsql security definer set search_path = '' as $$
begin
    if tg_op = 'DELETE' then
        perform privado.emitir(privado.tema(old.monteria_id), 'p', jsonb_build_object('id', old.id, 'x', 1));
    else
        perform privado.emitir(privado.tema(new.monteria_id), 'p', privado.json_participante(new));
    end if;
    return null;
end $$;
create trigger emitir after insert or update or delete on public.participantes
    for each row execute function privado.emitir_participante();

create function privado.emitir_marca() returns trigger
language plpgsql security definer set search_path = '' as $$
begin
    if tg_op = 'DELETE' then
        perform privado.emitir(privado.tema(old.monteria_id), 'm', jsonb_build_object('id', old.id, 'x', 1));
    else
        perform privado.emitir(privado.tema(new.monteria_id), 'm', privado.json_marca(new));
    end if;
    return null;
end $$;
create trigger emitir after insert or update or delete on public.marcas
    for each row execute function privado.emitir_marca();

create function privado.emitir_armada() returns trigger
language plpgsql security definer set search_path = '' as $$
begin
    if tg_op = 'DELETE' then
        perform privado.emitir(privado.tema(old.monteria_id), 'r', jsonb_build_object('id', old.id, 'x', 1));
    else
        perform privado.emitir(privado.tema(new.monteria_id), 'r', privado.json_armada(new));
    end if;
    return null;
end $$;
create trigger emitir after insert or update or delete on public.armadas
    for each row execute function privado.emitir_armada();

create function privado.emitir_armada_postores() returns trigger
language plpgsql security definer set search_path = '' as $$
declare
    a public.armadas;
begin
    select * into a from public.armadas x where x.id = coalesce(new.armada_id, old.armada_id);
    if found then
        perform privado.emitir(privado.tema(a.monteria_id), 'r', privado.json_armada(a));
    end if;
    return null;
end $$;
create trigger emitir after insert or delete on public.armada_postores
    for each row execute function privado.emitir_armada_postores();

create function privado.emitir_mensaje() returns trigger
language plpgsql security definer set search_path = '' as $$
begin
    if new.armada_id is null then
        perform privado.emitir(privado.tema(new.monteria_id), 's', privado.json_mensaje(new));
    else
        perform privado.emitir(
            (select 'a:' || k.codigo || ':' || a.n from public.armadas a
             join public.monterias k on k.id = a.monteria_id where a.id = new.armada_id),
            's', privado.json_mensaje(new));
    end if;
    return null;
end $$;
create trigger emitir after insert on public.mensajes
    for each row execute function privado.emitir_mensaje();

-- Visibilidad: por sentencia (al crear una montería entran 17 casillas de golpe: un mensaje).
create function privado.emitir_visibilidad_de(monterias uuid[]) returns void
language plpgsql security definer set search_path = '' as $$
declare
    m uuid;
begin
    foreach m in array monterias loop
        perform privado.emitir(privado.tema(m), 'v', jsonb_build_object('v', coalesce((
            select jsonb_agg(jsonb_build_array(v.rol_que_ve, v.rol_visto) order by v.rol_que_ve, v.rol_visto)
            from public.visibilidad v where v.monteria_id = m), '[]'::jsonb)));
    end loop;
end $$;

create function privado.emitir_visibilidad_nuevas() returns trigger
language plpgsql security definer set search_path = '' as $$
begin
    perform privado.emitir_visibilidad_de(array(select distinct monteria_id from nuevas));
    return null;
end $$;
create trigger emitir_nuevas after insert on public.visibilidad
    referencing new table as nuevas
    for each statement execute function privado.emitir_visibilidad_nuevas();

create function privado.emitir_visibilidad_quitadas() returns trigger
language plpgsql security definer set search_path = '' as $$
begin
    perform privado.emitir_visibilidad_de(array(select distinct monteria_id from quitadas));
    return null;
end $$;
create trigger emitir_quitadas after delete on public.visibilidad
    referencing old table as quitadas
    for each statement execute function privado.emitir_visibilidad_quitadas();

-- Mensaje de la propia base de datos en el chat general (cambios de puesto, sorteos).
create function privado.anotar(m uuid, autor uuid, aviso text, texto text) returns void
language sql security definer set search_path = '' as $$
    insert into public.mensajes (monteria_id, participante_id, aviso, texto)
    values (m, autor, aviso, texto)
$$;

-- =============================================================================================
-- Funciones de la app
-- =============================================================================================

create function public.crear_monteria(nombre text, mi_nombre text, fecha date default current_date)
returns public.monterias
language plpgsql security definer set search_path = '' as $$
declare
    yo uuid := auth.uid();
    k public.monterias;
    nuevo text;
begin
    if yo is null then raise exception 'sin sesión' using errcode = '28000'; end if;
    loop
        select string_agg(substr('ABCDEFGHJKLMNPQRSTUVWXYZ23456789',
                                 1 + floor(random() * 32)::int, 1), '')
          into nuevo from generate_series(1, 6);
        exit when not exists (select 1 from public.monterias c where c.codigo = nuevo);
    end loop;

    insert into public.monterias (nombre, fecha, codigo, creada_por)
    values (trim(crear_monteria.nombre), crear_monteria.fecha, nuevo, yo)
    returning * into k;

    insert into public.participantes (monteria_id, usuario_id, nombre, rol)
    values (k.id, yo, trim(mi_nombre), 'organizador');

    -- La tabla de visibilidad guardada por el organizador o, si no tiene, la de serie.
    if exists (select 1 from public.visibilidad_usuario u where u.usuario_id = yo) then
        insert into public.visibilidad (monteria_id, rol_que_ve, rol_visto)
        select k.id, u.rol_que_ve, u.rol_visto from public.visibilidad_usuario u where u.usuario_id = yo;
    else
        insert into public.visibilidad (monteria_id, rol_que_ve, rol_visto)
        select k.id, d.rol_que_ve, d.rol_visto from public.visibilidad_defecto d;
    end if;
    return k;
end $$;

-- Entrar en una montería con su código. Si ya estaba, sólo cambia el nombre.
create function public.unirse(codigo text, mi_nombre text)
returns public.monterias
language plpgsql security definer set search_path = '' as $$
declare
    yo uuid := auth.uid();
    k public.monterias;
begin
    if yo is null then raise exception 'sin sesión' using errcode = '28000'; end if;
    select * into k from public.monterias c
    where c.codigo = upper(trim(unirse.codigo)) and c.estado <> 'terminada';
    if not found then raise exception 'código no válido' using errcode = 'P0002'; end if;

    insert into public.participantes (monteria_id, usuario_id, nombre)
    values (k.id, yo, trim(mi_nombre))
    on conflict (monteria_id, usuario_id) do update set nombre = excluded.nombre;
    return k;
end $$;

create function public.asignar_rol(participante uuid, rol text)
returns void
language plpgsql security definer set search_path = '' as $$
declare
    p public.participantes;
begin
    select * into p from public.participantes x where x.id = participante;
    if not found or not privado.edita_abierta(p.monteria_id) then
        raise exception 'no permitido' using errcode = '42501';
    end if;
    -- Hacer o deshacer organizadores y postores, sólo un organizador.
    if (rol in ('organizador', 'postor') or p.rol in ('organizador', 'postor'))
       and not privado.es_organizador(p.monteria_id) then
        raise exception 'sólo el organizador' using errcode = '42501';
    end if;
    -- Siempre tiene que quedar uno.
    if p.rol = 'organizador' and rol <> 'organizador' and (
        select count(*) from public.participantes x
        where x.monteria_id = p.monteria_id and x.rol = 'organizador') = 1 then
        raise exception 'tiene que quedar un organizador' using errcode = '23514';
    end if;
    -- Quien deja de ser postor deja sus armadas sin postor.
    if p.rol in ('postor', 'organizador') and rol not in ('postor', 'organizador') then
        delete from public.armada_postores x where x.participante_id = participante;
    end if;
    update public.participantes x set rol = asignar_rol.rol where x.id = participante;
end $$;

-- ¿Puedo mover a este participante a este puesto? El organizador, siempre (salvo terminada);
-- un postor, sólo si el puesto de destino y el que deja (si tiene) son de armadas que lleva él.
create function privado.puede_colocar(p public.participantes, destino uuid) returns boolean
language sql stable security definer set search_path = '' as $$
    select privado.edita_abierta(p.monteria_id) and (
        privado.es_organizador(p.monteria_id)
        or (privado.mi_rol(p.monteria_id) = 'postor'
            and (destino is null or exists (
                    select 1 from public.marcas k join public.armada_postores x on x.armada_id = k.armada_id
                    where k.id = destino and x.participante_id = privado.mi_participante(p.monteria_id)))
            and (p.puesto_id is null or exists (
                    select 1 from public.marcas k join public.armada_postores x on x.armada_id = k.armada_id
                    where k.id = p.puesto_id and x.participante_id = privado.mi_participante(p.monteria_id)))))
$$;

-- Poner a alguien en un puesto (o quitarle el suyo con `puesto` null). `fijo`: que el sorteo no lo
-- toque. Si el puesto está lleno y quien llega venía de otro, se intercambian; si no venía de
-- ninguno, el que estaba se queda sin puesto. Queda anotado en el chat general.
create function public.asignar_puesto(participante uuid, puesto uuid, fijo boolean default false)
returns void
language plpgsql security definer set search_path = '' as $$
declare
    p public.participantes;
    k public.marcas;
    ocupante public.participantes;
    texto text;
begin
    select * into p from public.participantes x where x.id = participante;
    if not found or not privado.puede_colocar(p, puesto) then
        raise exception 'no permitido' using errcode = '42501';
    end if;
    perform 1 from public.monterias m where m.id = p.monteria_id for update;
    if puesto is null then
        update public.participantes x set puesto_id = null, puesto_fijo = false where x.id = participante;
        perform privado.anotar(p.monteria_id, privado.mi_participante(p.monteria_id), 'puesto',
                               p.nombre || ' se queda sin puesto');
        return;
    end if;
    select * into k from public.marcas m
    where m.id = puesto and m.monteria_id = p.monteria_id and m.tipo = 'puesto';
    if not found then
        raise exception 'no es un puesto de esta montería' using errcode = '23503';
    end if;
    if p.puesto_id = puesto then
        update public.participantes x set puesto_fijo = fijo where x.id = participante;
        return;
    end if;

    if (select count(*) from public.participantes x where x.puesto_id = puesto) >= k.plazas then
        -- Lleno: sale el último que entró (o el único) y va al puesto que deja quien llega.
        select * into ocupante from public.participantes x
        where x.puesto_id = puesto order by x.unido_en desc limit 1;
        update public.participantes x set puesto_id = p.puesto_id,
            puesto_fijo = (p.puesto_id is not null and ocupante.puesto_fijo)
        where x.id = ocupante.id;
    end if;
    update public.participantes x set puesto_id = puesto, puesto_fijo = fijo where x.id = participante;

    texto := p.nombre || ' pasa al puesto ' || coalesce(k.numero::text, k.nombre, '?')
          || coalesce(' (' || (select a.nombre from public.armadas a where a.id = k.armada_id) || ')', '');
    if ocupante.id is not null then
        texto := texto || case when p.puesto_id is null then '; ' || ocupante.nombre || ' se queda sin puesto'
                               else '; ' || ocupante.nombre || ' pasa al que deja' end;
    end if;
    perform privado.anotar(p.monteria_id, privado.mi_participante(p.monteria_id), 'puesto', texto);
end $$;

-- Plazas libres (un puesto doblado aparece dos veces), al azar.
create function privado.plazas_libres(m uuid) returns setof uuid
language sql volatile security definer set search_path = '' as $$
    select k.id from public.marcas k
    cross join lateral generate_series(1, k.plazas - (
        select count(*)::int from public.participantes p where p.puesto_id = k.id)) as hueco
    where k.monteria_id = m and k.tipo = 'puesto'
    order by random()
$$;

-- Sorteo de una vez (modo «botón»): reparte al azar las plazas libres entre los cazadores sin
-- puesto. `rehacer`: antes, quita los puestos no fijos. Sólo con la montería preparada.
create function public.sortear(monteria uuid, rehacer boolean default false)
returns int
language plpgsql security definer set search_path = '' as $$
declare
    k public.monterias;
    repartidos int;
begin
    if not privado.es_organizador(monteria) then
        raise exception 'sólo el organizador' using errcode = '42501';
    end if;
    select * into k from public.monterias x where x.id = monteria for update;
    if k.estado <> 'preparada' then
        raise exception 'el sorteo es antes de empezar' using errcode = '55000';
    end if;
    if rehacer then
        update public.participantes p set puesto_id = null
        where p.monteria_id = monteria and p.rol = 'cazador' and not p.puesto_fijo and p.puesto_id is not null;
    end if;
    with cazadores as (
        select p.id, row_number() over (order by random()) as i
        from public.participantes p
        where p.monteria_id = monteria and p.rol = 'cazador' and p.puesto_id is null
    ), plazas as (
        select x.id, row_number() over () as i from privado.plazas_libres(monteria) as x(id)
    ), reparto as (
        update public.participantes p set puesto_id = plazas.id, puesto_fijo = false
        from cazadores join plazas on plazas.i = cazadores.i
        where p.id = cazadores.id
        returning 1
    )
    select count(*) into repartidos from reparto;
    perform privado.anotar(monteria, privado.mi_participante(monteria), 'sorteo',
        case when rehacer then 'Sorteo repetido: ' else 'Sorteo: ' end || repartidos || ' puestos repartidos'
        || coalesce('; sin puesto: ' || (select string_agg(p.nombre, ', ' order by p.n)
                                         from public.participantes p
                                         where p.monteria_id = monteria and p.rol = 'cazador'
                                           and p.puesto_id is null), ''));
    return repartidos;
end $$;

-- Modo «papeleta»: el organizador elige el modo y abre o cierra el sorteo.
create function public.preparar_sorteo(monteria uuid, modo text, abierto boolean default false)
returns void
language plpgsql security definer set search_path = '' as $$
begin
    if not privado.es_organizador(monteria) then
        raise exception 'sólo el organizador' using errcode = '42501';
    end if;
    update public.monterias k set sorteo_modo = modo, sorteo_abierto = abierto and modo = 'papeleta'
    where k.id = monteria and k.estado = 'preparada';
    if not found then raise exception 'el sorteo es antes de empezar' using errcode = '55000'; end if;
end $$;

-- Un cazador sin puesto saca su papeleta: una plaza libre al azar. Devuelve el puesto.
create function public.sacar_puesto(monteria uuid)
returns uuid
language plpgsql security definer set search_path = '' as $$
declare
    k public.monterias;
    p public.participantes;
    sacado uuid;
    puesto public.marcas;
begin
    select * into k from public.monterias x where x.id = monteria for update;
    p := privado.yo(monteria);
    if p.id is null or p.rol <> 'cazador' then
        raise exception 'no permitido' using errcode = '42501';
    end if;
    if k.estado <> 'preparada' or k.sorteo_modo <> 'papeleta' or not k.sorteo_abierto then
        raise exception 'el sorteo no está abierto' using errcode = '55000';
    end if;
    if p.puesto_id is not null then
        raise exception 'ya tienes puesto' using errcode = '23505';
    end if;
    select x into sacado from privado.plazas_libres(monteria) x limit 1;
    if sacado is null then raise exception 'no quedan puestos libres' using errcode = 'P0002'; end if;
    update public.participantes x set puesto_id = sacado, puesto_fijo = false where x.id = p.id;
    select * into puesto from public.marcas m where m.id = sacado;
    perform privado.anotar(monteria, p.id, 'sorteo', p.nombre || ' saca el puesto '
        || coalesce(puesto.numero::text, puesto.nombre, '?')
        || coalesce(' (' || (select a.nombre from public.armadas a where a.id = puesto.armada_id) || ')', ''));
    return sacado;
end $$;

-- Nombrar o quitar un postor de una armada (sólo el organizador). Tiene que ser postor u
-- organizador de la misma montería; una armada puede tener varios y un postor llevar varias.
create function public.nombrar_postor(armada uuid, participante uuid, postor boolean default true)
returns void
language plpgsql security definer set search_path = '' as $$
declare
    a public.armadas;
begin
    select * into a from public.armadas x where x.id = armada;
    if not found or not privado.es_organizador(a.monteria_id) or not privado.edita_abierta(a.monteria_id) then
        raise exception 'sólo el organizador' using errcode = '42501';
    end if;
    if not postor then
        delete from public.armada_postores x where x.armada_id = armada and x.participante_id = participante;
        return;
    end if;
    if not exists (select 1 from public.participantes p
                   where p.id = participante and p.monteria_id = a.monteria_id
                     and p.rol in ('postor', 'organizador')) then
        raise exception 'tiene que ser postor u organizador de esta montería' using errcode = '23514';
    end if;
    insert into public.armada_postores (armada_id, participante_id) values (armada, participante)
    on conflict do nothing;
end $$;

-- Echar a alguien (el organizador) o salirse uno mismo.
create function public.quitar_participante(participante uuid)
returns void
language plpgsql security definer set search_path = '' as $$
declare
    p public.participantes;
begin
    select * into p from public.participantes x where x.id = participante;
    if not found or not (p.usuario_id = auth.uid() or privado.es_organizador(p.monteria_id)) then
        raise exception 'no permitido' using errcode = '42501';
    end if;
    if p.rol = 'organizador' and (
        select count(*) from public.participantes x
        where x.monteria_id = p.monteria_id and x.rol = 'organizador') = 1 then
        raise exception 'tiene que quedar un organizador' using errcode = '23514';
    end if;
    delete from public.participantes x where x.id = participante;
end $$;

create function public.cambiar_visibilidad(monteria uuid, rol_que_ve text, rol_visto text, visible boolean)
returns void
language plpgsql security definer set search_path = '' as $$
begin
    if not privado.es_organizador(monteria) then
        raise exception 'sólo el organizador' using errcode = '42501';
    end if;
    if visible then
        insert into public.visibilidad (monteria_id, rol_que_ve, rol_visto)
        values (monteria, rol_que_ve, rol_visto) on conflict do nothing;
    else
        delete from public.visibilidad v
        where v.monteria_id = monteria and v.rol_que_ve = cambiar_visibilidad.rol_que_ve
          and v.rol_visto = cambiar_visibilidad.rol_visto;
    end if;
end $$;

-- Guardar la tabla de visibilidad de esta montería como la mía para las siguientes.
create function public.guardar_visibilidad_como_mia(monteria uuid)
returns void
language plpgsql security definer set search_path = '' as $$
begin
    if not privado.es_organizador(monteria) then
        raise exception 'sólo el organizador' using errcode = '42501';
    end if;
    delete from public.visibilidad_usuario u where u.usuario_id = auth.uid();
    insert into public.visibilidad_usuario (usuario_id, rol_que_ve, rol_visto)
    select auth.uid(), v.rol_que_ve, v.rol_visto from public.visibilidad v where v.monteria_id = monteria;
end $$;

create function public.cambiar_telefono_sos(monteria uuid, telefono text)
returns void
language plpgsql security definer set search_path = '' as $$
begin
    if not privado.es_organizador(monteria) then
        raise exception 'sólo el organizador' using errcode = '42501';
    end if;
    update public.monterias k
    set telefono_sos = nullif(regexp_replace(coalesce(telefono, ''), '[\s.-]', '', 'g'), '')
    where k.id = monteria;
end $$;

-- preparada → en_curso → terminada. Para empezar, cada puesto tiene que estar en una armada con
-- al menos un postor.
create function public.cambiar_estado(monteria uuid, estado text)
returns public.monterias
language plpgsql security definer set search_path = '' as $$
declare
    k public.monterias;
    sin_postor int;
begin
    if not privado.es_organizador(monteria) then
        raise exception 'sólo el organizador' using errcode = '42501';
    end if;
    if estado = 'en_curso' then
        select count(*) into sin_postor
        from public.marcas m
        where m.monteria_id = monteria and m.tipo = 'puesto'
          and not exists (select 1 from public.armada_postores x where x.armada_id = m.armada_id);
        if sin_postor > 0 then
            raise exception '% puestos sin armada o sin postor', sin_postor using errcode = '23514';
        end if;
    end if;
    update public.monterias c set
        estado = cambiar_estado.estado,
        sorteo_abierto = false,
        empezada_en  = case when cambiar_estado.estado = 'en_curso' then coalesce(c.empezada_en, now()) else c.empezada_en end,
        terminada_en = case when cambiar_estado.estado = 'terminada' then now() else null end
    where c.id = monteria
    returning * into k;
    return k;
end $$;

-- ---------------------------------------------------------------------------------------------
-- Posiciones (compactas): {"n":3,"a":39.20001,"o":-4.10002,"e":5,"t":1765800000}
-- (a = latitud, o = longitud, 5 decimales ≈ 1 m; e = error en m; t = segundos Unix).
-- ---------------------------------------------------------------------------------------------

-- Al directo si es reciente (por el canal del rol de quien la manda: la app no elige el canal, así
-- que no puede hacerse pasar por otro rol; y, si es postor, también por el de cada armada que lleva) y al
-- rastro si toca (un punto por minuto).
create function privado.registrar_posicion(p public.participantes, codigo text,
                                           lat double precision, lon double precision,
                                           precision_m real, cuando timestamptz, directo boolean)
returns void
language plpgsql security definer set search_path = '' as $$
declare
    datos jsonb;
    ar smallint;
begin
    if directo and cuando > now() - interval '2 minutes' then
        datos := jsonb_strip_nulls(jsonb_build_object(
            'n', p.n, 'a', round(lat::numeric, 5), 'o', round(lon::numeric, 5),
            'e', round(precision_m), 't', extract(epoch from cuando)::bigint));
        perform realtime.send(datos, 'pos', 'p:' || codigo || ':' || p.rol, true);
        for ar in select a.n from public.armada_postores x join public.armadas a on a.id = x.armada_id
                  where x.participante_id = p.id loop
            perform realtime.send(datos, 'pos', 'a:' || codigo || ':' || ar, true);
        end loop;
    end if;
    if not exists (select 1 from public.rastro r
                   where r.participante_id = p.id
                     and r.t > cuando - interval '55 seconds' and r.t < cuando + interval '55 seconds') then
        insert into public.rastro (monteria_id, participante_id, lat, lon, precision_m, t)
        values (p.monteria_id, p.id, lat, lon, precision_m, cuando);
    end if;
end $$;

-- La posición de este móvil, mientras la montería está en curso. `t` es la hora del GPS: lo que
-- llega con retraso va al rastro pero no al directo.
create function public.enviar_posicion(monteria uuid, lat double precision, lon double precision,
                                       precision_m real default null, t timestamptz default now())
returns void
language plpgsql security definer set search_path = '' as $$
declare
    p public.participantes := privado.yo(monteria);
    codigo text;
begin
    if p.id is null then raise exception 'no permitido' using errcode = '42501'; end if;
    select k.codigo into codigo from public.monterias k where k.id = monteria and k.estado = 'en_curso';
    if codigo is null then raise exception 'la montería no está en curso' using errcode = '55000'; end if;
    perform privado.registrar_posicion(p, codigo, lat, lon, precision_m,
                                       least(coalesce(t, now()), now()), true);
end $$;

-- Lo que se quedó sin mandar por falta de cobertura, de una vez: `puntos` =
-- [[lat, lon, error_m, segundos_unix], ...] en orden. Sólo el último va al directo.
create function public.enviar_posiciones(monteria uuid, puntos jsonb)
returns void
language plpgsql security definer set search_path = '' as $$
declare
    p public.participantes := privado.yo(monteria);
    codigo text;
    x jsonb;
    total int := jsonb_array_length(puntos);
    i int := 0;
begin
    if total > 2000 then raise exception 'demasiados puntos' using errcode = '54000'; end if;
    if p.id is null then raise exception 'no permitido' using errcode = '42501'; end if;
    select k.codigo into codigo from public.monterias k where k.id = monteria and k.estado = 'en_curso';
    if codigo is null then raise exception 'la montería no está en curso' using errcode = '55000'; end if;
    for x in select * from jsonb_array_elements(puntos) loop
        i := i + 1;
        perform privado.registrar_posicion(p, codigo, (x ->> 0)::double precision,
            (x ->> 1)::double precision, (x ->> 2)::real,
            least(to_timestamp((x ->> 3)::double precision), now()), i = total);
    end loop;
end $$;

-- Al entrar o reconectar, todo lo cambiado en una sola llamada: montería, participantes,
-- armadas, visibilidad y marcas enteros (son pocos); mensajes desde `desde_mensaje` (los generales
-- y los de mis armadas) y rastro desde `desde`, sólo de quien puedo ver. Sirve también para
-- repasar una montería terminada (con `desde` = su comienzo).
create function public.estado(monteria uuid, desde_mensaje bigint default 0,
                              desde timestamptz default now() - interval '1 hour')
returns jsonb
language plpgsql stable security definer set search_path = '' as $$
declare
    k public.monterias;
begin
    if not privado.es_miembro(monteria) then raise exception 'no permitido' using errcode = '42501'; end if;
    select * into k from public.monterias x where x.id = monteria;
    return jsonb_strip_nulls(jsonb_build_object(
        'k', privado.json_monteria(k) || jsonb_build_object('id', k.id, 'codigo', k.codigo,
             'empezada', extract(epoch from k.empezada_en)::bigint,
             'terminada', extract(epoch from k.terminada_en)::bigint,
             'yo', privado.mi_participante(monteria)),
        'p', (select jsonb_agg(jsonb_strip_nulls(privado.json_participante(p)) order by p.n)
              from public.participantes p where p.monteria_id = monteria),
        'r', (select jsonb_agg(jsonb_strip_nulls(privado.json_armada(a)) order by a.orden, a.n)
              from public.armadas a where a.monteria_id = monteria),
        'v', (select jsonb_agg(jsonb_build_array(v.rol_que_ve, v.rol_visto) order by v.rol_que_ve, v.rol_visto)
              from public.visibilidad v where v.monteria_id = monteria),
        'm', (select jsonb_agg(jsonb_strip_nulls(privado.json_marca(m)))
              from public.marcas m where m.monteria_id = monteria),
        's', (select jsonb_agg(privado.json_mensaje(s) order by s.id)
              from public.mensajes s
              where s.monteria_id = monteria and s.id > desde_mensaje
                and (s.armada_id is null or privado.en_armada(s.armada_id))),
        -- Rastro: {"n": [[a, o, t], ...]} por participante visible.
        'ra', (select jsonb_object_agg(x.n, x.puntos) from (
                select p.n, jsonb_agg(jsonb_build_array(round(r.lat::numeric, 5), round(r.lon::numeric, 5),
                                                        extract(epoch from r.t)::bigint) order by r.t) as puntos
                from public.rastro r join public.participantes p on p.id = r.participante_id
                where r.monteria_id = monteria and r.t > desde
                  and privado.ve_participante(monteria, r.participante_id)
                group by p.n) x)
    ));
end $$;

-- Lo único que se puede llamar sin sesión: lo llama GitHub Actions (.github/workflows/latido.yml)
-- dos veces por semana para que el plan gratuito no pause el proyecto.
create function public.latido() returns text
language sql stable set search_path = '' as $$ select 'ok' $$;

revoke execute on function public.crear_monteria, public.unirse, public.asignar_rol,
    public.asignar_puesto, public.nombrar_postor, public.sortear, public.preparar_sorteo, public.sacar_puesto,
    public.quitar_participante, public.cambiar_visibilidad, public.guardar_visibilidad_como_mia,
    public.cambiar_telefono_sos, public.cambiar_estado, public.enviar_posicion,
    public.enviar_posiciones, public.estado, public.latido from public, anon;
grant execute on function public.crear_monteria, public.unirse, public.asignar_rol,
    public.asignar_puesto, public.nombrar_postor, public.sortear, public.preparar_sorteo, public.sacar_puesto,
    public.quitar_participante, public.cambiar_visibilidad, public.guardar_visibilidad_como_mia,
    public.cambiar_telefono_sos, public.cambiar_estado, public.enviar_posicion,
    public.enviar_posiciones, public.estado, public.latido to authenticated;
grant execute on function public.latido to anon;

-- =============================================================================================
-- Realtime: sólo se escucha (no hay regla de insert: todo lo emite la base de datos)
-- =============================================================================================

create policy "escuchar la montería" on realtime.messages for select to authenticated
    using (realtime.messages.extension = 'broadcast' and privado.puede_escuchar(realtime.topic()));

-- =============================================================================================
-- Limpieza: cada noche se borran las monterías de hace más de 30 días (con todo lo suyo).
-- =============================================================================================

create extension if not exists pg_cron with schema pg_catalog;

create function privado.limpiar() returns void
language sql security definer set search_path = '' as $$
    delete from public.monterias k where coalesce(k.terminada_en, k.creada_en) < now() - interval '30 days';
$$;

select cron.schedule('monteria-limpiar', '17 3 * * *', 'select privado.limpiar()');
