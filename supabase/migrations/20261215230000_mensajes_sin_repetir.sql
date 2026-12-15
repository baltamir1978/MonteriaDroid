-- Mensajes sin repetir: la app guarda en el móvil lo que no ha podido mandar (sin cobertura) y lo
-- reintenta; si la respuesta del primer intento se perdió por el camino, el mensaje llegaría dos
-- veces («Necesito ayuda» repetido asusta). Cada mensaje lleva un identificador que pone el móvil
-- (`uid`) y se inserta con «on conflict do nothing».
alter table public.mensajes add column uid uuid unique;
