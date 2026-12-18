-- ============================================================
-- V67 — Presupuesto aprobado a la hoja de Google de PyC (DEC-L123)
-- Bandeja de salida: al aprobarse (o anularse) un presupuesto se encola un
-- envio en la misma transaccion; un proceso programado lo manda a la
-- aplicacion web de Apps Script de la hoja de PyC, que escribe una pestana por
-- CECO + periodo. Asi Google nunca frena la aprobacion y los fallos se
-- reintentan. El contenido se arma al enviar desde la version congelada.
-- ============================================================

create table if not exists ${schema}.envio_hoja_pyc (
  send_id           uuid primary key default gen_random_uuid(),
  budget_id         uuid        not null references ${schema}.presupuesto(budget_id),
  budget_version_id uuid        references ${schema}.presupuesto_version(budget_version_id),
  event_type        varchar(12) not null check (event_type in ('APROBADO', 'ANULADO')),
  status            varchar(12) not null default 'PENDIENTE'
                      check (status in ('PENDIENTE', 'ENVIADO', 'ERROR')),
  attempts          integer     not null default 0,
  next_attempt_at   timestamptz not null default now(),
  last_error        text,
  created_at        timestamptz not null default now(),
  sent_at           timestamptz
);

create index if not exists ix_envio_hoja_pyc_pendiente
  on ${schema}.envio_hoja_pyc (next_attempt_at) where status = 'PENDIENTE';
create index if not exists ix_envio_hoja_pyc_presupuesto
  on ${schema}.envio_hoja_pyc (budget_id);

comment on table ${schema}.envio_hoja_pyc is
  'Envios de presupuestos a la hoja de Google de PyC (DEC-L123). PENDIENTE -> ENVIADO, o ERROR tras 5 '
  'intentos; sin HOJA_PYC_URL esperan en PENDIENTE.';

-- Carga inicial: lo ya aprobado tambien llega a la hoja.
insert into ${schema}.envio_hoja_pyc (budget_id, budget_version_id, event_type)
select budget_id, current_version_id, 'APROBADO'
from ${schema}.presupuesto
where current_version_id is not null and status in ('APROBADO', 'MODIFICADO');
