-- DEC-L137: ADMIN cambia el correo de ingreso de cualquier usuario. Si difiere del de
-- RR.HH., la sincronizacion lo respeta (antes lo volvia a poner como estaba).
alter table ${schema}.usuario add column email_locked boolean not null default false;

comment on column ${schema}.usuario.email_locked is
  'DEC-L137: el correo lo fijo ADMIN y difiere del de RR.HH.; la sincronizacion no lo cambia.';
