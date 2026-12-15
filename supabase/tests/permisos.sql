-- Pruebas de las reglas de acceso de Montería. Se pasan con Tools/probar-bd.sh, que aplica las
-- migraciones y este fichero dentro de una transacción y la deshace al final: en el proyecto no
-- queda nada. Cada comprobación escribe «ok: …»; la primera que falla para todo con «FALLO: …».
--
-- Reparto: org (organizador), pos (postor), caz1 y caz2 (cazadores), per (perrero),
-- oje (ojeador) y ajeno (con sesión, pero de otra cacería).

\set ON_ERROR_STOP on

insert into auth.users (id, aud, role, is_anonymous) values
    ('00000000-0000-0000-0000-00000000000a', 'authenticated', 'authenticated', true),
    ('00000000-0000-0000-0000-00000000000b', 'authenticated', 'authenticated', true),
    ('00000000-0000-0000-0000-00000000000c', 'authenticated', 'authenticated', true),
    ('00000000-0000-0000-0000-00000000000d', 'authenticated', 'authenticated', true),
    ('00000000-0000-0000-0000-00000000000e', 'authenticated', 'authenticated', true),
    ('00000000-0000-0000-0000-00000000000f', 'authenticated', 'authenticated', true),
    ('00000000-0000-0000-0000-000000000010', 'authenticated', 'authenticated', true);

create function pg_temp.como(u text) returns void language sql as $$
    select set_config('request.jwt.claims', json_build_object(
        'sub', case u when 'org' then '00000000-0000-0000-0000-00000000000a'
                      when 'pos' then '00000000-0000-0000-0000-00000000000b'
                      when 'caz1' then '00000000-0000-0000-0000-00000000000c'
                      when 'caz2' then '00000000-0000-0000-0000-00000000000d'
                      when 'per' then '00000000-0000-0000-0000-00000000000e'
                      when 'oje' then '00000000-0000-0000-0000-00000000000f'
                      else '00000000-0000-0000-0000-000000000010' end,
        'role', 'authenticated')::text, true);
$$;

create function pg_temp.ok(cond boolean, que text) returns void language plpgsql as $$
begin
    if cond is not true then raise exception 'FALLO: %', que; end if;
    raise notice 'ok: %', que;
end $$;

-- ¿Puede quien soy ahora escuchar el canal de posiciones de ese rol? Es la condición de la regla de
-- `realtime.messages`; que Realtime la aplique de verdad lo prueba Tools/probar-directo.mjs con
-- clientes conectados (aquí no se puede leer la tabla: sus particiones las crea el servicio).
create function pg_temp.lee_canal(codigo text, rol text) returns boolean language sql as $$
    select privado.puede_escuchar('p:' || codigo || ':' || rol)
$$;

set local role authenticated;

do $$
declare
    k public.cacerias;
    otra public.cacerias;
    c uuid;
    id_pos uuid; id_caz1 uuid; id_caz2 uuid; id_per uuid; id_oje uuid; id_org uuid;
    puesto uuid;
    n int;
    fallo boolean;
    quien text;
    rol text;
    esperado boolean;
    -- Lo que cada uno tiene que poder ver con la tabla de serie (rol que ve -> roles vistos).
    vis jsonb := '{
        "org":  ["organizador","postor","cazador","perrero","ojeador"],
        "pos":  ["organizador","postor","cazador","perrero","ojeador"],
        "caz1": ["cazador"],
        "per":  ["cazador","perrero","ojeador"],
        "oje":  ["cazador","perrero","ojeador"],
        "ajeno": []
    }';
