-- Pruebas de las reglas de Montería. Se pasan con Tools/probar-bd.sh, que aplica las migraciones
-- pendientes y este fichero dentro de una transacción y la deshace al final: en el proyecto no
-- queda nada. Cada comprobación escribe «ok: …»; la primera que falla para todo con «FALLO: …».
--
-- Reparto: org (organizador), pos y pos2 (postores), caz1..caz4 (cazadores), per (perrero),
-- oje (ojeador) y ajeno (con sesión, pero de otra montería). Armadas: la A la llevan pos y pos2;
-- la B, sólo pos2 (una armada puede tener varios postores y un postor llevar varias).
-- Mancha: puestos 1 y 2 en la A, 3 y 4 (doblado) en la B, y el 5 sin armada al principio.

\set ON_ERROR_STOP on

insert into auth.users (id, aud, role, is_anonymous)
select ('00000000-0000-0000-0000-0000000000' || lpad(i::text, 2, '0'))::uuid,
       'authenticated', 'authenticated', true
from generate_series(1, 10) i;

create function pg_temp.uid(u text) returns uuid language sql immutable as $$
    select ('00000000-0000-0000-0000-0000000000' || lpad((array_position(
        array['org','pos','pos2','caz1','caz2','caz3','caz4','per','oje','ajeno'], u))::text, 2, '0'))::uuid
$$;

create function pg_temp.como(u text) returns void language sql as $$
    select set_config('request.jwt.claims',
        json_build_object('sub', pg_temp.uid(u), 'role', 'authenticated')::text, true);
$$;

create function pg_temp.ok(cond boolean, que text) returns void language plpgsql as $$
begin
    if cond is not true then raise exception 'FALLO: %', que; end if;
    raise notice 'ok: %', que;
end $$;

-- ¿Falla esta sentencia? (con el usuario de ahora)
create function pg_temp.falla(sql text) returns boolean language plpgsql as $$
begin
    execute sql;
    return false;
exception when others then
    return true;
end $$;

set local role authenticated;

