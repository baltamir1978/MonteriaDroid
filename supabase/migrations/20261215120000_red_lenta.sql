-- Montería: lo mínimo por la red, para que vaya con 2G (GPRS/EDGE: 20-200 kbit/s, medio segundo
-- o más de latencia y cortes).
--
-- 1. Nada de `postgres_changes` (cada cambio llega con el esquema, los tipos y la fila entera,
--    ~600 bytes): los cambios los manda la propia base de datos, compactos, por un único canal
--    privado de la cacería, `c:<código>`.
-- 2. Los temas llevan el código de la cacería (6 letras) en vez del UUID: el tema viaja en cada
--    mensaje. Posiciones en `p:<código>:<rol>`.
-- 3. Cada participante tiene un número corto (`n`) dentro de su cacería: las posiciones dicen
--    `n`, no el UUID.
-- 4. Posición compacta: {"n":3,"a":39.20001,"o":-4.10002,"e":5,"t":1765800000}
--    (a = latitud, o = longitud, 5 decimales ≈ 1 m; e = error en m; t = segundos Unix).
-- 5. `enviar_posiciones`: lo que se quedó sin mandar por falta de cobertura, de una vez.

-- ---------------------------------------------------------------------------------------------
-- Número corto de cada participante
-- ---------------------------------------------------------------------------------------------

alter table public.participantes add column n smallint;
update public.participantes p set n = x.n
from (select id, row_number() over (partition by caceria_id order by unido_en, id) as n
      from public.participantes) x
where x.id = p.id;
alter table public.participantes alter column n set not null;
alter table public.participantes add constraint participantes_n unique (caceria_id, n);

create function privado.numerar_participante() returns trigger
language plpgsql security definer set search_path = '' as $$
begin
    -- Bloquea la cacería para que dos que entran a la vez no se lleven el mismo número.
    perform 1 from public.cacerias k where k.id = new.caceria_id for update;
    select coalesce(max(p.n), 0) + 1 into new.n
    from public.participantes p where p.caceria_id = new.caceria_id;
    return new;
end $$;
create trigger numerar before insert on public.participantes
    for each row execute function privado.numerar_participante();

-- ---------------------------------------------------------------------------------------------
-- Temas de Realtime: `c:<código>` (todo lo de la cacería) y `p:<código>:<rol>` (posiciones)
-- ---------------------------------------------------------------------------------------------

drop policy "recibir posiciones" on realtime.messages;
drop function privado.puede_recibir(text);
drop function privado.tema_pos(text);

create function privado.caceria_de_codigo(codigo text) returns uuid
language sql stable security definer set search_path = '' as $$
    select k.id from public.cacerias k where k.codigo = caceria_de_codigo.codigo
$$;

create function privado.puede_escuchar(tema text) returns boolean
language plpgsql stable security definer set search_path = '' as $$
declare
    m text[];
    c uuid;
begin
    m := regexp_match(tema, '^([cp]):([A-HJ-NP-Z2-9]{6})(?::([a-z_]{1,30}))?$');
    if m is null then return false; end if;
    c := privado.caceria_de_codigo(m[2]);
    if c is null then return false; end if;
    if m[1] = 'c' then
        return m[3] is null and privado.es_miembro(c);
    end if;
    return m[3] is not null and privado.ve_rol(c, m[3]);
end $$;

grant execute on function privado.caceria_de_codigo, privado.puede_escuchar to authenticated;

-- Nadie emite desde la app (no hay regla de insert): todo lo manda la base de datos.
create policy "escuchar la cacería" on realtime.messages for select to authenticated
    using (realtime.messages.extension = 'broadcast' and privado.puede_escuchar(realtime.topic()));

-- Ya no hacen falta los cambios de tablas.
alter publication supabase_realtime drop table
    public.cacerias, public.participantes, public.visibilidad, public.marcas, public.mensajes;

-- ---------------------------------------------------------------------------------------------
-- Cambios de la cacería por `c:<código>`, compactos. Eventos:
--   k  cacería   {"e":estado,"nombre","fecha"}
--   p  participante {"id","n","nombre","rol","puesto"}      (borrado: {"id","x":1})
--   v  visibilidad  {"v":[["cazador","cazador"],...]}       (la tabla entera: es pequeña)
--   m  marca     {"id","tipo","nombre","num","g":geometría}  (borrada: {"id","x":1})
--   s  mensaje   {"id","n","txt","av","a","o","t"}
-- Al reconectar, la app pide lo que haya cambiado desde la última vez (ver CLAUDE.md).
-- ---------------------------------------------------------------------------------------------

create function privado.emitir(c uuid, evento text, datos jsonb) returns void
language plpgsql security definer set search_path = '' as $$
declare
    codigo text := (select k.codigo from public.cacerias k where k.id = c);
begin
    if codigo is not null then
        perform realtime.send(jsonb_strip_nulls(datos), evento, 'c:' || codigo, true);
    end if;
end $$;

