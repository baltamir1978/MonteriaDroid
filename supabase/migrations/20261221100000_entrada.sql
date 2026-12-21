-- Cerrar la entrada: cuando ya está todo el mundo, el organizador la cierra y el código deja de
-- servir para entrar. Quien ya está dentro puede volver a entrar (cambiar de teléfono no, eso es
-- otro usuario). Es lo que de verdad protege contra quien prueba códigos al azar.

alter table public.monterias add column entrada_abierta boolean not null default true;

create or replace function privado.json_monteria(k public.monterias) returns jsonb
language sql stable set search_path = '' as $$
    select jsonb_build_object('e', k.estado, 'nombre', k.nombre, 'fecha', k.fecha, 'sos', k.telefono_sos,
                              'sm', k.sorteo_modo, 'sa', k.sorteo_abierto, 'ea', k.entrada_abierta)
$$;

create or replace function public.unirse(codigo text, mi_nombre text)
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
    -- El mismo error que un código que no existe: quien prueba códigos no aprende nada.
    if not k.entrada_abierta and not exists (
        select 1 from public.participantes p where p.monteria_id = k.id and p.usuario_id = yo) then
        raise exception 'código no válido' using errcode = 'P0002';
    end if;

    insert into public.participantes (monteria_id, usuario_id, nombre)
    values (k.id, yo, trim(mi_nombre))
    on conflict (monteria_id, usuario_id) do update set nombre = excluded.nombre;
    return k;
end $$;

create function public.cambiar_entrada(monteria uuid, abierta boolean)
returns void
language plpgsql security definer set search_path = '' as $$
begin
    if not privado.es_organizador(monteria) then
        raise exception 'sólo el organizador' using errcode = '42501';
    end if;
    update public.monterias k set entrada_abierta = coalesce(abierta, true) where k.id = monteria;
end $$;

revoke execute on function public.cambiar_entrada from public, anon;
grant execute on function public.cambiar_entrada to authenticated;
