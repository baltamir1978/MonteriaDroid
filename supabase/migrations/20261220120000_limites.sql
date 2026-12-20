-- Topes contra el abuso. La llave pública va dentro de la app y las sesiones son anónimas: sin
-- topes, cualquiera con ella podía llenar la base de datos (el plan gratuito son 500 MB) creando
-- monterías sin fin o metiendo marcas con geometrías enormes. Los números quedan muy por encima
-- de lo que usa una montería de verdad.

-- Una marca: un linde dibujado a mano son unos cientos de puntos (~40 bytes cada uno).
-- «not valid»: no revisa las filas que ya hay, sólo lo que entra o cambia desde ahora.
alter table public.marcas
    add constraint marcas_geometria_tamano check (octet_length(geometria::text) <= 100000) not valid;

-- Marcas por montería.
create function privado.tope_marcas() returns trigger
language plpgsql security definer set search_path = '' as $$
begin
    if (select count(*) from public.marcas k where k.monteria_id = new.monteria_id) >= 2000 then
        raise exception 'demasiadas marcas en esta montería' using errcode = '54000';
    end if;
    return new;
end $$;
create trigger tope before insert on public.marcas
    for each row execute function privado.tope_marcas();

-- Monterías creadas por la misma persona en un día.
create function privado.tope_monterias() returns trigger
language plpgsql security definer set search_path = '' as $$
begin
    if new.creada_por is not null and (
        select count(*) from public.monterias c
        where c.creada_por = new.creada_por and c.creada_en > now() - interval '1 day') >= 20 then
        raise exception 'demasiadas monterías creadas hoy' using errcode = '54000';
    end if;
    return new;
end $$;
create trigger tope before insert on public.monterias
    for each row execute function privado.tope_monterias();

revoke all on function privado.tope_marcas(), privado.tope_monterias() from public, anon, authenticated;
