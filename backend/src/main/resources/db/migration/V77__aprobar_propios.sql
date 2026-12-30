-- DEC-L141: excepcion por usuario, la activa ADMIN. Quien la tiene decide tambien sus
-- propios REQ, solo en los CECOs donde es aprobador o suplente.
alter table ${schema}.usuario add column can_approve_own boolean not null default false;

comment on column ${schema}.usuario.can_approve_own is
  'DEC-L141: puede decidir sus propios REQ en los CECOs donde es aprobador o suplente.';