do $$
declare
    k public.monterias;
    otra public.monterias;
    m uuid;
    cod text;
    ids jsonb := '{}';
    ar_a uuid; ar_b uuid;
    p1 uuid; p2 uuid; p3 uuid; p4 uuid; p5 uuid;
    n int;
    quien text;
    rol text;
    esperado boolean;
    e jsonb;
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
    k := public.crear_monteria('Prueba', 'org');
    m := k.id; cod := k.codigo;
    perform pg_temp.ok(cod ~ '^[A-HJ-NP-Z2-9]{6}$', 'código de 6 caracteres sin ambiguos');
    perform pg_temp.ok((select count(*) from public.visibilidad v where v.monteria_id = m) = 17,
                       'la montería nace con la visibilidad de serie (17 casillas)');
    foreach quien in array array['pos', 'pos2', 'caz1', 'caz2', 'caz3', 'caz4', 'per', 'oje'] loop
        perform pg_temp.como(quien);
        perform public.unirse(case when quien = 'pos' then ' ' || lower(cod) || ' ' else cod end, quien);
    end loop;
    perform pg_temp.como('ajeno');
    perform pg_temp.ok(pg_temp.falla($q$select public.unirse('ZZZZZZ', 'ajeno')$q$),
                       'un código que no existe no deja entrar');
    -- Cerrar la entrada
    perform pg_temp.como('caz1');
    perform pg_temp.ok(pg_temp.falla(format('select public.cambiar_entrada(%L, false)', m)),
                       'un cazador no cierra la entrada');
    perform pg_temp.como('org');
    perform public.cambiar_entrada(m, false);
    perform pg_temp.ok((public.estado(m) -> 'k' ->> 'ea') = 'false', 'la entrada cerrada va en el estado');
    perform pg_temp.como('ajeno');
    perform pg_temp.ok(pg_temp.falla(format('select public.unirse(%L, %L)', cod, 'ajeno')),
                       'con la entrada cerrada el código no deja entrar');
    perform pg_temp.como('caz1');
    perform public.unirse(cod, 'caz1');
    perform pg_temp.ok(true, 'quien ya está dentro vuelve a entrar con la entrada cerrada');
    perform pg_temp.como('org');
    perform public.cambiar_entrada(m, true);
    perform pg_temp.ok((public.estado(m) -> 'k' ->> 'ea') = 'true', 'y se vuelve a abrir');
    perform pg_temp.como('ajeno');
    otra := public.crear_monteria('Otra', 'ajeno');
    perform pg_temp.ok((select count(*) from public.monterias) = 1, 'el ajeno sólo ve su montería');
    perform pg_temp.ok((select count(*) from public.participantes) = 1, 'el ajeno no ve a los de la otra');

    perform pg_temp.como('org');
    select jsonb_object_agg(p.nombre, p.id) into ids from public.participantes p;
    perform pg_temp.ok((select array_agg(p.n order by p.n) from public.participantes p)
                       = array[1, 2, 3, 4, 5, 6, 7, 8, 9]::smallint[], 'nueve participantes con su número corto');
    perform pg_temp.ok((select p.rol from public.participantes p where p.nombre = 'caz1') = 'cazador',
                       'quien entra es cazador');

    -- Roles ---------------------------------------------------------------------------------
    perform public.asignar_rol((ids ->> 'pos')::uuid, 'postor');
    perform public.asignar_rol((ids ->> 'pos2')::uuid, 'postor');
    perform pg_temp.como('pos');
    perform public.asignar_rol((ids ->> 'per')::uuid, 'perrero');
    perform public.asignar_rol((ids ->> 'oje')::uuid, 'ojeador');
    perform pg_temp.ok(true, 'un postor pone perreros y ojeadores');
    perform pg_temp.ok(pg_temp.falla(format('select public.asignar_rol(%L, %L)', ids ->> 'caz1', 'postor')),
                       'un postor no hace postores');
    perform pg_temp.ok(pg_temp.falla(format('select public.asignar_rol(%L, %L)', ids ->> 'caz1', 'organizador')),
                       'ni organizadores');
    perform pg_temp.como('caz1');
    perform pg_temp.ok(pg_temp.falla(format('select public.asignar_rol(%L, %L)', ids ->> 'caz1', 'perrero')),
                       'un cazador no se cambia el rol');
    perform pg_temp.como('org');
    perform pg_temp.ok(pg_temp.falla(format('select public.asignar_rol(%L, %L)', ids ->> 'org', 'cazador')),
                       'el único organizador no deja de serlo');
    perform pg_temp.ok(pg_temp.falla(format('select public.quitar_participante(%L)', ids ->> 'org')),
                       'el único organizador no se puede ir');

    -- Armadas y sus postores ----------------------------------------------------------------
    insert into public.armadas (monteria_id, nombre) values (m, 'Armada A') returning armadas.id into ar_a;
    insert into public.armadas (monteria_id, nombre, color) values (m, 'Armada B', '#1565C0')
        returning armadas.id into ar_b;
    perform pg_temp.ok((select array_agg(a.n order by a.n) from public.armadas a) = array[1, 2]::smallint[],
                       'el organizador crea armadas con número corto');
    perform public.nombrar_postor(ar_a, (ids ->> 'pos')::uuid);
    perform public.nombrar_postor(ar_a, (ids ->> 'pos2')::uuid);
    perform public.nombrar_postor(ar_b, (ids ->> 'pos2')::uuid);
    perform pg_temp.ok((select count(*) from public.armada_postores) = 3,
                       'una armada con dos postores y un postor con dos armadas');
    perform pg_temp.ok(pg_temp.falla(format('select public.nombrar_postor(%L, %L)', ar_a, ids ->> 'caz1')),
                       'un cazador no puede ser postor de una armada');
    perform pg_temp.como('pos');
    perform pg_temp.ok(pg_temp.falla(format('select public.nombrar_postor(%L, %L)', ar_b, ids ->> 'pos')),
                       'un postor no nombra postores');
    update public.armadas set nombre = 'Armada del Collado' where armadas.id = ar_a;
    perform pg_temp.ok((select a.nombre from public.armadas a where a.id = ar_a) = 'Armada del Collado',
                       'pero sí cambia el nombre de una armada');
    perform pg_temp.ok(pg_temp.falla(format('insert into public.armada_postores values (%L, %L)', ar_b, ids ->> 'pos')),
                       'ni se mete a mano en la tabla de postores');
    perform pg_temp.como('caz1');
    perform pg_temp.ok((select count(*) from public.armada_postores) = 3, 'todos ven los postores de cada armada');
    perform pg_temp.ok(pg_temp.falla(format('insert into public.armadas (monteria_id, nombre) values (%L, %L)',
                                            m, 'Mía')),
                       'un cazador no crea armadas');

    -- Puestos -------------------------------------------------------------------------------
    perform pg_temp.como('pos');
    insert into public.marcas (monteria_id, tipo, numero, armada_id, geometria)
    values (m, 'puesto', 1, ar_a, '{"type":"Point","coordinates":[-4.1,39.2]}') returning marcas.id into p1;
    insert into public.marcas (monteria_id, tipo, numero, armada_id, geometria)
    values (m, 'puesto', 2, ar_a, '{"type":"Point","coordinates":[-4.1,39.21]}') returning marcas.id into p2;
    perform pg_temp.ok((select k2.creada_por from public.marcas k2 where k2.id = p1) = (ids ->> 'pos')::uuid,
                       'un postor pone puestos, y la marca dice quién');
    perform pg_temp.como('pos2');
    insert into public.marcas (monteria_id, tipo, numero, armada_id, geometria)
    values (m, 'puesto', 3, ar_b, '{"type":"Point","coordinates":[-4.2,39.2]}') returning marcas.id into p3;
    insert into public.marcas (monteria_id, tipo, numero, armada_id, plazas, geometria)
    values (m, 'puesto', 4, ar_b, 2, '{"type":"Point","coordinates":[-4.2,39.21]}') returning marcas.id into p4;
    perform pg_temp.como('org');
    insert into public.marcas (monteria_id, tipo, numero, geometria)
    values (m, 'puesto', 5, '{"type":"Point","coordinates":[-4.3,39.2]}') returning marcas.id into p5;
    perform pg_temp.ok(pg_temp.falla(format(
        'insert into public.marcas (monteria_id, tipo, armada_id, geometria) values (%L, %L, %L, %L)',
        m, 'puesto', gen_random_uuid(), '{"type":"Point","coordinates":[0,0]}')),
        'la armada de un puesto tiene que ser de la montería');

    perform pg_temp.como('caz1');
    perform pg_temp.ok((select count(*) from public.marcas) = 5, 'un cazador ve los puestos');
    perform pg_temp.ok(pg_temp.falla(format(
        'insert into public.marcas (monteria_id, tipo, geometria) values (%L, %L, %L)',
        m, 'puesto', '{"type":"Point","coordinates":[-4,39]}')), 'un cazador no pone puestos');
    update public.marcas set numero = 9 where marcas.id = p1;
    perform pg_temp.ok((select k2.numero from public.marcas k2 where k2.id = p1) = 1, 'ni los cambia');
    delete from public.marcas where marcas.id = p1;
    perform pg_temp.ok((select count(*) from public.marcas) = 5, 'ni los borra');
    perform pg_temp.como('ajeno');
    perform pg_temp.ok((select count(*) from public.marcas) = 0, 'el ajeno no ve los puestos');

    perform pg_temp.como('org');
    perform pg_temp.ok(pg_temp.falla(format('select public.cambiar_estado(%L, %L)', m, 'en_curso')),
                       'no se empieza con un puesto sin armada');

    -- Sorteo con botón ----------------------------------------------------------------------
    perform public.asignar_puesto((ids ->> 'caz1')::uuid, p1, true);
    perform pg_temp.como('caz2');
    perform pg_temp.ok(pg_temp.falla(format('select public.sortear(%L)', m)), 'un cazador no sortea');
    perform pg_temp.como('pos');
    perform pg_temp.ok(pg_temp.falla(format('select public.sortear(%L)', m)), 'un postor tampoco');
    perform pg_temp.como('org');
    n := public.sortear(m);
    perform pg_temp.ok(n = 3, 'el sorteo reparte entre los 3 cazadores sin puesto');
    perform pg_temp.ok((select p.puesto_id from public.participantes p where p.nombre = 'caz1') = p1,
                       'y respeta el puesto fijo');
    perform pg_temp.ok((select count(*) from public.participantes p where p.rol <> 'cazador' and p.puesto_id is not null) = 0,
                       'a postores, perreros y ojeadores no les toca puesto');
    perform pg_temp.ok(not exists (select 1 from public.marcas k2
                                   where k2.tipo = 'puesto'
                                     and (select count(*) from public.participantes p where p.puesto_id = k2.id) > k2.plazas),
                       'ningún puesto con más gente que plazas');
    n := public.sortear(m, true);
    perform pg_temp.ok(n = 3 and (select p.puesto_id from public.participantes p where p.nombre = 'caz1') = p1,
                       'repetido, vuelve a repartir y el fijo sigue');
    perform pg_temp.ok((select count(*) from public.mensajes s where s.aviso = 'sorteo') = 2,
                       'los dos sorteos quedan en el chat general');

    -- Sorteo con papeleta -------------------------------------------------------------------
    perform public.asignar_puesto((ids ->> 'caz4')::uuid, null);
    perform pg_temp.como('caz4');
    perform pg_temp.ok(pg_temp.falla(format('select public.sacar_puesto(%L)', m)),
                       'sin abrir el sorteo no se saca papeleta');
    perform pg_temp.como('org');
    perform public.preparar_sorteo(m, 'papeleta', true);
    perform pg_temp.como('caz4');
    perform pg_temp.ok(public.sacar_puesto(m) is not null, 'abierto, un cazador sin puesto saca el suyo');
    perform pg_temp.ok(pg_temp.falla(format('select public.sacar_puesto(%L)', m)), 'y no saca otro');
    perform pg_temp.como('per');
    perform pg_temp.ok(pg_temp.falla(format('select public.sacar_puesto(%L)', m)), 'un perrero no saca puesto');

    -- Puestos a mano ------------------------------------------------------------------------
    perform pg_temp.como('org');
    -- (Si el sorteo ya le dio el 3, primero a otro: así siempre hay cambio que anotar.)
    if (select p.puesto_id from public.participantes p where p.nombre = 'caz2') = p3 then
        perform public.asignar_puesto((ids ->> 'caz2')::uuid, p2);
    end if;
    perform public.asignar_puesto((ids ->> 'caz2')::uuid, p3);
    perform pg_temp.ok((select array_agg(p.nombre) from public.participantes p where p.puesto_id = p3) = array['caz2'],
                       'el organizador pone a uno en un puesto ocupado y se intercambian');
    perform pg_temp.ok((select count(*) from public.participantes p where p.rol = 'cazador' and p.puesto_id is not null) = 4,
                       'y nadie se queda sin puesto');
    perform pg_temp.ok(exists (select 1 from public.mensajes s where s.aviso = 'puesto' and s.texto like 'caz2 pasa al puesto 3 (Armada B)%'),
                       'queda anotado en el chat general');
    perform pg_temp.como('pos');
    perform pg_temp.ok(pg_temp.falla(format('select public.asignar_puesto(%L, %L)', ids ->> 'caz2', p2)),
                       'un postor no se trae a uno de una armada que no lleva');
    perform pg_temp.ok(pg_temp.falla(format('select public.asignar_puesto(%L, %L)', ids ->> 'caz1', p3)),
                       'ni manda a uno de la suya a otra');
    perform public.asignar_puesto((ids ->> 'caz1')::uuid, p2, true);
    perform pg_temp.ok((select p.puesto_id from public.participantes p where p.nombre = 'caz1') = p2,
                       'dentro de su armada, sí');
    perform pg_temp.como('pos2');
    perform public.asignar_puesto((ids ->> 'caz2')::uuid, p1);
    perform pg_temp.ok((select p.puesto_id from public.participantes p where p.nombre = 'caz2') = p1,
                       'quien lleva dos armadas mueve gente entre ellas');
    perform public.asignar_puesto((ids ->> 'caz2')::uuid, p3);
    perform pg_temp.como('caz3');
    perform pg_temp.ok(pg_temp.falla(format('select public.asignar_puesto(%L, %L)', ids ->> 'caz3', p1)),
                       'un cazador no se cambia de puesto');

    -- Chat de armada ------------------------------------------------------------------------
    perform pg_temp.como('caz1');
    insert into public.mensajes (monteria_id, armada_id, participante_id, texto)
    values (m, ar_a, (ids ->> 'caz1')::uuid, 'Colocado');
    perform pg_temp.ok(true, 'un cazador escribe en el chat de su armada');
    insert into public.mensajes (monteria_id, armada_id, participante_id, aviso)
    values (m, ar_a, (ids ->> 'caz1')::uuid, 'ayuda');
    perform pg_temp.ok((select s.armada_id from public.mensajes s where s.aviso = 'ayuda') is null,
                       '«necesito ayuda» sale siempre al general');
    perform pg_temp.ok(pg_temp.falla(format(
        'insert into public.mensajes (monteria_id, participante_id, aviso, texto) values (%L, %L, %L, %L)',
        m, ids ->> 'caz1', 'sorteo', 'trampa')), 'nadie escribe avisos internos');
    perform pg_temp.ok(pg_temp.falla(format(
        'insert into public.mensajes (monteria_id, participante_id, texto) values (%L, %L, %L)',
        m, ids ->> 'caz2', 'suplantado')), 'ni en nombre de otro');
    perform pg_temp.como('pos');
    perform pg_temp.ok((select count(*) from public.mensajes s where s.armada_id = ar_a) = 1,
                       'un postor lee su armada');
    insert into public.mensajes (monteria_id, armada_id, participante_id, aviso)
    values (m, ar_a, (ids ->> 'pos')::uuid, 'tirar');
    perform pg_temp.ok(true, 'y le manda «se puede tirar»');
    perform pg_temp.como('pos2');
    perform pg_temp.ok((select count(*) from public.mensajes s where s.armada_id = ar_a) = 2,
                       'el otro postor de la armada también la lee');
    perform pg_temp.como('caz2');
    perform pg_temp.ok((select count(*) from public.mensajes s where s.armada_id = ar_a) = 0,
                       'los de otra armada no la leen');
    perform pg_temp.ok(pg_temp.falla(format(
        'insert into public.mensajes (monteria_id, armada_id, participante_id, texto) values (%L, %L, %L, %L)',
        m, ar_a, ids ->> 'caz2', 'hola')), 'ni escriben en ella');
    perform pg_temp.como('per');
    perform pg_temp.ok((select count(*) from public.mensajes s where s.aviso = 'ayuda') = 1,
                       'el general lo ven todos');
    perform pg_temp.ok((select count(*) from public.mensajes s where s.armada_id is not null) = 0,
                       'un perrero no lee las armadas');
    perform pg_temp.como('org');
    perform pg_temp.ok((select count(*) from public.mensajes s where s.armada_id = ar_a) = 2,
                       'el organizador lee todas las armadas');

    -- Un mensaje reintentado (mismo uid) no se repite.
    perform pg_temp.como('caz1');
    insert into public.mensajes (monteria_id, participante_id, texto, uid)
    values (m, (ids ->> 'caz1')::uuid, 'Reintentado', '11111111-1111-1111-1111-111111111111');
    insert into public.mensajes (monteria_id, participante_id, texto, uid)
    values (m, (ids ->> 'caz1')::uuid, 'Reintentado', '11111111-1111-1111-1111-111111111111')
    on conflict (uid) do nothing;
    perform pg_temp.ok((select count(*) from public.mensajes s where s.texto = 'Reintentado') = 1,
                       'un mensaje reintentado con el mismo uid no se repite');
    perform pg_temp.como('org');

    -- Canales -------------------------------------------------------------------------------
    perform pg_temp.ok(privado.puede_escuchar('c:' || cod), 'un miembro escucha el canal de la montería');
    perform pg_temp.ok(not privado.puede_escuchar('c:' || cod || ':cazador'), 'un tema mal formado, no');
    perform pg_temp.ok(not privado.puede_escuchar('c:ZZZZZZ'), 'una montería que no existe, no');
    perform pg_temp.ok(privado.puede_escuchar('a:' || cod || ':1') and privado.puede_escuchar('a:' || cod || ':2'),
                       'el organizador escucha todas las armadas');
    perform pg_temp.como('caz1');
    perform pg_temp.ok(privado.puede_escuchar('a:' || cod || ':1') and not privado.puede_escuchar('a:' || cod || ':2'),
                       'un cazador, sólo la suya');
    perform pg_temp.como('pos');
    perform pg_temp.ok(privado.puede_escuchar('a:' || cod || ':1') and not privado.puede_escuchar('a:' || cod || ':2'),
                       'un postor, las que lleva');
    perform pg_temp.como('pos2');
    perform pg_temp.ok(privado.puede_escuchar('a:' || cod || ':1') and privado.puede_escuchar('a:' || cod || ':2'),
                       'y el que lleva dos, las dos');
    perform pg_temp.como('per');
    perform pg_temp.ok(not privado.puede_escuchar('a:' || cod || ':1'), 'un perrero, ninguna');
    perform pg_temp.como('ajeno');
    perform pg_temp.ok(not privado.puede_escuchar('c:' || cod), 'el ajeno no escucha la montería');
    perform pg_temp.ok(pg_temp.falla(format('select public.estado(%L)', m)), 'ni pide su estado');
    for quien in select jsonb_object_keys(vis) loop
        perform pg_temp.como(quien);
        foreach rol in array array['organizador', 'postor', 'cazador', 'perrero', 'ojeador'] loop
            esperado := vis -> quien ? rol;
            perform pg_temp.ok(privado.puede_escuchar('p:' || cod || ':' || rol) = esperado,
                format('%s %s el directo de %s', quien, case when esperado then 've' else 'no ve' end, rol));
        end loop;
    end loop;

    -- Posiciones ----------------------------------------------------------------------------
    perform pg_temp.como('caz1');
    perform pg_temp.ok(pg_temp.falla(format('select public.enviar_posicion(%L, 39.2, -4.1)', m)),
                       'sin empezar no se mandan posiciones');
    perform pg_temp.ok(pg_temp.falla(format('select public.cambiar_estado(%L, %L)', m, 'en_curso')),
                       'un cazador no empieza la montería');
    perform pg_temp.como('pos');
    update public.marcas set armada_id = ar_a where marcas.id = p5;
    perform pg_temp.como('org');
    perform public.cambiar_estado(m, 'en_curso');
    perform pg_temp.ok(true, 'con todos los puestos en armadas con postor, empieza');
    perform pg_temp.ok(pg_temp.falla(format('select public.sortear(%L)', m)), 'empezada, no se sortea');
    perform public.asignar_puesto((ids ->> 'caz3')::uuid, p5);
    perform pg_temp.ok(true, 'pero el organizador sigue pudiendo mover puestos');

    foreach quien in array array['org', 'pos', 'pos2', 'caz1', 'caz2', 'caz3', 'caz4', 'per', 'oje'] loop
        perform pg_temp.como(quien);
        perform public.enviar_posicion(m, 39.2, -4.1, 5);
        perform public.enviar_posicion(m, 39.3, -4.2, 5);   -- en el mismo minuto: no va al rastro
    end loop;
    perform pg_temp.como('ajeno');
    perform pg_temp.ok(pg_temp.falla(format('select public.enviar_posicion(%L, 39.2, -4.1)', m)),
                       'el ajeno no manda posiciones');
    perform pg_temp.como('org');
    perform pg_temp.ok((select count(*) from public.rastro) = 9, 'un punto de rastro por minuto y persona');
    perform pg_temp.como('caz1');
    perform pg_temp.ok((select count(*) from public.rastro) = 6,
                       'un cazador ve a los 4 cazadores y a los 2 postores de su armada');
    perform pg_temp.como('caz2');
    perform pg_temp.ok((select count(*) from public.rastro) = 5,
                       'el de la otra armada, a los 4 cazadores y a su único postor');
    perform pg_temp.como('per');
    perform pg_temp.ok((select count(*) from public.rastro) = 6, 'un perrero, a cazadores, perrero y ojeador');
    perform pg_temp.como('ajeno');
    perform pg_temp.ok((select count(*) from public.rastro) = 0, 'el ajeno, a nadie');

    perform pg_temp.como('per');
    perform public.enviar_posiciones(m, jsonb_build_array(
        jsonb_build_array(39.21, -4.11, 8, extract(epoch from now() - interval '5 minutes')),
        jsonb_build_array(39.22, -4.12, 8, extract(epoch from now() - interval '4 minutes')),
        jsonb_build_array(39.23, -4.13, 8, extract(epoch from now() - interval '210 seconds'))));
    perform pg_temp.ok((select count(*) from public.rastro r where r.participante_id = (ids ->> 'per')::uuid) = 3,
                       'lo pendiente llega de una vez, un punto por minuto');

    -- Visibilidad configurable --------------------------------------------------------------
    perform pg_temp.como('pos');
    perform pg_temp.ok(pg_temp.falla(format('select public.cambiar_visibilidad(%L, %L, %L, true)',
                                            m, 'cazador', 'perrero')), 'un postor no cambia quién ve a quién');
    perform pg_temp.como('org');
    perform public.cambiar_visibilidad(m, 'cazador', 'perrero', true);
    perform public.cambiar_visibilidad(m, 'cazador', 'cazador', false);
    perform pg_temp.como('caz1');
    perform pg_temp.ok(privado.puede_escuchar('p:' || cod || ':perrero'), 'cambiada la tabla, el cazador ve al perrero');
    perform pg_temp.ok(not privado.puede_escuchar('p:' || cod || ':cazador'), 'y deja de ver a los cazadores');
    perform pg_temp.ok((select count(*) from public.rastro) = 6,
                       'en el rastro: él, sus 2 postores y los 3 puntos del perrero');
    perform public.enviar_posicion(m, 39.2, -4.1);
    perform pg_temp.ok(true, 'aunque no vea su propio canal, sigue mandando su posición');
    perform pg_temp.como('org');
    perform public.guardar_visibilidad_como_mia(m);
    otra := public.crear_monteria('Siguiente', 'org');
    perform pg_temp.ok(exists (select 1 from public.visibilidad v
                               where v.monteria_id = otra.id
                                 and v.rol_que_ve = 'cazador' and v.rol_visto = 'perrero'),
                       'la siguiente montería nace con la tabla guardada');

    -- SOS, estado y latido ------------------------------------------------------------------
    perform pg_temp.como('pos');
    perform pg_temp.ok(pg_temp.falla(format('select public.cambiar_telefono_sos(%L, %L)', m, '600000000')),
                       'un postor no pone el teléfono de SOS');
    perform pg_temp.como('org');
    perform public.cambiar_telefono_sos(m, '+34 600 00-00.00');
    perform pg_temp.como('caz2');
    e := public.estado(m, 0, now() - interval '1 hour');
    perform pg_temp.ok(e -> 'k' ->> 'sos' = '+34600000000', 'un cazador recibe el teléfono de SOS, limpio');
    perform pg_temp.ok(jsonb_array_length(e -> 'p') = 9 and jsonb_array_length(e -> 'r') = 2
                       and jsonb_array_length(e -> 'm') = 5, 'el estado trae participantes, armadas y puestos');
    perform pg_temp.ok((select jsonb_agg(x -> 'postores' order by x ->> 'n') from jsonb_array_elements(e -> 'r') x)
                       = '[[2, 3], [3]]'::jsonb, 'con los postores de cada armada');
    perform pg_temp.ok(not exists (select 1 from jsonb_array_elements(e -> 's') x where x ? 'ar'),
                       'y sólo los mensajes que puede leer (ninguno de la armada A)');
    perform pg_temp.ok(e -> 'k' ->> 'yo' = ids ->> 'caz2', 'y quién es');
    raise notice 'estado de una montería de 9 para un cazador: % bytes', length(e::text);
    perform pg_temp.ok(public.estado(m, 999999) -> 's' is null, 'pidiendo desde el último mensaje, no los repite');
    perform pg_temp.ok(public.latido() = 'ok', 'el latido contesta');

    -- Quitar postores ----------------------------------------------------------------------
    perform pg_temp.como('org');

    -- Topes contra el abuso ----------------------------------------------------------------
    perform pg_temp.ok(pg_temp.falla(format($q$insert into public.marcas (monteria_id, tipo, geometria)
        values (%L, 'otro', jsonb_build_object('type', 'LineString', 'coordinates',
            (select jsonb_agg(jsonb_build_array(g, g)) from generate_series(1, 20000) g)))$q$, m)),
                       'una marca con una geometría enorme no entra');
    perform pg_temp.ok(not pg_temp.falla(format($q$insert into public.marcas (monteria_id, tipo, geometria)
        values (%L, 'otro', jsonb_build_object('type', 'LineString', 'coordinates',
            (select jsonb_agg(jsonb_build_array(g, g)) from generate_series(1, 500) g)))$q$, m)),
                       'pero un linde de 500 puntos, sí');
    perform public.asignar_rol((ids ->> 'pos')::uuid, 'cazador');
    perform pg_temp.ok((select count(*) from public.armada_postores x where x.participante_id = (ids ->> 'pos')::uuid) = 0,
                       'quien deja de ser postor deja sus armadas');
    perform public.nombrar_postor(ar_b, (ids ->> 'pos2')::uuid, false);
    perform pg_temp.ok((select count(*) from public.armada_postores) = 1, 'y el organizador quita postores de una armada');

    -- Terminar ------------------------------------------------------------------------------
    perform public.cambiar_estado(m, 'terminada');
    perform pg_temp.como('caz2');
    perform pg_temp.ok(pg_temp.falla(format('select public.enviar_posicion(%L, 39.2, -4.1)', m)),
                       'terminada, no se mandan posiciones');
    perform pg_temp.ok(public.estado(m) is not null, 'pero se puede repasar');
    perform pg_temp.como('pos2');
    update public.marcas set numero = 99 where marcas.id = p1;
    perform pg_temp.ok((select k2.numero from public.marcas k2 where k2.id = p1) = 1, 'ni se toca la mancha');
    perform pg_temp.como('ajeno');
    perform pg_temp.ok(pg_temp.falla(format('select public.unirse(%L, %L)', cod, 'tarde')),
                       'a una montería terminada no se entra');

    raise notice 'TODAS LAS PRUEBAS PASAN';
end $$;
