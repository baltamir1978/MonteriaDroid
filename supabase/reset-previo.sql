-- Borra el esquema de las migraciones del 15-dic-2026 por la mañana («cacería»), que se
-- sustituyeron por 20261215200000_monteria.sql. Sólo hace falta una vez, antes de aplicarla.
select cron.unschedule('monteria-limpiar') where exists (select 1 from cron.job where jobname = 'monteria-limpiar');
drop policy if exists "recibir posiciones" on realtime.messages;
drop policy if exists "escuchar la cacería" on realtime.messages;
drop schema if exists privado cascade;
drop table if exists public.rastro, public.mensajes, public.marcas, public.visibilidad_usuario,
    public.visibilidad, public.participantes, public.cacerias, public.tipos_aviso,
    public.visibilidad_defecto, public.roles cascade;
drop function if exists public.crear_caceria, public.unirse, public.asignar_rol, public.asignar_puesto,
    public.quitar_participante, public.cambiar_visibilidad, public.guardar_visibilidad_como_mia,
    public.cambiar_estado, public.enviar_posicion, public.enviar_posiciones, public.estado,
    public.latido, public.cambiar_telefono_sos;
delete from supabase_migrations.schema_migrations
where version in ('20261215100000', '20261215120000', '20261215140000');