create function privado.emitir_caceria() returns trigger
language plpgsql security definer set search_path = '' as $$
begin
    if new.estado is distinct from old.estado or new.nombre is distinct from old.nombre
       or new.fecha is distinct from old.fecha then
        perform privado.emitir(new.id, 'k',
            jsonb_build_object('e', new.estado, 'nombre', new.nombre, 'fecha', new.fecha));
    end if;
    return null;
end $$;
create trigger emitir after update on public.cacerias
    for each row execute function privado.emitir_caceria();

create function privado.emitir_participante() returns trigger
language plpgsql security definer set search_path = '' as $$
begin
    if tg_op = 'DELETE' then
        perform privado.emitir(old.caceria_id, 'p', jsonb_build_object('id', old.id, 'x', 1));
    else
        perform privado.emitir(new.caceria_id, 'p', jsonb_build_object(
            'id', new.id, 'n', new.n, 'nombre', new.nombre, 'rol', new.rol, 'puesto', new.puesto_id));
    end if;
    return null;
end $$;
create trigger emitir after insert or update or delete on public.participantes
    for each row execute function privado.emitir_participante();

-- Por sentencia, no por fila: al crear una cacería entran 17 casillas de golpe y basta un mensaje.
create function privado.emitir_visibilidad_de(cacerias uuid[]) returns void
language plpgsql security definer set search_path = '' as $$
declare
    c uuid;
begin
    foreach c in array cacerias loop
        perform privado.emitir(c, 'v', jsonb_build_object('v', coalesce((
            select jsonb_agg(jsonb_build_array(v.rol_que_ve, v.rol_visto) order by v.rol_que_ve, v.rol_visto)
            from public.visibilidad v where v.caceria_id = c), '[]'::jsonb)));
    end loop;
end $$;

create function privado.emitir_visibilidad_nuevas() returns trigger
language plpgsql security definer set search_path = '' as $$
begin
    perform privado.emitir_visibilidad_de(array(select distinct caceria_id from nuevas));
    return null;
end $$;
create trigger emitir_nuevas after insert on public.visibilidad
    referencing new table as nuevas
    for each statement execute function privado.emitir_visibilidad_nuevas();

create function privado.emitir_visibilidad_quitadas() returns trigger
language plpgsql security definer set search_path = '' as $$
begin
    perform privado.emitir_visibilidad_de(array(select distinct caceria_id from quitadas));
    return null;
end $$;
create trigger emitir_quitadas after delete on public.visibilidad
    referencing old table as quitadas
    for each statement execute function privado.emitir_visibilidad_quitadas();

create function privado.emitir_marca() returns trigger
language plpgsql security definer set search_path = '' as $$
begin
    if tg_op = 'DELETE' then
        perform privado.emitir(old.caceria_id, 'm', jsonb_build_object('id', old.id, 'x', 1));
    else
        perform privado.emitir(new.caceria_id, 'm', jsonb_build_object(
            'id', new.id, 'tipo', new.tipo, 'nombre', new.nombre, 'num', new.numero, 'g', new.geometria));
    end if;
    return null;
end $$;
create trigger emitir after insert or update or delete on public.marcas
    for each row execute function privado.emitir_marca();

create function privado.emitir_mensaje() returns trigger
language plpgsql security definer set search_path = '' as $$
begin
    perform privado.emitir(new.caceria_id, 's', jsonb_build_object(
        'id', new.id,
        'n', (select p.n from public.participantes p where p.id = new.participante_id),
        'txt', new.texto, 'av', new.aviso,
        'a', round(new.lat::numeric, 5), 'o', round(new.lon::numeric, 5),
        't', extract(epoch from new.creado_en)::bigint));
    return null;
end $$;
create trigger emitir after insert on public.mensajes
    for each row execute function privado.emitir_mensaje();

-- ---------------------------------------------------------------------------------------------
-- Posiciones compactas
-- ---------------------------------------------------------------------------------------------

-- Una posición: al directo si es reciente y al rastro si toca (un punto por minuto).
create function privado.registrar_posicion(p public.participantes, codigo text,
                                           lat double precision, lon double precision,
                                           precision_m real, cuando timestamptz, directo boolean)
returns void
language plpgsql security definer set search_path = '' as $$
begin
    if directo and cuando > now() - interval '2 minutes' then
        perform realtime.send(jsonb_strip_nulls(jsonb_build_object(
                'n', p.n, 'a', round(lat::numeric, 5), 'o', round(lon::numeric, 5),
                'e', round(precision_m), 't', extract(epoch from cuando)::bigint)),
            'pos', 'p:' || codigo || ':' || p.rol, true);
    end if;
    if not exists (select 1 from public.rastro r
                   where r.participante_id = p.id
                     and r.t > cuando - interval '55 seconds' and r.t < cuando + interval '55 seconds') then
        insert into public.rastro (caceria_id, participante_id, lat, lon, precision_m, t)
        values (p.caceria_id, p.id, lat, lon, precision_m, cuando);
    end if;
end $$;

create or replace function public.enviar_posicion(caceria uuid, lat double precision, lon double precision,
                                                  precision_m real default null, t timestamptz default now())
