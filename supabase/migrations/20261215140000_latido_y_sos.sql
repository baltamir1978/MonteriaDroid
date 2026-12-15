-- 1. `latido()`: lo único que se puede llamar sin sesión. Lo llama cada semana GitHub Actions
--    (.github/workflows/latido.yml) para que el plan gratuito no pause el proyecto por falta de uso.
-- 2. Teléfono para «necesito ayuda» por SMS cuando no hay datos: lo pone el organizador (opcional)
--    y lo ven los de la cacería; la app lo guarda al entrar, con datos, para tenerlo sin cobertura.

create function public.latido() returns text
language sql stable set search_path = '' as $$ select 'ok' $$;
revoke execute on function public.latido from public;
grant execute on function public.latido to anon, authenticated;

alter table public.cacerias add column telefono_sos text
    check (telefono_sos ~ '^\+?[0-9]{6,15}$');

create function public.cambiar_telefono_sos(caceria uuid, telefono text)
returns void
language plpgsql security definer set search_path = '' as $$
begin
    if not privado.es_organizador(caceria) then
        raise exception 'sólo el organizador' using errcode = '42501';
    end if;
    update public.cacerias c
    set telefono_sos = nullif(regexp_replace(coalesce(telefono, ''), '[\s.-]', '', 'g'), '')
    where c.id = caceria;
end $$;
revoke execute on function public.cambiar_telefono_sos from public, anon;
grant execute on function public.cambiar_telefono_sos to authenticated;

-- Que viaje con la cacería: en `estado` y en el evento `k` del canal `c:<código>`.
create or replace function privado.emitir_caceria() returns trigger
language plpgsql security definer set search_path = '' as $$
begin
    if new.estado is distinct from old.estado or new.nombre is distinct from old.nombre
       or new.fecha is distinct from old.fecha or new.telefono_sos is distinct from old.telefono_sos then
        perform privado.emitir(new.id, 'k', jsonb_build_object(
            'e', new.estado, 'nombre', new.nombre, 'fecha', new.fecha, 'sos', new.telefono_sos));
    end if;
    return null;
end $$;

create or replace function public.estado(caceria uuid, desde_mensaje bigint default 0,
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
                                'e', k.estado, 'sos', k.telefono_sos, 'yo', privado.mi_participante(caceria)),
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

