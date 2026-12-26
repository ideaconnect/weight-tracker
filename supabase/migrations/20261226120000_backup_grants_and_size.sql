-- Row policies say whose row it is. Whether a role may touch the table at all is a grant,
-- and a project created after 2026-05-30 gets none for a new table: every backup would be
-- refused with "permission denied for table backups".
revoke all on table public.backups from anon;
grant select, insert, update, delete on table public.backups to authenticated;
-- The e2e-admin function looks at a test account's row.
grant select on table public.backups to service_role;

-- Anybody can make an account and the publishable key is in every APK, so the size of a
-- row needs a limit of its own. Five years of daily weights are about 250 KB.
alter table public.backups drop constraint if exists backups_payload_size;
alter table public.backups add constraint backups_payload_size
    check (octet_length(payload::text) < 2000000);