begin
    -- Crear y unirse ------------------------------------------------------------------------
    perform pg_temp.como('org');
    k := public.crear_caceria('Prueba', 'Org');
    c := k.id;
    perform pg_temp.ok(k.codigo ~ '^[A-HJ-NP-Z2-9]{6}$', 'código de 6 caracteres sin ambiguos');
    perform pg_temp.ok((select count(*) from public.visibilidad v where v.caceria_id = c) = 17,
                       'la cacería nace con la visibilidad de serie (17 casillas)');

    perform pg_temp.como('pos');  perform public.unirse(lower(k.codigo), 'Postor');
    perform pg_temp.como('caz1'); perform public.unirse(k.codigo, 'Cazador 1');
    perform pg_temp.como('caz2'); perform public.unirse(' ' || k.codigo || ' ', 'Cazador 2');
    perform pg_temp.como('per');  perform public.unirse(k.codigo, 'Perrero');
    perform pg_temp.como('oje');  perform public.unirse(k.codigo, 'Ojeador');

    perform pg_temp.como('ajeno');
    begin
        perform public.unirse('ZZZZZZ', 'Ajeno');
        fallo := false;
    exception when others then fallo := true;
    end;
    perform pg_temp.ok(fallo, 'un código que no existe no deja entrar');
    otra := public.crear_caceria('Otra', 'Ajeno');
    perform pg_temp.ok((select count(*) from public.cacerias) = 1, 'el ajeno sólo ve su cacería');
    perform pg_temp.ok((select count(*) from public.participantes) = 1, 'el ajeno no ve a los de la otra');

    perform pg_temp.como('org');
    perform pg_temp.ok((select count(*) from public.participantes) = 6, 'el organizador ve a los 6');
    select p.id into id_org  from public.participantes p where p.nombre = 'Org';
    select p.id into id_pos  from public.participantes p where p.nombre = 'Postor';
    select p.id into id_caz1 from public.participantes p where p.nombre = 'Cazador 1';
    select p.id into id_caz2 from public.participantes p where p.nombre = 'Cazador 2';
    select p.id into id_per  from public.participantes p where p.nombre = 'Perrero';
    select p.id into id_oje  from public.participantes p where p.nombre = 'Ojeador';
    perform pg_temp.ok((select p.rol from public.participantes p where p.id = id_caz1) = 'cazador',
                       'quien entra es cazador');

    -- Roles ---------------------------------------------------------------------------------
    perform public.asignar_rol(id_pos, 'postor');
    perform pg_temp.como('pos');
    perform public.asignar_rol(id_per, 'perrero');
    perform pg_temp.ok(true, 'un postor asigna roles');
    perform public.asignar_rol(id_oje, 'ojeador');
    begin
        perform public.asignar_rol(id_caz1, 'organizador');
        fallo := false;
    exception when others then fallo := true;
    end;
    perform pg_temp.ok(fallo, 'un postor no hace organizadores');
    perform pg_temp.como('caz1');
    begin
        perform public.asignar_rol(id_caz1, 'postor');
        fallo := false;
    exception when others then fallo := true;
    end;
    perform pg_temp.ok(fallo, 'un cazador no se cambia el rol');
    perform pg_temp.como('org');
    begin
        perform public.asignar_rol(id_org, 'cazador');
        fallo := false;
    exception when others then fallo := true;
    end;
    perform pg_temp.ok(fallo, 'el único organizador no deja de serlo');
    begin
        perform public.quitar_participante(id_org);
        fallo := false;
    exception when others then fallo := true;
    end;
    perform pg_temp.ok(fallo, 'el único organizador no se puede ir');

    -- Cazadero ------------------------------------------------------------------------------
    perform pg_temp.como('pos');
    insert into public.marcas (caceria_id, tipo, numero, geometria)
    values (c, 'puesto', 1, '{"type":"Point","coordinates":[-4.1,39.2]}') returning id into puesto;
    perform pg_temp.ok((select m.creada_por from public.marcas m where m.id = puesto) = id_pos,
                       'un postor pone puestos, y la marca dice quién');
    perform public.asignar_puesto(id_caz1, puesto);
    perform pg_temp.ok(true, 'un postor asigna puestos');

    perform pg_temp.como('caz1');
    perform pg_temp.ok((select count(*) from public.marcas) = 1, 'un cazador ve los puestos');
    perform pg_temp.ok((select p.puesto_id from public.participantes p where p.id = id_caz1) = puesto,
                       'y sabe cuál es el suyo');
    begin
        insert into public.marcas (caceria_id, tipo, geometria)
        values (c, 'puesto', '{"type":"Point","coordinates":[-4,39]}');
        fallo := false;
    exception when others then fallo := true;
    end;
    perform pg_temp.ok(fallo, 'un cazador no pone puestos');
    update public.marcas set numero = 9 where id = puesto;
    perform pg_temp.ok((select m.numero from public.marcas m where m.id = puesto) = 1,
                       'un cazador no cambia puestos');
    delete from public.marcas where id = puesto;
    perform pg_temp.ok((select count(*) from public.marcas) = 1, 'un cazador no borra puestos');
    begin
        perform public.asignar_puesto(id_caz2, puesto);
        fallo := false;
    exception when others then fallo := true;
    end;
    perform pg_temp.ok(fallo, 'un cazador no asigna puestos');

    perform pg_temp.como('ajeno');
    perform pg_temp.ok((select count(*) from public.marcas) = 0, 'el ajeno no ve los puestos');
    begin
        insert into public.marcas (caceria_id, tipo, geometria)
        values (c, 'puesto', '{"type":"Point","coordinates":[-4,39]}');
        fallo := false;
    exception when others then fallo := true;
    end;
    perform pg_temp.ok(fallo, 'el ajeno no pone puestos');
    begin
        perform public.asignar_puesto(id_caz2, (select m.id from public.marcas m limit 1));
        fallo := false;
    exception when others then fallo := true;
    end;
    perform pg_temp.ok(fallo, 'el ajeno no asigna puestos');

    -- Mensajes ------------------------------------------------------------------------------
    perform pg_temp.como('caz1');
    insert into public.mensajes (caceria_id, participante_id, aviso, lat, lon)
    values (c, id_caz1, 'abatida', 39.2, -4.1);
    perform pg_temp.ok(true, 'un cazador manda un aviso');
    begin
        insert into public.mensajes (caceria_id, participante_id, texto) values (c, id_caz2, 'suplantado');
        fallo := false;
    exception when others then fallo := true;
    end;
    perform pg_temp.ok(fallo, 'nadie escribe en nombre de otro');
    perform pg_temp.como('per');
    perform pg_temp.ok((select count(*) from public.mensajes) = 1, 'los avisos llegan a todos');
    perform pg_temp.como('ajeno');
    perform pg_temp.ok((select count(*) from public.mensajes) = 0, 'el ajeno no los ve');

    -- Posiciones ----------------------------------------------------------------------------
    perform pg_temp.como('caz1');
    begin
        perform public.enviar_posicion(c, 39.2, -4.1);
        fallo := false;
    exception when others then fallo := true;
    end;
    perform pg_temp.ok(fallo, 'sin empezar la cacería no se mandan posiciones');
    begin
        perform public.cambiar_estado(c, 'en_curso');
        fallo := false;
    exception when others then fallo := true;
    end;
    perform pg_temp.ok(fallo, 'un cazador no empieza la cacería');

    perform pg_temp.como('org');
    perform public.cambiar_estado(c, 'en_curso');
    foreach quien in array array['org', 'pos', 'caz1', 'caz2', 'per', 'oje'] loop
        perform pg_temp.como(quien);
        perform public.enviar_posicion(c, 39.2, -4.1, 5);
        perform public.enviar_posicion(c, 39.3, -4.2, 5);   -- en el mismo minuto: no va al rastro
    end loop;
    perform pg_temp.como('ajeno');
    begin
        perform public.enviar_posicion(c, 39.2, -4.1);
        fallo := false;
    exception when others then fallo := true;
    end;
    perform pg_temp.ok(fallo, 'el ajeno no manda posiciones a una cacería que no es suya');

    -- Canales en directo: cada uno lee justo los roles de su fila de la tabla.
    for quien in select jsonb_object_keys(vis) loop
        perform pg_temp.como(quien);
        foreach rol in array array['organizador', 'postor', 'cazador', 'perrero', 'ojeador'] loop
            esperado := vis -> quien ? rol;
            perform pg_temp.ok(pg_temp.lee_canal(k.codigo, rol) = esperado,
                format('%s %s el directo de %s', quien, case when esperado then 've' else 'no ve' end, rol));
        end loop;
    end loop;

    -- Rastro guardado: con la misma tabla, y uno mismo siempre.
    perform pg_temp.como('org');
    perform pg_temp.ok((select count(*) from public.rastro) = 6, 'un punto de rastro por minuto y persona');
    perform pg_temp.como('caz1');
    perform pg_temp.ok((select count(*) from public.rastro) = 2, 'un cazador ve el rastro de los cazadores');
    perform pg_temp.como('per');
    perform pg_temp.ok((select count(*) from public.rastro) = 4, 'un perrero, el de cazadores, perrero y ojeador');
    perform pg_temp.como('ajeno');
    perform pg_temp.ok((select count(*) from public.rastro) = 0, 'el ajeno, ninguno');

    -- Cambiar la tabla ----------------------------------------------------------------------
    perform pg_temp.como('pos');
    begin
        perform public.cambiar_visibilidad(c, 'cazador', 'perrero', true);
        fallo := false;
    exception when others then fallo := true;
    end;
    perform pg_temp.ok(fallo, 'un postor no cambia quién ve a quién');

    perform pg_temp.como('org');
    perform public.cambiar_visibilidad(c, 'cazador', 'perrero', true);
    perform public.cambiar_visibilidad(c, 'cazador', 'cazador', false);
    perform pg_temp.como('caz1');
    perform pg_temp.ok(pg_temp.lee_canal(k.codigo, 'perrero'), 'cambiada la tabla, el cazador ve al perrero');
    perform pg_temp.ok(not pg_temp.lee_canal(k.codigo, 'cazador'), 'y deja de ver a los cazadores');
    perform pg_temp.ok((select count(*) from public.rastro) = 2, 'en el rastro, a sí mismo y al perrero');
    perform public.enviar_posicion(c, 39.2, -4.1);
    perform pg_temp.ok(true, 'aunque no vea su propio canal, sigue mandando su posición');

    perform pg_temp.como('org');
    perform public.guardar_visibilidad_como_mia(c);
    otra := public.crear_caceria('Siguiente', 'Org');
    perform pg_temp.ok(exists (select 1 from public.visibilidad v where v.caceria_id = otra.id
                               and v.rol_que_ve = 'cazador' and v.rol_visto = 'perrero'),
                       'la siguiente cacería nace con la tabla guardada');

    -- Red lenta: número corto, canal de la cacería, envío por lotes y estado compacto ----------
    perform pg_temp.como('org');
    perform pg_temp.ok((select array_agg(p.n order by p.n) from public.participantes p where p.caceria_id = c)
                       = array[1, 2, 3, 4, 5, 6]::smallint[], 'cada participante tiene su número corto');
    perform pg_temp.ok(privado.puede_escuchar('c:' || k.codigo), 'un miembro escucha el canal de la cacería');
    perform pg_temp.ok(not privado.puede_escuchar('c:' || k.codigo || ':cazador'), 'un tema mal formado, no');
    perform pg_temp.ok(not privado.puede_escuchar('c:ZZZZZZ'), 'una cacería que no existe, no');
    perform pg_temp.como('ajeno');
    perform pg_temp.ok(not privado.puede_escuchar('c:' || k.codigo), 'el ajeno no escucha el canal de la cacería');
    begin
        perform public.estado(c);
        fallo := false;
    exception when others then fallo := true;
    end;
    perform pg_temp.ok(fallo, 'el ajeno no pide el estado');

    perform pg_temp.como('per');
    perform public.enviar_posiciones(c, jsonb_build_array(
        jsonb_build_array(39.21, -4.11, 8, extract(epoch from now() - interval '5 minutes')),
        jsonb_build_array(39.22, -4.12, 8, extract(epoch from now() - interval '4 minutes')),
        jsonb_build_array(39.23, -4.13, 8, extract(epoch from now() - interval '210 seconds'))));
    perform pg_temp.ok((select count(*) from public.rastro r where r.participante_id = id_per) = 3,
                       'lo pendiente llega de una vez, un punto por minuto (2 de 3 nuevos)');

    perform pg_temp.como('caz2');
    declare
        e jsonb := public.estado(c, 0, now() - interval '1 hour');
    begin
        perform pg_temp.ok(jsonb_array_length(e -> 'p') = 6 and jsonb_array_length(e -> 'm') = 1
                           and jsonb_array_length(e -> 's') = 1,
                           'el estado trae participantes, marcas y mensajes');
        perform pg_temp.ok((select array_agg(x::smallint order by x::smallint) from jsonb_object_keys(e -> 'r') x)
                           = array[(select p.n from public.participantes p where p.id = id_caz2),
                                   (select p.n from public.participantes p where p.id = id_per)],
                           'y el rastro sólo de quien puede ver (él y, con la tabla cambiada, el perrero)');
        perform pg_temp.ok(e -> 'k' ->> 'yo' = id_caz2::text, 'y quién soy');
        raise notice 'estado de una cacería de 6, para un cazador: % bytes', length(e::text);
    end;
    perform pg_temp.ok(public.estado(c, 999999) -> 's' is null, 'pidiendo desde el último mensaje, no los repite');

    -- Teléfono para SOS por SMS ----------------------------------------------------------------
    perform pg_temp.como('pos');
    begin
        perform public.cambiar_telefono_sos(c, '600 000 000');
        fallo := false;
    exception when others then fallo := true;
    end;
    perform pg_temp.ok(fallo, 'un postor no pone el teléfono de SOS');
    perform pg_temp.como('org');
    perform public.cambiar_telefono_sos(c, '+34 600 00-00.00');
    perform pg_temp.como('caz1');
    perform pg_temp.ok(public.estado(c) -> 'k' ->> 'sos' = '+34600000000', 'un cazador recibe el teléfono, limpio');
    perform pg_temp.ok(public.latido() = 'ok', 'el latido contesta');

    -- Terminar ------------------------------------------------------------------------------
    perform pg_temp.como('org');
    perform public.cambiar_estado(c, 'terminada');
    perform pg_temp.como('caz2');
    begin
        perform public.enviar_posicion(c, 39.2, -4.1);
        fallo := false;
    exception when others then fallo := true;
    end;
    perform pg_temp.ok(fallo, 'terminada, no se mandan posiciones');
    perform pg_temp.como('ajeno');
    begin
        perform public.unirse(k.codigo, 'Tarde');
        fallo := false;
    exception when others then fallo := true;
    end;
    perform pg_temp.ok(fallo, 'a una cacería terminada no se entra');

    raise notice 'TODAS LAS PRUEBAS PASAN';
end $$;