returns void
language plpgsql security definer set search_path = '' as $$
declare
    p public.participantes;
    codigo text;
begin
    select * into p from public.participantes x
    where x.caceria_id = caceria and x.usuario_id = auth.uid();
    if not found then raise exception 'no permitido' using errcode = '42501'; end if;
    select k.codigo into codigo from public.cacerias k where k.id = caceria and k.estado = 'en_curso';
    if codigo is null then raise exception 'la cacería no está en curso' using errcode = '55000'; end if;
    perform privado.registrar_posicion(p, codigo, lat, lon, precision_m,
                                       least(coalesce(t, now()), now()), true);
end $$;

-- Lo pendiente de una vez: `puntos` = [[lat, lon, error_m, segundos_unix], ...] en orden. Sólo el
-- último va al directo (si es reciente); todos, al rastro (uno por minuto).
create function public.enviar_posiciones(caceria uuid, puntos jsonb)
returns void
language plpgsql security definer set search_path = '' as $$
declare
    p public.participantes;
    codigo text;
    x jsonb;
    total int := jsonb_array_length(puntos);
    i int := 0;
begin
    if total > 2000 then raise exception 'demasiados puntos' using errcode = '54000'; end if;
    select * into p from public.participantes y
    where y.caceria_id = caceria and y.usuario_id = auth.uid();
    if not found then raise exception 'no permitido' using errcode = '42501'; end if;
    select k.codigo into codigo from public.cacerias k where k.id = caceria and k.estado = 'en_curso';
    if codigo is null then raise exception 'la cacería no está en curso' using errcode = '55000'; end if;
    for x in select * from jsonb_array_elements(puntos) loop
        i := i + 1;
        perform privado.registrar_posicion(p, codigo, (x ->> 0)::double precision,
            (x ->> 1)::double precision, (x ->> 2)::real,
            least(to_timestamp((x ->> 3)::double precision), now()), i = total);
    end loop;
end $$;

revoke execute on function public.enviar_posiciones from public, anon;
grant execute on function public.enviar_posiciones to authenticated;
revoke execute on function privado.registrar_posicion, privado.emitir, privado.emitir_visibilidad_de
    from public, authenticated;

-- Al reconectar, todo lo que haya cambiado en una sola llamada (en vez de una consulta por
-- tabla): participantes y marcas enteros (son pocos), mensajes desde `desde_mensaje` y rastro
-- desde `desde`, sólo de quienes puedo ver. Formato compacto, como los eventos de `c:<código>`.
create function public.estado(caceria uuid, desde_mensaje bigint default 0,
                              desde timestamptz default now() - interval '1 hour')
returns jsonb
language plpgsql stable security definer set search_path = '' as $$
declare
    k public.cacerias;
begin
    if not privado.es_miembro(caceria) then raise exception 'no permitido' using errcode = '42501'; end if;
    select * into k from public.cacerias x where x.id = caceria;
    return jsonb_strip_nulls(jsonb_build_object(
        'k', jsonb_build_object('id', k.id, 'codigo', k.codigo, 'nombre', k.nombre, 'fecha', k.fecha,
                                'e', k.estado, 'yo', privado.mi_participante(caceria)),
        'p', (select jsonb_agg(jsonb_build_object('id', p.id, 'n', p.n, 'nombre', p.nombre,
                                                  'rol', p.rol, 'puesto', p.puesto_id) order by p.n)
              from public.participantes p where p.caceria_id = caceria),
        'v', (select jsonb_agg(jsonb_build_array(v.rol_que_ve, v.rol_visto) order by v.rol_que_ve, v.rol_visto)
              from public.visibilidad v where v.caceria_id = caceria),
        'm', (select jsonb_agg(jsonb_build_object('id', m.id, 'tipo', m.tipo, 'nombre', m.nombre,
                                                  'num', m.numero, 'g', m.geometria))
              from public.marcas m where m.caceria_id = caceria),
        's', (select jsonb_agg(jsonb_strip_nulls(jsonb_build_object(
                    'id', s.id, 'n', p.n, 'txt', s.texto, 'av', s.aviso,
                    'a', round(s.lat::numeric, 5), 'o', round(s.lon::numeric, 5),
                    't', extract(epoch from s.creado_en)::bigint)) order by s.id)
              from public.mensajes s left join public.participantes p on p.id = s.participante_id
              where s.caceria_id = caceria and s.id > desde_mensaje),
        -- Rastro: {"n": [[a, o, t], ...]} por participante visible.
        'r', (select jsonb_object_agg(x.n, x.puntos) from (
                select p.n, jsonb_agg(jsonb_build_array(round(r.lat::numeric, 5), round(r.lon::numeric, 5),
                                                        extract(epoch from r.t)::bigint) order by r.t) as puntos
                from public.rastro r join public.participantes p on p.id = r.participante_id
                where r.caceria_id = caceria and r.t > desde
                  and privado.ve_participante(caceria, r.participante_id)
                group by p.n) x)
    ));
end $$;

revoke execute on function public.estado from public, anon;
grant execute on function public.estado to authenticated;
